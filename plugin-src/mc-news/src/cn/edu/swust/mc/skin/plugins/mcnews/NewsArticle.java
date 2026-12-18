package cn.edu.swust.mc.skin.plugins.mcnews;

/**
 * 已发现的新闻条目（缓存视图）。publishedAt 为源提供的发布时间，
 * minecraft.net 列表 JSON 不含发布时间时以 discoveredAt 代替。
 * content 为爬取到的文章正文原文，AI 不可用时直接作为推送正文。
 * keywordCategory 为关键词规则匹配后写入的归类；autoPush=false 表示仅爬取、不自动推送。
 * pushState：pushed 已推送 / failed 推送失败 / skipped 未配置推送目标 /
 * deduped 重复内容未重复推送 / ignored 已删除不再推送 / crawlOnly 仅爬取 / "" 待推送。
 */
public record NewsArticle(
        String id,
        String sourceId,
        String sourceName,
        String title,
        String summary,
        String aiSummary,
        String content,
        String category,
        String url,
        String imageUrl,
        long publishedAt,
        long discoveredAt,
        long pushedAt,
        String pushState,
        String keywordCategory,
        boolean autoPush
) {
    public static final String STATE_PUSHED = "pushed";
    public static final String STATE_FAILED = "failed";
    public static final String STATE_SKIPPED = "skipped";
    public static final String STATE_DEDUPED = "deduped";
    public static final String STATE_IGNORED = "ignored";
    public static final String STATE_CRAWL_ONLY = "crawlOnly";
    public static final String STATE_PENDING = "";

    public NewsArticle {
        keywordCategory = keywordCategory == null ? "" : keywordCategory;
    }

    /** 模板 {{body}} 参量：AI 导语优先，其次正文原文，最后官方摘要。 */
    public String body() {
        if (aiSummary != null && !aiSummary.isBlank()) {
            return aiSummary;
        }
        if (content != null && !content.isBlank()) {
            return content;
        }
        return summary == null ? "" : summary;
    }

    public boolean crawlOnly() {
        return !autoPush;
    }

    /** 关键词规则过滤后写入归类与自动推送开关。 */
    public NewsArticle withClassification(String category, boolean autoPush) {
        return new NewsArticle(id, sourceId, sourceName, title, summary, aiSummary, content, this.category,
                url, imageUrl, publishedAt, discoveredAt, pushedAt, pushState, category, autoPush);
    }
}
