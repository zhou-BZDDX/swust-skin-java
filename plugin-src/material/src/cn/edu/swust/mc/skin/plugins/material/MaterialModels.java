package cn.edu.swust.mc.skin.plugins.material;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** 物料领域的值对象定义。 */
public final class MaterialModels {
    private MaterialModels() {
    }

    public record Material(
            String id,
            String name,
            String ext,
            MaterialType type,
            String ownerId,
            String ownerName,
            String visibility,
            List<String> deptIds,
            List<String> deptNames,
            int currentVersion,
            long size,
            String contentType,
            String status,
            int itemCount,
            String previewItemId,
            long createdAt,
            long updatedAt
    ) {
        public static final String STATUS_ACTIVE = "ACTIVE";
        public static final String STATUS_ARCHIVED = "ARCHIVED";
        public static final String VISIBILITY_PRIVATE = "PRIVATE";
        public static final String VISIBILITY_DEPT = "DEPT";
        public static final String VISIBILITY_PUBLIC = "PUBLIC";

        public boolean mainFilePresent() {
            return currentVersion >= 1;
        }

        public Material withMeta(String newName, long now) {
            return new Material(id, newName, ext, type, ownerId, ownerName, visibility, deptIds, deptNames,
                    currentVersion, size, contentType, status, itemCount, previewItemId, createdAt, now);
        }

        public Material withVisibility(String newVisibility, List<String> newDeptIds, List<String> newDeptNames, long now) {
            return new Material(id, name, ext, type, ownerId, ownerName, newVisibility, newDeptIds, newDeptNames,
                    currentVersion, size, contentType, status, itemCount, previewItemId, createdAt, now);
        }

        public Material withCurrentVersion(MaterialVersion version, long now) {
            String nextExt = version.ext() != null ? version.ext() : ext;
            return new Material(id, name, nextExt, MaterialType.fromExt(nextExt), ownerId, ownerName, visibility,
                    deptIds, deptNames, version.version(), version.size(), version.contentType(), status,
                    itemCount, previewItemId, createdAt, now);
        }

        public Material withStatus(String newStatus, long now) {
            return new Material(id, name, ext, type, ownerId, ownerName, visibility, deptIds, deptNames,
                    currentVersion, size, contentType, newStatus, itemCount, previewItemId, createdAt, now);
        }

        public Material withItemCount(int newItemCount, long now) {
            return new Material(id, name, ext, type, ownerId, ownerName, visibility, deptIds, deptNames,
                    currentVersion, size, contentType, status, Math.max(0, newItemCount), previewItemId, createdAt, now);
        }

        public Material withPreviewItem(String newPreviewItemId, long now) {
            return new Material(id, name, ext, type, ownerId, ownerName, visibility, deptIds, deptNames,
                    currentVersion, size, contentType, status, itemCount, newPreviewItemId, createdAt, now);
        }
    }

    public record MaterialVersion(
            String id,
            String materialId,
            int version,
            String objectKey,
            String originalName,
            String ext,
            long size,
            String contentType,
            String note,
            String uploaderId,
            String uploaderName,
            long createdAt,
            String coverObjectKey
    ) {
        public static String idOf(String materialId, int version) {
            return materialId + "#" + String.format("%06d", version);
        }

        public MaterialVersion withCoverObjectKey(String newCover) {
            return new MaterialVersion(id, materialId, version, objectKey, originalName, ext, size,
                    contentType, note, uploaderId, uploaderName, createdAt, newCover);
        }
    }

    public record MaterialItem(
            String id,
            String materialId,
            String name,
            int sort,
            String ext,
            MaterialType type,
            long size,
            String contentType,
            int currentVersion,
            long createdAt,
            long updatedAt
    ) {
        public static String idOf(String materialId, int sort) {
            return materialId + "#i" + String.format("%04d", sort);
        }

        public MaterialItem withName(String newName, long now) {
            return new MaterialItem(id, materialId, newName, sort, ext, type, size, contentType,
                    currentVersion, createdAt, now);
        }

        public MaterialItem withCurrentVersion(MaterialItemVersion version, long now) {
            String nextExt = version.ext() != null ? version.ext() : ext;
            return new MaterialItem(id, materialId, name, sort, nextExt, MaterialType.fromExt(nextExt),
                    version.size(), version.contentType(), version.version(), createdAt, now);
        }
    }

    public record MaterialItemVersion(
            String id,
            String itemId,
            String materialId,
            int version,
            String objectKey,
            String originalName,
            String ext,
            long size,
            String contentType,
            String note,
            String uploaderId,
            String uploaderName,
            long createdAt,
            String coverObjectKey
    ) {
        public static String idOf(String itemId, int version) {
            return itemId + "#" + String.format("%06d", version);
        }

        public MaterialItemVersion withCoverObjectKey(String newCover) {
            return new MaterialItemVersion(id, itemId, materialId, version, objectKey, originalName, ext, size,
                    contentType, note, uploaderId, uploaderName, createdAt, newCover);
        }
    }

    /**
     * 分类条目，支持分类级可见范围：
     * PUBLIC 所有登录用户可见；DEPT 仅所选部门成员可见；PRIVATE 仅管理员可见。
     * 物料归属了受限分类时，非属主同时需要满足分类可见范围才能查看该物料。
     */
    public record MaterialCategory(String id, String name, String visibility, List<String> deptIds,
                                   List<String> deptNames, long createdAt) {
        public static final String VISIBILITY_PUBLIC = "PUBLIC";
        public static final String VISIBILITY_DEPT = "DEPT";
        public static final String VISIBILITY_PRIVATE = "PRIVATE";
    }

    public record MaterialShare(String token, String materialId, String itemId, String createdById,
                                String createdByName, String note, long expiresAt, long createdAt) {
        public boolean expired(long now) {
            return expiresAt > 0 && now >= expiresAt;
        }

        public boolean forItem() {
            return itemId != null && !itemId.isBlank();
        }
    }

    /** 操作者快照：用户端写操作与可见性校验使用。 */
    public record Actor(String id, String name, Set<String> deptIds, Map<String, String> deptNames, boolean admin) {
        public Actor {
            deptIds = deptIds == null ? Set.of() : Set.copyOf(deptIds);
            deptNames = deptNames == null ? Map.of() : Map.copyOf(deptNames);
        }
    }
}
