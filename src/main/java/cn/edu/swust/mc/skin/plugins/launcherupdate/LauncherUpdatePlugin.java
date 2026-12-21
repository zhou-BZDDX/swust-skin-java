package cn.edu.swust.mc.skin.plugins.launcherupdate;

import cn.edu.swust.mc.skin.Authz;
import cn.edu.swust.mc.skin.Json;
import cn.edu.swust.mc.skin.Web;
import cn.edu.swust.mc.skin.plugin.PluginContext;
import cn.edu.swust.mc.skin.plugin.PluginRequest;
import cn.edu.swust.mc.skin.plugin.SkinPlugin;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 启动器更新源：上传安装包、生成签名 manifest、发布/回滚。
 *
 * 更新文件放在插件数据目录，由 Nginx 通过 /launcher-updates/ 提供下载；
 * manifest 由本插件签名，启动器内置 Ed25519 公钥验签。
 */
public final class LauncherUpdatePlugin implements SkinPlugin {
    private static final String CHANNEL_STABLE = "stable";
    private static final String CHANNEL_BETA = "beta";
    private static final Set<String> CHANNELS = Set.of(CHANNEL_STABLE, CHANNEL_BETA);
    private static final int RETAIN_STABLE = 5;
    private static final int RETAIN_BETA = 20;
    private static final Set<String> KINDS = Set.of("app", "setup", "portable");
    private static final Pattern VERSION = Pattern.compile("^\\d+\\.\\d+\\.\\d+(?:[-+][0-9A-Za-z.-]+)?$");
    private static final Pattern FILE_NAME = Pattern.compile("^[0-9A-Za-z._-]{1,160}\\.(?:zip|exe)$", Pattern.CASE_INSENSITIVE);
    private static final long MAX_UPLOAD = 600L * 1024 * 1024;
    private static final int MAX_CHUNK = 16 * 1024 * 1024;
    private static final Object UPLOAD_LOCK = new Object();

    private PluginContext context;

    @Override
    public void activate(PluginContext context) throws Exception {
        this.context = context;
        Path root = context.dataDir();
        Files.createDirectories(root.resolve("incoming"));
        Files.createDirectories(root.resolve("releases"));
        Files.createDirectories(root.resolve("manifests"));
        Files.createDirectories(root.resolve("signing"));
        Files.createDirectories(root.resolve("history"));
        makePublicDir(root);
        makePublicDir(root.resolve("releases"));
        makePublicDir(root.resolve("history"));
        context.registerRoute("GET", "/manifest", this::manifest);
        context.registerAdminRoute("GET", "/admin/overview", this::overview);
        context.registerAdminRoute("PUT", "/admin/upload", this::upload);
        context.registerAdminRoute("POST", "/admin/publish", this::publish);
        context.registerAdminRoute("POST", "/admin/rollback", this::rollback);
        context.registerAdminRoute("POST", "/admin/delete", this::delete);
        migrateHistorySafe();
        pruneReleasesSafe();
        context.info("启动器更新插件已就绪");
    }

    private record ReleaseEntry(Path dir, String version, String channel, String publishedAt) {}

