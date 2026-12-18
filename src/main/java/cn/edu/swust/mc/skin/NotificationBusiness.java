package cn.edu.swust.mc.skin;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 平台「通知管理 → 业务通知」：插件通知能力注册中心。
 *
 * <p>插件在 plugin.json 中声明 {@code notification} 后会自动出现在这里。
 * 本页只负责展示插件信息、维护通知能力的总开关并提供插件通知管理页跳转，
 * 具体通知配置与发送逻辑仍由各插件自行管理；插件通过
 * {@link cn.edu.swust.mc.skin.plugin.PluginContext#notificationCapabilityEnabled()} 读取总开关。</p>
 */
public final class NotificationBusiness {
    public static final String SETTING_PREFIX = "plugin_notification_enabled:";
    private static final int DEFAULT_ORDER = 50;

    private final App app;
    private final Database db;

    public NotificationBusiness(App app) {
        this.app = app;
        this.db = app.db;
    }

    /** 插件清单中是否声明了通知能力。 */
    public static boolean declared(Map<String, Object> manifest) {
        return manifest != null && manifest.get("notification") instanceof Map<?, ?>;
    }

    private static boolean defaultEnabled(Map<String, Object> manifest) {
        Object raw = manifest == null ? null : manifest.get("notification");
        if (!(raw instanceof Map<?, ?> notification)) return true;
        return !notification.containsKey("enabledByDefault") || Authz.bool(notification.get("enabledByDefault"));
    }

    /**
     * 读取插件通知能力总开关。未声明通知能力的插件始终返回 true；
     * 已声明但尚未保存过开关状态时使用清单中的 enabledByDefault（默认 true）。
     */
    public static boolean capabilityEnabled(Database db, String pluginId, Map<String, Object> manifest) {
        if (!declared(manifest)) return true;
        Map<String, Object> row = db.one("SELECT value FROM settings WHERE key = ?", SETTING_PREFIX + pluginId);
        if (row != null) return Authz.bool(row.get("value"));
        return defaultEnabled(manifest);
    }

    public Map<String, Object> view() {
        List<Map<String, Object>> items = new ArrayList<>();
        for (Map<String, Object> source : app.plugins.notificationSources()) {
            Object raw = source.get("notification");
            if (!(raw instanceof Map<?, ?> notification)) continue;
            String pluginId = Authz.str(source.get("id"));
            Map<String, Object> manifest = Map.of("notification", notification);
            boolean pluginEnabled = Authz.bool(source.get("enabled"));
            boolean loaded = Authz.bool(source.get("loaded"));
            String icon = Authz.str(notification.get("icon")).trim();
            int order = notification.get("order") instanceof Number number ? number.intValue() : DEFAULT_ORDER;
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("pluginId", pluginId);
            item.put("pluginName", Authz.str(source.get("name")));
            item.put("pluginVersion", Authz.str(source.get("version")));
            item.put("pluginDescription", Authz.str(source.get("description")));
            item.put("pluginAuthor", Authz.str(source.get("author")));
            item.put("pluginEnabled", pluginEnabled);
            item.put("loaded", loaded);
            item.put("available", pluginEnabled && loaded);
            item.put("loadError", source.get("error") == null ? null : Authz.str(source.get("error")));
            item.put("capabilityTitle", Authz.str(notification.get("title")));
            item.put("capabilityDescription", Authz.str(notification.get("description")));
            item.put("icon", icon.isEmpty() ? "bell" : icon);
            item.put("managerPath", Authz.str(notification.get("managerPath")));
            item.put("enabled", capabilityEnabled(db, pluginId, manifest));
            item.put("enabledByDefault", defaultEnabled(manifest));
            item.put("order", order);
            items.add(item);
        }
        items.sort(Comparator
                .comparingInt((Map<String, Object> item) -> Authz.num(item.get("order")))
                .thenComparing(item -> Authz.str(item.get("pluginName")), String.CASE_INSENSITIVE_ORDER));
        Map<String, Object> business = new LinkedHashMap<>();
        business.put("smtpReady", app.mail.ready());
        business.put("items", items);
        business.put("total", items.size());
        return business;
    }

    public synchronized Map<String, Object> setEnabled(String pluginId, boolean enabled) {
        String id = pluginId == null ? "" : pluginId.trim();
        Map<String, Object> target = null;
        for (Map<String, Object> source : app.plugins.notificationSources()) {
            if (id.equals(Authz.str(source.get("id"))) && source.get("notification") instanceof Map<?, ?>) {
                target = source;
                break;
            }
        }
        if (target == null) throw Web.notFound("该插件未声明通知能力");
        if (!(Authz.bool(target.get("enabled")) && Authz.bool(target.get("loaded")))) {
            throw Web.conflict("插件未启用，无法切换通知能力");
        }
        Settings.set(db, SETTING_PREFIX + id, enabled ? "1" : "0");
        return view();
    }
}
