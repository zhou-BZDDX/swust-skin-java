package cn.edu.swust.mc.skin;

import java.util.LinkedHashMap;
import java.util.Map;

public final class NotificationRoutes {
    private NotificationRoutes() {
    }

    public static void register(App app) {
        Web.Router router = app.router;

        router.get("/api/admin/notifications", ctx -> {
            Auth.requirePermission(ctx, "system:notification:view");
            ctx.ok(app.notifications.overview(ctx.user));
        });

        router.put("/api/admin/notifications/email", ctx -> {
            Auth.requirePermission(ctx, "system:notification:edit");
            app.notifications.saveEmail(ctx.json());
            ctx.ok(channelResult(app));
        });

        router.post("/api/admin/notifications/email/test", ctx -> {
            Auth.requirePermission(ctx, "system:notification:test");
            Map<String, Object> body = ctx.json();
            ctx.ok(app.notifications.testEmail(Authz.str(body.get("to")), ctx.user));
        });

        router.put("/api/admin/notifications/templates", ctx -> {
            Auth.requirePermission(ctx, "system:notification:edit");
            ctx.ok(Map.of("templates", app.notifications.saveTemplates(ctx.json())));
        });

        router.get("/api/admin/notifications/business", ctx -> {
            Auth.requirePermission(ctx, "system:notification:view");
            ctx.ok(app.notifications.business().view());
        });

        router.put("/api/admin/notifications/business/:pluginId", ctx -> {
            Auth.requirePermission(ctx, "system:notification:edit");
            Map<String, Object> body = ctx.json();
            if (!body.containsKey("enabled")) throw Web.badRequest("请提供 enabled");
            app.notifications.business().setEnabled(ctx.param("pluginId"), Authz.bool(body.get("enabled")));
            ctx.ok(businessResult(app));
        });

        router.post("/api/admin/notifications/bots", ctx -> {
            Auth.requirePermission(ctx, "system:notification:edit");
            Map<String, Object> bot = app.notifications.createBot(ctx.json());
            ctx.ok(channelResult(app, "bot", bot), 201);
        });

        router.get("/api/admin/notifications/bots/mengli-targets", ctx -> {
            Auth.requirePermission(ctx, "system:notification:view");
            ctx.ok(app.notifications.botTargets());
        });

        // 临时配置测试必须注册在 /bots/:id 之前，避免被参数路由吞掉。
        router.post("/api/admin/notifications/bots/test", ctx -> {
            Auth.requirePermission(ctx, "system:notification:test");
            ctx.ok(app.notifications.testBot(null, ctx.json()));
        });

        router.put("/api/admin/notifications/bots/:id", ctx -> {
            Auth.requirePermission(ctx, "system:notification:edit");
            Map<String, Object> bot = app.notifications.updateBot(ctx.param("id"), ctx.json());
            ctx.ok(channelResult(app, "bot", bot));
        });

        router.delete("/api/admin/notifications/bots/:id", ctx -> {
            Auth.requirePermission(ctx, "system:notification:edit");
            app.notifications.deleteBot(ctx.param("id"));
            ctx.ok(channelResult(app, "deleted", true));
        });

        router.post("/api/admin/notifications/bots/:id/test", ctx -> {
            Auth.requirePermission(ctx, "system:notification:test");
            ctx.ok(app.notifications.testBot(ctx.param("id"), ctx.json()));
        });

        router.get("/api/admin/notifications/logs", ctx -> {
            Auth.requirePermission(ctx, "system:notification:view");
            ctx.ok(app.notifications.logs(ctx.query));
        });

        router.delete("/api/admin/notifications/logs", ctx -> {
            Auth.requirePermission(ctx, "system:notification:edit");
            ctx.ok(Map.of("deleted", app.notifications.clearLogs()));
        });
    }

    private static Map<String, Object> channelResult(App app) {
        return channelResult(app, "email", app.notifications.emailView());
    }

    private static Map<String, Object> businessResult(App app) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("business", app.notifications.business().view());
        return result;
    }

    private static Map<String, Object> channelResult(App app, String key, Object value) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put(key, value);
        result.put("summary", app.notifications.summary());
        return result;
    }
}
