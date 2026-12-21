package cn.edu.swust.mc.skin.plugins.mcwiki;

import cn.edu.swust.mc.skin.Web;
import cn.edu.swust.mc.skin.plugin.PluginContext;
import cn.edu.swust.mc.skin.plugin.PluginResponse;
import cn.edu.swust.mc.skin.plugin.PluginRequest;
import cn.edu.swust.mc.skin.plugin.SkinPlugin;

import java.net.URL;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Minecraft 百科插件入口。
 * 宿主插件路由是精确匹配，所有动态参数都通过查询串传递（?version=&id=&afterSeq=）。
 */
public final class McWikiPlugin implements SkinPlugin {
    private static volatile PluginContext context;
    private WikiStore store;
    private MojangClient mojang;
    private WikiCatalog catalog;
    private RenderAssets renders;
    private WikiQuery query;
    private JobService jobs;
    private HttpClient http;

    @Override
    public void activate(PluginContext ctx) throws Exception {
        context = ctx;
        init(ctx);
    }

    @Override
    public void deactivate() {
        if (jobs != null) jobs.shutdown();
        if (http != null) http.close();
        jobs = null;
        http = null;
    }

    /** 旧版本把渲染图放在插件目录，更新插件时可能被覆盖；首次启动迁移到持久数据目录。 */
    private static void migrateLegacyAssets(Path from, Path to, PluginContext ctx) {
        if (from == null || !Files.isDirectory(from)) return;
        Path marker = to.resolve("renders");
        if (Files.isDirectory(marker)) return;
        try {
            Files.walk(from).forEach(source -> {
                try {
                    Path target = to.resolve(from.relativize(source).toString());
                    if (Files.isDirectory(source)) Files.createDirectories(target);
                    else {
                        Files.createDirectories(target.getParent());
                        Files.copy(source, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    }
                } catch (Exception ignored) {
                }
            });
            ctx.info("已将旧渲染资产迁移到数据目录：" + to);
        } catch (Exception ex) {
            ctx.info("旧渲染资产迁移失败：" + ex.getMessage());
        }
    }

    private void init(PluginContext ctx) throws Exception {
        Path pluginDir = pluginDir();
        Path dataDir = Path.of(System.getProperty("user.dir")).toAbsolutePath().normalize()
                .resolve("data").resolve("plugin-data").resolve("mc-wiki");
        Path assetsDir = dataDir.resolve("assets");
        if (pluginDir != null) migrateLegacyAssets(pluginDir.resolve("assets"), assetsDir, ctx);
        store = new WikiStore(dataDir, assetsDir);
        int cleaned = store.cleanupUntranslatedItems();
        if (cleaned > 0) ctx.info("已清理 " + cleaned + " 个无英文名的历史占位物品");
        http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        mojang = new MojangClient(http, WikiStore.MAPPER);
        catalog = new WikiCatalog(store);
        renders = new RenderAssets(store, mojang);
        query = new WikiQuery(store, catalog, renders, mojang);
        WikiImporter importer = new WikiImporter(store, mojang, catalog, renders);
        jobs = new JobService(store, (version, control) -> {
            if (RenderAssets.isRenderJob(version)) {
                String only = RenderAssets.renderTarget(version);
                List<String> targets = only != null
                        ? List.of(only)
                        : new ArrayList<>(store.imports().keySet());
                if (targets.isEmpty()) throw new IllegalStateException("请先导入至少一个版本，再重建本地图标");
                int built = 0;
                int failed = 0;
                for (String target : targets) {
                    control.log("INFO", "本地图标来源：Minecraft " + target + " 官方客户端 JAR");
                    try {
                        WikiImporter.ClientJar jar = importer.resolveClientJar(target, control);
                        renders.buildOfficial(target, jar.path(), control);
                        built++;
                    } catch (Exception ex) {
                        failed++;
                        control.log("WARN", target + " 本地图标渲染失败：" + ex.getMessage());
                    }
                }
                control.log("INFO", "本地图标渲染结束：成功 " + built + " 个版本，失败 " + failed + " 个");
                if (built == 0) {
                    throw new IllegalStateException(only != null
                            ? "该版本的本地图标渲染失败：" + only
                            : "所有版本的本地图标渲染均失败");
                }
            } else {
                importer.run(version, control);
                query.publish(version);
                control.log("INFO", "已自动发布版本 " + version);
            }
        });

        ctx.info("数据目录：" + dataDir);
        if (pluginDir == null) {
            ctx.warn("无法定位插件目录，渲染资产功能不可用");
        }

        // 公开百科
        ctx.registerRoute("GET", "/meta", request -> query.meta(request.query("version")));
        ctx.registerRoute("GET", "/items", request -> query.items(
                request.query("version"), request.query("keyword"), request.query("kind"),
                number(request, "page", 1), number(request, "size", 24)));
        ctx.registerRoute("GET", "/item", request -> query.itemDetail(
                request.query("version"), required(request.query("id"), "id")));
        ctx.registerRoute("GET", "/render", request -> {
            String path = required(text(request.query("path")), "path");
            Path file = store.assetFile(path);
            if (file == null) throw Web.notFound("图标文件不存在");
            return PluginResponse.file(file, "image/png", "", "public, max-age=31536000, immutable");
        });
        ctx.registerRoute("GET", "/versions", request -> query.importedVersions());
        ctx.registerRoute("GET", "/compare", request -> query.compare(
                request.query("from"), request.query("to")));
        ctx.registerRoute("GET", "/tag", request -> query.tag(
                request.query("version"), required(request.query("id"), "id")));
        ctx.registerRoute("GET", "/recipes", request -> query.recipes(
                request.query("version"), request.query("keyword"),
                number(request, "page", 1), number(request, "size", 12)));

        // 后台管理
        ctx.registerAdminRoute("GET", "/admin/compare", request -> query.compare(
                request.query("from"), request.query("to")));
        ctx.registerAdminRoute("GET", "/admin/state", request -> query.adminState(
                request.query("keyword"), request.query("type"), request.query("status"),
                number(request, "page", 1), number(request, "size", 20)));
        ctx.registerAdminRoute("GET", "/admin/icons", request -> query.adminIcons(
                request.query("keyword"), request.query("kind"), request.query("status"),
                number(request, "page", 1), number(request, "size", 20)));
        ctx.registerAdminRoute("POST", "/admin/icons/hide", request -> {
            String id = required(text(request.json().get("id")), "id");
            Object value = request.json().get("hidden");
            boolean hidden = value instanceof Boolean flag ? flag : true;
            return query.setIconHidden(id, hidden);
        });
        ctx.registerAdminRoute("POST", "/admin/icons/hide-batch", request -> {
            List<String> ids = new java.util.ArrayList<>();
            Object value = request.json().get("ids");
            if (value instanceof List<?> list) {
                for (Object id : list) if (id != null) ids.add(String.valueOf(id));
            }
            boolean hidden = Boolean.TRUE.equals(request.json().get("hidden"));
            return query.setIconsHidden(ids, hidden);
        });
        ctx.registerAdminRoute("POST", "/admin/icons/bulk", request -> query.bulkIconHidden(
                required(text(request.json().get("action")), "action")));
        ctx.registerAdminRoute("POST", "/admin/refresh", request -> {
            int count = query.refreshVersions();
            return Map.of("count", count, "message", "已刷新 " + count + " 个版本");
        });
        ctx.registerAdminRoute("POST", "/admin/jars/upload", request -> {
            String version = required(request.query("version"), "version");
            store.saveUploadedJar(version, request.bodyStream(), 512L * 1024 * 1024);
            return store.jarStatus(version);
        });
        ctx.registerAdminRoute("POST", "/admin/import", request -> {
            String version = required(text(request.json().get("version")), "version");
            JobService.Job job = jobs.create(version);
            return Map.of("jobId", job.jobId(), "job", jobs.jobRow(job.jobId()));
        });
        ctx.registerAdminRoute("POST", "/admin/publish", request -> {
            String version = required(text(request.json().get("version")), "version");
            if (store.importRecord(version) == null) throw Web.badRequest("请先导入该版本再发布");
            query.publish(version);
            return Map.of("published", true, "version", version);
        });
        ctx.registerAdminRoute("POST", "/admin/unpublish", request -> {
            String version = required(text(request.json().get("version")), "version");
            query.unpublish(version);
            return Map.of("published", false, "version", version);
        });
        ctx.registerAdminRoute("POST", "/admin/default", request -> {
            String version = required(text(request.json().get("version")), "version");
            query.setDefaultVersion(version);
            return Map.of("current", true, "version", version);
        });
        ctx.registerAdminRoute("POST", "/admin/delete", request -> {
            String version = required(text(request.json().get("version")), "version");
            return query.deleteVersionData(version);
        });
        ctx.registerAdminRoute("POST", "/admin/renders/update", request -> {
            Object raw = request.json().get("version");
            String target = raw == null ? "" : String.valueOf(raw).trim();
            if (!target.isEmpty() && !store.imports().containsKey(target)) {
                throw Web.badRequest("请先导入该版本，再重建图标：" + target);
            }
            String jobVersion = target.isEmpty()
                    ? RenderAssets.JOB_VERSION
                    : RenderAssets.JOB_VERSION + ":" + target;
            JobService.Job job = jobs.create(jobVersion);
            return Map.of("jobId", job.jobId(), "job", jobs.jobRow(job.jobId()));
        });
        ctx.registerAdminRoute("GET", "/admin/jobs", request -> {
            List<Map<String, Object>> records = jobs.jobRows();
            return Map.of("records", records, "total", records.size());
        });
        ctx.registerAdminRoute("GET", "/admin/job", request -> {
            String id = required(request.query("id"), "id");
            Map<String, Object> job = jobs.jobRow(id);
            if (job == null) throw Web.notFound("任务不存在");
            long after = number(request, "afterSeq", 0);
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("job", job);
            result.put("events", jobs.events(id, after));
            return result;
        });
        ctx.registerAdminRoute("POST", "/admin/job/pause", request -> {
            String id = required(text(request.json().get("id")), "id");
            JobService.Job job = jobs.pause(id);
            return job == null ? null : jobs.jobRow(id);
        });
        ctx.registerAdminRoute("POST", "/admin/job/resume", request -> {
            String id = required(text(request.json().get("id")), "id");
            JobService.Job job = jobs.resume(id);
            return job == null ? null : jobs.jobRow(id);
        });
        ctx.registerAdminRoute("POST", "/admin/job/cancel", request -> {
            String id = required(text(request.json().get("id")), "id");
            JobService.Job job = jobs.cancel(id);
            return job == null ? null : jobs.jobRow(id);
        });
        ctx.registerAdminRoute("POST", "/admin/job/force-cancel", request -> {
            String id = required(text(request.json().get("id")), "id");
            JobService.Job job = jobs.forceCancel(id);
            return job == null ? null : jobs.jobRow(id);
        });
        ctx.registerAdminRoute("POST", "/admin/job/delete", request -> {
            jobs.delete(required(text(request.json().get("id")), "id"));
            return Map.of("deleted", true);
        });

        ctx.info("Minecraft 百科已就绪（已导入 " + store.imports().size() + " 个版本）");
    }

    /** 插件类从插件目录加载时，CodeSource 即插件目录，用于写入可被 /plugin-assets 托管的渲染图。 */
    private static Path pluginDir() {
        try {
            URL location = McWikiPlugin.class.getProtectionDomain().getCodeSource().getLocation();
            if (location == null) return null;
            Path path = Path.of(location.toURI());
            if (Files.isDirectory(path)) return path;
        } catch (Exception ignored) {
        }
        return null;
    }

    private static String required(String value, String name) {
        if (value == null || value.isBlank()) throw Web.badRequest("缺少参数：" + name);
        return value.trim();
    }

    private static int number(PluginRequest request, String name, int fallback) {
        try {
            String value = request.query(name);
            return value == null || value.isBlank() ? fallback : Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value);
    }
}
