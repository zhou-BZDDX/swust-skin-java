package cn.edu.swust.mc.skin.plugins.material;

import cn.edu.swust.mc.skin.plugins.material.MaterialModels.Actor;
import cn.edu.swust.mc.skin.plugins.material.MaterialModels.Material;
import cn.edu.swust.mc.skin.plugins.material.MaterialModels.MaterialItem;
import cn.edu.swust.mc.skin.plugins.material.MaterialModels.MaterialItemVersion;
import cn.edu.swust.mc.skin.plugins.material.MaterialModels.MaterialVersion;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** 子物料用例：每个子物料拥有完全独立的版本链，准入跟随父物料的归属与可见性。 */
final class MaterialItemService {
    static final int MAX_ITEMS = 50;
    static final int MAX_NAME_LENGTH = 60;

    private final MaterialService materialService;
    private final MaterialStore store;
    private final MaterialFiles files;
    private final Map<String, Object> locks = new ConcurrentHashMap<>();

    MaterialItemService(MaterialService materialService, MaterialStore store, MaterialFiles files) {
        this.materialService = materialService;
        this.store = store;
        this.files = files;
    }

    record CreateItemCommand(String fileId, String filename, String name, String note) {
    }

    record ItemVersionCommand(String fileId, String filename, String note) {
    }

    record PreviewTarget(MaterialItem item, MaterialItemVersion version) {
    }

    // ---------- 查询 ----------

    List<Map<String, Object>> listFor(Actor actor, String materialId, boolean adminPath) {
        Material material = adminPath ? materialService.requireAny(materialId)
                : materialService.requireVisible(actor, materialId);
        return store.listItemsByMaterial(material.id()).stream().map(MaterialItemService::itemView).toList();
    }

    Map<String, Object> detailFor(Actor actor, String materialId, String itemId, boolean adminPath) {
        Material material = adminPath ? materialService.requireAny(materialId)
                : materialService.requireVisible(actor, materialId);
        return itemDetail(requireItem(material.id(), itemId));
    }

    List<Map<String, Object>> versionsFor(Actor actor, String materialId, String itemId, boolean adminPath) {
        Material material = adminPath ? materialService.requireAny(materialId)
                : materialService.requireVisible(actor, materialId);
        return itemVersions(requireItem(material.id(), itemId));
    }

    /** 公开分享端点使用：不做可见性校验（分享 token 已校验），返回子物料详情与当前版本。 */
    Map<String, Object> detailAsAny(String materialId, String itemId) {
        Material material = materialService.requireAny(materialId);
        return itemDetail(requireItem(material.id(), itemId));
    }

