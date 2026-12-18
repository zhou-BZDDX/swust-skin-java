package cn.edu.swust.mc.skin.plugins.mcnews;

import cn.edu.swust.mc.skin.Web;
import cn.edu.swust.mc.skin.plugin.PluginResponse;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * 正文图片/视频代理：由服务端下载并缓存到插件数据目录，再把本地地址返回给浏览器。
 * 这样即使访问者所在网络无法直连 minecraft.net / feedback.minecraft.net，正文媒体也能显示。
 */
final class NewsMediaService {
    private static final long MAX_IMAGE_BYTES = 25L * 1024 * 1024;
    private static final long MAX_VIDEO_BYTES = 80L * 1024 * 1024;
    private static final int MAX_CACHE_FILES = 800;
    private static final Duration TIMEOUT = Duration.ofSeconds(25);
    private static final Map<String, String> CONTENT_TYPES = Map.ofEntries(
            Map.entry("png", "image/png"),
            Map.entry("jpg", "image/jpeg"),
            Map.entry("jpeg", "image/jpeg"),
            Map.entry("gif", "image/gif"),
            Map.entry("webp", "image/webp"),
            Map.entry("avif", "image/avif"),
            Map.entry("svg", "image/svg+xml"),
            Map.entry("mp4", "video/mp4"),
            Map.entry("webm", "video/webm"),
            Map.entry("ogg", "video/ogg"),
            Map.entry("m4v", "video/mp4"));

    private final HttpClient http;
    private final Path dir;
    private final ExecutorService executor;
    /** 同一媒体地址只下载一次；等待方阻塞在 Future 上而不是 synchronized 监视器上，避免钉住虚拟线程。 */
    private final Map<String, CompletableFuture<Path>> downloads = new ConcurrentHashMap<>();

    NewsMediaService(Path dataDir, ExecutorService executor) {
        this.dir = dataDir.resolve("media");
        this.executor = executor;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        try {
            Files.createDirectories(dir);
        }
        catch (IOException e) {
            throw new IllegalStateException("无法创建媒体缓存目录", e);
        }
    }

