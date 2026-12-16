package cn.edu.swust.mc.skin.plugins.material;

import cn.edu.swust.mc.skin.AuthUser;
import cn.edu.swust.mc.skin.Web;
import cn.edu.swust.mc.skin.plugin.PluginContext;
import cn.edu.swust.mc.skin.plugin.PluginRequest;
import cn.edu.swust.mc.skin.plugin.PluginResponse;
import cn.edu.swust.mc.skin.plugin.SkinPlugin;
import cn.edu.swust.mc.skin.plugins.material.MaterialModels.Actor;
import cn.edu.swust.mc.skin.plugins.material.MaterialModels.Material;
import cn.edu.swust.mc.skin.plugins.material.MaterialModels.MaterialItem;
import cn.edu.swust.mc.skin.plugins.material.MaterialModels.MaterialItemVersion;
import cn.edu.swust.mc.skin.plugins.material.MaterialModels.MaterialShare;
import cn.edu.swust.mc.skin.plugins.material.MaterialModels.MaterialVersion;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** 物料库插件入口：组合物料、独立版本链、文件预览与多值分类。 */
public final class MaterialPlugin implements SkinPlugin {
    @FunctionalInterface
    private interface Action {
        Object run() throws Exception;
    }

    private static final String OFFICE_VIEWER_BASE = "https://view.officeapps.live.com/op/";
    private static final long PREVIEW_TICKET_TTL_MS = 3600_000L;

    private record PreviewTicket(String objectKey, String contentType, String filename, long expiresAt) {
    }

    private MaterialStore store;
    private MaterialFiles files;
    private MaterialService materialService;
    private MaterialItemService itemService;
    private final Map<String, PreviewTicket> previewTickets = new ConcurrentHashMap<>();

    @Override
    public void activate(PluginContext context) throws Exception {
        store = new MaterialStore(context);
        files = new MaterialFiles(context.dataDir());
        materialService = new MaterialService(store, files);
        itemService = new MaterialItemService(materialService, store, files);
        materialService.attachItemService(itemService);

        registerPublicRoutes(context);
        registerScopedRoutes(context, false);
        registerScopedRoutes(context, true);
        registerAdminExtras(context);
        context.info("物料库插件已就绪");
    }

    @Override
    public void deactivate() {
        if (store != null) store.close();
        store = null;
        files = null;
        materialService = null;
        itemService = null;
    }

    private void registerPublicRoutes(PluginContext context) {
        context.registerRoute("POST", "/upload", request -> exec(() -> upload(request)));
        context.registerRoute("GET", "/share/view", request -> exec(() -> shareView(request)));
        context.registerRoute("GET", "/share/download", request -> exec(() -> shareDownload(request)));
        context.registerRoute("GET", "/share/file", request -> exec(() -> shareFile(request)));
        context.registerRoute("GET", "/preview-public", request -> exec(() -> previewPublicFile(request)));
    }

