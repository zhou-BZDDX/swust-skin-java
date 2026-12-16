package cn.edu.swust.mc.skin.plugins.material;

import cn.edu.swust.mc.skin.plugins.material.MaterialModels.Actor;
import cn.edu.swust.mc.skin.plugins.material.MaterialModels.Material;
import cn.edu.swust.mc.skin.plugins.material.MaterialModels.MaterialCategory;
import cn.edu.swust.mc.skin.plugins.material.MaterialModels.MaterialItem;
import cn.edu.swust.mc.skin.plugins.material.MaterialModels.MaterialItemVersion;
import cn.edu.swust.mc.skin.plugins.material.MaterialModels.MaterialShare;
import cn.edu.swust.mc.skin.plugins.material.MaterialModels.MaterialVersion;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 物料核心用例。每个物料可关联 0..8 个分类条目，
 * 列表筛选、关键词搜索、文件夹导入产生的目录层级都落在同一套分类表上。
 */
final class MaterialService {
    static final int MAX_NAME_LENGTH = 120;
    static final int MAX_NOTE_LENGTH = 200;
    static final int MAX_CATEGORIES = 8;
    static final int MAX_CATEGORY_NAME_LENGTH = 30;
    static final int MAX_BATCH = 200;
    static final int MAX_IMPORT_ITEMS = 200;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final MaterialStore store;
    private final MaterialFiles files;
    private final Map<String, Object> locks = new ConcurrentHashMap<>();
    private MaterialItemService itemService;

    MaterialService(MaterialStore store, MaterialFiles files) {
        this.store = store;
        this.files = files;
    }

    void attachItemService(MaterialItemService itemService) {
        this.itemService = itemService;
    }

    // ---------- 请求命令 ----------

    record CreateCommand(String fileId, String filename, String name, List<String> categoryIds,
                         String visibility, List<String> deptIds, List<String> deptNames) {
    }

    record UpdateCommand(String name, List<String> categoryIds, String visibility, List<String> deptIds,
                         List<String> deptNames) {
    }

    record VersionCommand(String fileId, String filename, String note) {
    }

    record FolderItem(String fileId, String filename, String name, List<String> folderSegments) {
    }

    record FolderCommand(String mode, String name, String categoryId, String categoryName,
                         String visibility, List<String> deptIds, List<String> deptNames,
                         List<String> categoryIds, List<FolderItem> items) {
        boolean bundle() {
            return "BUNDLE".equalsIgnoreCase(mode == null ? "" : mode.trim());
        }
    }

    record VisibilityAssignment(String value, List<String> deptIds, List<String> deptNames) {
    }

    record ResolvedFile(Path path, String contentType, String filename, String objectKey, long size) {
    }

    // ---------- 查询 ----------

    Map<String, Object> listVisible(Actor actor, String scope, String keyword, String type, String categoryId,
                                    String status, int page, int size) {
        boolean mineOnly = "mine".equalsIgnoreCase(scope == null ? "" : scope.trim());
        String keywordFilter = raw(keyword);
        String typeFilter = raw(type);
        String categoryFilter = raw(categoryId);
        String statusFilter = raw(status);
        Map<String, MaterialCategory> categories = categoryMap();
        Map<String, List<String>> links = store.allCategoryLinks();
        List<Material> visible = store.listMaterials().stream()
                .filter(material -> mineOnly ? actor.id().equals(material.ownerId())
                        : canView(actor, material, links, categories))
                .toList();
        long scopeTotal = visible.stream()
                .filter(material -> statusFilter.isBlank()
                        ? !Material.STATUS_ARCHIVED.equals(material.status())
                        : statusFilter.equalsIgnoreCase(material.status()))
                .count();
        List<Material> filtered = visible.stream()
                .filter(material -> statusFilter.isBlank()
                        ? !Material.STATUS_ARCHIVED.equals(material.status())
                        : statusFilter.equalsIgnoreCase(material.status()))
                .filter(material -> typeFilter.isBlank()
                        || ("COMPOSITE".equalsIgnoreCase(typeFilter)
                        ? !material.mainFilePresent()
                        : material.type().name().equalsIgnoreCase(typeFilter)))
                .filter(material -> categoryFilter.isBlank()
                        || links.getOrDefault(material.id(), List.of()).contains(categoryFilter))
                .filter(material -> keywordFilter.isBlank() || matchesKeyword(material, links, categories, keywordFilter))
                .toList();
        Map<String, Object> result = pageOf(filtered, links, categories, page, size);
        result.put("scopeTotal", scopeTotal);
        return result;
    }

    Map<String, Object> adminList(String keyword, String type, String categoryId, String owner, String status,
                                  int page, int size) {
        String keywordFilter = raw(keyword);
        String typeFilter = raw(type);
        String categoryFilter = raw(categoryId);
        String ownerFilter = raw(owner);
        String statusFilter = raw(status);
        Map<String, MaterialCategory> categories = categoryMap();
        Map<String, List<String>> links = store.allCategoryLinks();
        List<Material> filtered = store.listMaterials().stream()
                .filter(material -> statusFilter.isBlank() || statusFilter.equalsIgnoreCase(material.status()))
                .filter(material -> typeFilter.isBlank()
                        || ("COMPOSITE".equalsIgnoreCase(typeFilter)
                        ? !material.mainFilePresent()
                        : material.type().name().equalsIgnoreCase(typeFilter)))
                .filter(material -> categoryFilter.isBlank()
                        || links.getOrDefault(material.id(), List.of()).contains(categoryFilter))
                .filter(material -> keywordFilter.isBlank() || matchesKeyword(material, links, categories, keywordFilter))
                .filter(material -> ownerFilter.isBlank()
                        || (material.ownerName() != null
                        && material.ownerName().toLowerCase(Locale.ROOT).contains(ownerFilter.toLowerCase(Locale.ROOT)))
                        || material.ownerId().contains(ownerFilter))
                .toList();
        return pageOf(filtered, links, categories, page, size);
    }

    Map<String, Object> detailVisible(Actor actor, String id) {
        return toDetail(requireVisible(actor, id));
    }

    Map<String, Object> adminDetail(String id) {
        return toDetail(requireAny(id));
    }

    List<Map<String, Object>> listVersions(Material material) {
        return store.listVersionsByMaterial(material.id()).stream()
                .map(version -> versionView(version, material.currentVersion()))
                .toList();
    }

    // ---------- 创建与更新 ----------

