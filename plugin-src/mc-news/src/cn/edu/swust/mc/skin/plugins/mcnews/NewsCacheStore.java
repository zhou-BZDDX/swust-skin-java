package cn.edu.swust.mc.skin.plugins.mcnews;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 已见新闻状态的统一读写入口
 * （mc_news_seen/cache 单文档：items + tombstones + seen + pending + baselineAt + baselineOnly）。
 * 轮询写缓存与管理端删除/清空都必须经过这里，避免互相覆盖字段。
 *
 * <ul>
 *   <li>items：新闻动态展示列表，按 cacheSize 裁剪；</li>
 *   <li>seen：长期去重记忆（标题/链接指纹条目），上限 {@link #MAX_SEEN_ENTRIES}；</li>
 *   <li>pending：未送达队列（同样是指纹条目），后续轮询继续补推；</li>
 *   <li>tombstones：忽略名单（同样是指纹条目，兼容只存 id 的历史数据）。被删除的新闻不再推送，
 *       但仍会回填到展示列表更新首页；</li>
 *   <li>baselineAt：首次轮询建立基线的时间戳；</li>
 *   <li>baselineOnly：清空轮询缓存时选择「下一次轮询不推送」留下的标记。</li>
 * </ul>
 */
public final class NewsCacheStore {
    public static final int MAX_TOMBSTONES = 500;
    /** 长期去重记忆上限：cacheSize 最多 200，2000 条指纹足以覆盖数月轮询，超出才淘汰最旧。 */
    public static final int MAX_SEEN_ENTRIES = 2000;
    /** 未送达队列上限：推送目标长期不可用时不会无限堆积，超出先淘汰最旧。 */
    public static final int MAX_PENDING_ENTRIES = 200;

    private final McNewsStore store;

    public NewsCacheStore(McNewsStore store) {
        this.store = store;
    }

    public record Snapshot(List<NewsArticle> items, List<String> tombstones, List<String> seen,
                           List<String> pending, long baselineAt, boolean baselineOnly) {
        /** 忽略名单展开后的匹配键（原始 id / 标题键 / 链接键）。 */
        public Set<String> ignoredKeys() {
            return NewsFingerprint.flatten(tombstones);
        }

        /** 判定「已见过」的全部匹配键：长期去重记忆 + 忽略名单。 */
        public Set<String> knownKeys() {
            Set<String> keys = NewsFingerprint.flatten(seen);
            keys.addAll(ignoredKeys());
            return keys;
        }

        /** 未送达条目的匹配键：候选命中即进入补推队列。 */
        public Set<String> pendingKeys() {
            return NewsFingerprint.flatten(pending);
        }

        /** 是否还没建立过轮询基线（装好后第一次轮询）。 */
        public boolean fresh() {
            return baselineAt <= 0;
        }
    }

    public synchronized Snapshot read() {
        Map<String, Object> doc = store.find(McNewsStore.COL_SEEN, McNewsStore.DOC_SEEN).orElse(Map.of());
        List<NewsArticle> items = new ArrayList<>();
        for (Map<String, Object> entry : McNewsStore.mapList(doc, "items")) {
            NewsArticle item = NewsPipeline.articleFromDoc(entry);
            if (item != null) {
                items.add(item);
            }
        }
        return new Snapshot(items, McNewsStore.stringList(doc, "tombstones"), McNewsStore.stringList(doc, "seen"),
                McNewsStore.stringList(doc, "pending"), McNewsStore.longOr(doc, "baselineAt", 0),
                McNewsStore.bool(doc, "baselineOnly", false));
    }

    /** 管理端写盘：items / tombstones 以调用方为准，去重记忆、未送达队列与基线状态保持不变。 */
    public synchronized void write(List<NewsArticle> items, List<String> tombstones) {
        Snapshot current = read();
        save(items, tombstones, current.seen(), current.pending(), current.baselineAt(), current.baselineOnly());
    }

    /** 管理端写盘：items / tombstones / seen 以调用方为准，未送达队列与基线状态保持不变。 */
    public synchronized void write(List<NewsArticle> items, List<String> tombstones, List<String> seen) {
        Snapshot current = read();
        save(items, tombstones, seen, current.pending(), current.baselineAt(), current.baselineOnly());
    }

    /** 管理端写盘：同时更新未送达队列（删除并标记重新推送时使用）。 */
    public synchronized void write(List<NewsArticle> items, List<String> tombstones, List<String> seen,
                                   List<String> pending) {
        Snapshot current = read();
        save(items, tombstones, seen, pending, current.baselineAt(), current.baselineOnly());
    }

    /** 仅展示列表变化的写盘：忽略名单与去重记忆取当前最新值。 */
    public synchronized void writeItems(List<NewsArticle> items) {
        writePoll(items, read().seen());
    }

    /** 轮询侧写盘（未送达队列与基线标记维持当前值）。 */
    public synchronized void writePoll(List<NewsArticle> items, List<String> seen) {
        Snapshot current = read();
        writePoll(items, seen, current.pending(), current.baselineOnly());
    }

    /**
     * 轮询侧写盘：items / seen / pending 以调用方为准，忽略名单始终取当前最新值。
     */
    public synchronized void writePoll(List<NewsArticle> items, List<String> seen, List<String> pending) {
        writePoll(items, seen, pending, read().baselineOnly());
    }

    /** 建立缓存基线（首次运行，或清空轮询缓存时选择「下一次轮询不推送」）。 */
    public synchronized void writePollBaseline(List<NewsArticle> items, List<String> seen, List<String> pending) {
        writePoll(items, seen, pending, false);
    }

    private void writePoll(List<NewsArticle> items, List<String> seen, List<String> pending, boolean baselineOnly) {
        Snapshot current = read();
        List<String> tombstones = current.tombstones();
        Set<String> ignored = NewsFingerprint.flatten(tombstones);
        // 忽略名单只禁止推送，不再过滤展示列表：删除过的新闻仍可通过回填正常更新首页。
        List<String> keptPending = new ArrayList<>();
        for (String entry : pending) {
            if (ignored.isEmpty() || Collections.disjoint(NewsFingerprint.keysOfEntry(entry), ignored)) {
                keptPending.add(entry);
            }
        }
        // 基线时间戳由轮询固化：管理端写盘不会把「还没轮询过」变成「已经轮询过」
        save(items, tombstones, seen, keptPending,
                current.baselineAt() > 0 ? current.baselineAt() : System.currentTimeMillis(), baselineOnly);
    }

    /** 后台正文抓取完成后回写内容；不改变列表顺序、推送状态与去重记忆。 */
    public synchronized void updateContent(String id, String content) {
        if (id == null || id.isBlank() || content == null || content.isBlank()) {
            return;
        }
        Snapshot current = read();
        List<NewsArticle> items = new ArrayList<>(current.items().size());
        boolean found = false;
        for (NewsArticle item : current.items()) {
            if (id.equals(item.id())) {
                items.add(new NewsArticle(item.id(), item.sourceId(), item.sourceName(), item.title(), item.summary(),
                        item.aiSummary(), content, item.category(), item.url(), item.imageUrl(), item.publishedAt(),
                        item.discoveredAt(), item.pushedAt(), item.pushState(),
                        item.keywordCategory(), item.autoPush()));
                found = true;
            }
            else {
                items.add(item);
            }
        }
        if (found) {
            save(items, current.tombstones(), current.seen(), current.pending(),
                    current.baselineAt(), current.baselineOnly());
        }
    }

    /**
     * 清理所有已缓存正文（保留标题、摘要、AI 摘要、归类与推送状态）。
     * 用于升级到支持图片/视频的新正文格式后，让详情页按需重新抓取完整内容。
     */
    public synchronized int clearContent() {
        Snapshot current = read();
        List<NewsArticle> items = new ArrayList<>(current.items().size());
        int cleared = 0;
        for (NewsArticle item : current.items()) {
            boolean hasContent = item.content() != null && !item.content().isBlank();
            if (hasContent) {
                cleared++;
            }
            items.add(new NewsArticle(item.id(), item.sourceId(), item.sourceName(), item.title(), item.summary(),
                    item.aiSummary(), "", item.category(), item.url(), item.imageUrl(), item.publishedAt(),
                    item.discoveredAt(), item.pushedAt(), item.pushState(),
                    item.keywordCategory(), item.autoPush()));
        }
        if (cleared > 0) {
            save(items, current.tombstones(), current.seen(), current.pending(),
                    current.baselineAt(), current.baselineOnly());
        }
        return cleared;
    }

    /** 后台 AI 摘要完成后回写摘要；不改变正文、列表顺序与推送状态。 */
    public synchronized void updateAiSummary(String id, String aiSummary) {
        if (id == null || id.isBlank() || aiSummary == null || aiSummary.isBlank()) {
            return;
        }
        Snapshot current = read();
        List<NewsArticle> items = new ArrayList<>(current.items().size());
        boolean found = false;
        for (NewsArticle item : current.items()) {
            if (id.equals(item.id())) {
                items.add(new NewsArticle(item.id(), item.sourceId(), item.sourceName(), item.title(), item.summary(),
                        aiSummary, item.content(), item.category(), item.url(), item.imageUrl(), item.publishedAt(),
                        item.discoveredAt(), item.pushedAt(), item.pushState(),
                        item.keywordCategory(), item.autoPush()));
                found = true;
            }
            else {
                items.add(item);
            }
        }
        if (found) {
            save(items, current.tombstones(), current.seen(), current.pending(),
                    current.baselineAt(), current.baselineOnly());
        }
    }

    /**
     * 清空轮询缓存（管理端「清空动态 → 同时清空缓存」）：展示列表、去重记忆、未送达队列一并清空，忽略名单保留。
     */
    public synchronized long clearPollCache(boolean pushOnNextPoll) {
        Snapshot current = read();
        save(List.of(), current.tombstones(), List.of(), List.of(),
                System.currentTimeMillis(), !pushOnNextPoll);
        return current.items().size();
    }

    private void save(List<NewsArticle> items, List<String> tombstones, List<String> seen,
                      List<String> pending, long baselineAt, boolean baselineOnly) {
        List<Map<String, Object>> docs = new ArrayList<>();
        for (NewsArticle item : items) {
            docs.add(NewsPipeline.articleToDoc(item));
        }
        Map<String, Object> doc = new HashMap<>();
        doc.put("items", docs);
        doc.put("tombstones", capTombstones(tombstones));
        doc.put("seen", capSeen(mergeSeen(seen, items)));
        doc.put("pending", capPending(pending));
        doc.put("baselineAt", baselineAt);
        doc.put("baselineOnly", baselineOnly);
        doc.put("updatedAt", System.currentTimeMillis());
        store.save(McNewsStore.COL_SEEN, McNewsStore.DOC_SEEN, doc);
    }

    /** 当前忽略名单的匹配键：推送前复查，轮询途中被手动删除的条目不会再被推送。 */
    public synchronized Set<String> ignoredKeys() {
        return NewsFingerprint.flatten(read().tombstones());
    }

    public static List<String> capTombstones(List<String> ids) {
        return cap(ids, MAX_TOMBSTONES);
    }

    public static List<String> capSeen(List<String> entries) {
        return cap(entries, MAX_SEEN_ENTRIES);
    }

    public static List<String> capPending(List<String> entries) {
        return cap(entries, MAX_PENDING_ENTRIES);
    }

    /** 补齐列表内条目的指纹：升级前写入的历史数据、清空后重建的列表都不会漏记去重信息。 */
    private static List<String> mergeSeen(List<String> seen, List<NewsArticle> items) {
        List<String> result = new ArrayList<>(seen);
        Set<String> ids = new HashSet<>(NewsFingerprint.entryIds(result));
        for (NewsArticle item : items) {
            if (item.id() != null && !item.id().isBlank() && ids.add(item.id())) {
                result.add(NewsFingerprint.entry(item));
            }
        }
        return result;
    }

    private static List<String> cap(List<String> entries, int limit) {
        if (entries.size() <= limit) {
            return new ArrayList<>(entries);
        }
        return new ArrayList<>(entries.subList(entries.size() - limit, entries.size()));
    }
}
