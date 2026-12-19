package cn.edu.swust.mc.skin.plugins.activity;

import cn.edu.swust.mc.skin.Config;
import cn.edu.swust.mc.skin.plugin.PluginContext;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 活动通知：通过平台「通知管理 → 机器人通知」事件发送活动发布、证明信息核对与证明发放提醒。
 *
 * <p>所有调用都会吞掉宿主旧版本缺少通知接口时的异常，避免影响活动主流程。</p>
 */
final class ActivityNotifier {
    static final String EVENT_PUBLISHED = "activity.published";
    static final String EVENT_PROOF_INFO_CHECK = "activity.proof.info_check";
    static final String EVENT_PROOF_ISSUED = "activity.proof.issued";

    private final PluginContext context;
    private final String activityUrl;
    private final String mineUrl;

    ActivityNotifier(PluginContext context) {
        this.context = context;
        String base = "";
        try {
            String configured = new Config().baseUrl;
            base = configured == null ? "" : configured.trim().replaceAll("/+$", "");
        } catch (Throwable ignored) {
            // 读取不到站点地址时使用站内相对链接
        }
        this.activityUrl = base + "/#/plugin/activity";
        this.mineUrl = base + "/#/plugin/activity?tab=mine";
    }

    static void register(PluginContext context) {
        registerEvent(context, EVENT_PUBLISHED, "活动发布通知",
                "活动开放报名或重新开放时触发");
        registerEvent(context, EVENT_PROOF_INFO_CHECK, "活动证明信息核对通知",
                "参与核验通过后提醒社员核对活动证明身份信息");
        registerEvent(context, EVENT_PROOF_ISSUED, "活动证明发放通知",
                "盖章活动证明上传后通知名单内社员下载");
    }

    private static void registerEvent(PluginContext context, String event, String label, String description) {
        try {
            context.registerNotificationEvent(event, label, description);
        } catch (Throwable e) {
            context.warn("注册活动通知事件失败（" + event + "）：" + e.getMessage());
        }
    }

    private boolean enabled() {
        try {
            return context.notificationCapabilityEnabled();
        } catch (Throwable e) {
            return true;
        }
    }

    /** 活动发布 / 重新开放：广播给订阅了活动发布通知的机器人渠道。 */
    void onActivityPublished(Map<String, Object> activity) {
        if (activity == null || !enabled()) return;
        String label = text(activity.get("title"));
        if (label.isEmpty()) label = "新的社团活动";
        String summary = text(activity.get("summary"));
        String location = text(activity.get("location"));
        String start = displayTime(activity.get("startTime"));
        String end = displayTime(activity.get("endTime"));
        String signupEnd = displayTime(activity.get("signupEnd"));

        List<String> lines = new ArrayList<>();
        lines.add("活动「" + label + "」已开放报名。");
        if (!summary.isEmpty()) lines.add("简介：" + summary);
        if (!start.isEmpty()) lines.add("时间：" + start + (end.isEmpty() ? "" : " – " + end));
        if (!location.isEmpty()) lines.add("地点：" + location);
        if (!signupEnd.isEmpty()) lines.add("报名截止：" + signupEnd);
        lines.add("前往「社团活动 → 活动广场」查看详情并报名。");
        String content = String.join("\n", lines);

        StringBuilder markdown = new StringBuilder();
        markdown.append("# 活动发布：").append(label).append("\n\n");
        if (!summary.isEmpty()) markdown.append("> ").append(summary).append("\n\n");
        if (!start.isEmpty()) {
            markdown.append("- 活动时间：").append(start);
            if (!end.isEmpty()) markdown.append(" – ").append(end);
            markdown.append("\n");
        }
        if (!location.isEmpty()) markdown.append("- 地点：").append(location).append("\n");
        if (!signupEnd.isEmpty()) markdown.append("- 报名截止：").append(signupEnd).append("\n");
        if (!activityUrl.isBlank()) markdown.append("\n[前往活动广场](").append(activityUrl).append(")");

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("title", "活动发布：" + label);
        payload.put("content", content);
        payload.put("markdown", markdown.toString().trim());
        payload.put("url", activityUrl);
        payload.put("activityId", text(activity.get("id")));
        payload.put("activityTitle", label);
        payload.put("summary", summary);
        payload.put("startTime", start);
        payload.put("endTime", end);
        payload.put("location", location);
        payload.put("signupEnd", signupEnd);
        emit(EVENT_PUBLISHED, payload);
    }

