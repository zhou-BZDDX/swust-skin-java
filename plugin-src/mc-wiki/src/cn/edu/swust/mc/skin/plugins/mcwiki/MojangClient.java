package cn.edu.swust.mc.skin.plugins.mcwiki;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Mojang 官方接口：版本清单、版本详情与资源下载；下载优先走 BMCLAPI 镜像源，失败时回退官方源。 */
final class MojangClient {
    private static final URI MANIFEST = URI.create("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json");
    /** BMCLAPI 镜像主机，按顺序尝试。 */
    private static final List<String> MIRRORS = List.of(
            "https://bmclapi2.bangbang93.com",
            "https://bmclapi.bangbang93.com");
    private static final java.util.Set<String> MIRROR_HOSTS = java.util.Set.of(
            "piston-meta.mojang.com",
            "launchermeta.mojang.com",
            "piston-data.mojang.com",
            "launcher.mojang.com",
            "resources.download.minecraft.net");
    private final HttpClient http;
    private final ObjectMapper mapper;

    MojangClient(HttpClient http, ObjectMapper mapper) {
        this.http = http;
        this.mapper = mapper;
    }

    List<Map<String, Object>> manifest() {
        try {
            JsonNode root = mapper.readTree(get(MANIFEST, null));
            String latest = root.path("latest").path("release").asText("");
            List<Map<String, Object>> result = new ArrayList<>();
            for (JsonNode node : root.path("versions")) {
                String id = node.path("id").asText();
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("id", id);
                row.put("type", node.path("type").asText());
                row.put("releaseTime", node.path("releaseTime").asText(null));
                row.put("url", node.path("url").asText(null));
                row.put("latest", latest.equals(id));
                result.add(row);
            }
            return result;
        } catch (IOException | InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("无法获取 Mojang 版本清单", e);
        }
    }

    byte[] download(String url) {
        try {
            return get(URI.create(url), null);
        } catch (IOException | InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("无法下载 Minecraft 资源", e);
        }
    }

    byte[] download(String url, JobService.Control control) {
        IllegalStateException failure = null;
        for (int attempt = 1; attempt <= 3; attempt++) {
            try {
                return get(URI.create(url), control);
            } catch (IOException | InterruptedException e) {
                Thread.interrupted();
                if (control != null && control.isCancelled()) {
                    throw new IllegalStateException("任务已取消", e);
                }
                failure = new IllegalStateException("无法下载 Minecraft 资源", e);
                if (attempt >= 3) break;
                if (control != null) control.log("WARN", "下载失败，正在第 " + attempt + " 次重试：" + e.getMessage());
                try {
                    Thread.sleep(2000L * attempt);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("无法下载 Minecraft 资源", interrupted);
                }
            }
        }
        throw failure == null ? new IllegalStateException("无法下载 Minecraft 资源") : failure;
    }

    JsonNode versionDetails(String url) {
        try {
            return mapper.readTree(get(URI.create(url), null));
        } catch (IOException | InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("无法获取 Minecraft 版本详情", e);
        }
    }

    JsonNode versionDetails(String url, JobService.Control control) {
        try {
            return mapper.readTree(get(URI.create(url), control));
        } catch (IOException | InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("无法获取 Minecraft 版本详情", e);
        }
    }

    /** 把 Mojang 官方资源地址改写为全部 BMCLAPI 镜像地址；非 Mojang 主机返回空列表。 */
    static List<URI> mirrorUris(URI uri) {
        if (uri == null || uri.getHost() == null) return List.of();
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        if (!MIRROR_HOSTS.contains(host)) return List.of();
        String path = uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath();
        String query = uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery();
        String suffix = host.equals("resources.download.minecraft.net") ? "/assets" : "";
        List<URI> uris = new ArrayList<>();
        for (String base : MIRRORS) uris.add(URI.create(base + suffix + path + query));
        return uris;
    }

    /** 主镜像地址（第一个 BMCLAPI 镜像）；非 Mojang 主机返回 null。 */
    static URI mirrorUri(URI uri) {
        List<URI> uris = mirrorUris(uri);
        return uris.isEmpty() ? null : uris.getFirst();
    }

    private byte[] get(URI uri, JobService.Control control) throws IOException, InterruptedException {
        List<URI> mirrors = mirrorUris(uri);
        if (mirrors.isEmpty()) return fetch(uri, control);
        IOException lastError = null;
        for (URI mirror : mirrors) {
            for (int attempt = 1; attempt <= 2; attempt++) {
                try {
                    return fetch(mirror, control);
                } catch (IOException mirrorError) {
                    lastError = mirrorError;
                    if (control != null && control.isCancelled()) throw mirrorError;
                    if (attempt < 2) {
                        try {
                            Thread.sleep(600L);
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                            throw interrupted;
                        }
                    }
                }
            }
            if (control != null) {
                control.log("WARN", "镜像源下载失败，尝试备用源：" + (lastError == null ? "" : lastError.getMessage()));
            }
        }
        if (control != null) {
            control.log("WARN", "镜像源均不可用，改用官方源重试：" + (lastError == null ? "" : lastError.getMessage()));
        }
        return fetch(uri, control);
    }

    private byte[] fetch(URI uri, JobService.Control control) throws IOException, InterruptedException {
        URI current = uri;
        HttpResponse<InputStream> response = null;
        // BMCLAPI 等镜像会 302 跳转到下载节点；这里手动跟随重定向（JDK 内置重定向对带端口的跳转地址解析有缺陷）。
        for (int hop = 0; hop < 6; hop++) {
            HttpRequest request = HttpRequest.newBuilder(current).timeout(Duration.ofMinutes(30))
                    .header("User-Agent", "swust-skin-mc-wiki/1.0").GET().build();
            response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
            int status = response.statusCode();
            if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                String location = response.headers().firstValue("location").orElse("");
                try (InputStream ignored = response.body()) {
                    // 释放连接
                }
                if (location.isBlank()) throw new IOException("HTTP " + status + "：缺少重定向地址");
                current = current.resolve(location.trim());
                response = null;
                continue;
            }
            break;
        }
        if (response == null) throw new IOException("重定向次数过多：" + uri.getHost());
        if (response.statusCode() != 200) {
            int status = response.statusCode();
            try (InputStream ignored = response.body()) {
                // 释放连接
            }
            throw new IOException("HTTP " + status + "：" + current.getHost());
        }
        try (InputStream in = response.body(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[128 * 1024];
            int read;
            long total = 0;
            long logged = 0;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
                total += read;
                if (control != null && total - logged >= 10L * 1024 * 1024) {
                    logged = total;
                    control.log("INFO", "已下载 " + (total / 1024 / 1024) + " MB");
                }
                if (control != null) control.checkpoint();
            }
            return out.toByteArray();
        }
    }
}
