package cn.edu.swust.mc.skin.plugins.activity;

import cn.edu.swust.mc.skin.AuthUser;
import cn.edu.swust.mc.skin.Web;
import cn.edu.swust.mc.skin.plugin.PluginContext;
import cn.edu.swust.mc.skin.plugin.PluginRequest;
import cn.edu.swust.mc.skin.plugin.PluginResponse;
import cn.edu.swust.mc.skin.plugin.SkinPlugin;

import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 活动插件入口。宿主路由精确匹配，所有动态参数通过查询串或 JSON body 传递。
 * 证明文件等二进制内容通过 PluginResponse 直接输出。
 */
public final class ActivityPlugin implements SkinPlugin {
    private static final String DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
    private static final String ZIP = "application/zip";

    private ActivityStore store;
    private ActivityService service;

    @Override
    public void activate(PluginContext ctx) throws Exception {
        Path dataDir = ctx.dataDir();
        store = new ActivityStore(dataDir);
        service = new ActivityService(store, ctx);
        ActivityNotifier.register(ctx);
        ctx.info("数据目录：" + dataDir);

        // ---------------- 活动广场（公开/登录） ----------------
        ctx.registerRoute("GET", "/activities", request -> service.publicActivities(
                request.user(), request.query("keyword"), text(request.query("status"))));
        ctx.registerRoute("GET", "/activity", request -> service.publicActivity(
                required(request.query("id"), "id"), request.user()));
        ctx.registerRoute("POST", "/signup", request -> service.signup(
                requireUser(request), required(text(request.json().get("activityId")), "activityId")));
        ctx.registerRoute("POST", "/cancel", request -> service.cancel(
                requireUser(request), required(text(request.json().get("activityId")), "activityId")));
        ctx.registerRoute("GET", "/me", request -> service.me(requireUser(request)));
        ctx.registerRoute("POST", "/preferences", request -> service.savePreferences(
                requireUser(request), request.json()));
        ctx.registerRoute("POST", "/identity", request -> service.savePreferences(
                requireUser(request), request.json()));
        ctx.registerRoute("POST", "/my/proof", request -> {
            AuthUser user = requireUser(request);
            List<String> ids = ActivityService.stringList(request.json().get("activityIds"));
            ActivityService.ProofFile proof = service.userProof(user, ids);
            Path file = store.tempDownload("proof", ".docx", proof.bytes());
            return fileResponse(file, DOCX, proof.filename(), "no-store");
        });
        ctx.registerRoute("GET", "/my/proof", request -> {
            AuthUser user = requireUser(request);
            List<String> ids = ActivityService.stringList(request.query("activityIds"));
            ActivityService.ProofFile proof = service.userProof(user, ids);
            Path file = store.tempDownload("proof", ".docx", proof.bytes());
            return fileResponse(file, DOCX, proof.filename(), "no-store");
        });

        // ---------------- 管理端 ----------------
        ctx.registerAdminRoute("GET", "/admin/activities", request -> service.adminActivities(
                request.query("keyword"), text(request.query("status")),
                number(request, "page", 1), number(request, "size", 20)));
        ctx.registerAdminRoute("POST", "/admin/activity/save", request ->
                service.saveActivity(request.json(), requireUser(request)));
        ctx.registerAdminRoute("POST", "/admin/activity/status", request -> service.setStatus(
                required(text(request.json().get("id")), "id"),
                required(text(request.json().get("status")), "status")));
        ctx.registerAdminRoute("POST", "/admin/activity/delete", request -> {
            service.deleteActivity(required(text(request.json().get("id")), "id"));
            return Map.of("deleted", true);
        });
        ctx.registerAdminRoute("GET", "/admin/activity", request -> service.adminActivity(
                required(request.query("id"), "id"), request.query("keyword"),
                text(request.query("verify")), number(request, "page", 1), number(request, "size", 20)));
        ctx.registerAdminRoute("POST", "/admin/verify", request -> {
            Map<String, Object> body = request.json();
            List<Map<String, Object>> updated = service.verify(
                    required(text(body.get("activityId")), "activityId"),
                    ActivityService.stringList(body.get("userIds")),
                    required(text(body.get("verify")), "verify"),
                    text(body.get("note")), requireUser(request));
            return Map.of("updated", updated, "count", updated.size());
        });
        ctx.registerAdminRoute("GET", "/admin/identities", request -> service.identities(
                request.query("keyword"), text(request.query("eligibility")),
                number(request, "page", 1), number(request, "size", 20)));
        ctx.registerAdminRoute("GET", "/admin/settings", request -> service.settings());
        ctx.registerAdminRoute("POST", "/admin/settings", request -> service.saveSettings(request.json()));
        ctx.registerAdminRoute("POST", "/admin/template", request -> service.saveTemplate(
                request.query("name"), request.body(12 * 1024 * 1024)));
        ctx.registerAdminRoute("GET", "/admin/template/download", request ->
                fileResponse(service.templatePath(), DOCX, service.templateName(), "no-store"));
        ctx.registerAdminRoute("GET", "/admin/export/preview", request -> service.exportPreview(
                ActivityService.stringList(request.query("activityIds")), text(request.query("mode"))));
        ctx.registerAdminRoute("POST", "/admin/export", request ->
                service.exportProofs(request.json(), requireUser(request)));
        ctx.registerAdminRoute("GET", "/admin/exports", request -> service.exports());
        ctx.registerAdminRoute("POST", "/admin/export/delete", request -> {
            service.deleteExport(required(text(request.json().get("id")), "id"));
            return Map.of("deleted", true);
        });
        ctx.registerAdminRoute("GET", "/admin/export/download", request -> {
            String id = required(request.query("id"), "id");
            String filename = service.exportFilename(id);
            String type = filename.toLowerCase(java.util.Locale.ROOT).endsWith(".docx") ? DOCX : ZIP;
            return fileResponse(service.exportPath(id), type, filename, "no-store");
        });
        ctx.registerAdminRoute("GET", "/admin/template/paragraphs", request -> service.templateParagraphs());
        ctx.registerAdminRoute("POST", "/admin/template/paragraphs", request -> {
            Object paragraphs = request.json().get("paragraphs");
            if (!(paragraphs instanceof List<?> list)) throw Web.badRequest("缺少段落内容");
            List<Map<String, Object>> rows = new java.util.ArrayList<>();
            for (Object item : list) {
                if (!(item instanceof Map<?, ?> map)) continue;
                Map<String, Object> row = new LinkedHashMap<>();
                map.forEach((key, value) -> row.put(String.valueOf(key), value));
                rows.add(row);
            }
            return service.saveTemplateParagraphs(rows);
        });
        ctx.registerAdminRoute("GET", "/admin/fixed/candidates", request ->
                service.fixedCandidates(request.query("keyword")));
        ctx.registerAdminRoute("GET", "/admin/fixed", request -> {
            Map<String, Object> result = new LinkedHashMap<>();
            List<Map<String, Object>> rows = service.fixedParticipants();
            result.put("items", rows);
            result.put("total", rows.size());
            return result;
        });
        ctx.registerAdminRoute("POST", "/admin/fixed/save", request ->
                service.saveFixedParticipant(request.json()));
        ctx.registerAdminRoute("POST", "/admin/fixed/delete", request -> {
            service.deleteFixedParticipant(required(text(request.json().get("id")), "id"));
            return Map.of("deleted", true);
        });
        ctx.registerAdminRoute("POST", "/admin/stamped/prepare", request ->
                service.prepareStamped(request.json(), requireUser(request)));
        ctx.registerAdminRoute("POST", "/admin/stamped/upload", request ->
                service.uploadStamped(required(request.query("id"), "id"), request.query("name"),
                        request.body(20 * 1024 * 1024)));
        ctx.registerAdminRoute("GET", "/admin/stamped", request -> service.stampedList());
        ctx.registerAdminRoute("POST", "/admin/stamped/delete", request -> {
            service.deleteStamped(required(text(request.json().get("id")), "id"));
            return Map.of("deleted", true);
        });
        ctx.registerAdminRoute("GET", "/admin/stamped/download", request -> {
            String id = required(request.query("id"), "id");
            return fileResponse(service.stampedPath(id), "application/pdf",
                    service.stampedFilename(id), "no-store");
        });
        ctx.registerRoute("GET", "/my/stamped", request -> service.myStamped(requireUser(request)));
        ctx.registerRoute("GET", "/my/stamped/download", request -> {
            AuthUser user = requireUser(request);
            String id = required(request.query("id"), "id");
            return fileResponse(service.myStampedPath(user, id), "application/pdf",
                    service.stampedFilename(id), "no-store");
        });
        ctx.registerAdminRoute("POST", "/admin/playtime/verify", request ->
                service.verifyByPlaytime(
                        required(text(request.json().get("activityId")), "activityId"),
                        requireUser(request)));
        ctx.registerAdminRoute("GET", "/admin/playtime/servers", request -> service.playtimeServers());
        ctx.registerAdminRoute("GET", "/admin/playtime/users", request -> service.playtimeUsers(
                request.query("keyword"), number(request, "page", 1), number(request, "size", 20)));
        ctx.registerAdminRoute("POST", "/admin/playtime/bind", request -> {
            Map<String, Object> body = request.json();
            return service.bindPlayer(
                    required(text(body.get("serverId")), "serverId"),
                    required(text(body.get("uuid")), "uuid"),
                    required(text(body.get("userId")), "userId"));
        });

        ctx.info("活动插件已就绪（活动 " + store.activities().size() + " 个）");
    }

    private static AuthUser requireUser(PluginRequest request) {
        if (request.user() == null) throw Web.unauthorized("请先登录");
        return request.user();
    }

    /** 兼容不同宿主版本：有带 filename 的重载时设置下载名，否则回退到原四参 file()。 */
    private static PluginResponse fileResponse(Path file, String contentType, String filename, String cacheControl) {
        try {
            Method method = PluginResponse.class.getMethod(
                    "file", Path.class, String.class, String.class, String.class, String.class);
            return (PluginResponse) method.invoke(null, file, contentType,
                    filename == null ? "" : filename, "", cacheControl);
        } catch (Throwable ignored) {
            return PluginResponse.file(file, contentType, "", cacheControl);
        }
    }

    private static String required(String value, String name) {
        if (value == null || value.isBlank()) throw Web.badRequest("缺少参数：" + name);
        return value.trim();
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static int number(PluginRequest request, String name, int fallback) {
        try {
            String value = request.query(name);
            return value == null || value.isBlank() ? fallback : Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
