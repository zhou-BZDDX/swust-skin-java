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
 * <p>三项通知均支持在管理端自定义标题模板与正文模板，占位符使用 {{变量名}}（也兼容 {变量名}）；
 * 所有调用都会吞掉宿主旧版本缺少通知接口时的异常，避免影响活动主流程。</p>
 */
final class ActivityNotifier {
    static final String EVENT_PUBLISHED = "activity.published";
    static final String EVENT_PROOF_INFO_CHECK = "activity.proof.info_check";
    static final String EVENT_PROOF_ISSUED = "activity.proof.issued";

    private final PluginContext context;
    private final ActivityStore store;
    private final String baseUrl;
    private final String activityUrl;

    ActivityNotifier(PluginContext context, ActivityStore store) {
        this.context = context;
        this.store = store;
        String base = "";
        try {
            String configured = new Config().baseUrl;
            base = configured == null ? "" : configured.trim().replaceAll("/+$", "");
        } catch (Throwable ignored) {
            // 读取不到站点地址时使用站内相对链接
        }
        this.baseUrl = base;
        this.activityUrl = base + "/#/plugin/activity";
    }

    static void register(PluginContext context) {
        registerEvent(context, EVENT_PUBLISHED, "活动发布通知",
                "活动开放报名或重新开放时触发");
        registerEvent(context, EVENT_PROOF_INFO_CHECK, "活动证明信息核对通知",
                "管理员生成活动证明时提醒参与者核对证明身份信息");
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

    boolean enabled() {
        try {
            return context.notificationCapabilityEnabled();
        } catch (Throwable e) {
            return true;
        }
    }

    // ---------------------------------------------------------------- 通知模板

    static List<String> templateEvents() {
        return List.of(EVENT_PUBLISHED, EVENT_PROOF_INFO_CHECK, EVENT_PROOF_ISSUED);
    }

    static String templateLabel(String event) {
        return switch (event) {
            case EVENT_PUBLISHED -> "活动发布通知";
            case EVENT_PROOF_INFO_CHECK -> "活动证明信息核对通知";
            case EVENT_PROOF_ISSUED -> "活动证明发放通知";
            default -> event;
        };
    }

    static String templateDescription(String event) {
        return switch (event) {
            case EVENT_PUBLISHED -> "活动开放报名或重新开放时触发，可手动发送";
            case EVENT_PROOF_INFO_CHECK -> "管理员生成活动证明时触发，可手动发送";
            case EVENT_PROOF_ISSUED -> "管理员上传已盖章 PDF 后触发，可手动发送";
            default -> "";
        };
    }

    static String defaultTitleTemplate(String event) {
        return switch (event) {
            case EVENT_PUBLISHED -> "活动发布：{{activityTitle}}";
            case EVENT_PROOF_INFO_CHECK -> "活动证明信息核对：{{activityTitle}}";
            case EVENT_PROOF_ISSUED -> "活动证明发放：{{proofTitle}}";
            default -> "";
        };
    }

    static String defaultContentTemplate(String event) {
        return switch (event) {
            case EVENT_PUBLISHED -> """
                    活动「{{activityTitle}}」已开放报名。

                    {{details}}

                    前往「社团活动 → 活动广场」查看详情并报名。

                    [前往活动广场]({{activityUrl}})""";
            case EVENT_PROOF_INFO_CHECK -> """
                    管理员已生成「{{activityTitle}}」的活动证明。

                    请信息待完善的成员尽快补充姓名、学号、班级等证明信息；信息已完整或不参与证明生成的成员无需处理。

                    ### 成员校验状态

                    {{members}}

                    {{fileInfo}}""";
            case EVENT_PROOF_ISSUED -> """
                    你在「{{activityTitle}}」的活动证明已发放。

                    {{fileInfo}}

                    请及时下载并妥善保存。""";
            default -> "";
        };
    }

    /** 1.3.18 的纯文本默认模板；保存过旧默认模板时自动按内置新默认处理，避免丢失 Markdown 格式。 */
    private static String legacyDefaultContentTemplate(String event) {
        return switch (event) {
            case EVENT_PUBLISHED -> """
                    活动「{{activityTitle}}」已开放报名。
                    {{details}}

                    前往「社团活动 → 活动广场」查看详情并报名。
                    查看详情：{{activityUrl}}""";
            case EVENT_PROOF_INFO_CHECK -> """
                    管理员已生成「{{activityTitle}}」的活动证明。
                    请信息待完善的成员前往「个人资料」补充姓名、学号、班级，并到「我的活动 → 身份与参与」核对参与设置。
                    信息已完整或不参与证明生成的成员无需处理。

                    成员校验状态：
                    {{members}}

                    {{fileInfo}}""";
            case EVENT_PROOF_ISSUED -> """
                    你在「{{activityTitle}}」的活动证明已发放。
                    {{fileInfo}}

                    请前往「我的活动 → 活动证明」查看并下载盖章证明。""";
            default -> "";
        };
    }

    /** 1.3.19 仍带「我的活动」个人页面指引的默认模板。 */
    private static String previousDefaultContentTemplate(String event) {
        return switch (event) {
            case EVENT_PROOF_INFO_CHECK -> """
                    管理员已生成「{{activityTitle}}」的活动证明。

                    请信息待完善的成员前往「个人资料」补充姓名、学号、班级，并到「我的活动 → 身份与参与」核对参与设置。信息已完整或不参与证明生成的成员无需处理。

                    ### 成员校验状态

                    {{members}}

                    {{fileInfo}}""";
            case EVENT_PROOF_ISSUED -> """
                    你在「{{activityTitle}}」的活动证明已发放。

                    {{fileInfo}}

                    请前往「我的活动 → 活动证明」查看并下载盖章证明。""";
            default -> "";
        };
    }

    static boolean isLegacyDefaultContent(String event, String content) {
        String value = content == null ? "" : content.trim().replace("\r\n", "\n");
        if (value.isEmpty()) return false;
        if (value.equals(legacyDefaultContentTemplate(event).trim().replace("\r\n", "\n"))) return true;
        String previous = previousDefaultContentTemplate(event);
        return !previous.isBlank() && value.equals(previous.trim().replace("\r\n", "\n"));
    }

    static List<Map<String, String>> templateVariables(String event) {
        return switch (event) {
            case EVENT_PUBLISHED -> List.of(
                    variable("activityTitle", "活动名称"),
                    variable("summary", "活动简介"),
                    variable("startTime", "开始时间"),
                    variable("endTime", "结束时间"),
                    variable("activityTime", "活动时间范围"),
                    variable("location", "活动地点"),
                    variable("signupEnd", "报名截止时间"),
                    variable("details", "已填写的活动信息多行文本"),
                    variable("activityUrl", "活动广场页面链接"),
                    variable("url", "同 activityUrl"));
            case EVENT_PROOF_INFO_CHECK -> List.of(
                    variable("activityTitle", "活动名称（多个活动用顿号分隔）"),
                    variable("filename", "活动证明文件名"),
                    variable("fileUrl", "文件预览与下载页面链接"),
                    variable("members", "成员校验状态列表（每行 @用户名：状态）"),
                    variable("memberCount", "成员数量"),
                    variable("mentionUsers", "被 @ 的用户名（顿号分隔）"),
                    variable("mentionCount", "被 @ 人数"),
                    variable("fileInfo", "文件与下载/预览链接多行文本"),
                    variable("url", "同 fileUrl"));
            case EVENT_PROOF_ISSUED -> List.of(
                    variable("activityTitle", "活动或证明名称"),
                    variable("proofTitle", "证明标题"),
                    variable("filename", "盖章证明文件名"),
                    variable("fileUrl", "文件预览与下载页面链接"),
                    variable("participantCount", "证明名单人数"),
                    variable("fileInfo", "文件与下载/预览链接多行文本"),
                    variable("url", "同 fileUrl"));
            default -> List.of();
        };
    }

    private static Map<String, String> variable(String name, String description) {
        Map<String, String> item = new LinkedHashMap<>();
        item.put("name", name);
        item.put("description", description);
        return item;
    }

    private String customTemplate(String event, String field) {
        try {
            Object raw = store.settings().get("notifyTemplates");
            if (!(raw instanceof Map<?, ?> templates)) return "";
            Object item = templates.get(event);
            if (!(item instanceof Map<?, ?> template)) return "";
            String value = text(template.get(field));
            if ("content".equals(field) && isLegacyDefaultContent(event, value)) return "";
            return value;
        } catch (Throwable e) {
            return "";
        }
    }

    private String[] renderNotification(String event, Map<String, String> vars) {
        String titleTemplate = customTemplate(event, "title");
        String contentTemplate = customTemplate(event, "content");
        if (titleTemplate.isEmpty()) titleTemplate = defaultTitleTemplate(event);
        if (contentTemplate.isEmpty()) contentTemplate = defaultContentTemplate(event);
        String title = renderText(titleTemplate, vars).replaceAll("\\s+", " ").trim();
        String content = renderText(contentTemplate, vars);
        return new String[]{title, content};
    }

    /** 替换 {{name}} 或 {name} 占位符，未提供变量替换为空串，并压缩多余空行。 */
    private static String renderText(String template, Map<String, String> vars) {
        String source = template == null ? "" : template;
        StringBuilder out = new StringBuilder();
        int index = 0;
        while (index < source.length()) {
            int start = source.indexOf('{', index);
            if (start < 0) {
                out.append(source, index, source.length());
                break;
            }
            if (start + 1 < source.length() && source.charAt(start + 1) == '{') {
                int end = source.indexOf("}}", start + 2);
                if (end < 0) {
                    out.append(source, index, source.length());
                    break;
                }
                out.append(source, index, start);
                String name = source.substring(start + 2, end).trim();
                out.append(vars.getOrDefault(name, ""));
                index = end + 2;
            } else {
                int end = source.indexOf('}', start + 1);
                if (end < 0) {
                    out.append(source, index, source.length());
                    break;
                }
                String name = source.substring(start + 1, end).trim();
                if (vars.containsKey(name)) {
                    out.append(source, index, start);
                    out.append(vars.get(name));
                    index = end + 1;
                } else {
                    out.append(source, index, start + 1);
                    index = start + 1;
                }
            }
        }
        return out.toString().replace("\r\n", "\n").replaceAll("\n{3,}", "\n\n").trim();
    }

    // ---------------------------------------------------------------- 事件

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
        String activityTime = start.isEmpty() ? "" : start + (end.isEmpty() ? "" : " – " + end);

        List<String> detailLines = new ArrayList<>();
        if (!summary.isEmpty()) detailLines.add("- 简介：" + summary);
        if (!activityTime.isEmpty()) detailLines.add("- 时间：" + activityTime);
        if (!location.isEmpty()) detailLines.add("- 地点：" + location);
        if (!signupEnd.isEmpty()) detailLines.add("- 报名截止：" + signupEnd);

        Map<String, String> vars = new LinkedHashMap<>();
        vars.put("activityTitle", label);
        vars.put("summary", summary);
        vars.put("startTime", start);
        vars.put("endTime", end);
        vars.put("activityTime", activityTime);
        vars.put("location", location);
        vars.put("signupEnd", signupEnd);
        vars.put("details", String.join("\n", detailLines));
        vars.put("activityUrl", activityUrl);
        vars.put("url", activityUrl);
        String[] rendered = renderNotification(EVENT_PUBLISHED, vars);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("title", rendered[0]);
        payload.put("content", rendered[1]);
        payload.put("markdown", "# " + rendered[0] + "\n\n" + rendered[1]);
        payload.put("url", activityUrl);
        payload.put("activityId", text(activity.get("id")));
        payload.put("activityTitle", label);
        payload.put("summary", summary);
        payload.put("startTime", start);
        payload.put("endTime", end);
        payload.put("activityTime", activityTime);
        payload.put("location", location);
        payload.put("signupEnd", signupEnd);
        emit(EVENT_PUBLISHED, payload);
    }