    private void registerScopedRoutes(PluginContext context, boolean admin) {
        String base = admin ? "/admin" : "/me";
        register(context, admin, "GET", base + "/materials", req -> exec(() -> listMaterials(req, admin)));
        if (!admin) {
            register(context, false, "POST", base + "/materials", req -> exec(() -> createMaterial(req)));
            register(context, false, "POST", base + "/import-folder", req -> exec(() -> importFolder(req)));
        }
        register(context, admin, "GET", base + "/material", req -> exec(() -> detail(req, admin)));
        register(context, admin, "PUT", base + "/material", req -> exec(() -> update(req, admin)));
        register(context, admin, "DELETE", base + "/material", req -> exec(() -> delete(req, admin)));
        register(context, admin, "GET", base + "/material-versions", req -> exec(() -> versions(req, admin)));
        register(context, admin, "POST", base + "/material-versions", req -> exec(() -> newVersion(req, admin)));
        register(context, admin, "POST", base + "/material-restore", req -> exec(() -> restore(req, admin)));
        register(context, admin, "DELETE", base + "/material-version", req -> exec(() -> deleteVersion(req, admin)));
        register(context, admin, "GET", base + "/material-download", req -> exec(() -> materialFile(req, admin, true)));
        register(context, admin, "GET", base + "/material-file", req -> exec(() -> materialFile(req, admin, false)));
        register(context, admin, "GET", base + "/material-zip", req -> exec(() -> materialZip(req, admin)));
        register(context, admin, "GET", base + "/material-preview", req -> exec(() -> materialPreview(req, admin)));
        register(context, admin, "PUT", base + "/material-preview-item", req -> exec(() -> setPreviewItem(req, admin)));
        register(context, admin, "GET", base + "/covers", req -> exec(() -> covers(req, admin)));
        register(context, admin, "GET", base + "/cover", req -> exec(() -> cover(req, admin)));
        register(context, admin, "GET", base + "/categories", req -> exec(() -> categories(req)));
        register(context, admin, "POST", base + "/categories", req -> exec(() -> createCategory(req, admin)));
        if (admin) {
            register(context, true, "PUT", base + "/categories", req -> exec(() -> updateCategory(req)));
            register(context, true, "DELETE", base + "/category", req -> exec(() -> deleteCategory(req)));
        }
        register(context, admin, "GET", base + "/shares", req -> exec(() -> listShares(req, admin)));
        register(context, admin, "POST", base + "/shares", req -> exec(() -> createShare(req, admin)));
        register(context, admin, "DELETE", base + "/share", req -> exec(() -> revokeShare(req, admin)));
        register(context, admin, "GET", base + "/items", req -> exec(() -> items(req, admin)));
        register(context, admin, "POST", base + "/items", req -> exec(() -> createItem(req, admin)));
        register(context, admin, "PUT", base + "/item", req -> exec(() -> renameItem(req, admin)));
        register(context, admin, "DELETE", base + "/item", req -> exec(() -> deleteItem(req, admin)));
        register(context, admin, "GET", base + "/item-versions", req -> exec(() -> itemVersions(req, admin)));
        register(context, admin, "POST", base + "/item-versions", req -> exec(() -> newItemVersion(req, admin)));
        register(context, admin, "POST", base + "/item-restore", req -> exec(() -> restoreItemVersion(req, admin)));
        register(context, admin, "DELETE", base + "/item-version", req -> exec(() -> deleteItemVersion(req, admin)));
        register(context, admin, "GET", base + "/item-download", req -> exec(() -> itemFile(req, admin, true)));
        register(context, admin, "GET", base + "/item-file", req -> exec(() -> itemFile(req, admin, false)));
        register(context, admin, "GET", base + "/item-preview", req -> exec(() -> itemPreview(req, admin)));
    }

    private void registerAdminExtras(PluginContext context) {
        context.registerAdminRoute("PUT", "/admin/material-status", req -> exec(() -> {
            Map<String, Object> body = json(req);
            String id = optStr(body.get("id"));
            if (id == null) id = req.query("id");
            String status = optStr(body.get("status"));
            if (status == null) status = req.query("status");
            if (id == null || id.isBlank()) throw new IllegalArgumentException("缺少物料 id");
            return materialService.setStatus(id.trim(), status);
        }));
        context.registerAdminRoute("PUT", "/admin/batch-categories", req -> exec(() -> {
            Map<String, Object> body = json(req);
            return materialService.batchCategories(actor(req), strings(body.get("ids")),
                    strings(body.get("categoryIds")), str(body.get("mode")));
        }));
        context.registerAdminRoute("PUT", "/admin/batch-status", req -> exec(() -> {
            Map<String, Object> body = json(req);
            return materialService.batchStatus(strings(body.get("ids")), str(body.get("status")));
        }));
        context.registerAdminRoute("POST", "/admin/batch-delete", req -> exec(() -> {
            Map<String, Object> body = json(req);
            return materialService.batchDelete(strings(body.get("ids")));
        }));
    }

    private void register(PluginContext context, boolean admin, String method, String path,
                          SkinPlugin.RouteHandler handler) {
        if (admin) context.registerAdminRoute(method, path, handler);
        else context.registerRoute(method, path, handler);
    }

    // ---------- 通用工具 ----------

    private static Object exec(Action action) {
        try {
            return action.run();
        } catch (Web.HttpError e) {
            throw e;
        } catch (NotFoundException e) {
            throw Web.notFound(e.getMessage());
        } catch (IllegalArgumentException e) {
            throw Web.badRequest(e.getMessage());
        } catch (IllegalStateException e) {
            throw Web.conflict(e.getMessage());
        } catch (Exception e) {
            String message = e.getMessage();
            throw new Web.HttpError(500, "plugin_error", message == null || message.isBlank() ? "操作失败" : message);
        }
    }

