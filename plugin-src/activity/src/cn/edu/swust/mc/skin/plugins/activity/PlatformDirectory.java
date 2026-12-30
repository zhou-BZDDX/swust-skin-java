package cn.edu.swust.mc.skin.plugins.activity;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 兼容旧版宿主的站点用户目录兜底：直接只读访问平台主库 swustmc.db。
 * 新宿主优先使用 PluginContext.listUserProfiles/findUserProfile。
 */
final class PlatformDirectory {
    private static final List<String> PROFILE_KEYS = List.of(
            "school", "college", "major", "className", "realName", "studentId");

    private final Path database;

    PlatformDirectory(Path activityDataDir) {
        this.database = activityDataDir.toAbsolutePath().normalize()
                .getParent().getParent().resolve("swustmc.db");
        try {
            Class.forName("org.sqlite.JDBC");
        } catch (ClassNotFoundException ignored) {
        }
    }

    boolean available() {
        return Files.isRegularFile(database);
    }

    Map<String, Object> user(String userId) {
        if (userId == null || userId.isBlank() || !available()) return null;
        try (Connection connection = open();
             PreparedStatement statement = connection.prepareStatement("""
                     SELECT id, username, nickname, fields, status, update_time
                     FROM users WHERE id = ?
                     """)) {
            statement.setString(1, userId);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next() ? profile(rows) : null;
            }
        } catch (SQLException e) {
            return null;
        }
    }

    List<Map<String, Object>> activeUsers() {
        List<Map<String, Object>> result = new ArrayList<>();
        if (!available()) return result;
        try (Connection connection = open();
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("""
                     SELECT id, username, nickname, fields, status, update_time
                     FROM users
                     WHERE status = 'ACTIVE'
                     ORDER BY username COLLATE NOCASE ASC
                     """)) {
            while (rows.next()) result.add(profile(rows));
        } catch (SQLException ignored) {
        }
        return result;
    }

    /** 站点用户 ID → 游戏角色名列表（按创建时间排序）。 */
    Map<String, List<String>> playerNamesByUser() {
        Map<String, List<String>> result = new LinkedHashMap<>();
        if (!available()) return result;
        try (Connection connection = open();
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("""
                     SELECT user_id, name FROM players
                     ORDER BY user_id ASC, created_at ASC, id ASC
                     """)) {
            while (rows.next()) {
                String userId = safe(rows.getString("user_id")).trim();
                String name = safe(rows.getString("name")).trim();
                if (userId.isEmpty() || name.isEmpty()) continue;
                result.computeIfAbsent(userId, key -> new ArrayList<>()).add(name);
            }
        } catch (SQLException ignored) {
        }
        return result;
    }

    List<Map<String, Object>> departments() {
        List<Map<String, Object>> result = new ArrayList<>();
        if (!available()) return result;
        try (Connection connection = open();
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("""
                     SELECT id, name FROM departments
                     WHERE status = 'ACTIVE'
                     ORDER BY sort_order ASC, name COLLATE NOCASE ASC
                     """)) {
            while (rows.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("id", safe(rows.getString("id")));
                row.put("name", safe(rows.getString("name")));
                result.add(row);
            }
        } catch (SQLException ignored) {
        }
        return result;
    }

    List<Map<String, Object>> roles() {
        List<Map<String, Object>> result = new ArrayList<>();
        if (!available()) return result;
        try (Connection connection = open();
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("""
                     SELECT id, name, code FROM roles
                     WHERE status = 'ACTIVE'
                     ORDER BY system_role ASC, name COLLATE NOCASE ASC
                     """)) {
            while (rows.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("id", safe(rows.getString("id")));
                row.put("name", safe(rows.getString("name")));
                row.put("code", safe(rows.getString("code")));
                result.add(row);
            }
        } catch (SQLException ignored) {
        }
        return result;
    }

    Map<String, List<String>> deptMembers() {
        return groupMembers("""
                SELECT ud.dept_id AS target_id, ud.user_id
                FROM user_depts ud
                JOIN users u ON u.id = ud.user_id
                WHERE u.status = 'ACTIVE'
                ORDER BY ud.dept_id ASC, u.username COLLATE NOCASE ASC
                """);
    }

    Map<String, List<String>> roleMembers() {
        return groupMembers("""
                SELECT ur.role_id AS target_id, ur.user_id
                FROM user_roles ur
                JOIN users u ON u.id = ur.user_id
                WHERE u.status = 'ACTIVE'
                ORDER BY ur.role_id ASC, u.username COLLATE NOCASE ASC
                """);
    }

    private Map<String, List<String>> groupMembers(String sql) {
        Map<String, List<String>> result = new LinkedHashMap<>();
        if (!available()) return result;
        try (Connection connection = open();
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery(sql)) {
            while (rows.next()) {
                String targetId = safe(rows.getString("target_id")).trim();
                String userId = safe(rows.getString("user_id")).trim();
                if (targetId.isEmpty() || userId.isEmpty()) continue;
                List<String> members = result.computeIfAbsent(targetId, key -> new ArrayList<>());
                if (!members.contains(userId)) members.add(userId);
            }
        } catch (SQLException ignored) {
        }
        return result;
    }

    private Connection open() throws SQLException {
        Connection connection = DriverManager.getConnection("jdbc:sqlite:" + database.toAbsolutePath());
        try (Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA busy_timeout = 3000");
            statement.execute("PRAGMA query_only = ON");
        }
        return connection;
    }

    private static Map<String, Object> profile(ResultSet row) throws SQLException {
        Map<String, Object> profile = new LinkedHashMap<>();
        profile.put("id", row.getString("id"));
        profile.put("username", safe(row.getString("username")));
        profile.put("nickname", safe(row.getString("nickname")));
        profile.put("status", safe(row.getString("status")));
        profile.put("updateTime", safe(row.getString("update_time")));
        profile.put("fields", fields(row.getString("fields")));
        return profile;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> fields(String json) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (json == null || json.isBlank()) return result;
        try {
            Map<String, Object> raw = ActivityStore.MAPPER.readValue(json, Map.class);
            for (String key : PROFILE_KEYS) {
                Object value = raw.get(key);
                if (value == null) continue;
                String text = String.valueOf(value).trim();
                if (!text.isEmpty()) result.put(key, text);
            }
        } catch (Exception ignored) {
        }
        return result;
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
