package cn.edu.swust.mc.skin;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class Menus {
    public static final String SCOPE_SITE = "site";
    public static final String SCOPE_ADMIN = "admin";
    private static final Set<String> SCOPES = Set.of(SCOPE_SITE, SCOPE_ADMIN);
    private static final String SEED_VERSION = "1";
    private static final String ICON_PATTERN = "^[a-zA-Z][a-zA-Z0-9-]{0,31}$";
    private static final int MAX_LABEL = 24;

    private static final List<String> MENU_PERMISSIONS = List.of(
            "system:menu:view",
            "system:menu:create",
            "system:menu:edit",
            "system:menu:delete"
    );

    private Menus() {
    }

    public static void seed(Database db) {
        if (!SEED_VERSION.equals(Settings.get(db, "menus_seed_version"))) {
            seedDefaults(db);
            Settings.set(db, "menus_seed_version", SEED_VERSION);
        }
        if (!"1".equals(Settings.get(db, "menu_permissions_v1"))) {
            grantAdminPermissions(db);
            Settings.set(db, "menu_permissions_v1", "1");
        }
    }

    private static void seedDefaults(Database db) {
        // 站点前台菜单
        seedItem(db, "menu-site-home", SCOPE_SITE, null, "首页", "home", "/", "", false, 10);
        seedItem(db, "menu-site-library", SCOPE_SITE, null, "皮肤库", "library", "/library", "", false, 20);
        seedItem(db, "menu-site-players", SCOPE_SITE, null, "我的角色", "user", "/players", "", true, 30);
        seedItem(db, "menu-site-closet", SCOPE_SITE, null, "衣柜", "closet", "/closet", "", true, 40);

        // 后台侧栏菜单：一级为分类分组，二级为具体页面
        seedItem(db, "menu-admin-group-workspace", SCOPE_ADMIN, null, "工作台", "layers", "", "", false, 10);
        seedItem(db, "menu-admin-overview", SCOPE_ADMIN, "menu-admin-group-workspace", "概览", "layers", "/admin", "", false, 10);

        seedItem(db, "menu-admin-group-users", SCOPE_ADMIN, null, "用户与权限", "shield", "", "", false, 20);
        seedItem(db, "menu-admin-users", SCOPE_ADMIN, "menu-admin-group-users", "用户管理", "users", "/admin/users", "system:user:view", false, 10);
        seedItem(db, "menu-admin-roles", SCOPE_ADMIN, "menu-admin-group-users", "角色管理", "shield", "/admin/roles", "system:role:view", false, 20);

        seedItem(db, "menu-admin-group-skin", SCOPE_ADMIN, null, "皮肤站", "image", "", "", false, 30);
        seedItem(db, "menu-admin-players", SCOPE_ADMIN, "menu-admin-group-skin", "角色档案", "user", "/admin/players", "skin:player:view", false, 10);
        seedItem(db, "menu-admin-textures", SCOPE_ADMIN, "menu-admin-group-skin", "材质管理", "image", "/admin/textures", "skin:texture:view", false, 20);

        seedItem(db, "menu-admin-group-services", SCOPE_ADMIN, null, "社团服务", "server", "", "", false, 40);
        seedItem(db, "menu-admin-mc-servers", SCOPE_ADMIN, "menu-admin-group-services", "MC 服务器", "server", "/admin/minecraft-servers", "plugin:minecraft-server:use", false, 10);

        seedItem(db, "menu-admin-group-extensions", SCOPE_ADMIN, null, "插件与扩展", "plugin", "", "", false, 50);
        seedItem(db, "menu-admin-plugins", SCOPE_ADMIN, "menu-admin-group-extensions", "插件管理", "plugin", "/admin/plugins", "skin:plugin:view", false, 10);
        seedItem(db, "menu-admin-api-keys", SCOPE_ADMIN, "menu-admin-group-extensions", "API 密钥", "key", "/admin/api-keys", "system:user:view", false, 20);

        seedItem(db, "menu-admin-group-system", SCOPE_ADMIN, null, "系统", "settings", "", "", false, 60);
        seedItem(db, "menu-admin-settings", SCOPE_ADMIN, "menu-admin-group-system", "站点设置", "settings", "/admin/settings", "system:setting:view", false, 10);
        seedItem(db, "menu-admin-monitor", SCOPE_ADMIN, "menu-admin-group-system", "服务器监控", "cpu", "/admin/monitor", "system:setting:view", false, 20);
        seedItem(db, "menu-admin-logs", SCOPE_ADMIN, "menu-admin-group-system", "系统日志", "terminal", "/admin/logs", "system:setting:view", false, 30);
        seedItem(db, "menu-admin-menus", SCOPE_ADMIN, "menu-admin-group-system", "菜单管理", "menu", "/admin/menus", "system:menu:view", false, 40);
    }

    private static void seedItem(Database db, String id, String scope, String parentId, String label, String icon,
                                 String path, String permission, boolean authRequired, int sortOrder) {
        String now = Security.isoNow();
        db.update("""
                INSERT OR IGNORE INTO menus
                (id, scope, parent_id, label, icon, path, permission, auth_required, sort_order, visible,
                 create_time, update_time)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 1, ?, ?)
                """, id, scope, parentId, label, icon, path, permission, authRequired ? 1 : 0,
                sortOrder, now, now);
    }

    private static void grantAdminPermissions(Database db) {
        Map<String, Object> role = db.one("SELECT id, permissions FROM roles WHERE id = ?", Authz.ADMIN_ID);
        if (role == null) return;
        List<String> permissions = new ArrayList<>(
                Authz.stringList(Authz.parseJson(role.get("permissions"), List.of())));
        if (permissions.contains("*")) return;
        boolean changed = false;
        for (String code : MENU_PERMISSIONS) {
            if (permissions.contains(code)) continue;
            permissions.add(code);
            changed = true;
        }
        if (!changed) return;
        db.update("UPDATE roles SET permissions = ?, update_time = ?, version = version + 1 WHERE id = ?",
                Json.stringify(permissions), Security.isoNow(), Authz.ADMIN_ID);
    }

    public static List<Map<String, Object>> allTree(Database db, String scope) {
        if (!SCOPES.contains(scope)) throw Web.badRequest("菜单所属端不合法");
        List<Map<String, Object>> rows = db.query(
                "SELECT * FROM menus WHERE scope = ? ORDER BY sort_order ASC, create_time ASC, id ASC", scope);
        return tree(rows, false);
    }

    public static List<Map<String, Object>> visibleTree(Database db, String scope, AuthUser user) {
        if (!SCOPES.contains(scope)) return List.of();
        List<Map<String, Object>> rows = db.query("""
                SELECT * FROM menus WHERE scope = ? AND visible = 1
                ORDER BY sort_order ASC, create_time ASC, id ASC
                """, scope);
        List<Map<String, Object>> filtered = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            if (SCOPE_SITE.equals(scope) && Authz.bool(row.get("auth_required")) && user == null) continue;
            if (!canSee(db, user, Authz.str(row.get("permission")))) continue;
            filtered.add(row);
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
        item.put("sortOrder", Authz.num(row.get("sort_order")));
        item.put("visible", Authz.bool(row.get("visible")));
        item.put("createTime", Authz.str(row.get("create_time")));
        item.put("updateTime", Authz.str(row.get("update_time")));
        return item;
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
                 create_time, update_time)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, scope, data.get("parentId"), data.get("label"), data.get("icon"), data.get("path"),
                data.get("permission"), data.get("authRequired"), data.get("sortOrder"), data.get("visible"),
                now, now);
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
                  auth_required = ?, sort_order = ?, visible = ?, update_time = ?
                WHERE id = ?
                """, data.get("parentId"), data.get("label"), data.get("icon"), data.get("path"),
                data.get("permission"), data.get("authRequired"), data.get("sortOrder"), data.get("visible"),
                Security.isoNow(), id);
        return serialize(db.one("SELECT * FROM menus WHERE id = ?", id));
    }

    public static void delete(Database db, String id) {
        Map<String, Object> row = db.one("SELECT id FROM menus WHERE id = ?", id);
        if (row == null) throw Web.notFound("菜单不存在");
        db.update("DELETE FROM menus WHERE parent_id = ?", id);
        db.update("DELETE FROM menus WHERE id = ?", id);
    }

    private static Map<String, Object> validate(Database db, Map<String, Object> payload,
                                                Map<String, Object> current) {
        String scope = current == null
                ? Authz.str(payload.get("scope")).trim().toLowerCase()
                : Authz.str(current.get("scope"));

        String label = Authz.str(field(payload, current, "label", "label", ""))
                .replaceAll("\\s+", " ").trim();
        if (label.isEmpty()) throw Web.badRequest("菜单名称不能为空");
        if (label.length() > MAX_LABEL) throw Web.badRequest("菜单名称不能超过 " + MAX_LABEL + " 个字符");

        String icon = Authz.str(field(payload, current, "icon", "icon", "star")).trim();
        if (icon.isEmpty()) icon = "star";
        if (!icon.matches(ICON_PATTERN)) throw Web.badRequest("图标名称不合法");

        String path = normalizePath(Authz.str(field(payload, current, "path", "path", "")), scope);

        String parentRaw = Authz.str(field(payload, current, "parentId", "parent_id", "")).trim();
        String parentId = parentRaw.isEmpty() ? null : parentRaw;
        boolean hasChildren = false;
        if (current != null) {
            Map<String, Object> count = db.one(
                    "SELECT COUNT(*) AS count FROM menus WHERE parent_id = ?", current.get("id"));
            hasChildren = count != null && Authz.num(count.get("count")) > 0;
        }
        if (parentId != null) {
            if (current != null && parentId.equals(Authz.str(current.get("id")))) {
                throw Web.badRequest("菜单不能以自己作为上级");
            }
            if (hasChildren) throw Web.badRequest("该菜单包含子菜单，不能移动为二级菜单");
            Map<String, Object> parent = db.one("SELECT * FROM menus WHERE id = ?", parentId);
            if (parent == null) throw Web.badRequest("上级菜单不存在");
            if (!scope.equals(Authz.str(parent.get("scope")))) {
                throw Web.badRequest("上级菜单必须与当前菜单属于同一端");
            }
            String grandParent = parent.get("parent_id") == null ? "" : Authz.str(parent.get("parent_id")).trim();
            if (!grandParent.isEmpty()) throw Web.badRequest("最多支持二级菜单，不能挂载到二级菜单下");
            if (path.isEmpty()) throw Web.badRequest("二级菜单必须填写路径");
        }

        String permission = Authz.str(field(payload, current, "permission", "permission", "")).trim();
        if (!permission.isEmpty()) {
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

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("parentId", parentId);
        data.put("label", label);
        data.put("icon", icon);
        data.put("path", path);
        data.put("permission", permission);
        data.put("authRequired", authRequired ? 1 : 0);
        data.put("sortOrder", sortOrder);
        data.put("visible", visible ? 1 : 0);
        return data;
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