    Map<String, Object> create(Actor actor, CreateCommand command) {
        if (command.fileId() == null || command.fileId().isBlank()) {
            return createContainer(actor, command);
        }
        String filename = MaterialFiles.sanitizeFilename(command.filename());
        String ext = MaterialType.extOf(filename);
        String name = displayName(command.name(), filename);
        checkName(name);
        List<String> categoryIds = normalizeCategoryIds(actor, command.categoryIds());
        VisibilityAssignment visibility = resolveVisibility(actor, command.visibility(), command.deptIds(),
                command.deptNames());
        MaterialFiles.Staged staged = files.require(command.fileId());
        String id = MaterialStore.newId();
        long now = System.currentTimeMillis();
        String objectKey = files.objectKey(id, 1);
        files.place(staged, objectKey);
        String contentType = chooseContentType(staged.contentType(), ext);
        String coverKey = files.writeCover(files.coverKey(id, 1), ext, objectKey);
        MaterialVersion version = new MaterialVersion(MaterialVersion.idOf(id, 1), id, 1, objectKey,
                filename, ext, staged.size(), contentType, null, actor.id(), actor.name(), now, coverKey);
        store.saveVersion(version);
        Material material = new Material(id, name, ext, MaterialType.fromFilename(filename),
                actor.id(), actor.name(), visibility.value(), visibility.deptIds(), visibility.deptNames(),
                1, staged.size(), contentType, Material.STATUS_ACTIVE, 0, null, now, now);
        store.saveMaterial(material);
        store.saveCategoryLinks(id, categoryIds);
        return toDetail(material);
    }

    private Map<String, Object> createContainer(Actor actor, CreateCommand command) {
        String name = command.name() == null ? "" : command.name().trim();
        if (name.isEmpty()) throw new IllegalArgumentException("组合物料需要填写名称");
        checkName(name);
        List<String> categoryIds = normalizeCategoryIds(actor, command.categoryIds());
        VisibilityAssignment visibility = resolveVisibility(actor, command.visibility(), command.deptIds(),
                command.deptNames());
        String id = MaterialStore.newId();
        long now = System.currentTimeMillis();
        Material material = new Material(id, name, "", MaterialType.OTHER, actor.id(), actor.name(),
                visibility.value(), visibility.deptIds(), visibility.deptNames(), 0, 0L, "",
                Material.STATUS_ACTIVE, 0, null, now, now);
        store.saveMaterial(material);
        store.saveCategoryLinks(id, categoryIds);
        return toDetail(material);
    }

    Map<String, Object> updateMeta(Actor actor, String id, UpdateCommand command) {
        Material material = requireOwn(actor, id);
        return applyMeta(actor, material, command, true);
    }

    Map<String, Object> updateMetaAs(Actor actor, String id, UpdateCommand command) {
        Material material = requireAny(id);
        return applyMeta(actor, material, command, false);
    }

    private Map<String, Object> applyMeta(Actor actor, Material material, UpdateCommand command, boolean userPath) {
        String name = command.name() == null || command.name().isBlank() ? material.name() : command.name().trim();
        checkName(name);
        List<String> categoryIds = normalizeCategoryIds(actor, command.categoryIds());
        Material updated = material.withMeta(name, System.currentTimeMillis());
        if (command.visibility() != null && !command.visibility().isBlank()) {
            VisibilityAssignment visibility = userPath
                    ? resolveVisibility(actor, command.visibility(), command.deptIds(), command.deptNames())
                    : resolveVisibilityForAdmin(command.visibility(), command.deptIds(), command.deptNames());
            updated = updated.withVisibility(visibility.value(), visibility.deptIds(), visibility.deptNames(),
                    System.currentTimeMillis());
        }
        store.saveMaterial(updated);
        store.saveCategoryLinks(updated.id(), categoryIds);
        return toDetail(updated);
    }

    Map<String, Object> newVersion(Actor actor, String id, VersionCommand command, boolean adminPath) {
        synchronized (lockOf(id)) {
            Material material = adminPath ? requireAny(id) : requireOwn(actor, id);
            return applyNewVersion(actor, material, command);
        }
    }

    private Map<String, Object> applyNewVersion(Actor actor, Material material, VersionCommand command) {
        String filename = MaterialFiles.sanitizeFilename(command.filename());
        String note = normalizeNote(command.note());
        String ext = MaterialType.extOf(filename);
        MaterialFiles.Staged staged = files.require(command.fileId());
        int next = material.currentVersion() + 1;
        long now = System.currentTimeMillis();
        String objectKey = files.objectKey(material.id(), next);
        files.place(staged, objectKey);
        String contentType = chooseContentType(staged.contentType(), ext);
        String coverKey = files.writeCover(files.coverKey(material.id(), next), ext, objectKey);
        MaterialVersion version = new MaterialVersion(MaterialVersion.idOf(material.id(), next), material.id(),
                next, objectKey, filename, ext, staged.size(), contentType, note,
                actor.id(), actor.name(), now, coverKey);
        store.saveVersion(version);
        Material updated = material.withCurrentVersion(version, now);
        store.saveMaterial(updated);
        return toDetail(updated);
    }

    Map<String, Object> restore(Actor actor, String id, int targetVersion, boolean adminPath) {
        synchronized (lockOf(id)) {
            Material material = adminPath ? requireAny(id) : requireOwn(actor, id);
            MaterialVersion version = store.findVersion(id, targetVersion);
            if (version == null) throw new IllegalArgumentException("版本 v" + targetVersion + " 不存在");
            Material updated = material.withCurrentVersion(version, System.currentTimeMillis());
            store.saveMaterial(updated);
            return toDetail(updated);
        }
    }

    void deleteVersion(Actor actor, String id, int versionNumber, boolean adminPath) {
        synchronized (lockOf(id)) {
            Material material = adminPath ? requireAny(id) : requireOwn(actor, id);
            if (versionNumber == material.currentVersion()) {
                throw new IllegalStateException("当前版本不可删除，请先回滚到其他版本");
            }
            MaterialVersion version = store.findVersion(id, versionNumber);
            if (version == null) throw new IllegalArgumentException("版本 v" + versionNumber + " 不存在");
            store.deleteVersion(version.id());
            deleteStored(version);
        }
    }

    void deleteMine(Actor actor, String id) {
        deleteCascade(requireOwn(actor, id));
    }

    void deleteAny(String id) {
        deleteCascade(requireAny(id));
    }

    void deleteCascade(Material material) {
        if (itemService != null) itemService.deleteByMaterial(material.id());
        for (MaterialVersion version : store.listVersionsByMaterial(material.id())) {
            store.deleteVersion(version.id());
            deleteStored(version);
        }
        store.deleteSharesByMaterial(material.id());
        store.deleteMaterial(material.id());
    }

