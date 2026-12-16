package cn.edu.swust.mc.skin.plugins.material;

import cn.edu.swust.mc.skin.Json;
import cn.edu.swust.mc.skin.plugin.PluginContext;
import cn.edu.swust.mc.skin.plugins.material.MaterialModels.Material;
import cn.edu.swust.mc.skin.plugins.material.MaterialModels.MaterialCategory;
import cn.edu.swust.mc.skin.plugins.material.MaterialModels.MaterialItem;
import cn.edu.swust.mc.skin.plugins.material.MaterialModels.MaterialItemVersion;
import cn.edu.swust.mc.skin.plugins.material.MaterialModels.MaterialShare;
import cn.edu.swust.mc.skin.plugins.material.MaterialModels.MaterialVersion;
import com.fasterxml.jackson.core.type.TypeReference;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 插件私有 SQLite 存储：物料、版本、子物料、子物料版本、分类（含物料关联表）与分享。 */
final class MaterialStore implements AutoCloseable {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static long lastInverted = -1;
    private static int lastSuffix;

    private final Connection db;

    MaterialStore(PluginContext context) throws Exception {
        Path dir = context.dataDir();
        Files.createDirectories(dir);
        Class.forName("org.sqlite.JDBC");
        db = DriverManager.getConnection("jdbc:sqlite:" + dir.resolve("material.db").toAbsolutePath());
        init();
    }

