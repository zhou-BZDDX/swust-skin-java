package cn.edu.swust.mc.skin.plugins.mcnews;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 新闻源管理：内置三个默认源（官网新闻、反馈隧道 Beta/Release），首次启用时播种。
 * 内置源可编辑、启停，不可删除；自定义源上限 20。
 */
public final class NewsSourceService {
    public static final int MAX_SOURCES = 20;

    private final McNewsStore store;

    public NewsSourceService(McNewsStore store) {
        this.store = store;
    }

    /**
     * 首次启用时播种内置源。只有新闻源文件完全不存在时才写入；
     * 文件存在（哪怕暂时读取为空）都视为已有配置，避免插件重载把用户改过的关键词重置。
     */
    public void seedBuiltinsIfEmpty() {
        upgradeBuiltinPageSize();
        if (store.exists(McNewsStore.COL_SOURCES)) {
            return;
        }
        long now = System.currentTimeMillis();
        save(new NewsSource("mcnet-news", "Minecraft 官网新闻", NewsSource.TYPE_MCNET,
                "https://www.minecraft.net/content/minecraftnet/language-masters/zh-hans/_jcr_content.articles.page-1.json",
                List.of("A Minecraft Java"), true, true, now));
        save(new NewsSource("fb-beta", "反馈隧道 Beta & Preview", NewsSource.TYPE_ZENDESK,
                "https://minecraftfeedback.zendesk.com/api/v2/help_center/en-us/sections/360001185332/articles?per_page=50",
                List.of(), true, true, now));
        save(new NewsSource("fb-release", "反馈隧道 Release 候选/正式版", NewsSource.TYPE_ZENDESK,
                "https://minecraftfeedback.zendesk.com/api/v2/help_center/en-us/sections/360001186971/articles?per_page=50",
                List.of(), true, true, now));
    }

    /**
     * 旧版内置源只请求 per_page=5，两个反馈隧道合计最多 10 条，
     * 会让「每轮爬取条数」看起来不生效；这里原地升级到 50。
     */
    private void upgradeBuiltinPageSize() {
        for (NewsSource source : list()) {
            if (!source.builtin() || !source.url().endsWith("per_page=5")) {
                continue;
            }
            NewsSource upgraded = new NewsSource(source.id(), source.name(), source.type(),
                    source.url().substring(0, source.url().length() - "per_page=5".length()) + "per_page=50",
                    source.keywords(), source.enabled(), true, source.createdAt());
            save(upgraded);
        }
    }

    public List<NewsSource> list() {
        List<NewsSource> sources = new ArrayList<>();
        for (Map<String, Object> doc : store.all(McNewsStore.COL_SOURCES)) {
            NewsSource source = fromDoc(doc);
            if (source != null) {
                sources.add(source);
            }
        }
        sources.sort((a, b) -> Long.compare(a.createdAt(), b.createdAt()));
        return sources;
    }

    public List<NewsSource> listEnabled() {
        return list().stream().filter(NewsSource::enabled).toList();
    }

    /** 所有关键词规则里配置的归类名称，按配置顺序去重。 */
    public List<String> categories() {
        LinkedHashSet<String> categories = new LinkedHashSet<>();
        for (NewsSource source : list()) {
            for (String raw : source.keywords()) {
                try {
                    NewsKeywordRule rule = NewsKeywordRule.parse(raw);
                    if (!rule.exclude() && !rule.category().isBlank()) {
                        categories.add(rule.category());
                    }
                }
                catch (IllegalArgumentException ignored) {
                    // 运行时容错：历史非法模板不参与分类。
                }
            }
        }
        return new ArrayList<>(categories);
    }

    public NewsSource require(String id) {
        NewsSource source = find(id);
        if (source == null) {
            throw new IllegalArgumentException("新闻源不存在");
        }
        return source;
    }

    public NewsSource find(String id) {
        if (id == null || id.isBlank()) {
            return null;
        }
        return store.find(McNewsStore.COL_SOURCES, id).map(NewsSourceService::fromDoc).orElse(null);
    }

