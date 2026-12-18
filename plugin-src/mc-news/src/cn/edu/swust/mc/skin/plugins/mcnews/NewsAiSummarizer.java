package cn.edu.swust.mc.skin.plugins.mcnews;

import cn.edu.swust.mc.skin.Json;
import com.fasterxml.jackson.databind.JsonNode;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * AI 新闻导语整合：调用 OpenAI 兼容的 /chat/completions 接口，把标题/摘要/正文节选整合成中文导语。
 * 未配置、超时或输出为空时返回 Optional.empty()，由调用方回退官方摘要。
 */
public final class NewsAiSummarizer {
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(60);

    private final McNewsSettings settings;
    private final HttpClient http;

    public NewsAiSummarizer(McNewsSettings settings, HttpClient http) {
        this.settings = settings;
        this.http = http;
    }

    /**
     * 整合一条新闻：标题/摘要之外还传入完整正文，让导语保留具体修复项与变更点。
     * AI 未配置、超时或输出为空时返回 Optional.empty()，由调用方回退官方摘要。
     */
    public Optional<String> summarize(NewsArticle article, String content, String mode) {
        if (!settings.aiSummaryConfigured()) {
            return Optional.empty();
        }
        String body = content == null ? "" : content;
        String userPrompt = "【标题】" + safe(article.title())
                + "\n【分类】" + safe(article.category())
                + "\n【来源】" + safe(article.sourceName())
                + "\n【官方摘要】" + (article.summary() == null || article.summary().isBlank() ? "（无）" : article.summary())
                + "\n【正文】" + (body.isBlank() ? "（未获取到正文）" : body);

        ChatResult result = chat(settings.aiBaseUrl(), settings.aiApiKey(), settings.aiModel(),
                settings.aiSystemPrompt(), userPrompt, sessionId(settings.aiBaseUrl(), article.id()));
        return result.ok() && !result.content().isBlank()
                ? Optional.of(result.content().trim()) : Optional.empty();
    }

    /** 通用补全：翻译等场景复用同一套 AI 配置与硬超时。 */
    public Optional<String> complete(String systemPrompt, String userPrompt, String sessionKey) {
        if (!settings.aiConfigured()) {
            return Optional.empty();
        }
        ChatResult result = chat(settings.aiBaseUrl(), settings.aiApiKey(), settings.aiModel(),
                systemPrompt, userPrompt, sessionId(settings.aiBaseUrl(), sessionKey));
        return result.ok() && !result.content().isBlank()
                ? Optional.of(result.content().trim()) : Optional.empty();
    }

    /**
     * 管理端连通性测试：使用表单当前值（未保存也可）请求一次对话接口。
     * 返回 ok / sample / error / elapsedMs，便于直接回显。
     */
    public Map<String, Object> test(String baseUrl, String apiKey, String model, String systemPrompt) {
        Map<String, Object> view = new LinkedHashMap<>();
        long started = System.currentTimeMillis();
        String url = baseUrl == null ? "" : baseUrl.trim();
        String modelName = model == null ? "" : model.trim();
        if (url.isBlank() || modelName.isBlank()) {
            view.put("ok", false);
            view.put("error", "请先填写接口地址与模型");
            view.put("elapsedMs", 0);
            return view;
        }
        String prompt = systemPrompt == null || systemPrompt.isBlank()
                ? "你是连通性测试助手。"
                : systemPrompt;
        ChatResult result = chat(url, apiKey, modelName, prompt, "请只回复：连接正常",
                sessionId(url, "connectivity-test"));
        view.put("ok", result.ok());
        if (result.ok()) {
            view.put("sample", result.content());
        }
        else {
            view.put("error", result.error());
        }
        view.put("elapsedMs", System.currentTimeMillis() - started);
        return view;
    }