    /** 参与核验通过：提醒新通过的参与者核对活动证明所用身份信息与参与设置。 */
    void onProofInfoCheck(Map<String, Object> activity, List<String> userIds) {
        if (!enabled()) return;
        List<String> ids = cleanUserIds(userIds);
        if (ids.isEmpty()) return;
        String label = activity == null ? "" : text(activity.get("title"));
        if (label.isEmpty()) label = "社团活动";
        String title = "活动证明信息核对：" + label;
        String first = "你在「" + label + "」的参与已核验通过。";
        String second = "请前往「我的活动 → 身份与参与」核对用于活动证明的姓名、学号、班级及参与设置。";
        String third = "若证明信息不完整，请先到「个人资料」补充；信息确认后即可生成或领取活动证明。";
        String content = first + "\n" + second + "\n" + third;

        StringBuilder markdown = new StringBuilder();
        markdown.append("# ").append(title).append("\n\n");
        markdown.append("- 活动：").append(label).append("\n");
        markdown.append("- 状态：参与已核验通过\n\n");
        markdown.append(second).append("\n").append(third);
        if (!mineUrl.isBlank()) markdown.append("\n\n[前往我的活动](").append(mineUrl).append(")");

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("title", title);
        payload.put("content", content);
        payload.put("markdown", markdown.toString().trim());
        payload.put("url", mineUrl);
        payload.put("notifyUserIds", ids);
        payload.put("activityId", activity == null ? "" : text(activity.get("id")));
        payload.put("activityTitle", label);
        emit(EVENT_PROOF_INFO_CHECK, payload);
    }

    /** 盖章活动证明上传：通知名单内的成员前往「我的活动 → 活动证明」下载。 */
    void onProofIssued(Map<String, Object> record, List<String> userIds) {
        if (record == null || !enabled()) return;
        List<String> ids = cleanUserIds(userIds);
        if (ids.isEmpty()) return;
        String proofTitle = text(record.get("title"));
        if (proofTitle.isEmpty()) proofTitle = "活动证明";
        String activityText = joinTitles(record.get("activityTitles"));
        String subject = activityText.isEmpty() ? proofTitle : activityText;
        String filename = text(record.get("filename"));
        String title = "活动证明发放：" + proofTitle;
        List<String> lines = new ArrayList<>();
        lines.add("你在「" + subject + "」的活动证明已发放。");
        lines.add("可前往「我的活动 → 活动证明」查看并下载盖章证明。");
        if (!filename.isEmpty()) lines.add("文件：" + filename);
        String content = String.join("\n", lines);

        StringBuilder markdown = new StringBuilder();
        markdown.append("# ").append(title).append("\n\n");
        markdown.append("- 活动：").append(subject).append("\n");
        if (!filename.isEmpty()) markdown.append("- 文件：").append(filename).append("\n");
        markdown.append("\n请前往「我的活动 → 活动证明」查看并下载盖章证明。");
        if (!mineUrl.isBlank()) markdown.append("\n\n[前往我的活动](").append(mineUrl).append(")");

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("title", title);
        payload.put("content", content);
        payload.put("markdown", markdown.toString().trim());
        payload.put("url", mineUrl);
        payload.put("notifyUserIds", ids);
        payload.put("proofId", text(record.get("id")));
        payload.put("proofTitle", proofTitle);
        payload.put("filename", filename);
        payload.put("activities", subject);
        payload.put("participantCount", record.get("participantCount"));
        emit(EVENT_PROOF_ISSUED, payload);
    }

    private void emit(String event, Map<String, Object> payload) {
        try {
            context.emitNotification(event, payload);
        } catch (Throwable e) {
            context.warn("活动通知触发失败（" + event + "）：" + e.getMessage());
        }
    }

    private static List<String> cleanUserIds(List<String> ids) {
        Set<String> result = new LinkedHashSet<>();
        if (ids != null) {
            for (String id : ids) {
                String value = id == null ? "" : id.trim();
                if (!value.isEmpty() && !value.startsWith("fixed:")) result.add(value);
            }
        }
        return new ArrayList<>(result);
    }

    private static String joinTitles(Object raw) {
        List<String> values = new ArrayList<>();
        if (raw instanceof List<?> list) {
            for (Object item : list) {
                String value = text(item);
                if (!value.isEmpty()) values.add(value);
            }
        }
        return String.join("、", values);
    }

    private static String displayTime(Object value) {
        String raw = text(value);
        if (raw.isEmpty()) return "";
        String normalized = raw.replace('T', ' ');
        if (normalized.matches("^\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}.*")) {
            return normalized.substring(0, 16);
        }
        return raw;
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }
}