    /** 管理员生成活动证明：发送证明文件，@ 信息待完善成员，并列出成员用户名及活动校验状态。 */
    void onProofInfoCheck(List<String> activityTitles, List<Map<String, Object>> members,
                          List<String> mentionUserIds, String filename, String token) {
        if (!enabled()) return;
        if (members == null || members.isEmpty()) return;
        List<String> statusLines = new ArrayList<>();
        List<String> memberLines = new ArrayList<>();
        List<String> mentionNames = new ArrayList<>();
        for (Map<String, Object> member : members) {
            if (member == null) continue;
            String username = text(member.get("username"));
            String status = text(member.get("status"));
            if (username.isEmpty()) continue;
            String line = "@" + username + "：" + status;
            statusLines.add(line);
            memberLines.add("- " + line);
            if (boolValue(member.get("mention"))) mentionNames.add("@" + username);
        }
        String label = joinTitles(activityTitles);
        if (label.isEmpty()) label = "社团活动";
        String fileUrl = proofFileUrl(token);
        String fileInfo = fileInfo(filename, fileUrl);

        Map<String, String> vars = new LinkedHashMap<>();
        vars.put("activityTitle", label);
        vars.put("filename", filename);
        vars.put("fileUrl", fileUrl);
        vars.put("fileInfo", fileInfo);
        vars.put("members", String.join("\n", memberLines));
        vars.put("memberCount", String.valueOf(members.size()));
        vars.put("mentionUsers", String.join("、", mentionNames));
        vars.put("mentionCount", String.valueOf(mentionNames.size()));
        vars.put("url", fileUrl);
        String[] rendered = renderNotification(EVENT_PROOF_INFO_CHECK, vars);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("title", rendered[0]);
        payload.put("content", rendered[1]);
        payload.put("markdown", "# " + rendered[0] + "\n\n" + rendered[1]);
        payload.put("url", fileUrl);
        List<String> mentionIds = cleanUserIds(mentionUserIds);
        if (!mentionIds.isEmpty()) payload.put("notifyUserIds", mentionIds);
        payload.put("activities", label);
        payload.put("activityTitle", label);
        payload.put("filename", filename);
        payload.put("fileUrl", fileUrl);
        payload.put("infoCheckList", String.join("\n", statusLines));
        emit(EVENT_PROOF_INFO_CHECK, payload);
    }

