package cn.edu.swust.mc.skin.plugins.mcnews;

import cn.edu.swust.mc.skin.Json;
import cn.edu.swust.mc.skin.plugin.PluginContext;
import cn.edu.swust.mc.skin.plugin.SkinPlugin;

import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;

/**
 * MC 新闻推送：轮询 Minecraft 官网新闻与反馈隧道版本文章，与已见缓存对比，
 * 新内容经可选的 OpenAI 兼容 AI 整合后推送到 Webhook。
 *
 * <p>新闻推送到 Webhook，并可同时通过平台「通知管理 → 机器人通知」发送；
 * AI 能力改为在设置中填写 OpenAI 兼容接口。其余轮询、去重、模板、日志与手动推送行为保持一致。
 */
public final class McNewsPlugin implements SkinPlugin {
    private static final long TICK_SECONDS = 60;
    /** 正文格式版本：2 起正文包含图片/视频且不再截断；3 起视频按播放器渲染。升级后清理旧正文按需重抓。 */
    private static final int CONTENT_FORMAT_VERSION = 3;
    private static final DateTimeFormatter NOTIFY_TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

    private ScheduledExecutorService scheduler;
    private ExecutorService manualPollExecutor;
    private ExecutorService contentExecutor;
    private ExecutorService translationExecutor;
    private ExecutorService mediaExecutor;
    private HttpClient http;

    @Override
    public void activate(PluginContext ctx) throws Exception {
        McNewsStore store = new McNewsStore(new FileDocumentStore(ctx.dataDir()));
        McNewsSettings settings = new McNewsSettings(store);
        if (settings.contentFormatVersion() < CONTENT_FORMAT_VERSION) {
            int cleared = new NewsCacheStore(store).clearContent();
            settings.setContentFormatVersion(CONTENT_FORMAT_VERSION);
            if (cleared > 0) {
                ctx.info("已清理 " + cleared + " 条旧正文缓存，打开正文时会重新抓取图片/视频");
            }
        }
        ctx.registerNotificationEvent("mc-news.published", "MC 新闻推送",
                "MC 新闻推送自动或手动推送文章时触发");
        NewsSourceService sources = new NewsSourceService(store);
        NewsTargetService targets = new NewsTargetService(store);
        NewsTemplateService templates = new NewsTemplateService();

        http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        NewsAiSummarizer ai = new NewsAiSummarizer(settings, http);
        NewsFetchService fetch = new NewsFetchService(http, Json.MAPPER);
        LocalWebhookSink localSink = new LocalWebhookSink(store);
        NewsPushService push = new NewsPushService(http, Json.MAPPER, localSink);
        contentExecutor = Executors.newFixedThreadPool(4, daemon("mc-news-content"));
        translationExecutor = Executors.newFixedThreadPool(4, daemon("mc-news-translate"));
        mediaExecutor = Executors.newFixedThreadPool(4, daemon("mc-news-media"));
        NewsFeedService feed = new NewsFeedService(store);
        NewsTranslationService translation = new NewsTranslationService(store, settings, ai, feed, fetch,
                translationExecutor);
        NewsPipeline pipeline = new NewsPipeline(store, settings, sources, targets,
                fetch, templates, ai, translation, push, contentExecutor,
                article -> {
                    if (!settings.botNotificationEnabled() || !ctx.notificationCapabilityEnabled()) {
                        return;
                    }
                    emitNewsNotification(ctx, article);
                });
        NewsMediaService media = new NewsMediaService(ctx.dataDir(), mediaExecutor);

        sources.seedBuiltinsIfEmpty();
        String localWebhookUrl = LocalWebhookSink.localUrl(System.getenv("PORT"));
        targets.ensureLocalTestTarget(localWebhookUrl);

        manualPollExecutor = Executors.newSingleThreadExecutor(daemon("mc-news-manual"));
        McNewsApi api = new McNewsApi(settings, ai, translation, sources, targets, pipeline, feed, templates,
                fetch, media, store, localSink, localWebhookUrl, manualPollExecutor);
        api.register(ctx);

        // 每分钟检查一次：到期的轮询按当前设置的间隔触发，间隔调整无需重排定时器
        scheduler = Executors.newSingleThreadScheduledExecutor(daemon("mc-news-poll"));
        scheduler.scheduleWithFixedDelay(() -> tick(ctx, pipeline, settings),
                TICK_SECONDS, TICK_SECONDS, TimeUnit.SECONDS);

        ctx.info("MC 新闻推送已就绪（数据目录：" + ctx.dataDir() + "）");
    }