    PluginResponse fetch(String rawUrl) throws IOException, InterruptedException {
        String url = rawUrl == null ? "" : rawUrl.trim();
        if (url.isBlank()) {
            throw Web.badRequest("缺少媒体地址");
        }
        URI uri = parse(url);
        String key = sha256(url);
        Path cached = findCached(key);
        if (cached != null) {
            return response(cached, key);
        }
        CompletableFuture<Path> pending = downloads.computeIfAbsent(key, ignored -> {
            CompletableFuture<Path> future = new CompletableFuture<>();
            try {
                executor.submit(() -> {
                    try {
                        Path saved = download(uri, key, url);
                        prune();
                        future.complete(saved);
                    }
                    catch (Throwable error) {
                        future.completeExceptionally(error);
                    }
                });
            }
            catch (RuntimeException error) {
                future.completeExceptionally(error);
            }
            return future;
        });
        try {
            Path saved = pending.get(60, TimeUnit.SECONDS);
            return response(saved, key);
        }
        catch (TimeoutException e) {
            pending.cancel(true);
            throw new Web.HttpError(504, "media_timeout", "媒体下载超时");
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("媒体下载被中断", e);
        }
        catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof Web.HttpError httpError) {
                throw httpError;
            }
            if (cause instanceof IOException io) {
                throw io;
            }
            throw new IOException(cause == null || cause.getMessage() == null
                    ? "媒体下载失败" : cause.getMessage(), cause);
        }
        finally {
            downloads.remove(key, pending);
        }
    }

    private Path download(URI start, String key, String originalUrl) throws IOException, InterruptedException {
        URI uri = start;
        for (int hop = 0; hop < 5; hop++) {
            validatePublic(uri);
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(TIMEOUT)
                    .header("User-Agent", "Mozilla/5.0 (compatible; SWUST-McNews/1.0)")
                    .header("Accept", "image/*,video/*,*/*;q=0.8")
                    .GET()
                    .build();
            HttpResponse<InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
            int status = response.statusCode();
            if (status >= 300 && status < 400) {
                String location = response.headers().firstValue("location").orElse("");
                closeQuietly(response.body());
                if (location.isBlank()) {
                    throw new Web.HttpError(502, "media_redirect", "媒体地址重定向缺少目标");
                }
                uri = uri.resolve(location);
                continue;
            }
            if (status != 200) {
                closeQuietly(response.body());
                throw new Web.HttpError(502, "media_unavailable",
                        "媒体下载失败：HTTP " + status);
            }
            String contentType = response.headers().firstValue("content-type").orElse("").toLowerCase(Locale.ROOT);
            if (contentType.contains(";")) {
                contentType = contentType.substring(0, contentType.indexOf(';')).trim();
            }
            boolean video = contentType.startsWith("video/") || isVideoUrl(originalUrl);
            if (!contentType.startsWith("image/") && !contentType.startsWith("video/")
                    && !contentType.equals("application/octet-stream")) {
                closeQuietly(response.body());
                throw new Web.HttpError(415, "media_type", "不是可展示的图片或视频");
            }
            long max = video ? MAX_VIDEO_BYTES : MAX_IMAGE_BYTES;
            String extension = extensionFor(contentType, originalUrl);
            Path target = dir.resolve(key + "." + extension);
            Path temp = dir.resolve(key + ".part");
            long total = 0;
            try (InputStream input = response.body();
                 OutputStream output = Files.newOutputStream(temp)) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = input.read(buffer)) >= 0) {
                    total += read;
                    if (total > max) {
                        throw new Web.HttpError(413, "media_too_large",
                                "媒体文件超过 " + (max / 1024 / 1024) + "MB 限制");
                    }
                    output.write(buffer, 0, read);
                }
            }
            finally {
                if (total > max) {
                    Files.deleteIfExists(temp);
                }
            }
            if (total == 0) {
                Files.deleteIfExists(temp);
                throw new Web.HttpError(502, "media_empty", "媒体文件为空");
            }
            try {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
            catch (IOException e) {
                Files.deleteIfExists(temp);
                throw e;
            }
            return target;
        }
        throw new Web.HttpError(502, "media_redirect", "媒体地址重定向次数过多");
    }

    private PluginResponse response(Path file, String key) {
        String type = contentTypeFor(file);
        return PluginResponse.file(file, type, "\"" + key + "\"", "public, max-age=604800");
    }

    private Path findCached(String key) {
        try (var stream = Files.list(dir)) {
            return stream.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().startsWith(key + "."))
                    .findFirst()
                    .orElse(null);
        }
        catch (IOException e) {
            return null;
        }
    }

    private void prune() {
        try (var stream = Files.list(dir)) {
            List<Path> files = stream.filter(Files::isRegularFile).toList();
            if (files.size() <= MAX_CACHE_FILES) {
                return;
            }
            List<Path> sorted = files.stream()
                    .sorted(Comparator.comparingLong(path -> {
                        try {
                            return Files.getLastModifiedTime(path).toMillis();
                        }
                        catch (IOException e) {
                            return 0L;
                        }
                    }))
                    .toList();
            for (int i = 0; i < sorted.size() - MAX_CACHE_FILES; i++) {
                Files.deleteIfExists(sorted.get(i));
            }
        }
        catch (IOException ignored) {
        }
    }

    private static URI parse(String url) {
        try {
            URI uri = URI.create(url);
            String scheme = uri.getScheme();
            if (scheme == null || (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https"))) {
                throw Web.badRequest("只支持 http/https 媒体地址");
            }
            return uri;
        }
        catch (IllegalArgumentException e) {
            throw Web.badRequest("媒体地址不合法");
        }
    }

    /** 阻止把插件当成访问内网/本机的 SSRF 跳板；不做 DNS 解析，避免解析阻塞虚拟线程载体。 */
    private static void validatePublic(URI uri) {
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw Web.badRequest("媒体地址缺少主机名");
        }
        String lower = host.toLowerCase(Locale.ROOT);
        if (lower.equals("localhost") || lower.endsWith(".local") || lower.endsWith(".internal")
                || lower.endsWith(".lan") || lower.endsWith(".home")) {
            throw Web.forbidden("不允许访问本机或内网媒体");
        }
        // 只有 IP 字面量才需要解析；普通域名交给 HttpClient，不在这里做阻塞式 DNS 查询。
        boolean ipv4 = lower.matches("\\d{1,3}(\\.\\d{1,3}){3}");
        boolean ipv6 = lower.contains(":");
        if (!ipv4 && !ipv6) {
            return;
        }
        try {
            InetAddress address = InetAddress.getByName(host);
            if (address.isAnyLocalAddress() || address.isLoopbackAddress()
                    || address.isLinkLocalAddress() || address.isSiteLocalAddress()
                    || address.isMulticastAddress()) {
                throw Web.forbidden("不允许访问本机或内网媒体");
            }
            byte[] bytes = address.getAddress();
            if (bytes.length == 4) {
                int first = bytes[0] & 0xff;
                int second = bytes[1] & 0xff;
                if (first == 100 && second >= 64 && second <= 127) {
                    throw Web.forbidden("不允许访问本机或内网媒体");
                }
            }
            else if (bytes.length == 16 && (bytes[0] & 0xFE) == 0xFC) {
                throw Web.forbidden("不允许访问本机或内网媒体");
            }
        }
        catch (UnknownHostException e) {
            throw Web.badRequest("媒体 IP 地址不合法");
        }
    }

    private static boolean isVideoUrl(String url) {
        String path = url.toLowerCase(Locale.ROOT);
        int query = path.indexOf('?');
        if (query >= 0) {
            path = path.substring(0, query);
        }
        return path.endsWith(".mp4") || path.endsWith(".webm") || path.endsWith(".ogg")
                || path.endsWith(".m4v");
    }

    private static String extensionFor(String contentType, String url) {
        if (contentType.equals("image/png")) return "png";
        if (contentType.equals("image/jpeg")) return "jpg";
        if (contentType.equals("image/gif")) return "gif";
        if (contentType.equals("image/webp")) return "webp";
        if (contentType.equals("image/avif")) return "avif";
        if (contentType.equals("image/svg+xml")) return "svg";
        if (contentType.equals("video/mp4")) return "mp4";
        if (contentType.equals("video/webm")) return "webm";
        if (contentType.equals("video/ogg")) return "ogg";
        String path = url.toLowerCase(Locale.ROOT);
        int query = path.indexOf('?');
        if (query >= 0) {
            path = path.substring(0, query);
        }
        for (String extension : CONTENT_TYPES.keySet()) {
            if (path.endsWith("." + extension)) {
                return extension;
            }
        }
        return "bin";
    }

    private static String contentTypeFor(Path file) {
        String name = file.getFileName().toString();
        int dot = name.lastIndexOf('.');
        if (dot >= 0) {
            String extension = name.substring(dot + 1).toLowerCase(Locale.ROOT);
            String type = CONTENT_TYPES.get(extension);
            if (type != null) {
                return type;
            }
        }
        return "application/octet-stream";
    }

    private static void closeQuietly(InputStream stream) {
        try {
            stream.close();
        }
        catch (IOException ignored) {
        }
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16));
                hex.append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        }
        catch (Exception e) {
            return Integer.toHexString(value.hashCode());
        }
    }
}