    /** 盖章活动证明上传：发送盖章证明文件并通知名单内的成员下载。 */
    void onProofIssued(Map<String, Object> record, List<String> userIds, String token) {
        if (record == null || !enabled()) return;
        boolean publicAll = boolValue(record.get("publicAll"));
        List<String> ids = cleanUserIds(userIds);
        if (!publicAll && ids.isEmpty()) return;
        String proofTitle = text(record.get("title"));
        if (proofTitle.isEmpty()) proofTitle = "活动证明";
        String activityText = joinTitles(record.get("activityTitles"));
        String subject = activityText.isEmpty() ? proofTitle : activityText;
        String filename = text(record.get("filename"));
        String fileUrl = proofFileUrl(token);
        String fileInfo = fileInfo(filename, fileUrl);

        Map<String, String> vars = new LinkedHashMap<>();
        vars.put("activityTitle", subject);
        vars.put("proofTitle", proofTitle);
        vars.put("filename", filename);
        vars.put("fileUrl", fileUrl);
        vars.put("fileInfo", fileInfo);
        vars.put("url", fileUrl);
        vars.put("participantCount", text(record.get("participantCount")));
        String[] rendered = renderNotification(EVENT_PROOF_ISSUED, vars);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("title", rendered[0]);
        payload.put("content", rendered[1]);
        payload.put("markdown", "# " + rendered[0] + "\n\n" + rendered[1]);
        payload.put("url", fileUrl);
        if (!ids.isEmpty()) payload.put("notifyUserIds", ids);
        payload.put("proofId", text(record.get("id")));
        payload.put("proofTitle", proofTitle);
        payload.put("filename", filename);
        payload.put("fileUrl", fileUrl);
        payload.put("activities", subject);
        payload.put("participantCount", record.get("participantCount"));
        emit(EVENT_PROOF_ISSUED, payload);
    }

    private String fileInfo(String filename, String fileUrl) {
        List<String> lines = new ArrayList<>();
        if (!filename.isEmpty()) lines.add("- 文件：" + filename);
        if (!fileUrl.isEmpty()) lines.add("- 下载/预览：[点击查看](" + fileUrl + ")");
        return String.join("\n", lines);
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

    private String proofFileUrl(String token) {
        String value = token == null ? "" : token.trim();
        if (value.isEmpty()) return "";
        return baseUrl + "/api/plugins/activity/proof/page?token=" + value;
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

    private static boolean boolValue(Object value) {
        return value instanceof Boolean flag ? flag : "true".equalsIgnoreCase(text(value));
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }
}