    private void init() throws SQLException {
        try (var statement = db.createStatement()) {
            statement.execute("PRAGMA journal_mode = WAL");
            statement.execute("PRAGMA busy_timeout = 5000");
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS materials (
                      id TEXT PRIMARY KEY,
                      name TEXT NOT NULL,
                      ext TEXT NOT NULL DEFAULT '',
                      type TEXT NOT NULL DEFAULT 'OTHER',
                      owner_id TEXT NOT NULL,
                      owner_name TEXT NOT NULL DEFAULT '',
                      visibility TEXT NOT NULL DEFAULT 'PRIVATE',
                      dept_ids TEXT NOT NULL DEFAULT '[]',
                      dept_names TEXT NOT NULL DEFAULT '[]',
                      current_version INTEGER NOT NULL DEFAULT 0,
                      size INTEGER NOT NULL DEFAULT 0,
                      content_type TEXT NOT NULL DEFAULT '',
                      status TEXT NOT NULL DEFAULT 'ACTIVE',
                      item_count INTEGER NOT NULL DEFAULT 0,
                      preview_item_id TEXT,
                      created_at INTEGER NOT NULL,
                      updated_at INTEGER NOT NULL
                    )
                    """);
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS material_versions (
                      id TEXT PRIMARY KEY,
                      material_id TEXT NOT NULL,
                      version INTEGER NOT NULL,
                      object_key TEXT NOT NULL,
                      original_name TEXT,
                      ext TEXT,
                      size INTEGER NOT NULL DEFAULT 0,
                      content_type TEXT NOT NULL DEFAULT '',
                      note TEXT,
                      uploader_id TEXT,
                      uploader_name TEXT,
                      created_at INTEGER NOT NULL,
                      cover_object_key TEXT
                    )
                    """);
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS material_items (
                      id TEXT PRIMARY KEY,
                      material_id TEXT NOT NULL,
                      name TEXT NOT NULL,
                      sort INTEGER NOT NULL DEFAULT 0,
                      ext TEXT NOT NULL DEFAULT '',
                      type TEXT NOT NULL DEFAULT 'OTHER',
                      size INTEGER NOT NULL DEFAULT 0,
                      content_type TEXT NOT NULL DEFAULT '',
                      current_version INTEGER NOT NULL DEFAULT 1,
                      created_at INTEGER NOT NULL,
                      updated_at INTEGER NOT NULL
                    )
                    """);
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS material_item_versions (
                      id TEXT PRIMARY KEY,
                      item_id TEXT NOT NULL,
                      material_id TEXT NOT NULL,
                      version INTEGER NOT NULL,
                      object_key TEXT NOT NULL,
                      original_name TEXT,
                      ext TEXT,
                      size INTEGER NOT NULL DEFAULT 0,
                      content_type TEXT NOT NULL DEFAULT '',
                      note TEXT,
                      uploader_id TEXT,
                      uploader_name TEXT,
                      created_at INTEGER NOT NULL,
                      cover_object_key TEXT
                    )
                    """);
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS material_categories (
                      id TEXT PRIMARY KEY,
                      name TEXT NOT NULL,
                      sort INTEGER NOT NULL DEFAULT 0,
                      created_at INTEGER NOT NULL,
                      visibility TEXT NOT NULL DEFAULT 'PUBLIC',
                      dept_ids TEXT NOT NULL DEFAULT '[]',
                      dept_names TEXT NOT NULL DEFAULT '[]'
                    )
                    """);
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS material_category_links (
                      material_id TEXT NOT NULL,
                      category_id TEXT NOT NULL,
                      PRIMARY KEY (material_id, category_id)
                    )
                    """);
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS material_shares (
                      token TEXT PRIMARY KEY,
                      material_id TEXT NOT NULL,
                      item_id TEXT,
                      created_by_id TEXT,
                      created_by_name TEXT,
                      note TEXT,
                      expires_at INTEGER NOT NULL DEFAULT 0,
                      created_at INTEGER NOT NULL
                    )
                    """);
            migrateCategoryVisibility(statement);
            migrateShareItemId(statement);
            statement.execute("CREATE INDEX IF NOT EXISTS idx_mv_material ON material_versions(material_id)");
            statement.execute("CREATE INDEX IF NOT EXISTS idx_mi_material ON material_items(material_id)");
            statement.execute("CREATE INDEX IF NOT EXISTS idx_miv_item ON material_item_versions(item_id)");
            statement.execute("CREATE INDEX IF NOT EXISTS idx_miv_material ON material_item_versions(material_id)");
            statement.execute("CREATE INDEX IF NOT EXISTS idx_mcl_material ON material_category_links(material_id)");
            statement.execute("CREATE INDEX IF NOT EXISTS idx_mcl_category ON material_category_links(category_id)");
            statement.execute("CREATE INDEX IF NOT EXISTS idx_ms_material ON material_shares(material_id)");
        }
    }

    /** 旧库升级：补齐分类级可见范围字段。 */
    private void migrateCategoryVisibility(java.sql.Statement statement) throws SQLException {
        java.util.Set<String> columns = new java.util.HashSet<>();
        try (ResultSet info = statement.executeQuery("PRAGMA table_info(material_categories)")) {
            while (info.next()) columns.add(info.getString("name"));
        }
        if (!columns.contains("visibility")) {
            statement.execute("ALTER TABLE material_categories ADD COLUMN visibility TEXT NOT NULL DEFAULT 'PUBLIC'");
        }
        if (!columns.contains("dept_ids")) {
            statement.execute("ALTER TABLE material_categories ADD COLUMN dept_ids TEXT NOT NULL DEFAULT '[]'");
        }
        if (!columns.contains("dept_names")) {
            statement.execute("ALTER TABLE material_categories ADD COLUMN dept_names TEXT NOT NULL DEFAULT '[]'");
        }
    }

    /** 旧库升级：分享记录补齐子物料字段。 */
    private void migrateShareItemId(java.sql.Statement statement) throws SQLException {
        boolean hasItemId = false;
        try (ResultSet info = statement.executeQuery("PRAGMA table_info(material_shares)")) {
            while (info.next()) {
                if ("item_id".equals(info.getString("name"))) {
                    hasItemId = true;
                    break;
                }
            }
        }
        if (!hasItemId) {
            statement.execute("ALTER TABLE material_shares ADD COLUMN item_id TEXT");
        }
    }

    /** 倒置毫秒时间戳 + 8 位随机 hex，字典序升序即最新在前。 */
    static synchronized String newId() {
        long maxMillis = 9_999_999_999_999L;
        long inverted = maxMillis - System.currentTimeMillis();
        if (inverted != lastInverted) {
            lastInverted = inverted;
            lastSuffix = 4096 + RANDOM.nextInt(Integer.MAX_VALUE - 4096);
        } else {
            lastSuffix--;
        }
        return String.format("%013d-%08x", inverted, lastSuffix);
    }

    // ---------- 物料 ----------

    synchronized void saveMaterial(Material material) {
        try (PreparedStatement ps = db.prepareStatement("""
                INSERT OR REPLACE INTO materials
                (id, name, ext, type, owner_id, owner_name, visibility, dept_ids, dept_names,
                 current_version, size, content_type, status, item_count, preview_item_id, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
            ps.setString(1, material.id());
            ps.setString(2, material.name());
            ps.setString(3, safe(material.ext()));
            ps.setString(4, material.type().name());
            ps.setString(5, material.ownerId());
            ps.setString(6, safe(material.ownerName()));
            ps.setString(7, safe(material.visibility()));
            ps.setString(8, Json.stringify(material.deptIds() == null ? List.of() : material.deptIds()));
            ps.setString(9, Json.stringify(material.deptNames() == null ? List.of() : material.deptNames()));
            ps.setInt(10, material.currentVersion());
            ps.setLong(11, material.size());
            ps.setString(12, safe(material.contentType()));
            ps.setString(13, material.status());
            ps.setInt(14, material.itemCount());
            ps.setString(15, material.previewItemId());
            ps.setLong(16, material.createdAt());
            ps.setLong(17, material.updatedAt());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("物料保存失败：" + e.getMessage(), e);
        }
    }

    synchronized void saveCategoryLinks(String materialId, List<String> categoryIds) {
        try {
            try (PreparedStatement delete = db.prepareStatement("DELETE FROM material_category_links WHERE material_id = ?")) {
                delete.setString(1, materialId);
                delete.executeUpdate();
            }
            if (categoryIds == null || categoryIds.isEmpty()) return;
            try (PreparedStatement insert = db.prepareStatement(
                    "INSERT OR IGNORE INTO material_category_links (material_id, category_id) VALUES (?, ?)")) {
                for (String categoryId : categoryIds) {
                    insert.setString(1, materialId);
                    insert.setString(2, categoryId);
                    insert.addBatch();
                }
                insert.executeBatch();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("物料分类保存失败：" + e.getMessage(), e);
        }
    }

    synchronized List<String> categoryIdsOf(String materialId) {
        List<String> ids = new ArrayList<>();
        try (PreparedStatement ps = db.prepareStatement(
                "SELECT category_id FROM material_category_links WHERE material_id = ?")) {
            ps.setString(1, materialId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) ids.add(rs.getString(1));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("读取物料分类失败：" + e.getMessage(), e);
        }
        // 按分类表顺序稳定输出
        List<String> order = listCategories().stream().map(MaterialCategory::id).toList();
        ids.sort(Comparator.comparingInt(id -> {
            int index = order.indexOf(id);
            return index < 0 ? Integer.MAX_VALUE : index;
        }));
        return ids;
    }

    synchronized Map<String, List<String>> allCategoryLinks() {
        Map<String, List<String>> links = new LinkedHashMap<>();
        try (PreparedStatement ps = db.prepareStatement("SELECT material_id, category_id FROM material_category_links");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                links.computeIfAbsent(rs.getString(1), key -> new ArrayList<>()).add(rs.getString(2));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("读取物料分类失败：" + e.getMessage(), e);
        }
        return links;
    }

    synchronized Material findMaterial(String id) {
        if (id == null || id.isBlank()) return null;
        try (PreparedStatement ps = db.prepareStatement("SELECT * FROM materials WHERE id = ?")) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? materialFromRow(rs) : null;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("读取物料失败：" + e.getMessage(), e);
        }
    }

    synchronized List<Material> listMaterials() {
        List<Material> list = new ArrayList<>();
        try (PreparedStatement ps = db.prepareStatement("SELECT * FROM materials ORDER BY id ASC");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) list.add(materialFromRow(rs));
        } catch (SQLException e) {
            throw new IllegalStateException("读取物料列表失败：" + e.getMessage(), e);
        }
        return list;
    }

    synchronized void deleteMaterial(String id) {
        try (PreparedStatement ps = db.prepareStatement("DELETE FROM materials WHERE id = ?")) {
            ps.setString(1, id);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("删除物料失败：" + e.getMessage(), e);
        }
        try (PreparedStatement ps = db.prepareStatement("DELETE FROM material_category_links WHERE material_id = ?")) {
            ps.setString(1, id);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("删除物料分类关联失败：" + e.getMessage(), e);
        }
    }

    private static Material materialFromRow(ResultSet rs) throws SQLException {
        return new Material(
                rs.getString("id"),
                rs.getString("name"),
                safe(rs.getString("ext")),
                parseType(rs.getString("type")),
                rs.getString("owner_id"),
                rs.getString("owner_name"),
                rs.getString("visibility"),
                parseStringList(rs.getString("dept_ids")),
                parseStringList(rs.getString("dept_names")),
                rs.getInt("current_version"),
                rs.getLong("size"),
                rs.getString("content_type"),
                rs.getString("status"),
                rs.getInt("item_count"),
                rs.getString("preview_item_id"),
                rs.getLong("created_at"),
                rs.getLong("updated_at"));
    }

    // ---------- 物料版本 ----------

    synchronized void saveVersion(MaterialVersion version) {
        try (PreparedStatement ps = db.prepareStatement("""
                INSERT OR REPLACE INTO material_versions
                (id, material_id, version, object_key, original_name, ext, size, content_type,
                 note, uploader_id, uploader_name, created_at, cover_object_key)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
            ps.setString(1, version.id());
            ps.setString(2, version.materialId());
            ps.setInt(3, version.version());
            ps.setString(4, version.objectKey());
            ps.setString(5, version.originalName());
            ps.setString(6, version.ext());
            ps.setLong(7, version.size());
            ps.setString(8, safe(version.contentType()));
            ps.setString(9, version.note());
            ps.setString(10, version.uploaderId());
            ps.setString(11, version.uploaderName());
            ps.setLong(12, version.createdAt());
            ps.setString(13, version.coverObjectKey());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("版本保存失败：" + e.getMessage(), e);
        }
    }

    synchronized MaterialVersion findVersion(String materialId, int version) {
        try (PreparedStatement ps = db.prepareStatement(
                "SELECT * FROM material_versions WHERE material_id = ? AND version = ?")) {
            ps.setString(1, materialId);
            ps.setInt(2, version);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? versionFromRow(rs) : null;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("读取版本失败：" + e.getMessage(), e);
        }
    }

    synchronized List<MaterialVersion> listVersionsByMaterial(String materialId) {
        List<MaterialVersion> list = new ArrayList<>();
        try (PreparedStatement ps = db.prepareStatement(
                "SELECT * FROM material_versions WHERE material_id = ? ORDER BY version DESC")) {
            ps.setString(1, materialId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(versionFromRow(rs));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("读取版本列表失败：" + e.getMessage(), e);
        }
        return list;
    }

    synchronized void deleteVersion(String id) {
        try (PreparedStatement ps = db.prepareStatement("DELETE FROM material_versions WHERE id = ?")) {
            ps.setString(1, id);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("删除版本失败：" + e.getMessage(), e);
        }
    }

    private static MaterialVersion versionFromRow(ResultSet rs) throws SQLException {
        return new MaterialVersion(
                rs.getString("id"),
                rs.getString("material_id"),
                rs.getInt("version"),
                rs.getString("object_key"),
                rs.getString("original_name"),
                rs.getString("ext"),
                rs.getLong("size"),
                rs.getString("content_type"),
                rs.getString("note"),
                rs.getString("uploader_id"),
                rs.getString("uploader_name"),
                rs.getLong("created_at"),
                rs.getString("cover_object_key"));
    }

    // ---------- 子物料 ----------

    synchronized void saveItem(MaterialItem item) {
        try (PreparedStatement ps = db.prepareStatement("""
                INSERT OR REPLACE INTO material_items
                (id, material_id, name, sort, ext, type, size, content_type, current_version, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
            ps.setString(1, item.id());
            ps.setString(2, item.materialId());
            ps.setString(3, item.name());
            ps.setInt(4, item.sort());
            ps.setString(5, safe(item.ext()));
            ps.setString(6, item.type().name());
            ps.setLong(7, item.size());
            ps.setString(8, safe(item.contentType()));
            ps.setInt(9, item.currentVersion());
            ps.setLong(10, item.createdAt());
            ps.setLong(11, item.updatedAt());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("子物料保存失败：" + e.getMessage(), e);
        }
    }

    synchronized MaterialItem findItem(String id) {
        if (id == null || id.isBlank()) return null;
        try (PreparedStatement ps = db.prepareStatement("SELECT * FROM material_items WHERE id = ?")) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? itemFromRow(rs) : null;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("读取子物料失败：" + e.getMessage(), e);
        }
    }

    synchronized List<MaterialItem> listItemsByMaterial(String materialId) {
        List<MaterialItem> list = new ArrayList<>();
        try (PreparedStatement ps = db.prepareStatement(
                "SELECT * FROM material_items WHERE material_id = ? ORDER BY sort ASC, id ASC")) {
            ps.setString(1, materialId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(itemFromRow(rs));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("读取子物料列表失败：" + e.getMessage(), e);
        }
        return list;
    }

    synchronized void deleteItem(String id) {
        try (PreparedStatement ps = db.prepareStatement("DELETE FROM material_items WHERE id = ?")) {
            ps.setString(1, id);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("删除子物料失败：" + e.getMessage(), e);
        }
    }

    private static MaterialItem itemFromRow(ResultSet rs) throws SQLException {
        return new MaterialItem(
                rs.getString("id"),
                rs.getString("material_id"),
                rs.getString("name"),
                rs.getInt("sort"),
                safe(rs.getString("ext")),
                parseType(rs.getString("type")),
                rs.getLong("size"),
                rs.getString("content_type"),
                rs.getInt("current_version"),
                rs.getLong("created_at"),
                rs.getLong("updated_at"));
    }

    // ---------- 子物料版本 ----------

    synchronized void saveItemVersion(MaterialItemVersion version) {
        try (PreparedStatement ps = db.prepareStatement("""
                INSERT OR REPLACE INTO material_item_versions
                (id, item_id, material_id, version, object_key, original_name, ext, size, content_type,
                 note, uploader_id, uploader_name, created_at, cover_object_key)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
            ps.setString(1, version.id());
            ps.setString(2, version.itemId());
            ps.setString(3, version.materialId());
            ps.setInt(4, version.version());
            ps.setString(5, version.objectKey());
            ps.setString(6, version.originalName());
            ps.setString(7, version.ext());
            ps.setLong(8, version.size());
            ps.setString(9, safe(version.contentType()));
            ps.setString(10, version.note());
            ps.setString(11, version.uploaderId());
            ps.setString(12, version.uploaderName());
            ps.setLong(13, version.createdAt());
            ps.setString(14, version.coverObjectKey());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("子物料版本保存失败：" + e.getMessage(), e);
        }
    }

    synchronized MaterialItemVersion findItemVersion(String itemId, int version) {
        try (PreparedStatement ps = db.prepareStatement(
                "SELECT * FROM material_item_versions WHERE item_id = ? AND version = ?")) {
            ps.setString(1, itemId);
            ps.setInt(2, version);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? itemVersionFromRow(rs) : null;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("读取子物料版本失败：" + e.getMessage(), e);
        }
    }

    synchronized List<MaterialItemVersion> listItemVersionsByItem(String itemId) {
        List<MaterialItemVersion> list = new ArrayList<>();
        try (PreparedStatement ps = db.prepareStatement(
                "SELECT * FROM material_item_versions WHERE item_id = ? ORDER BY version DESC")) {
            ps.setString(1, itemId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(itemVersionFromRow(rs));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("读取子物料版本列表失败：" + e.getMessage(), e);
        }
        return list;
    }

    synchronized List<MaterialItemVersion> listItemVersionsByMaterial(String materialId) {
        List<MaterialItemVersion> list = new ArrayList<>();
        try (PreparedStatement ps = db.prepareStatement(
                "SELECT * FROM material_item_versions WHERE material_id = ?")) {
            ps.setString(1, materialId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(itemVersionFromRow(rs));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("读取子物料版本列表失败：" + e.getMessage(), e);
        }
        return list;
    }

    synchronized void deleteItemVersion(String id) {
        try (PreparedStatement ps = db.prepareStatement("DELETE FROM material_item_versions WHERE id = ?")) {
            ps.setString(1, id);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("删除子物料版本失败：" + e.getMessage(), e);
        }
    }

    private static MaterialItemVersion itemVersionFromRow(ResultSet rs) throws SQLException {
        return new MaterialItemVersion(
                rs.getString("id"),
                rs.getString("item_id"),
                rs.getString("material_id"),
                rs.getInt("version"),
                rs.getString("object_key"),
                rs.getString("original_name"),
                rs.getString("ext"),
                rs.getLong("size"),
                rs.getString("content_type"),
                rs.getString("note"),
                rs.getString("uploader_id"),
                rs.getString("uploader_name"),
                rs.getLong("created_at"),
                rs.getString("cover_object_key"));
    }

    // ---------- 分类 ----------

    synchronized void saveCategory(MaterialCategory category) {
        try (PreparedStatement ps = db.prepareStatement("""
                INSERT OR REPLACE INTO material_categories
                (id, name, sort, created_at, visibility, dept_ids, dept_names)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """)) {
            ps.setString(1, category.id());
            ps.setString(2, category.name());
            ps.setInt(3, 0);
            ps.setLong(4, category.createdAt());
            ps.setString(5, category.visibility() == null ? MaterialCategory.VISIBILITY_PUBLIC : category.visibility());
            ps.setString(6, Json.stringify(category.deptIds() == null ? List.of() : category.deptIds()));
            ps.setString(7, Json.stringify(category.deptNames() == null ? List.of() : category.deptNames()));
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("分类保存失败：" + e.getMessage(), e);
        }
    }

    synchronized MaterialCategory findCategory(String id) {
        if (id == null || id.isBlank()) return null;
        try (PreparedStatement ps = db.prepareStatement("SELECT * FROM material_categories WHERE id = ?")) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? categoryFromRow(rs) : null;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("读取分类失败：" + e.getMessage(), e);
        }
    }

    synchronized List<MaterialCategory> listCategories() {
        List<MaterialCategory> list = new ArrayList<>();
        try (PreparedStatement ps = db.prepareStatement(
                "SELECT * FROM material_categories ORDER BY created_at ASC, id ASC");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) list.add(categoryFromRow(rs));
        } catch (SQLException e) {
            throw new IllegalStateException("读取分类列表失败：" + e.getMessage(), e);
        }
        return list;
    }

    synchronized void deleteCategory(String id) {
        try (PreparedStatement ps = db.prepareStatement("DELETE FROM material_categories WHERE id = ?")) {
            ps.setString(1, id);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("删除分类失败：" + e.getMessage(), e);
        }
    }

    synchronized long countCategoryLinks(String categoryId) {
        try (PreparedStatement ps = db.prepareStatement(
                "SELECT COUNT(*) FROM material_category_links WHERE category_id = ?")) {
            ps.setString(1, categoryId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("统计分类失败：" + e.getMessage(), e);
        }
    }

    private static MaterialCategory categoryFromRow(ResultSet rs) throws SQLException {
        String visibility = rs.getString("visibility");
        return new MaterialCategory(rs.getString("id"), rs.getString("name"),
                visibility == null || visibility.isBlank() ? MaterialCategory.VISIBILITY_PUBLIC : visibility,
                parseStringList(rs.getString("dept_ids")),
                parseStringList(rs.getString("dept_names")),
                rs.getLong("created_at"));
    }

    // ---------- 分享 ----------

    synchronized void saveShare(MaterialShare share) {
        try (PreparedStatement ps = db.prepareStatement("""
                INSERT OR REPLACE INTO material_shares
                (token, material_id, item_id, created_by_id, created_by_name, note, expires_at, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
            ps.setString(1, share.token());
            ps.setString(2, share.materialId());
            ps.setString(3, share.itemId());
            ps.setString(4, share.createdById());
            ps.setString(5, share.createdByName());
            ps.setString(6, share.note());
            ps.setLong(7, share.expiresAt());
            ps.setLong(8, share.createdAt());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("分享保存失败：" + e.getMessage(), e);
        }
    }

    synchronized MaterialShare findShare(String token) {
        if (token == null || token.isBlank()) return null;
        try (PreparedStatement ps = db.prepareStatement("SELECT * FROM material_shares WHERE token = ?")) {
            ps.setString(1, token);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? shareFromRow(rs) : null;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("读取分享失败：" + e.getMessage(), e);
        }
    }

    synchronized List<MaterialShare> listSharesByMaterial(String materialId) {
        List<MaterialShare> list = new ArrayList<>();
        try (PreparedStatement ps = db.prepareStatement(
                "SELECT * FROM material_shares WHERE material_id = ? ORDER BY created_at DESC")) {
            ps.setString(1, materialId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(shareFromRow(rs));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("读取分享列表失败：" + e.getMessage(), e);
        }
        return list;
    }

    synchronized void deleteShare(String token) {
        try (PreparedStatement ps = db.prepareStatement("DELETE FROM material_shares WHERE token = ?")) {
            ps.setString(1, token);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("删除分享失败：" + e.getMessage(), e);
        }
    }

    synchronized void deleteSharesByMaterial(String materialId) {
        try (PreparedStatement ps = db.prepareStatement("DELETE FROM material_shares WHERE material_id = ?")) {
            ps.setString(1, materialId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("删除分享失败：" + e.getMessage(), e);
        }
    }

    synchronized void deleteSharesByItem(String itemId) {
        try (PreparedStatement ps = db.prepareStatement("DELETE FROM material_shares WHERE item_id = ?")) {
            ps.setString(1, itemId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("删除分享失败：" + e.getMessage(), e);
        }
    }

    private static MaterialShare shareFromRow(ResultSet rs) throws SQLException {
        return new MaterialShare(
                rs.getString("token"),
                rs.getString("material_id"),
                rs.getString("item_id"),
                rs.getString("created_by_id"),
                rs.getString("created_by_name"),
                rs.getString("note"),
                rs.getLong("expires_at"),
                rs.getLong("created_at"));
    }

    // ---------- 工具 ----------

    private static MaterialType parseType(String value) {
        try {
            return MaterialType.valueOf(value == null ? "OTHER" : value);
        } catch (IllegalArgumentException e) {
            return MaterialType.OTHER;
        }
    }

    private static List<String> parseStringList(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            List<String> list = Json.MAPPER.readValue(json, new TypeReference<List<String>>() {});
            return list == null ? List.of() : list;
        } catch (Exception e) {
            return List.of();
        }
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    @Override
    public synchronized void close() {
        try {
            db.close();
        } catch (SQLException ignored) {
        }
    }
}