    private static Actor actor(PluginRequest request) {
        AuthUser user = request.user();
        if (user == null || user.id == null || user.id.isBlank()) throw Web.unauthorized("请先登录");
        String name = user.nickname != null && !user.nickname.isBlank() ? user.nickname : user.username;
        Set<String> deptIds = new LinkedHashSet<>();
        Map<String, String> deptNames = new LinkedHashMap<>();
        if (user.deptIds != null) {
            for (int i = 0; i < user.deptIds.size(); i++) {
                String id = user.deptIds.get(i);
                if (id == null || id.isBlank()) continue;
                deptIds.add(id);
                String deptName = user.deptNames != null && i < user.deptNames.size() ? user.deptNames.get(i) : null;
                deptNames.put(id, deptName == null || deptName.isBlank() ? id : deptName);
            }
        }
        return new Actor(user.id, name == null ? user.username : name, deptIds, deptNames, user.admin);
    }

    private static Map<String, Object> json(PluginRequest request) throws IOException {
        return request.json();
    }

    private static String str(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static String optStr(Object value) {
        if (value == null) return null;
        String text = String.valueOf(value);
        return text.isBlank() ? null : text;
    }

    private static Integer intOrNull(Object value) {
        if (value == null) return null;
        if (value instanceof Number number) return number.intValue();
        String text = String.valueOf(value).trim();
        if (text.isEmpty()) return null;
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("参数必须是数字：" + text);
        }
    }

    private static List<String> strings(Object value) {
        if (!(value instanceof List<?> list)) return List.of();
        List<String> result = new ArrayList<>();
        for (Object entry : list) {
            if (entry == null) continue;
            result.add(String.valueOf(entry));
        }
        return result;
    }

