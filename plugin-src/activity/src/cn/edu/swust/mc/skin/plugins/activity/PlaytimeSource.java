package cn.edu.swust.mc.skin.plugins.activity;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 只读访问 minecraft-server 插件维护的服务器统计库。
 * 该库由服务器插件通过游戏端上报写入，player_stats.site_user_id 已映射到站点用户。
 */
final class PlaytimeSource {
    private static final String DATABASE_NAME = "minecraft-server.db";
    private static final int QUERY_CHUNK = 400;

    record Playtime(long totalMillis, long afkMillis, long activeMillis, String lastSeenAt,
                    boolean available, boolean played) {
        static Playtime unavailable() {
            return new Playtime(0, 0, 0, "", false, false);
        }

        static Playtime zero() {
            return new Playtime(0, 0, 0, "", true, false);
        }
    }

    private final Path database;
    private volatile boolean readFailed;
    private volatile String lastError = "";

    PlaytimeSource(Path activityDataDir) {
        this.database = activityDataDir.toAbsolutePath().normalize()
                .getParent().resolve("minecraft-server").resolve(DATABASE_NAME);
        try {
            Class.forName("org.sqlite.JDBC");
        } catch (ClassNotFoundException ignored) {
            // 宿主已将 SQLite 驱动放在 classpath；缺失时由查询返回不可用状态。
        }
    }

    /** 统计库文件是否存在。 */
    boolean available() {
        return Files.isRegularFile(database);
    }

    /** 文件存在且最近一次读取成功；失败后下一次读取会自动重试。 */
    boolean readable() {
        return available() && !readFailed;
    }

    boolean readFailed() {
        return readFailed;
    }

    Playtime playtime(String userId, Collection<String> serverIds) {
        if (userId == null || userId.isBlank() || !available()) return Playtime.unavailable();
        Map<String, Playtime> values = forUsers(List.of(userId), serverIds);
        if (readFailed) return Playtime.unavailable();
        return values.getOrDefault(userId, Playtime.zero());
    }

    Playtime playtime(String userId) {
        return playtime(userId, null);
    }

    Map<String, Playtime> forUsers(Collection<String> userIds) {
        return forUsers(userIds, null);
    }

    Map<String, Playtime> forUsers(Collection<String> userIds, Collection<String> serverIds) {
        List<String> ids = normalizeIds(userIds);
        if (ids.isEmpty()) return new LinkedHashMap<>();
        return query(ids, normalizeIds(serverIds), false);
    }

    /** 所有已绑定站点用户的玩家；用于核验时自动加入达标玩家。 */
    Map<String, Playtime> allUsers(Collection<String> serverIds) {
        return query(null, normalizeIds(serverIds), true);
    }

    private Map<String, Playtime> query(List<String> ids, List<String> scopes, boolean allUsers) {
        Map<String, Playtime> result = new LinkedHashMap<>();
        if (!available()) {
            readFailed = true;
            lastError = "未找到服务器统计数据库";
            return result;
        }
        if (!allUsers && (ids == null || ids.isEmpty())) return result;
        try (Connection connection = open()) {
            boolean hasBase = columns(connection).contains("base_total_millis");
            String totalExpr = hasBase ? "(total_millis + base_total_millis)" : "total_millis";
            String afkExpr = columns(connection).contains("base_afk_millis")
                    ? "(afk_millis + base_afk_millis)" : "afk_millis";
            String serverFilter = scopes.isEmpty()
                    ? "" : " AND server_id IN (" + placeholders(scopes.size()) + ")";
            if (allUsers) {
                String sql = """
                        SELECT site_user_id,
                               COALESCE(SUM(%s), 0) AS total,
                               COALESCE(SUM(MIN(%s, %s)), 0) AS afk,
                               MAX(last_seen_at) AS last_seen
                        FROM player_stats
                        WHERE site_user_id IS NOT NULL AND site_user_id <> ''%s
                        GROUP BY site_user_id
                        """.formatted(totalExpr, afkExpr, totalExpr, serverFilter);
                try (PreparedStatement statement = connection.prepareStatement(sql)) {
                    bind(statement, null, scopes);
                    readRows(statement, result);
                }
            } else {
                for (int from = 0; from < ids.size(); from += QUERY_CHUNK) {
                    List<String> chunk = ids.subList(from, Math.min(ids.size(), from + QUERY_CHUNK));
                    String sql = """
                            SELECT site_user_id,
                                   COALESCE(SUM(%s), 0) AS total,
                                   COALESCE(SUM(MIN(%s, %s)), 0) AS afk,
                                   MAX(last_seen_at) AS last_seen
                            FROM player_stats
                            WHERE site_user_id IN (%s)%s
                            GROUP BY site_user_id
                            """.formatted(totalExpr, afkExpr, totalExpr,
                            placeholders(chunk.size()), serverFilter);
                    try (PreparedStatement statement = connection.prepareStatement(sql)) {
                        bind(statement, chunk, scopes);
                        readRows(statement, result);
                    }
                }
            }
            readFailed = false;
            lastError = "";
        } catch (SQLException e) {
            readFailed = true;
            lastError = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        }
        return result;
    }