    private void deleteStored(MaterialVersion version) {
        files.deleteQuietly(version.objectKey());
        if (hasText(version.coverObjectKey())) files.deleteQuietly(version.coverObjectKey());
    }

    // ---------- 访问控制 ----------

    Material requireOwn(Actor actor, String id) {
        Material material = store.findMaterial(id);
        if (material == null || !actor.id().equals(material.ownerId())) throw new NotFoundException("物料不存在");
        return material;
    }

    Material requireAny(String id) {
        Material material = store.findMaterial(id);
        if (material == null) throw new NotFoundException("物料不存在");
        return material;
    }

    Material requireVisible(Actor actor, String id) {
        Material material = store.findMaterial(id);
        if (material == null || !canView(actor, material)) throw new NotFoundException("物料不存在");
        return material;
    }

    boolean canView(Actor actor, Material material) {
        if (actor.admin() || actor.id().equals(material.ownerId())) return true;
        if (!materialVisibilityAllows(actor, material)) return false;
        Map<String, MaterialCategory> categories = categoryMap();
        Map<String, List<String>> links = store.allCategoryLinks();
        return canView(actor, material, links, categories);
    }

    private boolean canView(Actor actor, Material material, Map<String, List<String>> links,
                            Map<String, MaterialCategory> categories) {
        if (actor.admin() || actor.id().equals(material.ownerId())) return true;
        if (!materialVisibilityAllows(actor, material)) return false;
        for (String categoryId : links.getOrDefault(material.id(), List.of())) {
            MaterialCategory category = categories.get(categoryId);
            if (category != null && !categoryVisible(actor, category)) return false;
        }
        return true;
    }

    private static boolean materialVisibilityAllows(Actor actor, Material material) {
        String visibility = material.visibility() == null
                ? Material.VISIBILITY_PRIVATE : material.visibility();
        if (Material.VISIBILITY_PUBLIC.equals(visibility)) return true;
        if (Material.VISIBILITY_DEPT.equals(visibility)) {
            List<String> deptIds = material.deptIds();
            return deptIds != null && deptIds.stream().anyMatch(actor.deptIds()::contains);
        }
        return false;
    }

    /** 分类可见范围：管理员始终可见；PUBLIC 所有登录用户；DEPT 仅所选部门成员；PRIVATE 仅管理员。 */
    static boolean categoryVisible(Actor actor, MaterialCategory category) {
        if (actor.admin()) return true;
        String visibility = category.visibility() == null
                ? MaterialCategory.VISIBILITY_PUBLIC : category.visibility();
        return switch (visibility) {
            case MaterialCategory.VISIBILITY_PUBLIC -> true;
            case MaterialCategory.VISIBILITY_DEPT -> category.deptIds() != null
                    && category.deptIds().stream().anyMatch(actor.deptIds()::contains);
            default -> false;
        };
    }

    VisibilityAssignment resolveVisibility(Actor actor, String raw, List<String> deptIds, List<String> deptNames) {
        String normalized = normalizeVisibility(raw);
        if (!Material.VISIBILITY_DEPT.equals(normalized)) {
            return new VisibilityAssignment(normalized, List.of(), List.of());
        }
        List<String> requested = normalizeDeptIds(deptIds);
        if (requested.isEmpty()) throw new IllegalArgumentException("可见范围为仅部门时请选择可见部门");
        if (actor.admin()) {
            return new VisibilityAssignment(normalized, requested, resolveDeptNames(requested, deptNames));
        }
        List<String> names = new ArrayList<>();
        List<String> provided = deptNames == null ? List.of() : deptNames;
        for (int i = 0; i < requested.size(); i++) {
            String id = requested.get(i);
            if (!actor.deptIds().contains(id)) {
                throw new IllegalArgumentException("只能选择您所在的部门作为可见范围");
            }
            String providedName = i < provided.size() ? provided.get(i) : null;
            names.add(actor.deptNames().getOrDefault(id,
                    providedName == null || providedName.isBlank() ? id : providedName));
        }
        return new VisibilityAssignment(normalized, requested, names);
    }

    VisibilityAssignment resolveVisibilityForAdmin(String raw, List<String> deptIds, List<String> deptNames) {
        String normalized = normalizeVisibility(raw);
        if (!Material.VISIBILITY_DEPT.equals(normalized)) {
            return new VisibilityAssignment(normalized, List.of(), List.of());
        }
        List<String> requested = normalizeDeptIds(deptIds);
        if (requested.isEmpty()) throw new IllegalArgumentException("可见范围为仅部门时请选择可见部门");
        return new VisibilityAssignment(normalized, requested, resolveDeptNames(requested, deptNames));
    }

    private static List<String> resolveDeptNames(List<String> deptIds, List<String> providedNames) {
        List<String> provided = providedNames == null ? List.of() : providedNames;
        List<String> names = new ArrayList<>();
        for (int i = 0; i < deptIds.size(); i++) {
            String id = deptIds.get(i);
            String providedName = i < provided.size() ? provided.get(i) : null;
            names.add(providedName == null || providedName.isBlank() ? id : providedName.trim());
        }
        return names;
    }