    private Map<String, Object> itemDetail(MaterialItem item) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("item", itemView(item));
        MaterialItemVersion current = store.findItemVersion(item.id(), item.currentVersion());
        map.put("currentVersionInfo", current == null ? null : itemVersionView(current, item.currentVersion()));
        return map;
    }

    private List<Map<String, Object>> itemVersions(MaterialItem item) {
        return store.listItemVersionsByItem(item.id()).stream()
                .map(version -> itemVersionView(version, item.currentVersion()))
                .toList();
    }

    static Map<String, Object> itemView(MaterialItem item) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", item.id());
        map.put("materialId", item.materialId());
        map.put("name", item.name());
        map.put("sort", item.sort());
        map.put("ext", item.ext());
        map.put("type", item.type().name());
        map.put("typeLabel", MaterialType.labelOf(item.type()));
        map.put("size", item.size());
        map.put("contentType", item.contentType() == null ? "" : item.contentType());
        map.put("currentVersion", item.currentVersion());
        map.put("createdAt", item.createdAt());
        map.put("updatedAt", item.updatedAt());
        return map;
    }

    private static Map<String, Object> itemVersionView(MaterialItemVersion version, int currentVersion) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("version", version.version());
        map.put("originalName", version.originalName() == null ? "" : version.originalName());
        map.put("size", version.size());
        map.put("contentType", version.contentType() == null ? "" : version.contentType());
        map.put("note", version.note() == null ? "" : version.note());
        map.put("uploaderId", version.uploaderId() == null ? "" : version.uploaderId());
        map.put("uploaderName", version.uploaderName() == null ? "" : version.uploaderName());
        map.put("createdAt", version.createdAt());
        map.put("current", version.version() == currentVersion);
        return map;
    }

    // ---------- 新增 / 重命名 / 删除 ----------

    Map<String, Object> createItem(Actor actor, String materialId, CreateItemCommand command, boolean adminPath) {
        Material material = adminPath ? materialService.requireAny(materialId)
                : materialService.requireOwn(actor, materialId);
        return doCreateItem(actor, material, command);
    }

    private Map<String, Object> doCreateItem(Actor actor, Material material, CreateItemCommand command) {
        synchronized (lockOf(material.id())) {
            List<MaterialItem> existing = store.listItemsByMaterial(material.id());
            if (existing.size() >= MAX_ITEMS) {
                throw new IllegalArgumentException("单个物料最多上传 " + MAX_ITEMS + " 个子物料");
            }
            String filename = MaterialFiles.sanitizeFilename(command.filename());
            String ext = MaterialType.extOf(filename);
            String note = MaterialService.normalizeNote(command.note());
            String name = itemName(command.name(), filename);
            MaterialFiles.Staged staged = files.require(command.fileId());
            int sort = existing.stream().mapToInt(MaterialItem::sort).max().orElse(0) + 1;
            String itemId = MaterialItem.idOf(material.id(), sort);
            long now = System.currentTimeMillis();
            String objectKey = files.itemObjectKey(material.id(), itemId, 1);
            files.place(staged, objectKey);
            String contentType = MaterialService.chooseContentType(staged.contentType(), ext);
            String coverKey = files.writeCover(files.itemCoverKey(material.id(), itemId, 1), ext, objectKey);
            store.saveItemVersion(new MaterialItemVersion(MaterialItemVersion.idOf(itemId, 1), itemId,
                    material.id(), 1, objectKey, filename, ext, staged.size(), contentType, note,
                    actor.id(), actor.name(), now, coverKey));
            MaterialItem item = new MaterialItem(itemId, material.id(), name, sort, ext,
                    MaterialType.fromExt(ext), staged.size(), contentType, 1, now, now);
            store.saveItem(item);
            materialService.applyItemCount(material, existing.size() + 1);
            return itemDetail(item);
        }
    }

    Map<String, Object> renameItem(Actor actor, String materialId, String itemId, String name, boolean adminPath) {
        Material material = adminPath ? materialService.requireAny(materialId)
                : materialService.requireOwn(actor, materialId);
        MaterialItem item = requireItem(material.id(), itemId);
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.isEmpty()) throw new IllegalArgumentException("子物料名称不能为空");
        if (trimmed.length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException("子物料名称不能超过 " + MAX_NAME_LENGTH + " 字");
        }
        MaterialItem updated = item.withName(trimmed, System.currentTimeMillis());
        store.saveItem(updated);
        return itemView(updated);
    }

    void deleteItem(Actor actor, String materialId, String itemId, boolean adminPath) {
        Material material = adminPath ? materialService.requireAny(materialId)
                : materialService.requireOwn(actor, materialId);
        MaterialItem item = requireItem(material.id(), itemId);
        synchronized (lockOf(material.id())) {
            for (MaterialItemVersion version : store.listItemVersionsByItem(item.id())) {
                store.deleteItemVersion(version.id());
                deleteStored(version);
            }
            store.deleteSharesByItem(item.id());
            store.deleteItem(item.id());
            Material current = material;
            if (item.id().equals(current.previewItemId())) {
                current = materialService.applyPreviewItem(current, null);
            }
            materialService.applyItemCount(current, store.listItemsByMaterial(material.id()).size());
        }
    }

    // ---------- 版本管理 ----------

    Map<String, Object> newVersion(Actor actor, String materialId, String itemId,
                                   ItemVersionCommand command, boolean adminPath) {
        Material material = adminPath ? materialService.requireAny(materialId)
                : materialService.requireOwn(actor, materialId);
        MaterialItem item = requireItem(material.id(), itemId);
        synchronized (lockOf(material.id())) {
            String filename = MaterialFiles.sanitizeFilename(command.filename());
            String ext = MaterialType.extOf(filename);
            String note = MaterialService.normalizeNote(command.note());
            MaterialFiles.Staged staged = files.require(command.fileId());
            int next = item.currentVersion() + 1;
            long now = System.currentTimeMillis();
            String objectKey = files.itemObjectKey(material.id(), item.id(), next);
            files.place(staged, objectKey);
            String contentType = MaterialService.chooseContentType(staged.contentType(), ext);
            String coverKey = files.writeCover(files.itemCoverKey(material.id(), item.id(), next), ext, objectKey);
            MaterialItemVersion version = new MaterialItemVersion(MaterialItemVersion.idOf(item.id(), next),
                    item.id(), material.id(), next, objectKey, filename, ext, staged.size(), contentType,
                    note, actor.id(), actor.name(), now, coverKey);
            store.saveItemVersion(version);
            MaterialItem updated = item.withCurrentVersion(version, now);
            store.saveItem(updated);
            return itemDetail(updated);
        }
    }

    Map<String, Object> restoreVersion(Actor actor, String materialId, String itemId, int targetVersion,
                                       boolean adminPath) {
        Material material = adminPath ? materialService.requireAny(materialId)
                : materialService.requireOwn(actor, materialId);
        MaterialItem item = requireItem(material.id(), itemId);
        synchronized (lockOf(material.id())) {
            MaterialItemVersion version = store.findItemVersion(item.id(), targetVersion);
            if (version == null) throw new IllegalArgumentException("版本 v" + targetVersion + " 不存在");
            MaterialItem updated = item.withCurrentVersion(version, System.currentTimeMillis());
            store.saveItem(updated);
            return itemDetail(updated);
        }
    }

    void deleteVersion(Actor actor, String materialId, String itemId, int versionNumber, boolean adminPath) {
        Material material = adminPath ? materialService.requireAny(materialId)
                : materialService.requireOwn(actor, materialId);
        MaterialItem item = requireItem(material.id(), itemId);
        synchronized (lockOf(material.id())) {
            if (versionNumber == item.currentVersion()) {
                throw new IllegalStateException("当前版本不可删除，请先回滚到其他版本");
            }
            MaterialItemVersion version = store.findItemVersion(item.id(), versionNumber);
            if (version == null) throw new IllegalArgumentException("版本 v" + versionNumber + " 不存在");
            store.deleteItemVersion(version.id());
            deleteStored(version);
        }
    }

    // ---------- 预览主文件 ----------

    /** 指定/取消组合物料的预览主文件；itemId 为空表示取消指定。返回子物料视图或 null。 */
    Map<String, Object> setPreviewItem(Actor actor, String materialId, String itemId, boolean adminPath) {
        Material material = adminPath ? materialService.requireAny(materialId)
                : materialService.requireOwn(actor, materialId);
        String normalized = itemId == null || itemId.isBlank() ? null : itemId.trim();
        if (normalized == null) {
            materialService.applyPreviewItem(material, null);
            return null;
        }
        MaterialItem item = requireItem(material.id(), normalized);
        materialService.applyPreviewItem(material, item.id());
        return itemView(item);
    }

    /** 显式指定的子物料优先，未指定或已失效时回退第一个子物料。 */
    PreviewTarget resolvePreviewTarget(Material material) {
        String previewItemId = material.previewItemId();
        if (previewItemId != null && !previewItemId.isBlank()) {
            MaterialItem target = store.findItem(previewItemId);
            if (target != null && material.id().equals(target.materialId())) {
                MaterialItemVersion version = store.findItemVersion(target.id(), target.currentVersion());
                if (version != null) return new PreviewTarget(target, version);
            }
        }
        for (MaterialItem item : store.listItemsByMaterial(material.id())) {
            MaterialItemVersion version = store.findItemVersion(item.id(), item.currentVersion());
            if (version != null) return new PreviewTarget(item, version);
        }
        return null;
    }

    PreviewTarget requirePreviewTarget(Material material) {
        PreviewTarget target = resolvePreviewTarget(material);
        if (target == null) {
            throw new NotFoundException("组合物料还没有子物料，请先新增子物料或指定预览主文件");
        }
        return target;
    }

    // ---------- 文件与封面 ----------

    MaterialItem requireVisibleItem(Actor actor, String materialId, String itemId) {
        Material material = materialService.requireVisible(actor, materialId);
        return requireItem(material.id(), itemId);
    }

    MaterialItem requireAnyItem(String materialId, String itemId) {
        Material material = materialService.requireAny(materialId);
        return requireItem(material.id(), itemId);
    }

    MaterialItemVersion resolveVersion(MaterialItem item, Integer versionNumber) {
        int target = versionNumber == null ? item.currentVersion() : versionNumber;
        MaterialItemVersion version = store.findItemVersion(item.id(), target);
        if (version == null) throw new NotFoundException("版本 v" + target + " 不存在");
        return version;
    }

    MaterialService.ResolvedFile resolveItemFile(MaterialItem item, Integer versionNumber) {
        MaterialItemVersion version = resolveVersion(item, versionNumber);
        Path path = files.pathOf(version.objectKey());
        if (!Files.isRegularFile(path)) throw new NotFoundException("文件对象缺失，可能已被清理");
        String filename = version.originalName() != null ? version.originalName() : item.name();
        return new MaterialService.ResolvedFile(path,
                MaterialService.contentTypeOf(version.contentType(), version.ext()), filename,
                version.objectKey(), version.size());
    }

    MaterialItemVersion ensureCover(MaterialItemVersion version) {
        if (version == null) return null;
        if (hasText(version.coverObjectKey()) || !MaterialFiles.rasterizable(version.ext())) return version;
        synchronized (lockOf(version.materialId())) {
            MaterialItemVersion latest = store.findItemVersion(version.itemId(), version.version());
            if (latest == null) latest = version;
            if (hasText(latest.coverObjectKey())) return latest;
            String coverKey = files.writeCover(
                    files.itemCoverKey(latest.materialId(), latest.itemId(), latest.version()),
                    latest.ext(), latest.objectKey());
            if (coverKey == null) return latest;
            MaterialItemVersion updated = latest.withCoverObjectKey(coverKey);
            store.saveItemVersion(updated);
            return updated;
        }
    }

    /** 库页代表封面：普通图片物料取主版本缩略图；组合物料优先预览主文件，其次首个图片子物料。 */
    String coverKeyForMaterial(Material material) {
        if (material.mainFilePresent()) {
            if (material.type() != MaterialType.IMAGE) return null;
            MaterialVersion version = materialService.ensureCover(
                    materialService.resolveMainVersion(material, null));
            return version != null && hasText(version.coverObjectKey()) ? version.coverObjectKey() : null;
        }
        if (material.previewItemId() != null && !material.previewItemId().isBlank()) {
            MaterialItem target = store.findItem(material.previewItemId());
            if (target != null && material.id().equals(target.materialId()) && target.type() == MaterialType.IMAGE) {
                MaterialItemVersion version = store.findItemVersion(target.id(), target.currentVersion());
                MaterialItemVersion covered = version == null ? null : ensureCover(version);
                if (covered != null && hasText(covered.coverObjectKey())) return covered.coverObjectKey();
            }
        }
        for (MaterialItem item : store.listItemsByMaterial(material.id())) {
            if (item.type() != MaterialType.IMAGE) continue;
            MaterialItemVersion version = store.findItemVersion(item.id(), item.currentVersion());
            MaterialItemVersion covered = version == null ? null : ensureCover(version);
            if (covered != null && hasText(covered.coverObjectKey())) return covered.coverObjectKey();
        }
        return null;
    }

    Path pathOfObject(String objectKey) {
        return files.pathOf(objectKey);
    }

    // ---------- 级联清理 ----------

    void deleteByMaterial(String materialId) {
        for (MaterialItemVersion version : store.listItemVersionsByMaterial(materialId)) {
            store.deleteItemVersion(version.id());
            deleteStored(version);
        }
        for (MaterialItem item : store.listItemsByMaterial(materialId)) {
            store.deleteItem(item.id());
        }
    }

    // ---------- 内部工具 ----------

    private MaterialItem requireItem(String materialId, String itemId) {
        MaterialItem item = store.findItem(itemId);
        if (item == null || !materialId.equals(item.materialId())) throw new NotFoundException("子物料不存在");
        return item;
    }

    private void deleteStored(MaterialItemVersion version) {
        files.deleteQuietly(version.objectKey());
        if (hasText(version.coverObjectKey())) files.deleteQuietly(version.coverObjectKey());
    }

    private static String itemName(String name, String filename) {
        String trimmed = name == null ? "" : name.trim();
        if (!trimmed.isEmpty()) {
            if (trimmed.length() > MAX_NAME_LENGTH) {
                throw new IllegalArgumentException("子物料名称不能超过 " + MAX_NAME_LENGTH + " 字");
            }
            return trimmed;
        }
        return MaterialService.displayName(null, filename);
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private Object lockOf(String materialId) {
        return locks.computeIfAbsent(materialId, key -> new Object());
    }
}
