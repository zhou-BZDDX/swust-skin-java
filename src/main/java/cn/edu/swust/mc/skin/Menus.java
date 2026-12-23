package cn.edu.swust.mc.skin;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class Menus {
    public static final String SCOPE_SITE = "site";
    public static final String SCOPE_ADMIN = "admin";
    private static final Set<String> SCOPES = Set.of(SCOPE_SITE, SCOPE_ADMIN);
    private static final String SEED_VERSION = "1";
    private static final String ICON_PATTERN = "^[a-zA-Z][a-zA-Z0-9-]{0,47}$";
    private static final int MAX_LABEL = 24;

    private static final List<String> MENU_PERMISSIONS = List.of(
            "system:menu:view",
            "system:menu:create",
            "system:menu:edit",
            "system:menu:delete"
    );

    private static final List<String> NOTIFICATION_PERMISSIONS = List.of(
            "system:notification:view",
            "system:notification:edit",
            "system:notification:test"
    );

    private Menus() {
    }

    public static void seed(Database db) {
        if (!SEED_VERSION.equals(Settings.get(db, "menus_seed_version"))) {
            seedDefaults(db);
            Settings.set(db, "menus_seed_version", SEED_VERSION);
        }
        if (!"1".equals(Settings.get(db, "menu_permissions_v1"))) {
            grantAdminPermissions(db, MENU_PERMISSIONS);
            Settings.set(db, "menu_permissions_v1", "1");
        }
        if (!"1".equals(Settings.get(db, "notification_permissions_v1"))) {
            grantAdminPermissions(db, NOTIFICATION_PERMISSIONS);
            Settings.set(db, "notification_permissions_v1", "1");
        }
        if (!"1".equals(Settings.get(db, "notifications_menu_v1"))) {
            String now = Security.isoNow();
            db.update("""
                    INSERT OR IGNORE INTO menus
                    (id, scope, parent_id, label, icon, path, permission, auth_required, sort_order, visible,
                     is_group, source, create_time, update_time)
                    VALUES ('menu-admin-notifications', 'admin', 'menu-admin-group-system', '通知管理', 'bell',
                            '/admin/notifications', 'system:notification:view', 0, 15, 1, 0, 'core', ?, ?)
                    """, now, now);
            Settings.set(db, "notifications_menu_v1", "1");
        }
        // 插件权限拆分为查看/使用/管理编辑后，页面菜单改为只需要查看权限。
        if (!"1".equals(Settings.get(db, "menus_plugin_view_permission_v1"))) {
            db.update("""
                    UPDATE menus
                    SET permission = substr(permission, 1, length(permission) - 4) || ':view'
                    WHERE permission LIKE 'plugin:%:use'
                    """);
            Settings.set(db, "menus_plugin_view_permission_v1", "1");
        }
        // 后台一级菜单是分组标题，不展示图标；旧数据统一清空。
        if (!"1".equals(Settings.get(db, "menus_admin_top_no_icon_v1"))) {
            db.update("UPDATE menus SET icon = '' WHERE scope = 'admin' AND parent_id IS NULL");
            Settings.set(db, "menus_admin_top_no_icon_v1", "1");
        }
        // 旧数据没有 is_group 标记，按空路径或已有子菜单识别为分组。
        if (!"1".equals(Settings.get(db, "menus_group_flag_v1"))) {
            db.update("""
                    UPDATE menus SET is_group = 1
                    WHERE TRIM(path) = ''
                       OR EXISTS (SELECT 1 FROM menus child WHERE child.parent_id = menus.id)
                    """);
            db.update("UPDATE menus SET path = '' WHERE is_group = 1");
            Settings.set(db, "menus_group_flag_v1", "1");
        }
    }

    private static void seedDefaults(Database db) {
        // 站点前台菜单
        seedItem(db, "menu-site-home", SCOPE_SITE, null, "首页", "home", "/", "", false, 10);
        seedItem(db, "menu-site-library", SCOPE_SITE, null, "皮肤库", "library", "/library", "", false, 20);
        seedItem(db, "menu-site-players", SCOPE_SITE, null, "我的角色", "user", "/players", "", true, 30);
        seedItem(db, "menu-site-closet", SCOPE_SITE, null, "衣柜", "closet", "/closet", "", true, 40);

        // 后台侧栏菜单：一级为分类分组，二级为具体页面
        seedGroup(db, "menu-admin-group-workspace", "工作台", 10);
        seedItem(db, "menu-admin-overview", SCOPE_ADMIN, "menu-admin-group-workspace", "概览", "layers", "/admin", "", false, 10);

        seedGroup(db, "menu-admin-group-users", "用户与权限", 20);
        seedItem(db, "menu-admin-users", SCOPE_ADMIN, "menu-admin-group-users", "用户管理", "users", "/admin/users", "system:user:view", false, 10);
        seedItem(db, "menu-admin-roles", SCOPE_ADMIN, "menu-admin-group-users", "角色管理", "shield", "/admin/roles", "system:role:view", false, 20);

        seedGroup(db, "menu-admin-group-skin", "皮肤站", 30);
        seedItem(db, "menu-admin-players", SCOPE_ADMIN, "menu-admin-group-skin", "角色档案", "user", "/admin/players", "skin:player:view", false, 10);
        seedItem(db, "menu-admin-textures", SCOPE_ADMIN, "menu-admin-group-skin", "材质管理", "image", "/admin/textures", "skin:texture:view", false, 20);

        seedGroup(db, "menu-admin-group-services", "社团服务", 40);
        seedItem(db, "menu-admin-mc-servers", SCOPE_ADMIN, "menu-admin-group-services", "MC 服务器", "server", "/admin/minecraft-servers", "plugin:minecraft-server:view", false, 10);

        seedGroup(db, "menu-admin-group-extensions", "插件与扩展", 50);
        seedItem(db, "menu-admin-plugins", SCOPE_ADMIN, "menu-admin-group-extensions", "插件管理", "plugin", "/admin/plugins", "skin:plugin:view", false, 10);
        seedItem(db, "menu-admin-api-keys", SCOPE_ADMIN, "menu-admin-group-extensions", "API 密钥", "key", "/admin/api-keys", "system:user:view", false, 20);

        seedGroup(db, "menu-admin-group-system", "系统", 60);
        seedItem(db, "menu-admin-settings", SCOPE_ADMIN, "menu-admin-group-system", "站点设置", "settings", "/admin/settings", "system:setting:view", false, 10);
        seedItem(db, "menu-admin-notifications", SCOPE_ADMIN, "menu-admin-group-system", "通知管理", "bell", "/admin/notifications", "system:notification:view", false, 15);
        seedItem(db, "menu-admin-monitor", SCOPE_ADMIN, "menu-admin-group-system", "服务器监控", "cpu", "/admin/monitor", "system:setting:view", false, 20);
        seedItem(db, "menu-admin-logs", SCOPE_ADMIN, "menu-admin-group-system", "系统日志", "terminal", "/admin/logs", "system:setting:view", false, 30);
        seedItem(db, "menu-admin-menus", SCOPE_ADMIN, "menu-admin-group-system", "菜单管理", "menu", "/admin/menus", "system:menu:view", false, 40);
    }

    private static void seedGroup(Database db, String id, String label, int sortOrder) {
        String now = Security.isoNow();
        db.update("""
                INSERT OR IGNORE INTO menus
                (id, scope, parent_id, label, icon, path, permission, auth_required, sort_order, visible,
                 is_group, create_time, update_time)
                VALUES (?, 'admin', NULL, ?, '', '', '', 0, ?, 1, 1, ?, ?)
                """, id, label, sortOrder, now, now);
    }

    private static void seedItem(Database db, String id, String scope, String parentId, String label, String icon,
                                 String path, String permission, boolean authRequired, int sortOrder) {
        String now = Security.isoNow();
        db.update("""
                INSERT OR IGNORE INTO menus
                (id, scope, parent_id, label, icon, path, permission, auth_required, sort_order, visible,
                 is_group, create_time, update_time)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 1, 0, ?, ?)
                """, id, scope, parentId, label, icon, path, permission, authRequired ? 1 : 0,
                sortOrder, now, now);
    }

    private static void grantAdminPermissions(Database db, List<String> grantCodes) {
        Map<String, Object> role = db.one("SELECT id, permissions FROM roles WHERE id = ?", Authz.ADMIN_ID);
        if (role == null) return;
        List<String> permissions = new ArrayList<>(
                Authz.stringList(Authz.parseJson(role.get("permissions"), List.of())));
        if (permissions.contains("*")) return;
        boolean changed = false;
        for (String code : grantCodes) {
            if (permissions.contains(code)) continue;
            permissions.add(code);
            changed = true;
        }
        if (!changed) return;
        db.update("UPDATE roles SET permissions = ?, update_time = ?, version = version + 1 WHERE id = ?",
                Json.stringify(permissions), Security.isoNow(), Authz.ADMIN_ID);
    }

    public static List<Map<String, Object>> allTree(App app, String scope) {
        if (!SCOPES.contains(scope)) throw Web.badRequest("菜单所属端不合法");
        List<Map<String, Object>> rows = app.db.query(
                "SELECT * FROM menus WHERE scope = ? ORDER BY sort_order ASC, create_time ASC, id ASC", scope);
        return tree(rows, false);
    }

    public static List<Map<String, Object>> visibleTree(App app, String scope, AuthUser user) {
        if (!SCOPES.contains(scope)) return List.of();
        Database db = app.db;
        List<Map<String, Object>> rows = db.query("""
                SELECT * FROM menus WHERE scope = ? AND visible = 1
                ORDER BY sort_order ASC, create_time ASC, id ASC
                """, scope);
        Set<String> enabledPlugins = new LinkedHashSet<>();
        for (Map<String, Object> row : db.query("SELECT id FROM plugins WHERE enabled = 1")) {
            enabledPlugins.add(Authz.str(row.get("id")));
        }
        List<Map<String, Object>> filtered = new ArrayList<>();
        Set<String> visibleIds = new LinkedHashSet<>();
        for (Map<String, Object> row : rows) {
            String pluginId = Authz.str(row.get("plugin_id"));
            // 插件可能只安装在另一服务进程的 PLUGINS_DIR 中，菜单可见性应以共享数据库里的全局启用状态为准。
            if (!pluginId.isEmpty() && !enabledPlugins.contains(pluginId)) continue;
            if (SCOPE_SITE.equals(scope) && Authz.bool(row.get("auth_required")) && user == null) continue;
            if (!canSee(db, user, Authz.str(row.get("permission")))) continue;
            String id = Authz.str(row.get("id"));
            filtered.add(row);
            visibleIds.add(id);
        }
        // 默认子菜单若当前用户不可见，则取消该分组的默认跳转，避免点击无响应。
        for (Map<String, Object> row : filtered) {
            String defaultChildId = row.get("default_child_id") == null ? "" : Authz.str(row.get("default_child_id")).trim();
            if (!defaultChildId.isEmpty() && !visibleIds.contains(defaultChildId)) {
                row.put("default_child_id", null);
                row.put("default_child_in_dropdown", 0);
            }
        }
        return tree(filtered, true);
    }

    private static boolean canSee(Database db, AuthUser user, String permission) {
        String code = permission == null ? "" : permission.trim();
        if (code.isEmpty()) return true;
        if (user != null) return user.can(code);
        return Authz.guestCan(db, code);
    }

    private static List<Map<String, Object>> tree(List<Map<String, Object>> rows, boolean dropOrphans) {
        Map<String, Map<String, Object>> byId = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            Map<String, Object> item = serialize(row);
            item.put("children", new ArrayList<Map<String, Object>>());
            byId.put(Authz.str(row.get("id")), item);
        }
        List<Map<String, Object>> roots = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            String id = Authz.str(row.get("id"));
            Map<String, Object> item = byId.get(id);
            String parentId = row.get("parent_id") == null ? "" : Authz.str(row.get("parent_id")).trim();
            if (parentId.isEmpty()) {
                roots.add(item);
                continue;
            }
            Map<String, Object> parent = byId.get(parentId);
            if (parent != null) {
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> children = (List<Map<String, Object>>) parent.get("children");
                children.add(item);
            } else if (!dropOrphans) {
                roots.add(item);
            }
        }
        return roots;
    }

    private static Map<String, Object> serialize(Map<String, Object> row) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", Authz.str(row.get("id")));
        item.put("scope", Authz.str(row.get("scope")));
        item.put("parentId", row.get("parent_id") == null ? null : Authz.str(row.get("parent_id")));
        item.put("label", Authz.str(row.get("label")));
        item.put("icon", Authz.str(row.get("icon")));
        item.put("path", Authz.str(row.get("path")));
        item.put("permission", Authz.str(row.get("permission")));
        item.put("authRequired", Authz.bool(row.get("auth_required")));
        item.put("isGroup", Authz.bool(row.get("is_group")));
        String defaultChildId = row.get("default_child_id") == null ? "" : Authz.str(row.get("default_child_id")).trim();
        item.put("defaultChildId", defaultChildId.isEmpty() ? null : defaultChildId);
        item.put("defaultChildInDropdown", Authz.bool(row.get("default_child_in_dropdown")));
        item.put("sortOrder", Authz.num(row.get("sort_order")));
        item.put("visible", Authz.bool(row.get("visible")));
        String source = Authz.str(row.get("source"));
        item.put("source", source.isEmpty() ? "core" : source);
        item.put("pluginId", row.get("plugin_id") == null ? null : Authz.str(row.get("plugin_id")));
        item.put("createTime", Authz.str(row.get("create_time")));
        item.put("updateTime", Authz.str(row.get("update_time")));
        return item;
    }

    /** 将已安装插件在 plugin.json 中声明的 nav / adminNav 同步到菜单表。 */
    public static void syncPlugins(App app) {
        Database db = app.db;
        String now = Security.isoNow();
        Set<String> keep = new LinkedHashSet<>();
        Set<String> syncedPluginIds = new LinkedHashSet<>();
        for (Map<String, Object> source : app.plugins.menuSources()) {
            String pluginId = Authz.str(source.get("id"));
            if (pluginId.isEmpty()) continue;
            syncedPluginIds.add(pluginId);
            String pluginName = Authz.str(source.get("name"));
            String client = Authz.str(source.get("client"));
            Object navObj = source.get("nav");
            Object rawAdmin = source.get("adminNav");
            boolean hasAdminNav = rawAdmin instanceof List<?> adminList && !adminList.isEmpty();

            if (navObj instanceof Map<?, ?> nav) {
                String id = "plugin-menu:site:" + pluginId;
                String path = "/plugin/" + pluginId;
                if (pluginMenuExists(db, id) || !coreMenuPathExists(db, SCOPE_SITE, path)) {
                    keep.add(id);
                    String label = menuLabel(Authz.str(nav.get("title")), pluginName);
                    String icon = pluginIcon(Authz.str(nav.get("icon")), "sparkles");
                    int order = intValue(nav.get("order"), 50);
                    upsertPluginMenu(db, id, SCOPE_SITE, null, label, icon, path,
                            Authz.pluginPermissionCode(pluginId, "view"), 100 + order, pluginId, "site", now);
                }
            }

            List<Map<String, Object>> adminEntries = new ArrayList<>();
            if (hasAdminNav) {
                for (Object item : (List<?>) rawAdmin) {
                    if (!(item instanceof Map<?, ?> rawEntry)) continue;
                    Map<String, Object> entry = new LinkedHashMap<>();
                    for (Map.Entry<?, ?> field : rawEntry.entrySet()) {
                        entry.put(String.valueOf(field.getKey()), field.getValue());
                    }
                    adminEntries.add(entry);
                }
            } else if (navObj instanceof Map<?, ?> nav) {
                // 兼容旧逻辑：只有前台 nav 的插件在后台「插件页面」下追加一个入口。
                Map<String, Object> fallback = new LinkedHashMap<>();
                fallback.put("title", Authz.str(nav.get("title")));
                fallback.put("category", "插件页面");
                fallback.put("icon", Authz.str(nav.get("icon")));
                fallback.put("path", "#/plugin/" + pluginId);
                fallback.put("order", nav.get("order"));
                adminEntries.add(fallback);
            }

            boolean insideAdmin = !client.isEmpty() && hasAdminNav;
            int index = 0;
            for (Map<String, Object> entry : adminEntries) {
                String title = menuLabel(Authz.str(entry.get("title")), pluginName);
                String category = menuLabel(Authz.str(entry.get("category")), "插件页面");
                String icon = pluginIcon(Authz.str(entry.get("icon")), "plugin");
                int order = intValue(entry.get("order"), 50);
                String routePath = pluginAdminRoutePath(pluginId, insideAdmin, Authz.str(entry.get("path")));
                String id = "plugin-menu:admin:" + pluginId + ":" + index;
                if (pluginMenuExists(db, id) || !coreMenuPathExists(db, SCOPE_ADMIN, routePath)) {
                    String parentId = ensurePluginCategoryGroup(db, category, now);
                    keep.add(id);
                    upsertPluginMenu(db, id, SCOPE_ADMIN, parentId, title, icon, routePath,
                            Authz.pluginPermissionCode(pluginId, "view"), 100 + order, pluginId, "admin:" + index, now);
                }
                index += 1;
            }
        }

        // 只清理本次扫描到的插件自身已失效的菜单；共享数据库中其他服务插件目录里的菜单必须保留。
        List<Map<String, Object>> existing = db.query(
                "SELECT id, plugin_id FROM menus WHERE source = 'plugin' AND plugin_id IS NOT NULL");
        for (Map<String, Object> row : existing) {
            String id = Authz.str(row.get("id"));
            String pluginId = Authz.str(row.get("plugin_id"));
            if (syncedPluginIds.contains(pluginId) && !keep.contains(id)) {
                db.update("DELETE FROM menus WHERE id = ?", id);
            }
        }
        // 清理不再有插件子菜单的插件分类分组。
        db.update("""
                DELETE FROM menus
                WHERE source = 'plugin' AND plugin_id IS NULL
                  AND id NOT IN (SELECT DISTINCT parent_id FROM menus WHERE parent_id IS NOT NULL)
                """);
    }

    /** 精确删除某个插件的菜单，仅在插件被明确卸载或目录从当前服务移除时调用。 */
    public static void deletePluginMenus(Database db, String pluginId) {
        String id = pluginId == null ? "" : pluginId.trim();
        if (id.isEmpty()) return;
        db.update("DELETE FROM menus WHERE source = 'plugin' AND plugin_id = ?", id);
        db.update("""
                DELETE FROM menus
                WHERE source = 'plugin' AND plugin_id IS NULL
                  AND id NOT IN (SELECT DISTINCT parent_id FROM menus WHERE parent_id IS NOT NULL)
                """);
    }

    private static boolean pluginMenuExists(Database db, String id) {
        return db.one("SELECT id FROM menus WHERE id = ?", id) != null;
    }

    private static boolean coreMenuPathExists(Database db, String scope, String path) {
        return db.one("SELECT id FROM menus WHERE scope = ? AND source = 'core' AND path = ? LIMIT 1",
                scope, path) != null;
    }

    private static void upsertPluginMenu(Database db, String id, String scope, String parentId, String label,
                                         String icon, String path, String permission, int sortOrder,
                                         String pluginId, String pluginKey, String now) {
        Map<String, Object> existing = db.one("SELECT id FROM menus WHERE id = ?", id);
        if (existing == null) {
            db.update("""
                    INSERT INTO menus
                    (id, scope, parent_id, label, icon, path, permission, auth_required, sort_order, visible,
                     is_group, source, plugin_id, plugin_key, create_time, update_time)
                    VALUES (?, ?, ?, ?, ?, ?, ?, 0, ?, 1, 0, 'plugin', ?, ?, ?, ?)
                    """, id, scope, parentId, label, icon, path, permission, sortOrder,
                    pluginId, pluginKey, now, now);
            return;
        }
        // 保留管理员在菜单管理中调整过的名称、图标、排序、显隐与父级；路径和权限随插件同步。
        db.update("""
                UPDATE menus SET path = ?, permission = ?, source = 'plugin',
                  plugin_id = ?, plugin_key = ?, update_time = ?
                WHERE id = ?
                """, path, permission, pluginId, pluginKey, now, id);
    }

    private static String ensurePluginCategoryGroup(Database db, String category, String now) {
        Map<String, Object> existing = db.one("""
                SELECT id FROM menus
                WHERE scope = ? AND parent_id IS NULL AND label = ?
                ORDER BY CASE WHEN source = 'core' THEN 0 ELSE 1 END, sort_order ASC, create_time ASC, id ASC
                LIMIT 1
                """, SCOPE_ADMIN, category);
        if (existing != null) return Authz.str(existing.get("id"));
        String id = "plugin-cat:admin:" + Integer.toUnsignedString(category.hashCode(), 16);
        if (db.one("SELECT id FROM menus WHERE id = ?", id) != null) return id;
        db.update("""
                INSERT INTO menus
                (id, scope, parent_id, label, icon, path, permission, auth_required, sort_order, visible,
                 is_group, source, plugin_id, plugin_key, create_time, update_time)
                VALUES (?, 'admin', NULL, ?, '', '', '', 0, 200, 1, 1, 'plugin', NULL, 'category', ?, ?)
                """, id, category, now, now);
        return id;
    }

    private static String pluginAdminRoutePath(String pluginId, boolean insideAdmin, String rawPath) {
        String path = rawPath == null ? "" : rawPath.trim();
        String query = "";
        int queryIndex = path.indexOf('?');
        if (queryIndex >= 0) {
            query = path.substring(queryIndex + 1);
            path = path.substring(0, queryIndex);
        }
        String route;
        if (insideAdmin) {
            route = "/admin/plugin/" + pluginId;
        } else {
            route = path.startsWith("#") ? path.substring(1) : path;
            if (route.isEmpty()) route = "/plugin/" + pluginId;
        }
        return query.isEmpty() ? route : route + "?" + query;
    }

    private static String menuLabel(String raw, String fallback) {
        String label = Security.sanitize(raw, MAX_LABEL).replaceAll("\\s+", " ").trim();
        if (label.isEmpty()) label = Security.sanitize(fallback, MAX_LABEL);
        return label;
    }

    private static String pluginIcon(String raw, String fallback) {
        String icon = raw == null ? "" : raw.trim();
        if (icon.isEmpty() || !icon.matches(ICON_PATTERN)) return fallback;
        return icon;
    }

    private static int intValue(Object value, int fallback) {
        if (value instanceof Number number) return number.intValue();
        try {
            return Integer.parseInt(String.valueOf(value).trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    public static Map<String, Object> create(Database db, Config config, Map<String, Object> payload) {
        String scope = Authz.str(payload.get("scope")).trim().toLowerCase();
        if (!SCOPES.contains(scope)) throw Web.badRequest("菜单所属端不合法");
        Map<String, Object> data = validate(db, payload, null);
        String now = Security.isoNow();
        String id = Security.nextId(config.snowflakeDataCenter, config.snowflakeMachine);
        db.update("""
                INSERT INTO menus
                (id, scope, parent_id, label, icon, path, permission, auth_required, sort_order, visible,
                 is_group, default_child_id, default_child_in_dropdown, create_time, update_time)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, scope, data.get("parentId"), data.get("label"), data.get("icon"),
                data.get("path"), data.get("permission"), data.get("authRequired"), data.get("sortOrder"),
                data.get("visible"), data.get("isGroup"), data.get("defaultChildId"),
                data.get("defaultChildInDropdown"), now, now);
        return serialize(db.one("SELECT * FROM menus WHERE id = ?", id));
    }

    public static Map<String, Object> update(Database db, String id, Map<String, Object> payload) {
        Map<String, Object> current = db.one("SELECT * FROM menus WHERE id = ?", id);
        if (current == null) throw Web.notFound("菜单不存在");
        if (payload.containsKey("scope")) {
            String requested = Authz.str(payload.get("scope")).trim().toLowerCase();
            if (!requested.equals(Authz.str(current.get("scope")))) {
                throw Web.badRequest("菜单所属端不可修改");
            }
        }
        Map<String, Object> data = validate(db, payload, current);
        db.update("""
                UPDATE menus SET
                  parent_id = ?, label = ?, icon = ?, path = ?, permission = ?,
                  auth_required = ?, is_group = ?, default_child_id = ?, default_child_in_dropdown = ?,
                  sort_order = ?, visible = ?, update_time = ?
                WHERE id = ?
                """, data.get("parentId"), data.get("label"), data.get("icon"),
                data.get("path"), data.get("permission"), data.get("authRequired"), data.get("isGroup"),
                data.get("defaultChildId"), data.get("defaultChildInDropdown"), data.get("sortOrder"),
                data.get("visible"), Security.isoNow(), id);
        String oldParentId = current.get("parent_id") == null ? "" : Authz.str(current.get("parent_id")).trim();
        String newParentId = data.get("parentId") == null ? "" : Authz.str(data.get("parentId")).trim();
        if (!oldParentId.isEmpty() && !oldParentId.equals(newParentId)) {
            db.update("UPDATE menus SET default_child_id = NULL WHERE id = ? AND default_child_id = ?",
                    oldParentId, id);
        }
        return serialize(db.one("SELECT * FROM menus WHERE id = ?", id));
    }

    public static void delete(Database db, String id) {
        Map<String, Object> row = db.one("SELECT * FROM menus WHERE id = ?", id);
        if (row == null) throw Web.notFound("菜单不存在");
        if ("plugin".equals(Authz.str(row.get("source")))) {
            throw Web.conflict("插件注册的菜单会随插件自动同步，可通过隐藏来移除显示");
        }
        db.update("""
                WITH RECURSIVE subtree(id) AS (
                  SELECT id FROM menus WHERE id = ?
                  UNION ALL
                  SELECT m.id FROM menus m JOIN subtree s ON m.parent_id = s.id
                )
                UPDATE menus SET default_child_id = NULL
                WHERE default_child_id IN (SELECT id FROM subtree)
                """, id);
        db.update("""
                WITH RECURSIVE descendants(id) AS (
                  SELECT id FROM menus WHERE parent_id = ?
                  UNION ALL
                  SELECT m.id FROM menus m JOIN descendants d ON m.parent_id = d.id
                )
                DELETE FROM menus WHERE id IN (SELECT id FROM descendants)
                """, id);
        db.update("DELETE FROM menus WHERE id = ?", id);
    }

    private static Map<String, Object> validate(Database db, Map<String, Object> payload,
                                                Map<String, Object> current) {
        String scope = current == null
                ? Authz.str(payload.get("scope")).trim().toLowerCase()
                : Authz.str(current.get("scope"));
        int maxDepth = SCOPE_ADMIN.equals(scope) ? 3 : 2;

        String label = Authz.str(field(payload, current, "label", "label", ""))
                .replaceAll("\\s+", " ").trim();
        if (label.isEmpty()) throw Web.badRequest("菜单名称不能为空");
        if (label.length() > MAX_LABEL) throw Web.badRequest("菜单名称不能超过 " + MAX_LABEL + " 个字符");

        boolean pluginManaged = current != null && "plugin".equals(Authz.str(current.get("source")));
        boolean isGroup = Authz.bool(field(payload, current, "isGroup", "is_group", Boolean.FALSE));
        if (pluginManaged) {
            boolean currentGroup = Authz.bool(current.get("is_group"));
            if (isGroup != currentGroup) {
                throw Web.badRequest("插件菜单类型由插件清单决定，不能修改");
            }
            isGroup = currentGroup;
        }

        String parentRaw = Authz.str(field(payload, current, "parentId", "parent_id", "")).trim();
        String parentId = parentRaw.isEmpty() ? null : parentRaw;
        int parentDepth = 0;
        if (parentId != null) {
            if (current != null && parentId.equals(Authz.str(current.get("id")))) {
                throw Web.badRequest("菜单不能以自己作为上级");
            }
            Map<String, Object> parent = db.one("SELECT * FROM menus WHERE id = ?", parentId);
            if (parent == null) throw Web.badRequest("上级菜单不存在");
            if (!scope.equals(Authz.str(parent.get("scope")))) {
                throw Web.badRequest("上级菜单必须与当前菜单属于同一端");
            }
            if (!Authz.bool(parent.get("is_group"))) {
                throw Web.badRequest("上级菜单必须先设为分组");
            }
            if (current != null && isDescendant(db, Authz.str(current.get("id")), parentId)) {
                throw Web.badRequest("不能将菜单移动到自己的子菜单下");
            }
            parentDepth = menuDepth(db, parentId);
            if (parentDepth >= maxDepth) {
                throw Web.badRequest(SCOPE_ADMIN.equals(scope)
                        ? "最多支持三级菜单，不能继续嵌套"
                        : "最多支持二级菜单，不能挂载到二级菜单下");
            }
        }
        int itemDepth = parentDepth + 1;
        int subtreeHeight = current == null ? 0 : descendantHeight(db, Authz.str(current.get("id")));
        if (itemDepth + subtreeHeight > maxDepth) {
            throw Web.badRequest(SCOPE_ADMIN.equals(scope)
                    ? "最多支持三级菜单，该菜单的子菜单层级将超出限制"
                    : "最多支持二级菜单，该菜单包含子菜单，不能移动为二级菜单");
        }
        if (isGroup && itemDepth >= maxDepth) {
            throw Web.badRequest(SCOPE_ADMIN.equals(scope)
                    ? "后台菜单分组只能作为一级或二级菜单"
                    : "站点菜单分组只能作为一级菜单");
        }
        if (!isGroup && current != null && subtreeHeight > 0) {
            throw Web.badRequest("包含子菜单的菜单必须保持为分组");
        }

        String path;
        if (pluginManaged) {
            String currentPath = Authz.str(current.get("path"));
            String incomingPath = Authz.str(field(payload, current, "path", "path", currentPath)).trim();
            if (incomingPath.startsWith("#")) incomingPath = incomingPath.substring(1);
            if (!incomingPath.equals(currentPath)) {
                throw Web.badRequest("插件菜单路径由插件清单决定，不能修改");
            }
            path = currentPath;
        } else if (isGroup) {
            path = "";
        } else {
            path = normalizePath(Authz.str(field(payload, current, "path", "path", "")), scope);
            if (path.isEmpty()) throw Web.badRequest("非分组菜单必须填写路径");
        }

        String icon = Authz.str(field(payload, current, "icon", "icon", "star")).trim();
        if (SCOPE_ADMIN.equals(scope) && parentId == null) {
            icon = "";
        } else {
            if (icon.isEmpty()) icon = "star";
            if (!icon.matches(ICON_PATTERN)) throw Web.badRequest("图标名称不合法");
        }

        String permission = Authz.str(field(payload, current, "permission", "permission", "")).trim();
        if (pluginManaged) {
            String currentPermission = Authz.str(current.get("permission"));
            if (!permission.equals(currentPermission)) {
                throw Web.badRequest("插件菜单权限由插件决定，不能修改");
            }
            permission = currentPermission;
        } else if (!permission.isEmpty()) {
            if (permission.length() > 128 || !permission.matches("^[A-Za-z0-9:_-]+$")) {
                throw Web.badRequest("权限码不合法");
            }
            if (db.one("SELECT code FROM permissions WHERE code = ? AND status = 'ACTIVE'", permission) == null) {
                throw Web.badRequest("权限码不存在：" + permission);
            }
        }

        int sortFallback = current == null ? 0 : Authz.num(current.get("sort_order"));
        int sortOrder = parseSort(field(payload, current, "sortOrder", "sort_order", sortFallback), sortFallback);
        boolean visible = Authz.bool(field(payload, current, "visible", "visible", Boolean.TRUE));
        boolean authRequired = SCOPE_SITE.equals(scope)
                && Authz.bool(field(payload, current, "authRequired", "auth_required", Boolean.FALSE));
        String defaultChildRaw = Authz.str(field(payload, current, "defaultChildId", "default_child_id", "")).trim();
        String defaultChildId = defaultChildRaw.isEmpty() ? null : defaultChildRaw;
        if (defaultChildId != null) {
            if (!SCOPE_SITE.equals(scope)) throw Web.badRequest("仅站点菜单分组可设置默认子菜单");
            if (!isGroup) throw Web.badRequest("只有分组菜单可以设置默认子菜单");
            if (current == null) throw Web.badRequest("请先保存分组并添加子菜单后再设置默认子菜单");
            Map<String, Object> child = db.one("SELECT * FROM menus WHERE id = ?", defaultChildId);
            boolean validChild = child != null
                    && current.get("id") != null
                    && Authz.str(child.get("parent_id")).equals(Authz.str(current.get("id")))
                    && scope.equals(Authz.str(child.get("scope")))
                    && !Authz.bool(child.get("is_group"));
            if (!validChild) throw Web.badRequest("默认子菜单必须是该分组下的二级菜单");
        }

        boolean defaultChildInDropdown = defaultChildId != null
                && Authz.bool(field(payload, current, "defaultChildInDropdown", "default_child_in_dropdown", Boolean.FALSE));

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("parentId", parentId);
        data.put("label", label);
        data.put("icon", icon);
        data.put("path", path);
        data.put("permission", permission);
        data.put("authRequired", authRequired ? 1 : 0);
        data.put("isGroup", isGroup ? 1 : 0);
        data.put("defaultChildId", defaultChildId);
        data.put("defaultChildInDropdown", defaultChildInDropdown ? 1 : 0);
        data.put("sortOrder", sortOrder);
        data.put("visible", visible ? 1 : 0);
        return data;
    }

    private static int menuDepth(Database db, String id) {
        int depth = 0;
        String cursor = id;
        int guard = 0;
        while (cursor != null && !cursor.isEmpty() && guard++ < 20) {
            Map<String, Object> row = db.one("SELECT parent_id FROM menus WHERE id = ?", cursor);
            if (row == null) break;
            depth += 1;
            cursor = row.get("parent_id") == null ? "" : Authz.str(row.get("parent_id")).trim();
        }
        return depth;
    }

    private static int descendantHeight(Database db, String id) {
        List<Map<String, Object>> children = db.query("SELECT id FROM menus WHERE parent_id = ?", id);
        int height = 0;
        for (Map<String, Object> child : children) {
            height = Math.max(height, 1 + descendantHeight(db, Authz.str(child.get("id"))));
        }
        return height;
    }

    private static boolean isDescendant(Database db, String ancestorId, String nodeId) {
        String cursor = nodeId;
        int guard = 0;
        while (cursor != null && !cursor.isEmpty() && guard++ < 20) {
            if (cursor.equals(ancestorId)) return true;
            Map<String, Object> row = db.one("SELECT parent_id FROM menus WHERE id = ?", cursor);
            if (row == null) return false;
            cursor = row.get("parent_id") == null ? "" : Authz.str(row.get("parent_id")).trim();
        }
        return false;
    }

    private static Object field(Map<String, Object> payload, Map<String, Object> current,
                                String apiKey, String dbKey, Object fallback) {
        if (payload != null && payload.containsKey(apiKey)) return payload.get(apiKey);
        if (current != null && current.containsKey(dbKey)) return current.get(dbKey);
        return fallback;
    }

    private static int parseSort(Object value, int fallback) {
        int parsed = fallback;
        if (value instanceof Number number) {
            parsed = number.intValue();
        } else if (value != null) {
            try {
                parsed = Integer.parseInt(String.valueOf(value).trim());
            } catch (NumberFormatException e) {
                parsed = fallback;
            }
        }
        return Math.max(0, Math.min(9999, parsed));
    }

    private static String normalizePath(String raw, String scope) {
        String path = raw == null ? "" : raw.trim();
        if (path.isEmpty()) return "";
        if (path.length() > 300) throw Web.badRequest("菜单路径过长");
        if (path.startsWith("#")) path = path.substring(1);
        if (path.matches(".*[\\s<>\"'\\\\].*")) {
            throw Web.badRequest("菜单路径不能包含空白或特殊字符");
        }
        if (SCOPE_SITE.equals(scope)) {
            if (path.startsWith("//")) throw Web.badRequest("菜单路径不合法");
            boolean internal = path.startsWith("/");
            boolean external = path.startsWith("http://") || path.startsWith("https://");
            if (!internal && !external) {
                throw Web.badRequest("站点菜单路径需以 / 开头，或为 http(s):// 外链");
            }
        } else {
            if (!path.startsWith("/admin")) {
                throw Web.badRequest("后台菜单路径需以 /admin 开头");
            }
        }
        return path;
    }
}