    private static void bind(PreparedStatement statement, List<String> ids, List<String> scopes)
            throws SQLException {
        int index = 1;
        if (ids != null) {
            for (String id : ids) statement.setString(index++, id);
        }
        for (String serverId : scopes) statement.setString(index++, serverId);
    }

    private static void readRows(PreparedStatement statement, Map<String, Playtime> result)
            throws SQLException {
        try (ResultSet rows = statement.executeQuery()) {
            while (rows.next()) {
                long total = Math.max(0, rows.getLong("total"));
                long afk = Math.min(total, Math.max(0, rows.getLong("afk")));
                result.put(rows.getString("site_user_id"), new Playtime(
                        total, afk, total - afk, nullToEmpty(rows.getString("last_seen")), true, true));
            }
        }
    }

    /** 所选服务器上所有已上报玩家的在线时长，供核验页展示。 */
    List<Map<String, Object>> serverPlayers(Collection<String> serverIds) {
        List<Map<String, Object>> result = new ArrayList<>();
        if (!available()) {
            readFailed = true;
            lastError = "未找到服务器统计数据库";
            return result;
        }
        List<String> scopes = normalizeIds(serverIds);
        try (Connection connection = open()) {
            boolean hasBase = columns(connection).contains("base_total_millis");
            String totalExpr = hasBase ? "(p.total_millis + p.base_total_millis)" : "p.total_millis";
            String afkExpr = columns(connection).contains("base_afk_millis")
                    ? "(p.afk_millis + p.base_afk_millis)" : "p.afk_millis";
            String serverFilter = scopes.isEmpty()
                    ? "" : " WHERE p.server_id IN (" + placeholders(scopes.size()) + ")";
            String sql = """
                    SELECT p.server_id, s.name AS server_name, p.uuid, p.name AS player_name,
                           p.site_user_id, p.site_player_name,
                           COALESCE(%s, 0) AS total,
                           COALESCE(%s, 0) AS afk,
                           p.last_seen_at
                    FROM player_stats p
                    LEFT JOIN servers s ON s.id = p.server_id%s
                    ORDER BY total DESC, p.name COLLATE NOCASE ASC
                    LIMIT 2000
                    """.formatted(totalExpr, afkExpr, serverFilter);
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                bind(statement, null, scopes);
                try (ResultSet rows = statement.executeQuery()) {
                    while (rows.next()) {
                        long total = Math.max(0, rows.getLong("total"));
                        long afk = Math.min(total, Math.max(0, rows.getLong("afk")));
                        Map<String, Object> player = new LinkedHashMap<>();
                        player.put("serverId", nullToEmpty(rows.getString("server_id")));
                        player.put("serverName", nullToEmpty(rows.getString("server_name")));
                        player.put("uuid", nullToEmpty(rows.getString("uuid")));
                        player.put("playerName", nullToEmpty(rows.getString("player_name")));
                        player.put("siteUserId", nullToEmpty(rows.getString("site_user_id")));
                        player.put("sitePlayerName", nullToEmpty(rows.getString("site_player_name")));
                        player.put("totalMillis", total);
                        player.put("afkMillis", afk);
                        player.put("activeMillis", total - afk);
                        player.put("lastSeenAt", nullToEmpty(rows.getString("last_seen_at")));
                        result.add(player);
                    }
                }
            }
            readFailed = false;
            lastError = "";
        } catch (SQLException e) {
            readFailed = true;
            lastError = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        }
        return result;
    }

    Map<String, Object> player(String serverId, String uuid) {
        if (serverId == null || serverId.isBlank() || uuid == null || uuid.isBlank() || !available()) {
            return null;
        }
        try (Connection connection = open();
             PreparedStatement statement = connection.prepareStatement("""
                     SELECT server_id, uuid, name, site_user_id
                     FROM player_stats
                     WHERE server_id = ? AND uuid = ?
                     """)) {
            statement.setString(1, serverId);
            statement.setString(2, uuid);
            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next()) return null;
                Map<String, Object> player = new LinkedHashMap<>();
                player.put("serverId", nullToEmpty(rows.getString("server_id")));
                player.put("uuid", nullToEmpty(rows.getString("uuid")));
                player.put("playerName", nullToEmpty(rows.getString("name")));
                player.put("siteUserId", nullToEmpty(rows.getString("site_user_id")));
                return player;
            }
        } catch (SQLException e) {
            lastError = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            return null;
        }
    }

    /** 尚未绑定站点账号的服务器玩家，供核验时按角色名自动补绑。 */
    List<Map<String, Object>> unboundPlayers(Collection<String> serverIds) {
        List<Map<String, Object>> result = new ArrayList<>();
        if (!available()) return result;
        List<String> scopes = normalizeIds(serverIds);
        String serverFilter = scopes.isEmpty()
                ? "" : " AND server_id IN (" + placeholders(scopes.size()) + ")";
        String sql = """
                SELECT server_id, uuid, name
                FROM player_stats
                WHERE (site_user_id IS NULL OR site_user_id = '')%s
                ORDER BY name COLLATE NOCASE ASC
                LIMIT 2000
                """.formatted(serverFilter);
        try (Connection connection = open();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, null, scopes);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    Map<String, Object> player = new LinkedHashMap<>();
                    player.put("serverId", nullToEmpty(rows.getString("server_id")));
                    player.put("uuid", nullToEmpty(rows.getString("uuid")));
                    player.put("playerName", nullToEmpty(rows.getString("name")));
                    result.add(player);
                }
            }
            readFailed = false;
            lastError = "";
        } catch (SQLException e) {
            readFailed = true;
            lastError = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        }
        return result;
    }

    boolean bindUser(String serverId, String uuid, String siteUserId, String sitePlayerId, String sitePlayerName) {
        if (serverId.isBlank() || uuid.isBlank() || siteUserId.isBlank()) return false;
        try (Connection connection = openWritable();
             PreparedStatement statement = connection.prepareStatement("""
                     UPDATE player_stats
                     SET site_user_id = ?, site_player_id = ?, site_player_name = ?, updated_at = ?
                     WHERE server_id = ? AND uuid = ?
                     """)) {
            statement.setString(1, siteUserId);
            statement.setString(2, sitePlayerId);
            statement.setString(3, sitePlayerName);
            statement.setString(4, Instant.now().toString());
            statement.setString(5, serverId);
            statement.setString(6, uuid);
            return statement.executeUpdate() > 0;
        } catch (SQLException e) {
            lastError = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            return false;
        }
    }

    private Connection openWritable() throws SQLException {
        Connection connection = DriverManager.getConnection("jdbc:sqlite:" + database.toAbsolutePath());
        try (Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA busy_timeout = 3000");
        }
        return connection;
    }

    /** Minecraft 服务器插件中已登记的服务器，供活动选择统计范围。 */
    List<Map<String, Object>> servers() {
        List<Map<String, Object>> result = new ArrayList<>();
        if (!available()) return result;
        try (Connection connection = open();
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("""
                     SELECT id, name, host, port, visible, sort_order
                     FROM servers
                     ORDER BY sort_order ASC, name COLLATE NOCASE ASC
                     """)) {
            while (rows.next()) {
                Map<String, Object> server = new LinkedHashMap<>();
                server.put("id", rows.getString("id"));
                server.put("name", rows.getString("name"));
                server.put("host", rows.getString("host"));
                server.put("port", rows.getInt("port"));
                server.put("address", rows.getString("host") + ":" + rows.getInt("port"));
                server.put("visible", rows.getInt("visible") != 0);
                server.put("sortOrder", rows.getInt("sort_order"));
                result.add(server);
            }
            readFailed = false;
            lastError = "";
        } catch (SQLException e) {
            readFailed = true;
            lastError = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        }
        return result;
    }

    Map<String, Object> status() {
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("available", readable());
        status.put("database", DATABASE_NAME);
        status.put("lastError", lastError);
        return status;
    }

    private Connection open() throws SQLException {
        Connection connection = DriverManager.getConnection("jdbc:sqlite:" + database.toAbsolutePath());
        try (Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA busy_timeout = 3000");
            statement.execute("PRAGMA query_only = ON");
        }
        return connection;
    }

    private static Set<String> columns(Connection connection) throws SQLException {
        Set<String> columns = new LinkedHashSet<>();
        try (Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("PRAGMA table_info(player_stats)")) {
            while (rows.next()) columns.add(rows.getString("name"));
        }
        return columns;
    }

    private static List<String> normalizeIds(Collection<String> values) {
        List<String> ids = new ArrayList<>();
        if (values == null) return ids;
        for (String value : new LinkedHashSet<>(values)) {
            if (value != null && !value.isBlank()) ids.add(value);
        }
        return ids;
    }

    private static String placeholders(int count) {
        return String.join(",", java.util.Collections.nCopies(count, "?"));
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
