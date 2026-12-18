package cn.edu.swust.mc.skin.plugins.mcnews;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 推送执行：直接把结构化 JSON 载荷 POST 到 Webhook。
 * 所有失败都折算成结果对象，不抛出到轮询主流程。
 */
public final class NewsPushService {
    private static final Duration HTTP_TIMEOUT = Duration.ofSeconds(15);
    private static final Pattern IMAGE_MEDIA =
            Pattern.compile("!\\[[^\\]]*\\]\\((https?://[^)\\s]+)\\)");
    private static final Pattern VIDEO_MEDIA =
            Pattern.compile("\\[[^\\]]*\\]\\((https?://[^)\\s]+\\.(?:mp4|webm|ogg)(?:\\?[^)]*)?)\\)",
                    Pattern.CASE_INSENSITIVE);

    private final HttpClient http;
    private final ObjectMapper mapper;
    private final LocalWebhookSink localSink;

    public NewsPushService(HttpClient http, ObjectMapper mapper, LocalWebhookSink localSink) {
        this.http = http;
        this.mapper = mapper;
        this.localSink = localSink;
    }

    /** 推送到一个 Webhook 目标，永远返回结果（ok 或 error 文案）。 */
    public NewsPushLog.TargetResult sendToTarget(NewsTarget target, String content, Map<String, Object> payload) {
        // 本地测试接收器直接写入插件内存储：单线程宿主上 HTTP 回环会互相等待。
        if (localSink != null && LocalWebhookSink.isLocalUrl(target.webhookUrl())) {
            localSink.record(payload, "target:" + target.id());
            return new NewsPushLog.TargetResult(target.id(), displayName(target), target.type(), true, "");
        }
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(target.webhookUrl()))
                    .timeout(HTTP_TIMEOUT)
                    .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(payload)));
            Map<String, String> headers = new HashMap<>();
            headers.put("Content-Type", "application/json; charset=utf-8");
            headers.put("User-Agent", "SWUST-McNews");
            for (NewsTarget.WebhookHeader header : target.headers()) {
                headers.put(header.key(), header.value());
            }
            for (Map.Entry<String, String> header : headers.entrySet()) {
                builder.header(header.getKey(), header.getValue());
            }
            HttpResponse<byte[]> response = send(builder.build());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                return new NewsPushLog.TargetResult(target.id(), displayName(target), target.type(), false,
                        "HTTP " + response.statusCode());
            }
            return new NewsPushLog.TargetResult(target.id(), displayName(target), target.type(), true, "");
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new NewsPushLog.TargetResult(target.id(), displayName(target), target.type(), false, "发送被中断");
        }
        catch (Exception e) {
            return new NewsPushLog.TargetResult(target.id(), displayName(target), target.type(), false, errorText(e));
        }
    }

    /** HttpClient 的 request timeout 在部分环境不触发，再包一层硬超时。 */
    private HttpResponse<byte[]> send(HttpRequest request) throws Exception {
        CompletableFuture<HttpResponse<byte[]>> future =
                http.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray());
        try {
            return future.get(HTTP_TIMEOUT.toMillis() + 1500, TimeUnit.MILLISECONDS);
        }
        catch (TimeoutException e) {
            future.cancel(true);
            throw new java.io.IOException("Webhook 请求超时", e);
        }
    }

    /** Webhook JSON 载荷：结构化字段 + 渲染后的推送文本，方便接收端按需取用。 */
    public Map<String, Object> webhookPayload(String event, NewsArticle article, String content) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("plugin", "mc-news");
        payload.put("event", event);
        payload.put("title", article.title());
        payload.put("content", content);
        payload.put("summary", article.summary());
        payload.put("aiSummary", article.aiSummary());
        payload.put("body", article.body());
        payload.put("source", article.sourceId());
        payload.put("sourceName", article.sourceName());
        payload.put("category", article.category());
        payload.put("keywordCategory", article.keywordCategory());
        payload.put("url", article.url());
        payload.put("imageUrl", article.imageUrl());
        // 正文 Markdown 里的图片/视频同时拆成结构化数组，方便不支持 Markdown 的接收端使用。
        payload.put("images", mediaUrls(article.content(), IMAGE_MEDIA));
        payload.put("videos", mediaUrls(article.content(), VIDEO_MEDIA));
        payload.put("publishedAt", article.publishedAt() <= 0 ? "" : java.time.Instant.ofEpochMilli(article.publishedAt()).toString());
        payload.put("discoveredAt", java.time.Instant.ofEpochMilli(article.discoveredAt()).toString());
        payload.put("timestamp", System.currentTimeMillis());
        return payload;
    }

    private static List<String> mediaUrls(String content, Pattern pattern) {
        if (content == null || content.isBlank()) {
            return List.of();
        }
        Set<String> urls = new LinkedHashSet<>();
        Matcher matcher = pattern.matcher(content);
        while (matcher.find()) {
            urls.add(matcher.group(1));
        }
        return new ArrayList<>(urls);
    }

    private String displayName(NewsTarget target) {
        return Objects.requireNonNullElse(target.name(), target.id());
    }

    private String errorText(Exception e) {
        Throwable cause = e.getCause() == null ? e : e.getCause();
        String message = cause.getMessage();
        return message == null || message.isBlank() ? cause.getClass().getSimpleName() : message;
    }
}