    private static String normalizeVisibility(String raw) {
        String normalized = raw == null || raw.isBlank()
                ? Material.VISIBILITY_PRIVATE : raw.trim().toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case Material.VISIBILITY_PRIVATE, Material.VISIBILITY_DEPT, Material.VISIBILITY_PUBLIC -> normalized;
            default -> throw new IllegalArgumentException("可见性仅支持 PRIVATE / DEPT / PUBLIC");
        };
    }

    private static List<String> normalizeDeptIds(List<String> deptIds) {
        if (deptIds == null) return List.of();
        return deptIds.stream().filter(id -> id != null && !id.isBlank()).map(String::trim).distinct().toList();
    }

    // ---------- 主文件版本与封面 ----------

    MaterialVersion resolveMainVersion(Material material, Integer versionNumber) {
        if (!material.mainFilePresent()) {
            throw new NotFoundException("组合物料没有主文件，请预览具体子物料或设置预览主文件");
        }
        int target = versionNumber == null ? material.currentVersion() : versionNumber;
        MaterialVersion version = store.findVersion(material.id(), target);
        if (version == null) throw new NotFoundException("版本 v" + target + " 不存在");
        return version;
    }

    ResolvedFile resolveMainFile(Material material, Integer versionNumber) {
        MaterialVersion version = resolveMainVersion(material, versionNumber);
        Path path = files.pathOf(version.objectKey());
        if (!java.nio.file.Files.isRegularFile(path)) throw new NotFoundException("文件对象缺失，可能已被清理");
        String filename = version.originalName() != null ? version.originalName() : material.name();
        return new ResolvedFile(path, contentTypeOf(version.contentType(), version.ext()), filename,
                version.objectKey(), version.size());
    }

    /** 确保主版本有库页缩略图；旧数据首次签发封面时补生成。 */
    MaterialVersion ensureCover(MaterialVersion version) {
        if (version == null) return null;
        if (hasText(version.coverObjectKey())) return version;
        if (!MaterialFiles.rasterizable(version.ext())) return version;
        synchronized (lockOf(version.materialId())) {
            MaterialVersion latest = store.findVersion(version.materialId(), version.version());
            if (latest == null) latest = version;
            if (hasText(latest.coverObjectKey())) return latest;
            String coverKey = files.writeCover(files.coverKey(latest.materialId(), latest.version()),
                    latest.ext(), latest.objectKey());
            if (coverKey == null) return latest;
            MaterialVersion updated = latest.withCoverObjectKey(coverKey);
            store.saveVersion(updated);
            return updated;
        }
    }

    // ---------- 物料元数据更新（供子物料用例复用） ----------

    Material applyItemCount(Material material, int itemCount) {
        Material updated = material.withItemCount(itemCount, System.currentTimeMillis());
        store.saveMaterial(updated);
        return updated;
    }

    Material applyPreviewItem(Material material, String previewItemId) {
        Material updated = material.withPreviewItem(previewItemId, System.currentTimeMillis());
        store.saveMaterial(updated);
        return updated;
    }

    Map<String, Object> setStatus(String id, String status) {
        Material material = requireAny(id);
        String normalized = status == null ? "" : status.trim().toUpperCase(Locale.ROOT);
        if (!Material.STATUS_ACTIVE.equals(normalized) && !Material.STATUS_ARCHIVED.equals(normalized)) {
            throw new IllegalArgumentException("状态仅支持 ACTIVE / ARCHIVED");
        }
        Material updated = material.withStatus(normalized, System.currentTimeMillis());
        store.saveMaterial(updated);
        return toDetail(updated);
    }

    // ---------- 分类 ----------

    List<Map<String, Object>> listCategories(Actor actor) {
        Map<String, MaterialCategory> categories = categoryMap();
        Map<String, List<String>> links = store.allCategoryLinks();
        Map<String, Long> counts = new HashMap<>();
        for (Material material : store.listMaterials()) {
            if (Material.STATUS_ARCHIVED.equals(material.status())) continue;
            if (!canView(actor, material, links, categories)) continue;
            for (String id : links.getOrDefault(material.id(), List.of())) {
                counts.merge(id, 1L, Long::sum);
            }
        }
        return store.listCategories().stream()
                .filter(category -> categoryVisible(actor, category))
                .map(category -> categoryView(category, counts.getOrDefault(category.id(), 0L)))
                .toList();
    }

    Map<String, String> categoryNameMap() {
        Map<String, String> map = new LinkedHashMap<>();
        for (MaterialCategory category : store.listCategories()) map.put(category.id(), category.name());
        return map;
    }

    Map<String, Object> findOrCreateCategoryByName(Actor actor, String name) {
        String trimmed = normalizeCategoryName(name);
        for (MaterialCategory category : store.listCategories()) {
            if (category.name().equalsIgnoreCase(trimmed)) {
                if (!categoryVisible(actor, category)) {
                    throw new IllegalArgumentException("分类不存在或无权使用");
                }
                return categoryView(category, store.countCategoryLinks(category.id()));
            }
        }
        MaterialCategory category = new MaterialCategory(MaterialStore.newId(), trimmed,
                MaterialCategory.VISIBILITY_PUBLIC, List.of(), List.of(), System.currentTimeMillis());
        store.saveCategory(category);
        return categoryView(category, 0L);
    }

    Map<String, Object> createCategory(String name, String visibility, List<String> deptIds,
                                       List<String> deptNames) {
        String trimmed = normalizeCategoryName(name);
        for (MaterialCategory category : store.listCategories()) {
            if (category.name().equalsIgnoreCase(trimmed)) {
                throw new IllegalArgumentException("分类名称已存在");
            }
        }
        CategoryScope scope = resolveCategoryScope(visibility, deptIds, deptNames);
        MaterialCategory category = new MaterialCategory(MaterialStore.newId(), trimmed, scope.visibility(),
                scope.deptIds(), scope.deptNames(), System.currentTimeMillis());
        store.saveCategory(category);
        return categoryView(category, 0L);
    }

    Map<String, Object> updateCategory(String id, String name, String visibility, List<String> deptIds,
                                       List<String> deptNames) {
        MaterialCategory existing = store.findCategory(id);
        if (existing == null) throw new NotFoundException("分类不存在");
        String trimmed = normalizeCategoryName(name);
        for (MaterialCategory category : store.listCategories()) {
            if (!category.id().equals(id) && category.name().equalsIgnoreCase(trimmed)) {
                throw new IllegalArgumentException("分类名称已存在");
            }
        }
        CategoryScope scope;
        if (visibility == null || visibility.isBlank()) {
            scope = new CategoryScope(
                    existing.visibility() == null ? MaterialCategory.VISIBILITY_PUBLIC : existing.visibility(),
                    existing.deptIds(), existing.deptNames());
        } else {
            scope = resolveCategoryScope(visibility, deptIds, deptNames);
        }
        MaterialCategory updated = new MaterialCategory(existing.id(), trimmed, scope.visibility(),
                scope.deptIds(), scope.deptNames(), existing.createdAt());
        store.saveCategory(updated);
        return categoryView(updated, store.countCategoryLinks(updated.id()));
    }

    private record CategoryScope(String visibility, List<String> deptIds, List<String> deptNames) {
    }

    private static CategoryScope resolveCategoryScope(String rawVisibility, List<String> rawDeptIds,
                                                      List<String> rawDeptNames) {
        String visibility = rawVisibility == null || rawVisibility.isBlank()
                ? MaterialCategory.VISIBILITY_PUBLIC : rawVisibility.trim().toUpperCase(Locale.ROOT);
        if (!MaterialCategory.VISIBILITY_PUBLIC.equals(visibility)
                && !MaterialCategory.VISIBILITY_DEPT.equals(visibility)
                && !MaterialCategory.VISIBILITY_PRIVATE.equals(visibility)) {
            throw new IllegalArgumentException("分类可见范围仅支持 PUBLIC / DEPT / PRIVATE");
        }
        if (!MaterialCategory.VISIBILITY_DEPT.equals(visibility)) {
            return new CategoryScope(visibility, List.of(), List.of());
        }
        List<String> deptIds = normalizeDeptIds(rawDeptIds);
        if (deptIds.isEmpty()) {
            throw new IllegalArgumentException("分类可见范围为仅指定部门时请选择可见部门");
        }
        List<String> providedNames = rawDeptNames == null ? List.of() : rawDeptNames;
        List<String> deptNames = new ArrayList<>();
        for (int i = 0; i < deptIds.size(); i++) {
            String id = deptIds.get(i);
            String name = i < providedNames.size() && providedNames.get(i) != null && !providedNames.get(i).isBlank()
                    ? providedNames.get(i).trim() : id;
            deptNames.add(name);
        }
        return new CategoryScope(visibility, deptIds, deptNames);
    }

    void deleteCategory(String id) {
        if (store.findCategory(id) == null) throw new NotFoundException("分类不存在");
        long count = store.countCategoryLinks(id);
        if (count > 0) throw new IllegalStateException("该分类下还有 " + count + " 个物料，请先移出后再删除");
        store.deleteCategory(id);
    }

    private Map<String, Object> categoryView(MaterialCategory category, long count) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", category.id());
        map.put("name", category.name());
        String visibility = category.visibility() == null
                ? MaterialCategory.VISIBILITY_PUBLIC : category.visibility();
        map.put("visibility", visibility);
        map.put("deptIds", category.deptIds() == null ? List.of() : category.deptIds());
        map.put("deptNames", category.deptNames() == null ? List.of() : category.deptNames());
        map.put("materials", count);
        map.put("createdAt", category.createdAt());
        return map;
    }

    List<String> normalizeCategoryIds(Actor actor, List<String> raw) {
        if (raw == null || raw.isEmpty()) return List.of();
        Set<String> seen = new LinkedHashSet<>();
        for (String value : raw) {
            if (value == null || value.isBlank()) continue;
            String id = value.trim();
            if (seen.add(id) && seen.size() > MAX_CATEGORIES) {
                throw new IllegalArgumentException("分类不能超过 " + MAX_CATEGORIES + " 个");
            }
        }
        List<String> result = new ArrayList<>(seen);
        for (String id : result) {
            MaterialCategory category = store.findCategory(id);
            if (category == null || !categoryVisible(actor, category)) {
                throw new IllegalArgumentException("分类不存在或无权使用");
            }
        }
        return result;
    }

    String requireCategoryOrNull(String categoryId) {
        if (categoryId == null || categoryId.isBlank()) return null;
        String id = categoryId.trim();
        if (store.findCategory(id) == null) throw new IllegalArgumentException("分类不存在");
        return id;
    }

    private static String normalizeCategoryName(String name) {
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.isEmpty()) throw new IllegalArgumentException("分类名称不能为空");
        if (trimmed.length() > MAX_CATEGORY_NAME_LENGTH) {
            throw new IllegalArgumentException("分类名称不能超过 " + MAX_CATEGORY_NAME_LENGTH + " 字");
        }
        return trimmed;
    }

    // ---------- 文件夹导入 ----------

    Map<String, Object> importFolder(Actor actor, FolderCommand command) {
        List<FolderItem> items = command.items() == null ? List.of() : command.items();
        if (items.isEmpty()) throw new IllegalArgumentException("没有可导入的文件");
        if (items.size() > MAX_IMPORT_ITEMS) {
            throw new IllegalArgumentException("单次最多导入 " + MAX_IMPORT_ITEMS + " 个文件");
        }
        String[] resolved = resolveImportCategory(actor, command);
        String categoryId = resolved[0];
        String categoryName = resolved[1];
        if (!command.bundle()) {
            if (items.size() > MAX_IMPORT_ITEMS) {
                throw new IllegalArgumentException("单次最多导入 " + MAX_IMPORT_ITEMS + " 个文件");
            }
            return importAsFiles(actor, command, items, categoryId, categoryName);
        }
        if (items.size() > MaterialItemService.MAX_ITEMS) {
            throw new IllegalArgumentException("组合物料最多 " + MaterialItemService.MAX_ITEMS + " 个子物料，当前 "
                    + items.size() + " 个文件，请改用逐个文件导入");
        }
        return importAsBundle(actor, command, items, categoryId, categoryName);
    }

    private String[] resolveImportCategory(Actor actor, FolderCommand command) {
        String categoryId = requireCategoryOrNull(command.categoryId());
        if (categoryId == null) return new String[]{null, null};
        MaterialCategory category = store.findCategory(categoryId);
        if (category == null || !categoryVisible(actor, category)) {
            throw new IllegalArgumentException("分类不存在或无权使用");
        }
        return new String[]{categoryId, category.name()};
    }

    private Map<String, Object> importAsFiles(Actor actor, FolderCommand command, List<FolderItem> items,
                                              String rootCategoryId, String rootCategoryName) {
        int created = 0;
        List<Map<String, Object>> failures = new ArrayList<>();
        for (FolderItem item : items) {
            try {
                String name = importName(item, MAX_NAME_LENGTH);
                List<String> categoryIds = importCategoryIds(actor, command.categoryIds(), rootCategoryId);
                create(actor, new CreateCommand(item.fileId(), item.filename(), name, categoryIds,
                        command.visibility(), command.deptIds(), command.deptNames()));
                created++;
            } catch (RuntimeException failure) {
                failures.add(failure(item.filename(), failure));
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("mode", "FILES");
        result.put("total", items.size());
        result.put("created", created);
        result.put("categoryId", rootCategoryId == null ? "" : rootCategoryId);
        result.put("categoryName", rootCategoryName == null ? "" : rootCategoryName);
        result.put("materialId", "");
        result.put("materialName", "");
        result.put("failures", failures);
        return result;
    }

    private Map<String, Object> importAsBundle(Actor actor, FolderCommand command, List<FolderItem> items,
                                               String rootCategoryId, String rootCategoryName) {
        String bundleName = bundleName(command.name(), rootCategoryName);
        List<String> containerCategories = mergeCategoryIds(normalizeCategoryIds(actor, command.categoryIds()),
                rootCategoryId == null ? List.of() : List.of(rootCategoryId));
        Map<String, Object> detail = create(actor, new CreateCommand(null, null, bundleName,
                containerCategories, command.visibility(), command.deptIds(), command.deptNames()));
        @SuppressWarnings("unchecked")
        Map<String, Object> summary = (Map<String, Object>) detail.get("material");
        String materialId = String.valueOf(summary.get("id"));
        String materialName = String.valueOf(summary.get("name"));
        int created = 0;
        List<Map<String, Object>> failures = new ArrayList<>();
        for (FolderItem item : items) {
            try {
                itemService.createItem(actor, materialId, new MaterialItemService.CreateItemCommand(
                        item.fileId(), item.filename(), importName(item, MaterialItemService.MAX_NAME_LENGTH),
                        sourceNote(item.folderSegments())), false);
                created++;
            } catch (RuntimeException failure) {
                failures.add(failure(item.filename(), failure));
            }
        }
        if (created == 0) {
            deleteMine(actor, materialId);
            materialId = "";
            materialName = "";
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("mode", "BUNDLE");
        result.put("total", items.size());
        result.put("created", created);
        result.put("categoryId", rootCategoryId == null ? "" : rootCategoryId);
        result.put("categoryName", rootCategoryName == null ? "" : rootCategoryName);
        result.put("materialId", materialId);
        result.put("materialName", materialName);
        result.put("failures", failures);
        return result;
    }

    private List<String> importCategoryIds(Actor actor, List<String> selected, String rootCategoryId) {
        List<String> merged = new ArrayList<>();
        if (rootCategoryId != null) merged.add(rootCategoryId);
        if (selected != null) {
            for (String id : normalizeCategoryIds(actor, selected)) {
                if (!merged.contains(id)) merged.add(id);
            }
        }
        if (merged.size() > MAX_CATEGORIES) merged = new ArrayList<>(merged.subList(0, MAX_CATEGORIES));
        return merged;
    }

    private static List<String> mergeCategoryIds(List<String> selected, List<String> extra) {
        Set<String> merged = new LinkedHashSet<>();
        if (extra != null) for (String id : extra) if (id != null) merged.add(id);
        if (selected != null) for (String id : selected) if (id != null && !id.isBlank()) merged.add(id.trim());
        List<String> result = new ArrayList<>(merged);
        if (result.size() > MAX_CATEGORIES) throw new IllegalArgumentException("分类不能超过 " + MAX_CATEGORIES + " 个");
        return result;
    }

    private static String bundleName(String name, String categoryName) {
        if (name != null && !name.isBlank()) return name.trim();
        if (categoryName != null && !categoryName.isBlank()) return categoryName.trim();
        return "未命名组合物料";
    }

    private static String importName(FolderItem item, int maxLength) {
        if (item.name() != null && !item.name().isBlank()) return item.name().trim();
        return composedName(item.folderSegments(), item.filename(), maxLength);
    }

    /** 拼接「中间子目录 - 文件名」；超上限时先丢最外层目录，最后只剩文件名硬截断。 */
    static String composedName(List<String> folderSegments, String filename, int maxLength) {
        String safeName = MaterialFiles.sanitizeFilename(filename);
        String base = displayName(null, safeName);
        List<String> segments = folderSegments == null ? List.of() : folderSegments.stream()
                .filter(segment -> segment != null && !segment.isBlank())
                .map(String::trim).toList();
        for (int from = 0; from <= segments.size(); from++) {
            List<String> kept = segments.subList(from, segments.size());
            String candidate = kept.isEmpty() ? base : String.join("-", kept) + "-" + base;
            if (candidate.length() <= maxLength) return candidate;
        }
        return base.substring(0, Math.min(base.length(), maxLength));
    }

    private static String sourceNote(List<String> folderSegments) {
        if (folderSegments == null || folderSegments.isEmpty()) return null;
        String path = folderSegments.stream()
                .filter(segment -> segment != null && !segment.isBlank())
                .map(String::trim).collect(java.util.stream.Collectors.joining("/"));
        if (path.isEmpty()) return null;
        String note = "来源目录：" + path;
        return note.length() > MAX_NOTE_LENGTH ? note.substring(0, MAX_NOTE_LENGTH) : note;
    }

    private static Map<String, Object> failure(String filename, RuntimeException failure) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("filename", filename == null ? "" : filename);
        map.put("message", failure.getMessage() == null || failure.getMessage().isBlank()
                ? "操作失败" : failure.getMessage());
        return map;
    }

    // ---------- 分享 ----------

    Map<String, Object> createShare(Actor actor, String materialId, String itemId, Integer expiresInHours,
                                    String note, boolean adminPath) {
        Material material = adminPath ? requireAny(materialId) : requireOwn(actor, materialId);
        String normalizedItemId = itemId == null || itemId.isBlank() ? null : itemId.trim();
        if (normalizedItemId != null) {
            MaterialItem item = store.findItem(normalizedItemId);
            if (item == null || !material.id().equals(item.materialId())) throw new NotFoundException("子物料不存在");
        } else if (!material.mainFilePresent()) {
            throw new IllegalArgumentException("组合物料没有主文件，暂不支持生成分享链接，请分享具体子物料");
        }
        long now = System.currentTimeMillis();
        long expiresAt = 0;
        if (expiresInHours != null) {
            if (expiresInHours < 1 || expiresInHours > 8760) {
                throw new IllegalArgumentException("有效期需在 1 小时到 1 年之间");
            }
            expiresAt = now + expiresInHours * 3600_000L;
        }
        String normalizedNote = note == null || note.isBlank() ? null : note.trim();
        if (normalizedNote != null && normalizedNote.length() > 100) {
            throw new IllegalArgumentException("备注不能超过 100 字");
        }
        MaterialShare share = new MaterialShare(newShareToken(), material.id(), normalizedItemId,
                actor.id(), actor.name(), normalizedNote, expiresAt, now);
        store.saveShare(share);
        return shareView(share, now);
    }

    List<Map<String, Object>> listShares(String materialId, Actor actor, boolean adminPath) {
        if (adminPath) requireAny(materialId);
        else requireOwn(actor, materialId);
        long now = System.currentTimeMillis();
        return store.listSharesByMaterial(materialId).stream().map(share -> shareView(share, now)).toList();
    }

    void revokeShare(String materialId, String shareId, Actor actor, boolean adminPath) {
        if (adminPath) requireAny(materialId);
        else requireOwn(actor, materialId);
        MaterialShare share = store.findShare(shareId);
        if (share == null || !materialId.equals(share.materialId())) throw new NotFoundException("分享不存在");
        store.deleteShare(share.token());
    }

    /** 公开端解析：token 存在、未过期且物料（及分享的子物料）仍存在。 */
    MaterialShare resolveValidShare(String token) {
        MaterialShare share = store.findShare(token == null ? "" : token);
        if (share == null || share.expired(System.currentTimeMillis())) {
            throw new NotFoundException("分享链接无效或已过期");
        }
        requireAny(share.materialId());
        if (share.forItem()) {
            MaterialItem item = store.findItem(share.itemId());
            if (item == null || !share.materialId().equals(item.materialId())) {
                throw new NotFoundException("分享链接无效或已过期");
            }
        }
        return share;
    }

    private Map<String, Object> shareView(MaterialShare share, long now) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", share.token());
        map.put("token", share.token());
        map.put("url", "/api/plugins/material/share/view?token=" + share.token());
        map.put("note", share.note() == null ? "" : share.note());
        map.put("expiresAt", share.expiresAt());
        map.put("createdAt", share.createdAt());
        map.put("createdByName", share.createdByName() == null ? "" : share.createdByName());
        map.put("itemId", share.forItem() ? share.itemId() : "");
        String itemName = "";
        if (share.forItem()) {
            MaterialItem item = store.findItem(share.itemId());
            if (item != null) itemName = item.name();
        }
        map.put("itemName", itemName);
        map.put("expired", share.expired(now));
        return map;
    }

    private static String newShareToken() {
        byte[] bytes = new byte[18];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    // ---------- 视图组装 ----------

    Map<String, Object> toDetail(Material material) {
        Map<String, MaterialCategory> categories = categoryMap();
        Map<String, List<String>> links = store.allCategoryLinks();
        List<String> categoryIds = orderedCategoryIds(material.id(), links, categories);
        MaterialVersion current = material.currentVersion() > 0
                ? store.findVersion(material.id(), material.currentVersion()) : null;
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("material", summary(material, categoryIds, categories));
        detail.put("currentVersionInfo", current == null ? null
                : versionView(current, material.currentVersion()));
        return detail;
    }

    private Map<String, Object> pageOf(List<Material> filtered, Map<String, List<String>> links,
                                       Map<String, MaterialCategory> categories, int page, int size) {
        int safePage = Math.max(1, page);
        int safeSize = Math.max(1, Math.min(100, size));
        int from = Math.min((safePage - 1) * safeSize, filtered.size());
        int to = Math.min(from + safeSize, filtered.size());
        List<Map<String, Object>> records = filtered.subList(from, to).stream()
                .map(material -> summary(material, orderedCategoryIds(material.id(), links, categories), categories))
                .toList();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("records", records);
        result.put("total", filtered.size());
        result.put("page", safePage);
        result.put("size", safeSize);
        return result;
    }

    private Map<String, Object> summary(Material material, List<String> categoryIds,
                                        Map<String, MaterialCategory> categories) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", material.id());
        map.put("name", material.name());
        map.put("ext", material.ext());
        map.put("type", material.type().name());
        map.put("typeLabel", MaterialType.labelOf(material.type()));
        List<Map<String, Object>> categoryList = new ArrayList<>();
        for (String categoryId : categoryIds) {
            MaterialCategory category = categories.get(categoryId);
            if (category == null) continue;
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", category.id());
            item.put("name", category.name());
            categoryList.add(item);
        }
        map.put("categories", categoryList);
        map.put("categoryIds", categoryIds);
        map.put("ownerId", material.ownerId());
        map.put("ownerName", material.ownerName());
        map.put("visibility", material.visibility() == null
                ? Material.VISIBILITY_PRIVATE : material.visibility());
        map.put("deptIds", material.deptIds() == null ? List.of() : material.deptIds());
        map.put("deptNames", material.deptNames() == null ? List.of() : material.deptNames());
        map.put("currentVersion", material.currentVersion());
        map.put("size", material.mainFilePresent() ? material.size() : compositeSize(material.id()));
        map.put("contentType", material.contentType());
        map.put("status", material.status());
        map.put("itemCount", material.itemCount());
        map.put("mainFilePresent", material.mainFilePresent());
        map.put("previewItemId", material.previewItemId() == null ? "" : material.previewItemId());
        map.put("createdAt", material.createdAt());
        map.put("updatedAt", material.updatedAt());
        return map;
    }

    /** 组合物料体积：所有子物料当前版本文件大小之和。 */
    private long compositeSize(String materialId) {
        long total = 0;
        for (MaterialItem item : store.listItemsByMaterial(materialId)) {
            MaterialItemVersion version = store.findItemVersion(item.id(), item.currentVersion());
            if (version != null) total += version.size();
        }
        return total;
    }

    /** 将组合物料的全部子物料当前版本打包为 ZIP，返回生成在临时导出目录中的文件路径。 */
    Path exportItemsZip(Material material) {
        List<MaterialItem> items = store.listItemsByMaterial(material.id());
        if (items.isEmpty()) throw new IllegalStateException("组合物料还没有子物料");
        Path zip = files.newExportPath(material.id());
        Set<String> usedNames = new HashSet<>();
        int added = 0;
        try {
            try (OutputStream output = Files.newOutputStream(zip);
                 ZipOutputStream zipOut = new ZipOutputStream(output)) {
                for (MaterialItem item : items) {
                    MaterialItemVersion version = store.findItemVersion(item.id(), item.currentVersion());
                    if (version == null || !files.exists(version.objectKey())) continue;
                    String ext = version.ext() != null && !version.ext().isBlank() ? version.ext() : item.ext();
                    String base = item.name() == null ? "" : item.name().replaceAll("[\\\\/:*?\"<>|]", "_").trim();
                    if (base.isEmpty()) base = "file";
                    if (ext != null && !ext.isBlank()
                            && !base.toLowerCase(Locale.ROOT).endsWith("." + ext.toLowerCase(Locale.ROOT))) {
                        base = base + "." + ext;
                    }
                    String entryName = uniqueEntryName(base, usedNames);
                    zipOut.putNextEntry(new ZipEntry(entryName));
                    Files.copy(files.pathOf(version.objectKey()), zipOut);
                    zipOut.closeEntry();
                    added++;
                }
            }
            if (added == 0) {
                Files.deleteIfExists(zip);
                throw new NotFoundException("子物料文件缺失，无法打包下载");
            }
            return zip;
        } catch (NotFoundException e) {
            throw e;
        } catch (IOException e) {
            try {
                Files.deleteIfExists(zip);
            } catch (IOException ignored) {
            }
            throw new IllegalStateException("打包下载失败：" + e.getMessage(), e);
        }
    }

    private static String uniqueEntryName(String base, Set<String> used) {
        if (used.add(base)) return base;
        int dot = base.lastIndexOf('.');
        String stem = dot > 0 ? base.substring(0, dot) : base;
        String suffix = dot > 0 ? base.substring(dot) : "";
        for (int index = 2; ; index++) {
            String candidate = stem + " (" + index + ")" + suffix;
            if (used.add(candidate)) return candidate;
        }
    }

    Map<String, Object> versionView(MaterialVersion version, int currentVersion) {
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

    private Map<String, MaterialCategory> categoryMap() {
        Map<String, MaterialCategory> map = new LinkedHashMap<>();
        for (MaterialCategory category : store.listCategories()) map.put(category.id(), category);
        return map;
    }

    private static List<String> orderedCategoryIds(String materialId, Map<String, List<String>> links,
                                                   Map<String, MaterialCategory> categories) {
        List<String> ids = links.getOrDefault(materialId, List.of());
        if (ids.isEmpty()) return List.of();
        List<String> order = new ArrayList<>(categories.keySet());
        return ids.stream()
                .filter(categories::containsKey)
                .sorted(Comparator.comparingInt(order::indexOf))
                .toList();
    }

    private static boolean matchesKeyword(Material material, Map<String, List<String>> links,
                                          Map<String, MaterialCategory> categories, String keyword) {
        String lowered = keyword.toLowerCase(Locale.ROOT);
        if (material.name().toLowerCase(Locale.ROOT).contains(lowered)) return true;
        for (String categoryId : links.getOrDefault(material.id(), List.of())) {
            MaterialCategory category = categories.get(categoryId);
            if (category != null && category.name().toLowerCase(Locale.ROOT).contains(lowered)) return true;
        }
        return false;
    }

    // ---------- 管理端批量操作 ----------

    Map<String, Object> batchCategories(Actor actor, List<String> rawIds, List<String> categoryIds, String mode) {
        boolean append = "APPEND".equalsIgnoreCase(mode == null ? "" : mode.trim());
        List<String> normalized = normalizeCategoryIds(actor, categoryIds);
        List<String> ids = normalizeBatchIds(rawIds);
        int succeeded = 0;
        List<Map<String, Object>> failures = new ArrayList<>();
        for (String id : ids) {
            String name = "";
            try {
                Material material = requireAny(id);
                name = material.name();
                List<String> current = store.categoryIdsOf(material.id());
                List<String> next;
                if (append) {
                    LinkedHashSet<String> merged = new LinkedHashSet<>(current);
                    for (String categoryId : normalized) merged.add(categoryId);
                    if (merged.size() > MAX_CATEGORIES) {
                        throw new IllegalArgumentException("追加后分类超过 " + MAX_CATEGORIES + " 个上限");
                    }
                    next = new ArrayList<>(merged);
                } else {
                    next = normalized;
                }
                store.saveCategoryLinks(material.id(), next);
                store.saveMaterial(material.withMeta(material.name(), System.currentTimeMillis()));
                succeeded++;
            } catch (RuntimeException e) {
                Map<String, Object> failure = new LinkedHashMap<>();
                failure.put("id", id);
                failure.put("name", name);
                failure.put("message", e.getMessage() == null || e.getMessage().isBlank() ? "操作失败" : e.getMessage());
                failures.add(failure);
            }
        }
        return batchResult(ids.size(), succeeded, failures);
    }

    Map<String, Object> batchStatus(List<String> rawIds, String status) {
        String normalized = status == null ? "" : status.trim().toUpperCase(Locale.ROOT);
        if (!Material.STATUS_ACTIVE.equals(normalized) && !Material.STATUS_ARCHIVED.equals(normalized)) {
            throw new IllegalArgumentException("状态仅支持 ACTIVE / ARCHIVED");
        }
        List<String> ids = normalizeBatchIds(rawIds);
        int succeeded = 0;
        List<Map<String, Object>> failures = new ArrayList<>();
        for (String id : ids) {
            String name = "";
            try {
                Material material = requireAny(id);
                name = material.name();
                store.saveMaterial(material.withStatus(normalized, System.currentTimeMillis()));
                succeeded++;
            } catch (RuntimeException e) {
                Map<String, Object> failure = new LinkedHashMap<>();
                failure.put("id", id);
                failure.put("name", name);
                failure.put("message", e.getMessage() == null ? "操作失败" : e.getMessage());
                failures.add(failure);
            }
        }
        return batchResult(ids.size(), succeeded, failures);
    }

    Map<String, Object> batchDelete(List<String> rawIds) {
        List<String> ids = normalizeBatchIds(rawIds);
        int succeeded = 0;
        List<Map<String, Object>> failures = new ArrayList<>();
        for (String id : ids) {
            String name = "";
            try {
                Material material = requireAny(id);
                name = material.name();
                deleteCascade(material);
                succeeded++;
            } catch (RuntimeException e) {
                Map<String, Object> failure = new LinkedHashMap<>();
                failure.put("id", id);
                failure.put("name", name);
                failure.put("message", e.getMessage() == null ? "操作失败" : e.getMessage());
                failures.add(failure);
            }
        }
        return batchResult(ids.size(), succeeded, failures);
    }

    private static Map<String, Object> batchResult(int total, int succeeded, List<Map<String, Object>> failures) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", total);
        result.put("succeeded", succeeded);
        result.put("failures", failures);
        return result;
    }

    private static List<String> normalizeBatchIds(List<String> rawIds) {
        if (rawIds == null || rawIds.isEmpty()) throw new IllegalArgumentException("请选择要操作的物料");
        List<String> ids = rawIds.stream().filter(id -> id != null && !id.isBlank())
                .map(String::trim).distinct().toList();
        if (ids.isEmpty()) throw new IllegalArgumentException("请选择要操作的物料");
        if (ids.size() > MAX_BATCH) throw new IllegalArgumentException("单次最多操作 " + MAX_BATCH + " 条");
        return ids;
    }

    // ---------- 工具 ----------

    static String displayName(String name, String filename) {
        if (name != null && !name.isBlank()) return name.trim();
        int dot = filename.lastIndexOf('.');
        return dot > 0 ? filename.substring(0, dot) : filename;
    }

    static String normalizeNote(String note) {
        if (note == null || note.isBlank()) return null;
        String trimmed = note.trim();
        if (trimmed.length() > MAX_NOTE_LENGTH) {
            throw new IllegalArgumentException("版本备注不能超过 " + MAX_NOTE_LENGTH + " 字");
        }
        return trimmed;
    }

    static String chooseContentType(String provided, String ext) {
        if (provided != null && !provided.isBlank()
                && !provided.toLowerCase(Locale.ROOT).startsWith("application/octet-stream")) {
            return provided;
        }
        return MaterialType.mimeOf(ext);
    }

    static String contentTypeOf(String stored, String ext) {
        if (stored != null && !stored.isBlank()) return stored;
        return MaterialType.mimeOf(ext);
    }

    private void checkName(String name) {
        if (name == null || name.isBlank()) throw new IllegalArgumentException("物料名称不能为空");
        if (name.length() > MAX_NAME_LENGTH) throw new IllegalArgumentException("名称不能超过 " + MAX_NAME_LENGTH + " 字");
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static String raw(String value) {
        return value == null ? "" : value.trim();
    }

    private Object lockOf(String materialId) {
        return locks.computeIfAbsent(materialId, key -> new Object());
    }
}
