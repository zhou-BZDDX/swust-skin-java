package cn.edu.swust.mc.skin.plugins.feedback;

import cn.edu.swust.mc.skin.AuthUser;
import cn.edu.swust.mc.skin.Web;
import cn.edu.swust.mc.skin.plugin.PluginContext;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 反馈通知：通过平台通知事件触发梦璃（QQ 机器人）等渠道。
 *
 * <p>本类不再直接发邮件，而是注册 {@code feedback.*} 通知事件并调用
 * {@link PluginContext#emitNotification(String, Map)}，由平台「通知管理 → 机器人通知」
 * 中订阅了对应事件的渠道统一投递与记录。插件通知能力总开关由平台
 * 「通知管理 → 业务通知」维护。</p>
 */
final class FeedbackNotifier {

    static final String EVENT_CREATED = "feedback.created";
    static final String EVENT_ASSIGNEE_ADDED = "feedback.assignee.added";
    static final String EVENT_ASSIGNEE_REMOVED = "feedback.assignee.removed";
    static final String EVENT_CONCLUDED = "feedback.concluded";

    private static final Map<String, String> TYPE_LABELS = Map.of(
            "bug", "缺陷反馈", "suggestion", "功能建议", "question", "使用咨询", "other", "其他");
    private static final Map<String, String> SEVERITY_LABELS = Map.of(
            "low", "轻微", "normal", "一般", "high", "严重", "critical", "致命");
    private static final Map<String, String> STATUS_LABELS = Map.of(
            "pending", "待处理", "processing", "处理中", "resolved", "已解决",
            "rejected", "不予处理", "archived", "已归档");

    private static final List<Map<String, String>> EVENT_DEFS = List.of(
            eventDef(EVENT_CREATED, "新反馈提交", "用户提交新的问题反馈时触发"),
            eventDef(EVENT_ASSIGNEE_ADDED, "反馈新增处理人", "反馈被指派或新增处理人时触发"),
            eventDef(EVENT_ASSIGNEE_REMOVED, "反馈移除处理人", "反馈移除处理人时触发"),
            eventDef(EVENT_CONCLUDED, "反馈结论通知", "状态变更为「已解决」或「不予处理」时触发")
    );

    private final FeedbackStore store;
    private final PluginContext context;

    FeedbackNotifier(FeedbackStore store, PluginContext context) {
        this.store = store;
        this.context = context;
    }

    /** 注册插件通知事件，供平台「机器人通知 → 已接入通知事件」展示与订阅。 */
    void registerEvents() {
        for (Map<String, String> event : EVENT_DEFS) {
            try {
                context.registerNotificationEvent(event.get("key"), event.get("label"), event.get("description"));
            } catch (Throwable e) {
                context.warn("注册通知事件失败（" + event.get("key") + "）：" + e.getMessage());
            }
        }
    }

    /** 平台「通知管理 → 业务通知」中的插件通知能力总开关。 */
    boolean capabilityEnabled() {
        try {
            return context.notificationCapabilityEnabled();
        } catch (Throwable e) {
            return true;
        }
    }

    /** 插件自身的通知开关，保存在 notifications.json。 */
    boolean pluginEnabled() {
        Object stored = store.notifications().get("enabled");
        return stored == null || truthy(stored);
    }

    boolean available() {
        return capabilityEnabled() && pluginEnabled();
    }

    // ------------------------------------------------------------------ 设置

    synchronized Map<String, Object> settingsForAdmin() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("enabled", pluginEnabled());
        result.put("capabilityEnabled", capabilityEnabled());
        result.put("available", capabilityEnabled() && pluginEnabled());
        result.put("events", new ArrayList<>(EVENT_DEFS));
        result.put("platformPath", "#/admin/notifications?tab=bots");
        return result;
    }

    synchronized Map<String, Object> saveSettings(Map<String, Object> body) {
        Map<String, Object> next = new LinkedHashMap<>();
        next.put("enabled", !body.containsKey("enabled") || truthy(body.get("enabled")));
        store.writeNotifications(next);
        return settingsForAdmin();
    }

    /** 操作前预览：当前是否具备发送机器人通知的条件。 */
    Map<String, Object> previewRecipients(List<Map<String, Object>> categoryAssignees, String actorId) {
        boolean enabled = pluginEnabled();
        boolean capability = capabilityEnabled();
        boolean available = enabled && capability;
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("available", available);
        result.put("recipients", 0);
        result.put("sendAllowed", available);
        result.put("sendRemaining", 0);
        result.put("capabilityEnabled", capability);
        result.put("enabled", enabled);
        return result;
    }

    /** 兼容旧前端接口：机器人通知无个人发送配额，只反映通知能力是否可用。 */
    Map<String, Object> sendQuota(String userId) {
        boolean enabled = pluginEnabled();
        boolean capability = capabilityEnabled();
        boolean available = enabled && capability;
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("limit", 0);
        result.put("remaining", 0);
        result.put("allowed", available);
        result.put("capabilityEnabled", capability);
        result.put("enabled", enabled);
        return result;
    }

    /** 发送测试通知：触发「新反馈提交」测试事件，便于在平台通知渠道中验证投递。 */
    void sendTest(AuthUser user) {
        if (!capabilityEnabled()) {
            throw new Web.HttpError(409, "notification_disabled",
                    "平台已在「通知管理 → 业务通知」中停用问题反馈插件的通知能力，请先启用");
        }
        if (!pluginEnabled()) {
            throw new Web.HttpError(409, "notification_disabled",
                    "问题反馈通知已在插件通知设置中停用，请先启用");
        }
        Map<String, Object> doc = FeedbackStore.row();
        doc.put("id", "test");
        doc.put("title", "这是一封测试通知");
        doc.put("authorName", user == null ? "管理员" : FeedbackService.displayName(user));
        doc.put("categoryName", "测试分类");
        doc.put("type", "bug");
        doc.put("severity", "normal");
        doc.put("status", "pending");
        doc.put("assignees", new ArrayList<Map<String, Object>>());
        emit(EVENT_CREATED, doc, "这是一条来自问题反馈插件的测试通知，收到即表示机器人通知配置可用。", "测试通知");
    }

    // ------------------------------------------------------------------ 事件

    /** 新反馈提交：通知订阅了「新反馈提交」事件的机器人渠道。 */
    void onSubmit(Map<String, Object> doc, String actorId) {
        if (!available()) return;
        String title = str(doc.get("title"));
        String message = "用户「" + str(doc.get("authorName")) + "」提交了新的问题反馈。";
        emit(EVENT_CREATED, doc, message, "新问题反馈：" + title);
    }

    /** 处理人名单变化：新增与移除分别触发对应事件。 */
    void onAssigneesChanged(Map<String, Object> doc, List<Map<String, Object>> added,
                            List<Map<String, Object>> removed, String actorId) {
        if (!available()) return;
        if (added != null && !added.isEmpty()) {
            emit(EVENT_ASSIGNEE_ADDED, doc, "新增处理人：" + names(added), "反馈新增处理人", personIds(added));
        }
        if (removed != null && !removed.isEmpty()) {
            emit(EVENT_ASSIGNEE_REMOVED, doc, "移除处理人：" + names(removed), "反馈移除处理人", personIds(removed));
        }
    }

    /** 管理员给出结论（已解决 / 不予处理）时触发结论通知。 */
    void onConcluded(Map<String, Object> doc, String status, String actorId) {
        if (!available()) return;
        String label = STATUS_LABELS.getOrDefault(status, status);
        String authorId = str(doc.get("authorId")).trim();
        emit(EVENT_CONCLUDED, doc, "管理员已将反馈标记为「" + label + "」。", "反馈结论：" + label,
                authorId.isEmpty() ? List.of() : List.of(authorId));
    }

    // ------------------------------------------------------------------ 平台事件

    private void emit(String event, Map<String, Object> doc, String message, String title) {
        emit(event, doc, message, title, List.of());
    }

    private void emit(String event, Map<String, Object> doc, String message, String title,
                      List<String> notifyUserIds) {
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("title", title);
            payload.put("content", content(doc, message));
            payload.put("feedbackId", str(doc.get("id")));
            payload.put("feedbackTitle", str(doc.get("title")));
            payload.put("author", str(doc.get("authorName")));
            payload.put("category", categoryName(doc));
            payload.put("type", TYPE_LABELS.getOrDefault(str(doc.get("type")), str(doc.get("type"))));
            payload.put("severity", SEVERITY_LABELS.getOrDefault(str(doc.get("severity")), str(doc.get("severity"))));
            payload.put("status", STATUS_LABELS.getOrDefault(str(doc.get("status")), str(doc.get("status"))));
            payload.put("assignees", assigneeNames(doc));
            payload.put("message", message == null ? "" : message);
            if (notifyUserIds != null && !notifyUserIds.isEmpty()) {
                payload.put("notifyUserIds", notifyUserIds);
            }
            context.emitNotification(event, payload);
        } catch (Throwable e) {
            context.warn("反馈通知触发失败（" + event + "）：" + e.getMessage());
        }
    }

    private String content(Map<String, Object> doc, String message) {
        StringBuilder builder = new StringBuilder();
        builder.append(message == null ? "" : message).append('\n');
        builder.append("反馈：").append(str(doc.get("title"))).append('\n');
        builder.append("分类：").append(categoryName(doc))
                .append(" · 类型：").append(TYPE_LABELS.getOrDefault(str(doc.get("type")), str(doc.get("type"))))
                .append(" · 严重程度：").append(SEVERITY_LABELS.getOrDefault(str(doc.get("severity")), str(doc.get("severity"))))
                .append('\n');
        builder.append("当前状态：").append(STATUS_LABELS.getOrDefault(str(doc.get("status")), str(doc.get("status")))).append('\n');
        builder.append("处理人：").append(assigneeNames(doc)).append('\n');
        builder.append("提交人：").append(str(doc.get("authorName")));
        return builder.toString();
    }

    private static Map<String, String> eventDef(String key, String label, String description) {
        Map<String, String> event = new LinkedHashMap<>();
        event.put("key", key);
        event.put("label", label);
        event.put("description", description);
        return event;
    }

    private static String categoryName(Map<String, Object> doc) {
        String category = str(doc.get("categoryName"));
        return category.isBlank() ? "未分类" : category;
    }

    private static List<String> personIds(List<Map<String, Object>> people) {
        List<String> ids = new ArrayList<>();
        for (Map<String, Object> person : people) {
            String id = str(person.get("id")).trim();
            if (!id.isEmpty() && !ids.contains(id)) ids.add(id);
        }
        return ids;
    }

    private static String names(List<Map<String, Object>> people) {
        List<String> names = new ArrayList<>();
        for (Map<String, Object> person : people) {
            String name = str(person.get("name"));
            if (!name.isBlank()) names.add(name);
        }
        return names.isEmpty() ? "未指派" : String.join("、", names);
    }

    private static String assigneeNames(Map<String, Object> doc) {
        List<String> names = new ArrayList<>();
        if (doc.get("assignees") instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> map) {
                    String name = str(map.get("name"));
                    if (!name.isBlank()) names.add(name);
                }
            }
        }
        return names.isEmpty() ? "尚未指派" : String.join("、", names);
    }

    private static boolean truthy(Object value) {
        if (value instanceof Boolean bool) return bool;
        return value != null && ("true".equalsIgnoreCase(String.valueOf(value)) || "1".equals(String.valueOf(value)));
    }

    private static String str(Object value) {
        return value == null ? "" : String.valueOf(value);
    }
}