    public NewsSource create(String name, String type, String url, List<String> keywords, boolean enabled) {
        if (store.all(McNewsStore.COL_SOURCES).size() >= MAX_SOURCES) {
            throw new IllegalArgumentException("新闻源数量已达上限（" + MAX_SOURCES + "）");
        }
        NewsSource source = new NewsSource("src-" + UUID.randomUUID().toString().substring(0, 8),
                requireName(name), requireType(type), requireUrl(url), cleanKeywords(keywords), enabled, false,
                System.currentTimeMillis());
        save(source);
        return source;
    }

    public NewsSource update(String id, String name, String type, String url, List<String> keywords, Boolean enabled) {
        NewsSource existing = require(id);
        NewsSource updated = new NewsSource(existing.id(),
                name == null ? existing.name() : requireName(name),
                type == null ? existing.type() : requireType(type),
                url == null ? existing.url() : requireUrl(url),
                keywords == null ? existing.keywords() : cleanKeywords(keywords),
                enabled == null ? existing.enabled() : enabled,
                existing.builtin(), existing.createdAt());
        save(updated);
        return updated;
    }

    /** 仅内置源受保护：删除内置源报业务错误。 */
    public void delete(String id) {
        NewsSource existing = require(id);
        if (existing.builtin()) {
            throw new IllegalArgumentException("内置新闻源不可删除，可停用");
        }
        store.delete(McNewsStore.COL_SOURCES, existing.id());
    }

    private void save(NewsSource source) {
        Map<String, Object> doc = new HashMap<>();
        doc.put("id", source.id());
        doc.put("name", source.name());
        doc.put("type", source.type());
        doc.put("url", source.url());
        doc.put("keywords", source.keywords());
        doc.put("enabled", source.enabled());
        doc.put("builtin", source.builtin());
        doc.put("createdAt", source.createdAt());
        store.save(McNewsStore.COL_SOURCES, source.id(), doc);
    }

    public static NewsSource fromDoc(Map<String, Object> doc) {
        String id = McNewsStore.str(doc, "id");
        if (id.isBlank()) {
            return null;
        }
        return new NewsSource(id,
                McNewsStore.str(doc, "name"),
                McNewsStore.strOr(doc, "type", NewsSource.TYPE_MCNET),
                McNewsStore.str(doc, "url"),
                McNewsStore.stringList(doc, "keywords"),
                McNewsStore.bool(doc, "enabled", true),
                McNewsStore.bool(doc, "builtin", false),
                McNewsStore.longOr(doc, "createdAt", 0));
    }

    private String requireName(String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("新闻源名称不能为空");
        }
        return name.trim();
    }

    private String requireType(String type) {
        if (!NewsSource.TYPE_MCNET.equals(type) && !NewsSource.TYPE_ZENDESK.equals(type)) {
            throw new IllegalArgumentException("新闻源类型仅支持 mcnet 或 zendesk");
        }
        return type;
    }

    private String requireUrl(String url) {
        if (url == null || url.isBlank()) {
            throw new IllegalArgumentException("新闻源地址不能为空");
        }
        String trimmed = url.trim();
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            throw new IllegalArgumentException("新闻源地址必须以 http(s):// 开头");
        }
        return trimmed;
    }

    /**
     * 规范化关键词模板：一行一条，去掉空行与重复项，并逐条编译校验。
     * 校验失败直接抛业务错误，避免把写错的正则留到轮询时才炸。
     */
    private List<String> cleanKeywords(List<String> keywords) {
        if (keywords == null) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        for (String raw : keywords) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            // 兼容整段文本粘贴：每一行视为一条模板
            for (String line : raw.split("\\R")) {
                String trimmed = line.trim();
                if (trimmed.isEmpty() || result.contains(trimmed)) {
                    continue;
                }
                if (result.size() >= NewsKeywordRule.MAX_RULES) {
                    throw new IllegalArgumentException("关键词模板最多 " + NewsKeywordRule.MAX_RULES + " 条");
                }
                try {
                    NewsKeywordRule.parse(trimmed);
                }
                catch (IllegalArgumentException e) {
                    throw new IllegalArgumentException("关键词模板「" + trimmed + "」不合法：" + e.getMessage());
                }
                result.add(trimmed);
            }
        }
        return result;
    }
}