    @Override
    public void deactivate() {
        if (scheduler != null) {
            scheduler.shutdownNow();
            scheduler = null;
        }
        if (manualPollExecutor != null) {
            manualPollExecutor.shutdownNow();
            manualPollExecutor = null;
        }
        if (contentExecutor != null) {
            contentExecutor.shutdownNow();
            contentExecutor = null;
        }
        if (translationExecutor != null) {
            translationExecutor.shutdownNow();
            translationExecutor = null;
        }
        if (mediaExecutor != null) {
            mediaExecutor.shutdownNow();
            mediaExecutor = null;
        }
        if (http != null) {
            http.close();
            http = null;
        }
    }

    private static void emitNewsNotification(PluginContext ctx, NewsArticle article) {
        if (article == null) return;
        String title = article.title() == null || article.title().isBlank()
                ? "Minecraft 新闻" : article.title().trim();
        String summary = article.aiSummary() != null && !article.aiSummary().isBlank()
                ? article.aiSummary().trim()
                : (article.summary() == null ? "" : article.summary().trim());
        if (summary.length() > 800) summary = summary.substring(0, 800) + "…";
        StringBuilder content = new StringBuilder();
        if (article.sourceName() != null && !article.sourceName().isBlank()) {
            content.append("来源：").append(article.sourceName().trim());
        }
        if (article.category() != null && !article.category().isBlank()) {
            if (content.length() > 0) content.append(" · ");
            content.append("分类：").append(article.category().trim());
        }
        if (summary.length() > 0) {
            if (content.length() > 0) content.append("\n\n");
            content.append(summary);
        }
        if (article.url() != null && !article.url().isBlank()) {
            if (content.length() > 0) content.append("\n\n");
            content.append("原文：").append(article.url().trim());
        }
        List<String> meta = new ArrayList<>();
        if (article.sourceName() != null && !article.sourceName().isBlank()) {
            meta.add(article.sourceName().trim());
        }
        if (article.category() != null && !article.category().isBlank()) {
            meta.add(article.category().trim());
        }
        long publishedAt = article.publishedAt() > 0 ? article.publishedAt() : article.discoveredAt();
        if (publishedAt > 0) {
            meta.add(NOTIFY_TIME.format(Instant.ofEpochMilli(publishedAt)));
        }
        StringBuilder markdown = new StringBuilder();
        markdown.append("# ").append(title).append("\n\n");
        if (!meta.isEmpty()) {
            markdown.append("> ").append(String.join(" · ", meta)).append("\n\n");
        }
        if (!summary.isBlank()) {
            markdown.append(summary.replaceAll("(?m)^\\s*•\\s*", "- ")).append("\n\n");
        }
        if (article.url() != null && !article.url().isBlank()) {
            markdown.append("[点击查看原文](").append(article.url().trim()).append(")");
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("title", title);
        payload.put("content", content.toString());
        payload.put("markdown", markdown.toString().trim());
        payload.put("url", article.url() == null ? "" : article.url());
        payload.put("articleId", article.id() == null ? "" : article.id());
        payload.put("sourceId", article.sourceId() == null ? "" : article.sourceId());
        payload.put("sourceName", article.sourceName() == null ? "" : article.sourceName());
        payload.put("category", article.category() == null ? "" : article.category());
        payload.put("summary", summary);
        payload.put("publishedAt", article.publishedAt());
        ctx.emitNotification("mc-news.published", payload);
    }

    private void tick(PluginContext ctx, NewsPipeline pipeline, McNewsSettings settings) {
        try {
            if (!settings.enabled()) {
                return;
            }
            long last = settings.lastPollAt();
            if (System.currentTimeMillis() - last < settings.pollIntervalMinutes() * 60_000L) {
                return;
            }
            pipeline.pollOnce("poll");
        }
        catch (RuntimeException e) {
            ctx.warn("定时轮询执行失败：" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
        }
    }

    private static ThreadFactory daemon(String name) {
        return runnable -> {
            Thread thread = new Thread(runnable, name);
            thread.setDaemon(true);
            return thread;
        };
    }
}
