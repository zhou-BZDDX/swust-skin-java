package cn.edu.swust.mc.skin;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class MenuRoutes {
    private MenuRoutes() {
    }

    public static void register(App app) {
        Web.Router router = app.router;

        router.get("/api/admin/menus/nav", ctx -> {
            AuthUser user = Auth.requireAdmin(ctx);
            ctx.ok(Map.of("items", Menus.visibleTree(app.db, Menus.SCOPE_ADMIN, user)));
        });

        router.get("/api/admin/menus", ctx -> {
            Auth.requirePermission(ctx, "system:menu:view");
            Map<String, Object> menus = new LinkedHashMap<>();
            menus.put(Menus.SCOPE_SITE, Menus.allTree(app.db, Menus.SCOPE_SITE));
            menus.put(Menus.SCOPE_ADMIN, Menus.allTree(app.db, Menus.SCOPE_ADMIN));
            List<Map<String, Object>> permissions = Roles.permissions(app.db).stream().map(row -> {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("code", Authz.str(row.get("code")));
                item.put("name", Authz.str(row.get("name")));
                item.put("module", Authz.str(row.get("module")));
                item.put("description", row.get("description") == null ? "" : Authz.str(row.get("description")));
                return item;
            }).toList();
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("menus", menus);
            data.put("permissions", permissions);
            ctx.ok(data);
        });

        router.post("/api/admin/menus", ctx -> {
            Auth.requirePermission(ctx, "system:menu:create");
            ctx.ok(Map.of("menu", Menus.create(app.db, app.config, ctx.json())), 201);
        });

        router.put("/api/admin/menus/:id", ctx -> {
            Auth.requirePermission(ctx, "system:menu:edit");
            ctx.ok(Map.of("menu", Menus.update(app.db, ctx.param("id"), ctx.json())));
        });

        router.delete("/api/admin/menus/:id", ctx -> {
            Auth.requirePermission(ctx, "system:menu:delete");
            Menus.delete(app.db, ctx.param("id"));
            ctx.ok(Map.of("deleted", true));
        });
    }
}
