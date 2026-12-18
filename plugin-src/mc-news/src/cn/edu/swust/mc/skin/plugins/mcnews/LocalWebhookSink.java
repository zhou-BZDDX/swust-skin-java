package cn.edu.swust.mc.skin.plugins.mcnews;

import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 本地测试 Webhook 接收器。推送目标指向插件自身地址时，由推送服务直接写进这里，
 * 避免同进程 HTTP 回环在单线程宿主上互相等待；外部也可以用 HTTP 手动投递到同一路径。
 *
 * <p>记录保留最近 {@link #MAX_ENTRIES} 条，管理端可查看与清空。
 */
public final class LocalWebhookSink {
    public static final String LOCAL_PATH = "/api/plugins/mc-news/dev/webhook";
    public static final int MAX_ENTRIES = 50;

    private final McNewsStore store;

    public LocalWebhookSink(McNewsStore store) {
        this.store = store;
    }

    /** 宿主默认端口地址；实际端口可通过 PORT 环境变量调整。 */
    public static String localUrl(String port) {
        String value = port == null || port.isBlank() ? "3000" : port.trim();
        return "http://127.0.0.1:" + value + LOCAL_PATH;
    }

    /** 是否为本插件的本地测试接收地址（支持 local://mc-news 别名）。 */
    public static boolean isLocalUrl(String url) {
        if (url == null || url.isBlank()) {
            return false;
        }
        String value = url.trim();
        if ("local://mc-news".equals(value) || "local://mc-news/".equals(value)) {
            return true;
        }
        try {
            URI uri = URI.create(value);
            return LOCAL_PATH.equals(uri.getPath());
        }
        catch (RuntimeException e) {
            return false;
        }
    }

    /** 记一条接收记录；payload 原样保存，方便排查推送内容。 */
    public synchronized Map<String, Object> record(Map<String, Object> payload, String source) {
        long now = System.currentTimeMillis();
        String id = String.format("%019d", Long.MAX_VALUE - now) + "-" + UUID.randomUUID().toString().substring(0, 8);
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("id", id);
        entry.put("receivedAt", now);
        entry.put("source", source == null ? "" : source);
        entry.put("event", text(payload.get("event")));
        entry.put("title", text(payload.get("title")));
        entry.put("content", text(payload.get("content")));
        entry.put("url", text(payload.get("url")));
        entry.put("payload", payload == null ? Map.of() : payload);
        store.save(McNewsStore.COL_INBOX, id, entry);
        trim();
        return entry;
    }

    /** 最新在前。 */
    public synchronized List<Map<String, Object>> list() {
        List<Map<String, Object>> all = new ArrayList<>(store.allRows(McNewsStore.COL_INBOX));
        all.sort(Comparator.comparingLong(
                (Map<String, Object> entry) -> McNewsStore.longOr(entry, "receivedAt", 0)).reversed());
        if (all.size() > MAX_ENTRIES) {
            return new ArrayList<>(all.subList(0, MAX_ENTRIES));
        }
        return all;
    }

    public synchronized long count() {
        return store.count(McNewsStore.COL_INBOX);
    }

    public synchronized void clear() {
        store.deleteAll(McNewsStore.COL_INBOX);
    }

    private void trim() {
        List<Map<String, Object>> all = new ArrayList<>(store.allRows(McNewsStore.COL_INBOX));
        all.sort(Comparator.comparingLong(
                (Map<String, Object> entry) -> McNewsStore.longOr(entry, "receivedAt", 0)).reversed());
        for (int i = MAX_ENTRIES; i < all.size(); i++) {
            String id = McNewsStore.str(all.get(i), "id");
            if (!id.isBlank()) {
                store.delete(McNewsStore.COL_INBOX, id);
            }
        }
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value);
    }
}
