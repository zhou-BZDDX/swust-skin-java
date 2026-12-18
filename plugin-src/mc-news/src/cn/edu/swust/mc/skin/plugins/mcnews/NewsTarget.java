package cn.edu.swust.mc.skin.plugins.mcnews;

import java.util.List;

/**
 * Webhook 推送目标。ownerUserId 非空表示用户个人目标，空表示管理员维护的全局目标。
 * 本平台没有宿主消息通道，因此统一使用通用 HTTP Webhook 投递。
 */
public record NewsTarget(
        String id,
        String name,
        String type,
        boolean enabled,
        String ownerUserId,
        String webhookUrl,
        List<WebhookHeader> headers,
        boolean markdown,
        long createdAt
) {
    public static final String TYPE_WEBHOOK = "webhook";

    public NewsTarget {
        headers = headers == null ? List.of() : List.copyOf(headers);
    }

    public record WebhookHeader(String key, String value) {
    }

    public boolean global() {
        return ownerUserId == null || ownerUserId.isBlank();
    }

    /** 个人目标归当前用户所有。 */
    public boolean ownedBy(String userId) {
        return ownerUserId != null && ownerUserId.equals(userId);
    }
}