    private static int intParam(String raw, int fallback, int min, int max) {
        if (raw == null || raw.isBlank()) return fallback;
        try {
            return Math.max(min, Math.min(max, Integer.parseInt(raw.trim())));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static Integer optionalVersion(PluginRequest request) {
        String raw = request.query("version");
        if (raw == null || raw.isBlank()) return null;
        return intOrNull(raw);
    }

    private static String enc(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }

    private static String requireParam(PluginRequest request, String name) {
        String value = request.query(name);
        if (value == null || value.isBlank()) throw new IllegalArgumentException("缺少参数：" + name);
        return value.trim();
    }

    // ---------- 上传与物料 ----------

    private Object upload(PluginRequest request) throws IOException {
        actor(request);
        String filename = request.query("filename");
        if (filename == null || filename.isBlank()) filename = "file";
        MaterialFiles.Staged staged = files.accept(request.bodyStream(), filename, request.header("Content-Type"));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("fileId", staged.token());
        result.put("filename", staged.filename());
        result.put("size", staged.size());
        result.put("contentType", staged.contentType());
        return result;
    }

    private Object listMaterials(PluginRequest request, boolean admin) {
        int page = intParam(request.query("page"), 1, 1, 100000);
        int size = intParam(request.query("size"), 20, 1, 100);
        if (admin) {
            return materialService.adminList(request.query("keyword"), request.query("type"),
                    request.query("categoryId"), request.query("owner"), request.query("status"), page, size);
        }
        return materialService.listVisible(actor(request), request.query("scope"), request.query("keyword"),
                request.query("type"), request.query("categoryId"), request.query("status"), page, size);
    }

    private Object createMaterial(PluginRequest request) throws IOException {
        Actor actor = actor(request);
        Map<String, Object> body = json(request);
        MaterialService.CreateCommand command = new MaterialService.CreateCommand(
                optStr(body.get("fileId")), optStr(body.get("filename")), optStr(body.get("name")),
                strings(body.get("categoryIds")), optStr(body.get("visibility")), strings(body.get("deptIds")),
                strings(body.get("deptNames")));
        return materialService.create(actor, command);
    }

    private Object importFolder(PluginRequest request) throws IOException {
        Actor actor = actor(request);
        Map<String, Object> body = json(request);
        List<MaterialService.FolderItem> items = new ArrayList<>();
        Object rawItems = body.get("items");
        if (rawItems instanceof List<?> list) {
            for (Object entry : list) {
                if (!(entry instanceof Map<?, ?> map)) continue;
                @SuppressWarnings("unchecked")
                Map<String, Object> item = (Map<String, Object>) map;
                List<String> segments = strings(item.containsKey("folderSegments")
                        ? item.get("folderSegments") : item.get("tags"));
                items.add(new MaterialService.FolderItem(optStr(item.get("fileId")), optStr(item.get("filename")),
                        optStr(item.get("name")), segments));
            }
        }
        MaterialService.FolderCommand command = new MaterialService.FolderCommand(
                optStr(body.get("mode")), optStr(body.get("name")), optStr(body.get("categoryId")),
                optStr(body.get("categoryName")), optStr(body.get("visibility")), strings(body.get("deptIds")),
                strings(body.get("deptNames")), strings(body.get("categoryIds")), items);
        return materialService.importFolder(actor, command);
    }

    private Object detail(PluginRequest request, boolean admin) {
        String id = requireParam(request, "id");
        if (admin) return materialService.adminDetail(id);
        return materialService.detailVisible(actor(request), id);
    }

    private Object update(PluginRequest request, boolean admin) throws IOException {
        Actor actor = actor(request);
        Map<String, Object> body = json(request);
        String id = optStr(body.get("id"));
        if (id == null) id = request.query("id");
        if (id == null || id.isBlank()) throw new IllegalArgumentException("缺少物料 id");
        MaterialService.UpdateCommand command = new MaterialService.UpdateCommand(
                optStr(body.get("name")), strings(body.get("categoryIds")),
                optStr(body.get("visibility")), strings(body.get("deptIds")), strings(body.get("deptNames")));
        if (admin) return materialService.updateMetaAs(actor, id.trim(), command);
        return materialService.updateMeta(actor, id.trim(), command);
    }

    private Object delete(PluginRequest request, boolean admin) {
        String id = requireParam(request, "id");
        if (admin) materialService.deleteAny(id);
        else materialService.deleteMine(actor(request), id);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("deleted", true);
        return result;
    }

    private Object versions(PluginRequest request, boolean admin) {
        String id = requireParam(request, "id");
        Material material = admin ? materialService.requireAny(id)
                : materialService.requireVisible(actor(request), id);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("records", materialService.listVersions(material));
        return result;
    }

    private Object newVersion(PluginRequest request, boolean admin) throws IOException {
        Actor actor = actor(request);
        Map<String, Object> body = json(request);
        String id = optStr(body.get("id"));
        if (id == null) id = request.query("id");
        if (id == null || id.isBlank()) throw new IllegalArgumentException("缺少物料 id");
        MaterialService.VersionCommand command = new MaterialService.VersionCommand(
                optStr(body.get("fileId")), optStr(body.get("filename")), optStr(body.get("note")));
        return materialService.newVersion(actor, id.trim(), command, admin);
    }

    private Object restore(PluginRequest request, boolean admin) throws IOException {
        Actor actor = actor(request);
        Map<String, Object> body = json(request);
        String id = optStr(body.get("id"));
        if (id == null) id = request.query("id");
        Integer version = intOrNull(body.containsKey("version") ? body.get("version") : request.query("version"));
        if (id == null || id.isBlank()) throw new IllegalArgumentException("缺少物料 id");
        if (version == null || version < 1) throw new IllegalArgumentException("version 必须是正整数");
        return materialService.restore(actor, id.trim(), version, admin);
    }

    private Object deleteVersion(PluginRequest request, boolean admin) {
        String id = requireParam(request, "id");
        Integer version = optionalVersion(request);
        if (version == null || version < 1) throw new IllegalArgumentException("version 必须是正整数");
        materialService.deleteVersion(actor(request), id, version, admin);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("deleted", true);
        return result;
    }

    // ---------- 文件与预览 ----------

    private Material resolveReadableMaterial(Actor actor, String id, boolean admin) {
        return admin ? materialService.requireAny(id) : materialService.requireVisible(actor, id);
    }

    private Object materialFile(PluginRequest request, boolean admin, boolean attachment) {
        Actor actor = actor(request);
        String id = requireParam(request, "id");
        Material material = resolveReadableMaterial(actor, id, admin);
        Integer version = optionalVersion(request);
        MaterialService.ResolvedFile file;
        if (!material.mainFilePresent()) {
            MaterialItemService.PreviewTarget target = itemService.requirePreviewTarget(material);
            file = itemService.resolveItemFile(target.item(), version);
        } else {
            file = materialService.resolveMainFile(material, version);
        }
        return serve(file, attachment, request);
    }

    private Object materialZip(PluginRequest request, boolean admin) throws IOException {
        Actor actor = actor(request);
        String id = requireParam(request, "id");
        Material material = resolveReadableMaterial(actor, id, admin);
        if (material.mainFilePresent()) {
            throw new IllegalArgumentException("仅组合物料支持打包下载全部子物料");
        }
        Path zip = materialService.exportItemsZip(material);
        long size = Files.size(zip);
        String etag = "\"" + Integer.toHexString(zip.getFileName().toString().hashCode()) + "-" + size + "\"";
        return PluginResponse.file(zip, "application/zip", etag, "no-store");
    }

    private Object itemFile(PluginRequest request, boolean admin, boolean attachment) {
        Actor actor = actor(request);
        String materialId = requireParam(request, "materialId");
        String itemId = requireParam(request, "itemId");
        MaterialItem item = admin ? itemService.requireAnyItem(materialId, itemId)
                : itemService.requireVisibleItem(actor, materialId, itemId);
        MaterialService.ResolvedFile file = itemService.resolveItemFile(item, optionalVersion(request));
        return serve(file, attachment, request);
    }

    private PluginResponse serve(MaterialService.ResolvedFile file, boolean attachment, PluginRequest request) {
        Path path = file.path();
        if (!Files.isRegularFile(path)) throw Web.notFound("文件不存在或已被清理");
        long modified;
        try {
            modified = Files.getLastModifiedTime(path).toMillis();
        } catch (IOException e) {
            modified = 0L;
        }
        String etag = "\"" + Integer.toHexString(file.objectKey().hashCode()) + "-" + file.size() + "-" + modified + "\"";
        String cache = attachment ? "no-store" : "private, max-age=60";
        // 只使用 4 参数重载以兼容线上旧宿主；下载文件名由前端 <a download> 指定
        return PluginResponse.file(path, file.contentType(), etag, cache);
    }

    private Object materialPreview(PluginRequest request, boolean admin) {
        Actor actor = actor(request);
        String id = requireParam(request, "id");
        Material material = resolveReadableMaterial(actor, id, admin);
        Integer requested = optionalVersion(request);
        String base = "/api/plugins/material/" + (admin ? "admin" : "me");
        if (!material.mainFilePresent()) {
            MaterialItemService.PreviewTarget target = itemService.requirePreviewTarget(material);
            MaterialItemVersion version = itemService.resolveVersion(target.item(), requested);
            MaterialService.ResolvedFile file = itemService.resolveItemFile(target.item(), requested);
            String url = base + "/item-file?materialId=" + enc(material.id())
                    + "&itemId=" + enc(target.item().id()) + "&version=" + version.version();
            return previewInfo("DIRECT", target.item().type(), target.item().ext(), file, version.version(), url, request);
        }
        MaterialVersion version = materialService.resolveMainVersion(material, requested);
        MaterialService.ResolvedFile file = materialService.resolveMainFile(material, requested);
        String url = base + "/material-file?id=" + enc(material.id()) + "&version=" + version.version();
        return previewInfo("DIRECT", material.type(), material.ext(), file, version.version(), url, request);
    }

    private Object itemPreview(PluginRequest request, boolean admin) {
        Actor actor = actor(request);
        String materialId = requireParam(request, "materialId");
        String itemId = requireParam(request, "itemId");
        MaterialItem item = admin ? itemService.requireAnyItem(materialId, itemId)
                : itemService.requireVisibleItem(actor, materialId, itemId);
        Integer requested = optionalVersion(request);
        MaterialItemVersion version = itemService.resolveVersion(item, requested);
        MaterialService.ResolvedFile file = itemService.resolveItemFile(item, requested);
        String base = "/api/plugins/material/" + (admin ? "admin" : "me");
        String url = base + "/item-file?materialId=" + enc(materialId)
                + "&itemId=" + enc(itemId) + "&version=" + version.version();
        return previewInfo("DIRECT", item.type(), item.ext(), file, version.version(), url, request);
    }

    private Map<String, Object> previewInfo(String mode, MaterialType type, String ext,
                                            MaterialService.ResolvedFile file, int version, String url,
                                            PluginRequest request) {
        String kind = mode.equals("DIRECT") ? MaterialType.previewKind(type, ext) : "";
        boolean office = MaterialType.onlineViewable(type, ext);
        if (kind.isEmpty() && office) kind = "office";
        boolean supported = !kind.isEmpty();
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("mode", supported ? (kind.equals("office") ? "ONLINE" : "DIRECT") : "NONE");
        map.put("kind", kind);
        map.put("url", supported ? url : "");
        map.put("message", supported ? "" : "该格式暂不支持在线预览，请下载后查看");
        map.put("filename", file.filename());
        map.put("contentType", file.contentType());
        map.put("ext", ext == null ? "" : ext);
        map.put("version", version);
        map.put("size", file.size());
        if (office || "pdf".equals(kind)) {
            String base = publicBaseUrl(request);
            if (!base.isBlank()) {
                String token = issuePreviewTicket(file);
                String publicFile = base + "/api/plugins/material/preview-public?token=" + enc(token);
                String encoded = enc(publicFile);
                map.put("embedUrl", OFFICE_VIEWER_BASE + "embed.aspx?src=" + encoded);
            }
        }
        return map;
    }

    private String issuePreviewTicket(MaterialService.ResolvedFile file) {
        long now = System.currentTimeMillis();
        previewTickets.entrySet().removeIf(entry -> entry.getValue().expiresAt() < now);
        String token = UUID.randomUUID().toString().replace("-", "");
        previewTickets.put(token, new PreviewTicket(file.objectKey(), file.contentType(), file.filename(),
                now + PREVIEW_TICKET_TTL_MS));
        return token;
    }

    private Object previewPublicFile(PluginRequest request) {
        String token = requireParam(request, "token");
        PreviewTicket ticket = previewTickets.get(token);
        if (ticket == null || ticket.expiresAt() < System.currentTimeMillis()) {
            previewTickets.remove(token);
            throw Web.notFound("预览链接已失效，请返回页面刷新后重试");
        }
        Path path = itemService.pathOfObject(ticket.objectKey());
        if (!Files.isRegularFile(path)) throw Web.notFound("文件不存在或已被清理");
        long modified;
        try {
            modified = Files.getLastModifiedTime(path).toMillis();
        } catch (IOException e) {
            modified = 0L;
        }
        String etag = "\"" + Integer.toHexString(ticket.objectKey().hashCode()) + "-" + modified + "\"";
        return PluginResponse.file(path, ticket.contentType(), etag, "private, max-age=300");
    }

    private String publicBaseUrl(PluginRequest request) {
        String proto = request.header("x-forwarded-proto");
        if (proto == null || proto.isBlank()) proto = "http";
        proto = proto.split(",")[0].trim();
        String host = request.header("x-forwarded-host");
        if (host == null || host.isBlank()) host = request.header("host");
        if (host == null || host.isBlank()) return "";
        host = host.split(",")[0].trim();
        return proto + "://" + host;
    }

    private Object setPreviewItem(PluginRequest request, boolean admin) throws IOException {
        Actor actor = actor(request);
        Map<String, Object> body = json(request);
        String id = optStr(body.get("id"));
        if (id == null) id = request.query("id");
        if (id == null || id.isBlank()) throw new IllegalArgumentException("缺少物料 id");
        String itemId = optStr(body.get("itemId"));
        Map<String, Object> item = itemService.setPreviewItem(actor, id.trim(), itemId, admin);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("previewItemId", item == null ? "" : str(item.get("id")));
        return result;
    }

    private Object covers(PluginRequest request, boolean admin) {
        Actor actor = actor(request);
        String raw = request.query("ids");
        List<String> ids = new ArrayList<>();
        if (raw != null) {
            for (String part : raw.split(",")) {
                String id = part.trim();
                if (!id.isEmpty() && !ids.contains(id)) ids.add(id);
                if (ids.size() >= 60) break;
            }
        }
        List<Map<String, Object>> records = new ArrayList<>();
        for (String id : ids) {
            try {
                Material material = resolveReadableMaterial(actor, id, admin);
                String key = itemService.coverKeyForMaterial(material);
                if (key == null || key.isBlank()) continue;
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("id", id);
                row.put("url", "/api/plugins/material/" + (admin ? "admin" : "me") + "/cover?id=" + enc(id));
                records.add(row);
            } catch (NotFoundException ignored) {
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("records", records);
        return result;
    }

    private Object cover(PluginRequest request, boolean admin) {
        Actor actor = actor(request);
        String id = requireParam(request, "id");
        Material material = resolveReadableMaterial(actor, id, admin);
        String key = itemService.coverKeyForMaterial(material);
        if (key == null || key.isBlank()) throw Web.notFound("暂无缩略图");
        Path path = itemService.pathOfObject(key);
        if (!Files.isRegularFile(path)) throw Web.notFound("缩略图不存在");
        long size;
        long modified;
        try {
            size = Files.size(path);
            modified = Files.getLastModifiedTime(path).toMillis();
        } catch (IOException e) {
            size = 0;
            modified = 0;
        }
        String etag = "\"" + Integer.toHexString(key.hashCode()) + "-" + size + "-" + modified + "\"";
        return PluginResponse.file(path, "image/jpeg", etag, "private, max-age=3600");
    }

    // ---------- 分类 ----------

    private Object categories(PluginRequest request) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("records", materialService.listCategories(actor(request)));
        return result;
    }

    private Object createCategory(PluginRequest request, boolean admin) throws IOException {
        Actor actor = actor(request);
        Map<String, Object> body = json(request);
        if (admin) {
            return materialService.createCategory(str(body.get("name")), optStr(body.get("visibility")),
                    strings(body.get("deptIds")), strings(body.get("deptNames")));
        }
        return materialService.findOrCreateCategoryByName(actor, str(body.get("name")));
    }

    private Object updateCategory(PluginRequest request) throws IOException {
        Actor actor = actor(request);
        Map<String, Object> body = json(request);
        String id = optStr(body.get("id"));
        if (id == null) id = request.query("id");
        if (id == null || id.isBlank()) throw new IllegalArgumentException("缺少分类 id");
        return materialService.updateCategory(id.trim(), str(body.get("name")), optStr(body.get("visibility")),
                strings(body.get("deptIds")), strings(body.get("deptNames")));
    }

    private Object deleteCategory(PluginRequest request) {
        materialService.deleteCategory(requireParam(request, "id"));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("deleted", true);
        return result;
    }

    // ---------- 分享 ----------

    private Object listShares(PluginRequest request, boolean admin) {
        Actor actor = actor(request);
        String materialId = requireParam(request, "materialId");
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("records", materialService.listShares(materialId, actor, admin));
        return result;
    }

    private Object createShare(PluginRequest request, boolean admin) throws IOException {
        Actor actor = actor(request);
        Map<String, Object> body = json(request);
        String materialId = optStr(body.get("materialId"));
        if (materialId == null) materialId = request.query("materialId");
        if (materialId == null || materialId.isBlank()) throw new IllegalArgumentException("缺少物料 id");
        String itemId = optStr(body.get("itemId"));
        if (itemId == null) itemId = request.query("itemId");
        Integer hours = intOrNull(body.get("expiresInHours"));
        return materialService.createShare(actor, materialId.trim(), itemId, hours, optStr(body.get("note")), admin);
    }

    private Object revokeShare(PluginRequest request, boolean admin) {
        Actor actor = actor(request);
        String materialId = requireParam(request, "materialId");
        String shareId = requireParam(request, "shareId");
        materialService.revokeShare(materialId, shareId, actor, admin);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("deleted", true);
        return result;
    }

    private Object shareView(PluginRequest request) {
        String token = requireParam(request, "token");
        MaterialShare share = materialService.resolveValidShare(token);
        Material material = materialService.requireAny(share.materialId());
        String url = "/api/plugins/material/share/file?token=" + enc(token);
        Map<String, Object> result = new LinkedHashMap<>();
        if (share.forItem()) {
            MaterialItem item = itemService.requireAnyItem(material.id(), share.itemId());
            Map<String, Object> detail = itemService.detailAsAny(material.id(), share.itemId());
            MaterialService.ResolvedFile file = itemService.resolveItemFile(item, null);
            MaterialItemVersion version = itemService.resolveVersion(item, null);
            Map<String, Object> preview = previewInfo("DIRECT", item.type(), item.ext(), file,
                    version.version(), url, request);
            Map<String, Object> target = new LinkedHashMap<>();
            target.put("id", item.id());
            target.put("name", item.name());
            target.put("ext", item.ext());
            target.put("type", item.type().name());
            target.put("typeLabel", MaterialType.labelOf(item.type()));
            target.put("mainFilePresent", true);
            result.put("material", target);
            result.put("currentVersionInfo", detail.get("currentVersionInfo"));
            result.put("preview", preview);
        } else {
            if (!material.mainFilePresent()) throw new NotFoundException("该物料无法在线分享");
            MaterialVersion version = materialService.resolveMainVersion(material, null);
            MaterialService.ResolvedFile file = materialService.resolveMainFile(material, null);
            Map<String, Object> preview = previewInfo("DIRECT", material.type(), material.ext(), file,
                    version.version(), url, request);
            Map<String, Object> detail = materialService.toDetail(material);
            result.put("material", detail.get("material"));
            result.put("currentVersionInfo", detail.get("currentVersionInfo"));
            result.put("preview", preview);
        }
        result.put("downloadUrl", "/api/plugins/material/share/download?token=" + enc(token));
        result.put("token", token);
        return result;
    }

    private Object shareDownload(PluginRequest request) {
        MaterialShare share = materialService.resolveValidShare(requireParam(request, "token"));
        Material material = materialService.requireAny(share.materialId());
        if (share.forItem()) {
            MaterialItem item = itemService.requireAnyItem(material.id(), share.itemId());
            return serve(itemService.resolveItemFile(item, null), true, request);
        }
        if (!material.mainFilePresent()) throw new NotFoundException("该物料没有主文件");
        return serve(materialService.resolveMainFile(material, null), true, request);
    }

    private Object shareFile(PluginRequest request) {
        MaterialShare share = materialService.resolveValidShare(requireParam(request, "token"));
        Material material = materialService.requireAny(share.materialId());
        if (share.forItem()) {
            MaterialItem item = itemService.requireAnyItem(material.id(), share.itemId());
            return serve(itemService.resolveItemFile(item, null), false, request);
        }
        if (!material.mainFilePresent()) throw new NotFoundException("该物料没有主文件");
        return serve(materialService.resolveMainFile(material, null), false, request);
    }

    // ---------- 子物料 ----------

    private Object items(PluginRequest request, boolean admin) {
        Actor actor = actor(request);
        String materialId = requireParam(request, "materialId");
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("records", itemService.listFor(actor, materialId, admin));
        return result;
    }

    private Object createItem(PluginRequest request, boolean admin) throws IOException {
        Actor actor = actor(request);
        Map<String, Object> body = json(request);
        String materialId = optStr(body.get("materialId"));
        if (materialId == null) materialId = request.query("materialId");
        if (materialId == null || materialId.isBlank()) throw new IllegalArgumentException("缺少物料 id");
        MaterialItemService.CreateItemCommand command = new MaterialItemService.CreateItemCommand(
                optStr(body.get("fileId")), optStr(body.get("filename")), optStr(body.get("name")),
                optStr(body.get("note")));
        return itemService.createItem(actor, materialId.trim(), command, admin);
    }

    private Object renameItem(PluginRequest request, boolean admin) throws IOException {
        Actor actor = actor(request);
        Map<String, Object> body = json(request);
        String materialId = optStr(body.get("materialId"));
        String itemId = optStr(body.get("itemId"));
        if (materialId == null) materialId = request.query("materialId");
        if (itemId == null) itemId = request.query("itemId");
        if (materialId == null || materialId.isBlank()) throw new IllegalArgumentException("缺少物料 id");
        if (itemId == null || itemId.isBlank()) throw new IllegalArgumentException("缺少子物料 id");
        return itemService.renameItem(actor, materialId.trim(), itemId.trim(), str(body.get("name")), admin);
    }

    private Object deleteItem(PluginRequest request, boolean admin) {
        Actor actor = actor(request);
        String materialId = requireParam(request, "materialId");
        String itemId = requireParam(request, "itemId");
        itemService.deleteItem(actor, materialId, itemId, admin);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("deleted", true);
        return result;
    }

    private Object itemVersions(PluginRequest request, boolean admin) {
        Actor actor = actor(request);
        String materialId = requireParam(request, "materialId");
        String itemId = requireParam(request, "itemId");
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("records", itemService.versionsFor(actor, materialId, itemId, admin));
        return result;
    }

    private Object newItemVersion(PluginRequest request, boolean admin) throws IOException {
        Actor actor = actor(request);
        Map<String, Object> body = json(request);
        String materialId = optStr(body.get("materialId"));
        String itemId = optStr(body.get("itemId"));
        if (materialId == null) materialId = request.query("materialId");
        if (itemId == null) itemId = request.query("itemId");
        if (materialId == null || materialId.isBlank()) throw new IllegalArgumentException("缺少物料 id");
        if (itemId == null || itemId.isBlank()) throw new IllegalArgumentException("缺少子物料 id");
        MaterialItemService.ItemVersionCommand command = new MaterialItemService.ItemVersionCommand(
                optStr(body.get("fileId")), optStr(body.get("filename")), optStr(body.get("note")));
        return itemService.newVersion(actor, materialId.trim(), itemId.trim(), command, admin);
    }

    private Object restoreItemVersion(PluginRequest request, boolean admin) throws IOException {
        Actor actor = actor(request);
        Map<String, Object> body = json(request);
        String materialId = optStr(body.get("materialId"));
        String itemId = optStr(body.get("itemId"));
        if (materialId == null) materialId = request.query("materialId");
        if (itemId == null) itemId = request.query("itemId");
        Integer version = intOrNull(body.containsKey("version") ? body.get("version") : request.query("version"));
        if (materialId == null || materialId.isBlank()) throw new IllegalArgumentException("缺少物料 id");
        if (itemId == null || itemId.isBlank()) throw new IllegalArgumentException("缺少子物料 id");
        if (version == null || version < 1) throw new IllegalArgumentException("version 必须是正整数");
        return itemService.restoreVersion(actor, materialId.trim(), itemId.trim(), version, admin);
    }

    private Object deleteItemVersion(PluginRequest request, boolean admin) {
        Actor actor = actor(request);
        String materialId = requireParam(request, "materialId");
        String itemId = requireParam(request, "itemId");
        Integer version = optionalVersion(request);
        if (version == null || version < 1) throw new IllegalArgumentException("version 必须是正整数");
        itemService.deleteVersion(actor, materialId, itemId, version, admin);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("deleted", true);
        return result;
    }
}