    /**
     * 最小兼容请求：只发送 model + messages。
     * 部分 OpenAI 兼容服务（以及推理模型）会拒绝 temperature / max_tokens 等可选参数，
     * 这里不主动携带，减少 400 的可能。
     */
    private ChatResult chat(String baseUrl, String apiKey, String model, String systemPrompt,
                            String userPrompt, String sessionId) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", model);
        payload.put("messages", List.of(
                Map.of("role", "system", "content", systemPrompt == null ? "" : systemPrompt),
                Map.of("role", "user", "content", userPrompt)));
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(endpoint(baseUrl)))
                    .timeout(REQUEST_TIMEOUT)
                    .header("Content-Type", "application/json; charset=utf-8")
                    .header("Accept", "application/json")
                    .header("User-Agent", "SWUST-McNews")
                    .POST(HttpRequest.BodyPublishers.ofString(Json.MAPPER.writeValueAsString(payload)));
            String key = apiKey == null ? "" : apiKey;
            if (!key.isBlank()) {
                builder.header("Authorization", "Bearer " + key);
            }
            // OpenCode Go 网关要求携带稳定的会话 ID，用于路由与提示词缓存。
            if (isOpenCode(baseUrl)) {
                builder.header("x-opencode-session", sessionId);
            }
            HttpResponse<byte[]> response = send(builder.build());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                return new ChatResult(false, "", responseError(response));
            }
            JsonNode root = Json.MAPPER.readTree(response.body());
            String text = root.path("choices").path(0).path("message").path("content").asText("");
            if (text.isBlank()) {
                text = root.path("choices").path(0).path("text").asText("");
            }
            return text.isBlank()
                    ? new ChatResult(false, "", "AI 接口返回内容为空")
                    : new ChatResult(true, text.trim(), "");
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new ChatResult(false, "", "AI 请求被中断");
        }
        catch (Exception e) {
            String message = e.getMessage();
            return new ChatResult(false, "", message == null || message.isBlank()
                    ? e.getClass().getSimpleName() : message);
        }
    }

    /** 把服务商返回的 error.message / 原始响应片段带出来，便于定位 400/401 的具体原因。 */
    private String responseError(HttpResponse<byte[]> response) {
        String prefix = "AI 接口返回 HTTP " + response.statusCode();
        String body = new String(response.body(), java.nio.charset.StandardCharsets.UTF_8).trim();
        if (body.isBlank()) {
            return prefix;
        }
        try {
            JsonNode root = Json.MAPPER.readTree(body);
            String message = root.path("error").path("message").asText("");
            if (message.isBlank()) {
                message = root.path("message").asText("");
            }
            if (!message.isBlank()) {
                body = message;
            }
        }
        catch (Exception ignored) {
            // 非 JSON 错误页：保留原始文本片段。
        }
        body = body.replaceAll("\\s+", " ").trim();
        if (body.length() > 300) {
            body = body.substring(0, 300) + "…";
        }
        return prefix + "：" + body;
    }

    private record ChatResult(boolean ok, String content, String error) {
    }

    /** HttpClient 的 request timeout 在部分环境不触发，再包一层硬超时。 */
    private HttpResponse<byte[]> send(HttpRequest request) throws Exception {
        CompletableFuture<HttpResponse<byte[]>> future =
                http.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray());
        try {
            return future.get(REQUEST_TIMEOUT.toMillis() + 1500, TimeUnit.MILLISECONDS);
        }
        catch (TimeoutException e) {
            future.cancel(true);
            throw new java.io.IOException("AI 请求超时", e);
        }
    }

    /** OpenCode Go 网关会校验 x-opencode-session；按文章生成稳定会话 ID，便于路由与缓存。 */
    private static boolean isOpenCode(String baseUrl) {
        try {
            String host = URI.create(endpoint(baseUrl)).getHost();
            return host != null && host.toLowerCase(Locale.ROOT).endsWith("opencode.ai");
        }
        catch (RuntimeException e) {
            return false;
        }
    }

    private static String sessionId(String baseUrl, String key) {
        String seed = (baseUrl == null ? "" : baseUrl.trim()) + "|" + (key == null ? "" : key);
        return "mcnews-" + UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8));
    }

    /** 兼容三种写法：完整 /chat/completions、带 /v1 的 base、纯域名。 */
    static String endpoint(String baseUrl) {
        String value = baseUrl == null ? "" : baseUrl.trim();
        while (value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        if (value.endsWith("/chat/completions")) {
            return value;
        }
        return value + "/chat/completions";
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }
}