    private Object manifest(PluginRequest request) throws Exception {
        String channel = channel(request.query("channel"));
        Path payload = manifestsDir().resolve(channel + ".json");
        Path signature = manifestsDir().resolve(channel + ".sig");
        if (!Files.isRegularFile(payload) || !Files.isRegularFile(signature)) {
            throw Web.notFound("暂无已发布的启动器版本");
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("payload", Files.readString(payload, StandardCharsets.UTF_8));
        out.put("signature", Files.readString(signature, StandardCharsets.UTF_8).trim());
        return out;
    }

    private Object overview(PluginRequest request) throws Exception {
        Map<String, Object> out = new LinkedHashMap<>();
        String publicKey = publicKeyPem();
        out.put("keyFingerprint", publicKey.isEmpty() ? "" : fingerprint(publicKey.getBytes(StandardCharsets.UTF_8)));
        out.put("channels", channels());
        Map<String, Object> retention = new LinkedHashMap<>();
        retention.put(CHANNEL_STABLE, RETAIN_STABLE);
        retention.put(CHANNEL_BETA, RETAIN_BETA);
        out.put("retention", retention);
        out.put("releases", releases());
        out.put("logs", historyLogs());
        Map<String, Object> current = new LinkedHashMap<>();
        for (String channel : CHANNELS) {
            Map<String, Object> payload = readManifest(channel);
            if (payload != null) current.put(channel, payload);
        }
        out.put("current", current);
        out.put("manifestUrl", "/api/plugins/launcher-update/manifest");
        out.put("downloadBase", "/launcher-updates/");
        return out;
    }

    private Object upload(PluginRequest request) throws Exception {
        String name = String.valueOf(request.query("name") == null ? "" : request.query("name")).trim();
        if (!FILE_NAME.matcher(name).matches()) throw Web.badRequest("文件名不合法");
        long total;
        long offset;
        try {
            total = Long.parseLong(String.valueOf(request.query("total") == null ? "0" : request.query("total")));
            offset = Long.parseLong(String.valueOf(request.query("offset") == null ? "0" : request.query("offset")));
        } catch (NumberFormatException e) {
            throw Web.badRequest("上传参数不合法");
        }
        if (total <= 0 || total > MAX_UPLOAD) throw Web.badRequest("文件大小不合法");
        if (offset < 0 || offset > total) throw Web.badRequest("分片位置不合法");
        byte[] chunk = request.body(MAX_CHUNK);
        if (chunk.length == 0 || offset + chunk.length > total) throw Web.badRequest("分片内容不合法");

        synchronized (UPLOAD_LOCK) {
            Path target = incomingDir().resolve(name);
            long existing = Files.isRegularFile(target) ? Files.size(target) : 0;
            if (offset == 0) {
                Files.write(target, chunk, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
            } else {
                if (existing != offset) throw Web.conflict("上传分片不连续，请重新上传");
                Files.write(target, chunk, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            }
            long size = Files.size(target);
            if (size > total) {
                Files.deleteIfExists(target);
                throw Web.badRequest("文件超过声明大小");
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("name", name);
            out.put("received", size);
            out.put("total", total);
            out.put("done", size == total);
            if (size == total) {
                out.put("sha256", sha256(target));
            }
            return out;
        }
    }

    private Object publish(PluginRequest request) throws Exception {
        Map<String, Object> body = request.json();
        String version = text(body.get("version"));
        String channel = releaseChannel(text(body.get("channel")));
        String notes = text(body.get("notes"));
        String minVersion = text(body.get("minVersion"));
        boolean mandatory = Authz.bool(body.get("mandatory"));
        if (!VERSION.matcher(version).matches()) throw Web.badRequest("版本号格式不正确");
        if (!minVersion.isEmpty() && !VERSION.matcher(minVersion).matches()) {
            throw Web.badRequest("最低版本格式不正确");
        }
        Map<String, Object> assetNames = body.get("assets") instanceof Map<?, ?> map
                ? stringMap(map) : Map.of();
        String appName = text(assetNames.get("app"));
        if (appName.isEmpty()) throw Web.badRequest("缺少 app 更新包");
        if (notes.length() > 8000) notes = notes.substring(0, 8000);

        Path releaseDir = releasesDir().resolve(version);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("schema", 1);
        payload.put("version", version);
        payload.put("channel", channel);
        payload.put("publishedAt", Instant.now().toString());
        payload.put("notes", notes);
        payload.put("mandatory", mandatory);
        payload.put("minVersion", minVersion);
        List<Map<String, Object>> assets = new ArrayList<>();

        Files.createDirectories(releaseDir);
        makePublicDir(releaseDir);
        for (String kind : List.of("app", "setup", "portable")) {
            String name = text(assetNames.get(kind));
            if (name.isEmpty()) continue;
            if (!FILE_NAME.matcher(name).matches()) throw Web.badRequest(kind + " 文件名不合法");
            Path source = incomingDir().resolve(name);
            if (!Files.isRegularFile(source)) throw Web.conflict("上传文件不存在：" + name);
            Path target = releaseDir.resolve(name);
            try {
                Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
                Files.deleteIfExists(source);
            }
            makePublicFile(target);
            Map<String, Object> asset = new LinkedHashMap<>();
            asset.put("kind", kind);
            asset.put("name", name);
            asset.put("size", Files.size(target));
            asset.put("sha256", sha256(target));
            asset.put("url", "/launcher-updates/" + version + "/" + name);
            assets.add(asset);
        }
        if (assets.isEmpty()) throw Web.badRequest("没有可发布的更新包");
        payload.put("assets", assets);
        Map<String, Object> versionInfo = new LinkedHashMap<>();
        versionInfo.put("schema", 1);
        versionInfo.put("version", version);
        versionInfo.put("channel", channel);
        versionInfo.put("notes", notes);
        versionInfo.put("mandatory", mandatory);
        versionInfo.put("minVersion", minVersion);
        versionInfo.put("publishedAt", payload.get("publishedAt"));
        versionInfo.put("assets", assets);
        writeJson(releaseDir.resolve("release.json"), versionInfo);
        saveHistory(versionInfo, true);
        publishManifest(channel, versionInfo);
        pruneReleasesSafe();
        context.info("已发布启动器版本 " + version + "（" + channel + "）");
        return versionInfo;
    }

    private Object rollback(PluginRequest request) throws Exception {
        Map<String, Object> body = request.json();
        String version = text(body.get("version"));
        String channel = releaseChannel(text(body.get("channel")));
        if (!VERSION.matcher(version).matches()) throw Web.badRequest("版本号格式不正确");
        Path release = releasesDir().resolve(version).resolve("release.json");
        if (!Files.isRegularFile(release)) throw Web.notFound("版本不存在");
        Map<String, Object> info = Json.object(Files.readAllBytes(release));
        info.put("channel", channel);
        writeJson(release, info);
        saveHistory(info, true);
        publishManifest(channel, info);
        pruneReleasesSafe();
        context.info("已回滚启动器 " + channel + " 到 " + version);
        return info;
    }

    private Object delete(PluginRequest request) throws Exception {
        Map<String, Object> body = request.json();
        String version = text(body.get("version"));
        if (!VERSION.matcher(version).matches()) throw Web.badRequest("版本号格式不正确");
        for (String channel : CHANNELS) {
            Map<String, Object> current = readManifest(channel);
            if (current != null && version.equals(text(current.get("version")))) {
                throw Web.conflict("不能删除当前发布版本，请先回滚到其他版本");
            }
        }
        Path dir = releasesDir().resolve(version);
        if (!Files.isDirectory(dir)) throw Web.notFound("版本不存在");
        rememberReleaseLog(dir);
        deleteDirectory(dir);
        return Map.of("ok", true);
    }

    private void pruneReleasesSafe() {
        try {
            pruneReleases();
        } catch (Exception e) {
            if (context != null) context.warn("清理历史启动器版本失败：" + e.getMessage());
        }
    }

    /** 稳定版保留最近 5 个，测试版保留最近 20 个；当前正在发布的版本始终保留。更新日志永久保留。 */
    private void pruneReleases() {
        Path root = releasesDir();
        if (!Files.isDirectory(root)) return;
        Map<String, String> current = new HashMap<>();
        for (String channel : CHANNELS) {
            Map<String, Object> manifest = readManifest(channel);
            if (manifest == null) continue;
            String version = text(manifest.get("version"));
            if (!version.isEmpty()) current.put(channel, version);
        }
        List<ReleaseEntry> entries = new ArrayList<>();
        try (var dirs = Files.list(root)) {
            for (Path dir : dirs.filter(Files::isDirectory).toList()) {
                Path file = dir.resolve("release.json");
                if (!Files.isRegularFile(file)) continue;
                try {
                    Map<String, Object> item = Json.object(Files.readAllBytes(file));
                    String version = dir.getFileName().toString();
                    String channel = text(item.get("channel")).toLowerCase(Locale.ROOT);
                    if (!CHANNELS.contains(channel)) channel = version.contains("-") ? CHANNEL_BETA : CHANNEL_STABLE;
                    entries.add(new ReleaseEntry(dir, version, channel, text(item.get("publishedAt"))));
                } catch (Exception e) {
                    context.warn("读取历史启动器版本失败：" + dir.getFileName() + "：" + e.getMessage());
                }
            }
        } catch (Exception e) {
            context.warn("扫描历史启动器版本失败：" + e.getMessage());
            return;
        }
        Set<Path> keep = new HashSet<>();
        Set<String> currentVersions = new HashSet<>(current.values());
        for (String channel : CHANNELS) {
            List<ReleaseEntry> list = new ArrayList<>();
            for (ReleaseEntry entry : entries) {
                if (channel.equals(entry.channel())) list.add(entry);
            }
            list.sort((a, b) -> {
                int cmp = b.publishedAt().compareTo(a.publishedAt());
                return cmp != 0 ? cmp : b.version().compareTo(a.version());
            });
            int limit = CHANNEL_STABLE.equals(channel) ? RETAIN_STABLE : RETAIN_BETA;
            int kept = 0;
            String currentVersion = current.get(channel);
            if (currentVersion != null) {
                for (ReleaseEntry entry : list) {
                    if (entry.version().equals(currentVersion) && keep.add(entry.dir())) kept++;
                }
            }
            for (ReleaseEntry entry : list) {
                if (kept >= limit) break;
                if (keep.add(entry.dir())) kept++;
            }
        }
        for (String version : currentVersions) {
            for (ReleaseEntry entry : entries) {
                if (entry.version().equals(version)) keep.add(entry.dir());
            }
        }
        for (ReleaseEntry entry : entries) {
            if (keep.contains(entry.dir())) continue;
            try {
                rememberReleaseLog(entry.dir());
                deleteDirectory(entry.dir());
                context.info("已清理过期启动器版本 " + entry.version() + "（" + entry.channel() + "）");
            } catch (Exception e) {
                context.warn("清理启动器版本失败 " + entry.version() + "：" + e.getMessage());
            }
        }
    }

    private void publishManifest(String channel, Map<String, Object> info) throws Exception {
        info.put("schema", 1);
        byte[] payload = Json.MAPPER.writeValueAsBytes(info);
        String signature = sign(payload);
        Files.write(manifestsDir().resolve(channel + ".json"), payload, StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING);
        Files.write(manifestsDir().resolve(channel + ".sig"), signature.getBytes(StandardCharsets.UTF_8),
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
    }

    private Map<String, Object> readManifest(String channel) {
        try {
            Path file = manifestsDir().resolve(channel + ".json");
            if (!Files.isRegularFile(file)) return null;
            return Json.object(Files.readAllBytes(file));
        } catch (Exception ignored) {
            return null;
        }
    }

    private List<Map<String, Object>> releases() {
        List<Map<String, Object>> out = new ArrayList<>();
        try (var dirs = Files.list(releasesDir())) {
            dirs.filter(Files::isDirectory).forEach(dir -> {
                try {
                    Path file = dir.resolve("release.json");
                    if (!Files.isRegularFile(file)) return;
                    Map<String, Object> item = Json.object(Files.readAllBytes(file));
                    item.put("version", dir.getFileName().toString());
                    out.add(item);
                } catch (Exception ignored) {
                }
            });
        } catch (Exception ignored) {
        }
        out.sort((a, b) -> String.valueOf(b.get("publishedAt")).compareTo(String.valueOf(a.get("publishedAt"))));
        if (out.size() > 50) return new ArrayList<>(out.subList(0, 50));
        return out;
    }

    /** 所有历史版本的更新日志永久保存在 history 目录，不随安装包清理而删除。 */
    private List<Map<String, Object>> historyLogs() {
        Set<String> active = activeReleaseVersions();
        List<Map<String, Object>> out = new ArrayList<>();
        try (var files = Files.list(historyDir())) {
            files.filter(Files::isRegularFile)
                    .filter((path) -> path.getFileName().toString().endsWith(".json"))
                    .forEach((path) -> {
                        try {
                            Map<String, Object> item = new LinkedHashMap<>(Json.object(Files.readAllBytes(path)));
                            String version = text(item.get("version"));
                            if (version.isEmpty()) version = path.getFileName().toString().replaceFirst("\\.json$", "");
                            item.put("version", version);
                            item.put("available", active.contains(version));
                            out.add(item);
                        } catch (Exception ignored) {
                        }
                    });
        } catch (Exception ignored) {
        }
        out.sort((a, b) -> {
            int cmp = String.valueOf(b.get("publishedAt")).compareTo(String.valueOf(a.get("publishedAt")));
            return cmp != 0 ? cmp : String.valueOf(b.get("version")).compareTo(String.valueOf(a.get("version")));
        });
        return out;
    }

    private Set<String> activeReleaseVersions() {
        Set<String> out = new HashSet<>();
        try (var dirs = Files.list(releasesDir())) {
            dirs.filter(Files::isDirectory).forEach((dir) -> {
                if (Files.isRegularFile(dir.resolve("release.json"))) {
                    out.add(dir.getFileName().toString());
                }
            });
        } catch (Exception ignored) {
        }
        return out;
    }

    private Map<String, Object> readHistory(String version) {
        try {
            Path file = historyDir().resolve(version + ".json");
            if (!Files.isRegularFile(file)) return null;
            return Json.object(Files.readAllBytes(file));
        } catch (Exception ignored) {
            return null;
        }
    }

    private void saveHistory(Map<String, Object> info, boolean overwrite) throws IOException {
        String version = text(info.get("version"));
        if (!VERSION.matcher(version).matches()) return;
        Map<String, Object> existing = readHistory(version);
        if (!overwrite && existing != null && !text(existing.get("notes")).isEmpty()) return;
        Map<String, Object> record = historyRecord(info, existing);
        writeJson(historyDir().resolve(version + ".json"), record);
    }

    private Map<String, Object> historyRecord(Map<String, Object> info, Map<String, Object> existing) {
        String version = text(info.get("version"));
        String notes = text(info.get("notes"));
        if (notes.isEmpty() && existing != null) notes = text(existing.get("notes"));
        if (notes.length() > 8000) notes = notes.substring(0, 8000);
        String rawChannel = text(info.get("channel")).toLowerCase(Locale.ROOT);
        String channel = CHANNELS.contains(rawChannel)
                ? rawChannel : (version.contains("-") ? CHANNEL_BETA : CHANNEL_STABLE);
        String publishedAt = text(info.get("publishedAt"));
        if (publishedAt.isEmpty() && existing != null) publishedAt = text(existing.get("publishedAt"));
        if (publishedAt.isEmpty()) publishedAt = Instant.now().toString();
        Map<String, Object> record = new LinkedHashMap<>();
        record.put("schema", 1);
        record.put("version", version);
        record.put("channel", channel);
        record.put("notes", notes);
        record.put("publishedAt", publishedAt);
        record.put("mandatory", Authz.bool(info.get("mandatory")));
        record.put("minVersion", text(info.get("minVersion")));
        return record;
    }

    private void migrateHistorySafe() {
        try {
            Files.createDirectories(historyDir());
            try (var dirs = Files.list(releasesDir())) {
                for (Path dir : dirs.filter(Files::isDirectory).toList()) rememberReleaseLog(dir);
            }
            for (String channel : CHANNELS) {
                Map<String, Object> manifest = readManifest(channel);
                if (manifest != null) saveHistory(manifest, false);
            }
            migrateLegacyLogs();
        } catch (Exception e) {
            if (context != null) context.warn("回填启动器更新日志失败：" + e.getMessage());
        }
    }

    private void rememberReleaseLog(Path dir) {
        try {
            Path file = dir.resolve("release.json");
            if (!Files.isRegularFile(file)) return;
            saveHistory(Json.object(Files.readAllBytes(file)), false);
        } catch (Exception e) {
            if (context != null) context.warn("保留启动器更新日志失败：" + dir.getFileName() + "：" + e.getMessage());
        }
    }

    /** 从插件旧备份与归档中恢复历史上已清理安装包的版本日志。 */
    private void migrateLegacyLogs() {
        Set<String> existing = new HashSet<>();
        try (var files = Files.list(historyDir())) {
            files.filter(Files::isRegularFile)
                    .filter((path) -> path.getFileName().toString().endsWith(".json"))
                    .forEach((path) -> {
                        try {
                            Map<String, Object> item = Json.object(Files.readAllBytes(path));
                            String version = text(item.get("version"));
                            if (!version.isEmpty() && !text(item.get("notes")).isEmpty()) existing.add(version);
                        } catch (Exception ignored) {
                        }
                    });
        } catch (Exception ignored) {
        }
        Map<String, Map<String, Object>> candidates = new LinkedHashMap<>();
        List<Path> roots = List.of(context.dataDir().resolve("backups"),
                context.dataDir().resolve("archive"), manifestsDir());
        for (Path root : roots) {
            if (!Files.isDirectory(root)) continue;
            try (var walk = Files.walk(root, 6)) {
                for (Path file : walk.filter(Files::isRegularFile)
                        .filter((path) -> path.getFileName().toString().endsWith(".json")).toList()) {
                    try {
                        if (Files.size(file) > 1024L * 1024L) continue;
                        Map<String, Object> item = Json.object(Files.readAllBytes(file));
                        String version = text(item.get("version"));
                        if (!VERSION.matcher(version).matches() || existing.contains(version)) continue;
                        if (!item.containsKey("notes") || text(item.get("notes")).isEmpty()) continue;
                        Map<String, Object> candidate = historyRecord(item, null);
                        Map<String, Object> previous = candidates.get(version);
                        if (previous == null || preferHistory(candidate, previous)) {
                            candidates.put(version, candidate);
                        }
                    } catch (Exception ignored) {
                    }
                }
            } catch (Exception ignored) {
            }
        }
        for (Map.Entry<String, Map<String, Object>> entry : candidates.entrySet()) {
            try {
                writeJson(historyDir().resolve(entry.getKey() + ".json"), entry.getValue());
            } catch (Exception e) {
                if (context != null) context.warn("写入历史更新日志失败：" + entry.getKey() + "：" + e.getMessage());
            }
        }
    }

    private boolean preferHistory(Map<String, Object> candidate, Map<String, Object> previous) {
        int byNotes = Integer.compare(text(candidate.get("notes")).length(), text(previous.get("notes")).length());
        if (byNotes != 0) return byNotes > 0;
        return text(candidate.get("publishedAt")).compareTo(text(previous.get("publishedAt"))) > 0;
    }

    private String sign(byte[] payload) throws Exception {
        PrivateKey key = privateKey();
        Signature signature = Signature.getInstance("Ed25519");
        signature.initSign(key);
        signature.update(payload);
        return Base64.getEncoder().encodeToString(signature.sign());
    }

    private PrivateKey privateKey() throws Exception {
        Path file = signingDir().resolve("ed25519-private.pem");
        if (!Files.isRegularFile(file)) throw new Web.HttpError(503, "signing_key_missing",
                "缺少启动器更新签名私钥，请先把 ed25519-private.pem 放入插件 signing 目录");
        String pem = Files.readString(file, StandardCharsets.UTF_8);
        byte[] der = Base64.getMimeDecoder().decode(pem
                .replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", ""));
        return KeyFactory.getInstance("Ed25519").generatePrivate(new PKCS8EncodedKeySpec(der));
    }

    private String publicKeyPem() {
        Path file = signingDir().resolve("ed25519-public.pem");
        try {
            return Files.isRegularFile(file) ? Files.readString(file, StandardCharsets.UTF_8).trim() : "";
        } catch (Exception ignored) {
            return "";
        }
    }

    private String fingerprint(byte[] value) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hash = digest.digest(value);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < Math.min(8, hash.length); i++) {
            if (i > 0) out.append(':');
            out.append(String.format(Locale.ROOT, "%02x", hash[i]));
        }
        return out.toString();
    }

    private String sha256(Path file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream input = Files.newInputStream(file)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = input.read(buffer)) >= 0) digest.update(buffer, 0, read);
        }
        return java.util.HexFormat.of().formatHex(digest.digest());
    }

    private void writeJson(Path file, Object value) throws IOException {
        Files.createDirectories(file.getParent());
        Files.write(file, Json.MAPPER.writeValueAsBytes(value), StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING);
    }

    private String channel(String value) {
        String channel = text(value).toLowerCase(Locale.ROOT);
        return CHANNELS.contains(channel) ? channel : CHANNEL_STABLE;
    }

    /** 发布/回滚默认走测试版；测试通过后再手动设为稳定版。 */
    private String releaseChannel(String value) {
        String channel = text(value).toLowerCase(Locale.ROOT);
        return CHANNELS.contains(channel) ? channel : CHANNEL_BETA;
    }

    private List<String> channels() {
        return List.of(CHANNEL_STABLE, CHANNEL_BETA);
    }

    private Map<String, Object> stringMap(Map<?, ?> raw) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : raw.entrySet()) out.put(String.valueOf(entry.getKey()), entry.getValue());
        return out;
    }

    private String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private Path incomingDir() {
        return context.dataDir().resolve("incoming");
    }

    private Path releasesDir() {
        return context.dataDir().resolve("releases");
    }

    private Path manifestsDir() {
        return context.dataDir().resolve("manifests");
    }

    private Path historyDir() {
        return context.dataDir().resolve("history");
    }

    private Path signingDir() {
        return context.dataDir().resolve("signing");
    }

    private void makePublicDir(Path dir) {
        try {
            Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("rwxr-xr-x"));
        } catch (Exception ignored) {
        }
    }

    private void makePublicFile(Path file) {
        try {
            Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-r--r--"));
        } catch (Exception ignored) {
        }
    }

    private void deleteDirectory(Path dir) throws IOException {
        try (var walk = Files.walk(dir)) {
            for (Path path : walk.sorted(java.util.Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        }
    }
}
