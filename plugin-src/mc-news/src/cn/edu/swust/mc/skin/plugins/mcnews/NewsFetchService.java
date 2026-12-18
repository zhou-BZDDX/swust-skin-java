package cn.edu.swust.mc.skin.plugins.mcnews;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 新闻源抓取与解析：minecraft.net 文章列表 JSON 与 minecraftfeedback Zendesk 文章 API。
 * 列表接口均只读 title/摘要/链接/时间等必要字段；单源失败抛出异常由轮询层兜底跳过。
 */
public final class NewsFetchService {
    private static final String MCNET_ORIGIN = "https://www.minecraft.net";
    private static final Pattern MCNET_ARTICLE_PATH = Pattern.compile("^/[a-z]{2}(?:-[a-z]+)?(/article/.+)$");
    /** 列表接口只需要标题等少量字段，短超时保证轮询快速返回；正文页允许更长时间。 */
    private static final Duration LIST_TIMEOUT = Duration.ofSeconds(15);
    private static final Duration CONTENT_TIMEOUT = Duration.ofSeconds(20);
    private static final String FEEDBACK_ORIGIN = "https://feedback.minecraft.net";
    private static final String USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) SWUST-McNews";

    private final HttpClient http;
    private final ObjectMapper mapper;

    public NewsFetchService(HttpClient http, ObjectMapper mapper) {
        this.http = Objects.requireNonNull(http);
        this.mapper = Objects.requireNonNull(mapper);
    }

    /** 拉取并解析一个源，返回源内序（新→旧）的候选条目；关键词模板在源级过滤。 */
    public List<NewsArticle> fetch(NewsSource source) {
        return filterKeywords(parse(source), source.keywords());
    }

    /** 只抓取解析、不做关键词过滤：管理端「测试抓取」需要源原始条数与逐条模板命中情况。 */
    public List<NewsArticle> parse(NewsSource source) {
        JsonNode root = getJson(source.url());
        long now = System.currentTimeMillis();
        return source.mcnet() ? parseMcnet(source, root, now) : parseZendesk(source, root, now);
    }

    /**
     * 抓取文章正文纯文本，供 AI 整合保留具体信息（修复项、变更点、版本号）。
     * zendesk 走帮助中心单篇文章 API 取 body；mcnet 抓文章页并截取 article-section 到 footer 之间的正文区。
     * 任何失败都返回空串（回退为仅标题/摘要整合），不抛出。
     */
    public String fetchArticleContent(NewsArticle article) {
        try {
            if (article.id().startsWith("zendesk:")) {
                return zendeskContent(article.id().substring("zendesk:".length()));
            }
            if (article.id().startsWith("mcnet:")) {
                return mcnetContent(article.url());
            }
            return "";
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "";
        }
        catch (IOException | RuntimeException e) {
            return "";
        }
    }

    private String zendeskContent(String articleId) throws IOException, InterruptedException {
        if (!articleId.matches("\\d+")) {
            return "";
        }
        JsonNode root = getJson("https://minecraftfeedback.zendesk.com/api/v2/help_center/en-us/articles/"
                + articleId + ".json", CONTENT_TIMEOUT);
        return htmlToMarkdown(root.path("article").path("body").asText(""), FEEDBACK_ORIGIN);
    }

    private String mcnetContent(String articleUrl) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(articleUrl))
                .timeout(CONTENT_TIMEOUT)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "text/html")
                .GET()
                .build();
        HttpResponse<byte[]> response = send(request, CONTENT_TIMEOUT);
        if (response.statusCode() != 200) {
            return "";
        }
        String html = new String(response.body(), StandardCharsets.UTF_8);
        int marker = html.indexOf("class=\"article-section");
        if (marker < 0) {
            return "";
        }
        // 从容器标签的 '>' 之后开始截取，避免把 class="article-section" 属性碎片带进正文。
        int start = html.indexOf('>', marker);
        if (start < 0) {
            return "";
        }
        start++;
        int end = html.indexOf("<footer", start);
        if (end < 0) {
            end = html.length();
        }
        return htmlToMarkdown(html.substring(start, end), MCNET_ORIGIN);
    }

    static String htmlToMarkdown(String html) {
        return htmlToMarkdown(html, "");
    }

    /**
     * HTML 转 Markdown：保留一至四级标题、加粗、列表、段落、图片与视频链接，
     * 去掉分享区及之后的页面尾部。图片/视频使用绝对地址，正文不再做长度截断。
     */
    static String htmlToMarkdown(String html, String baseUrl) {
        if (html == null || html.isBlank()) {
            return "";
        }
        String text = html.replaceAll("(?is)<(script|style)[^>]*>.*?</\\1>", " ");
        text = stripShareSection(text);
        text = replaceVideos(text, baseUrl);
        text = replaceIframes(text, baseUrl);
        text = replaceImages(text, baseUrl);
        text = text.replaceAll("(?is)<h1\\b[^>]*>(.*?)</h1>", "\n\n# $1\n\n");
        text = text.replaceAll("(?is)<h2\\b[^>]*>(.*?)</h2>", "\n\n## $1\n\n");
        text = text.replaceAll("(?is)<h3\\b[^>]*>(.*?)</h3>", "\n\n### $1\n\n");
        text = text.replaceAll("(?is)<h4\\b[^>]*>(.*?)</h4>", "\n\n#### $1\n\n");
        text = text.replaceAll("(?is)<(strong|b)\\b[^>]*>(.*?)</\\1>", "**$2**");
        text = text.replaceAll("(?is)<li\\b[^>]*>", "\n- ");
        text = text.replaceAll("(?is)</li>", "");
        text = text.replaceAll("(?is)</(p|div|section|article|ul|ol|blockquote|tr|table)>", "\n\n");
        text = text.replaceAll("(?is)<br\\s*/?>", "\n");
        text = text.replaceAll("<[^>]+>", "");
        text = unescapeEntities(text);
        text = text.replaceAll("[ \\t\\r\\f\\u00a0]+", " ");
        text = text.replaceAll(" ?\n ?", "\n");
        text = text.replaceAll("\n{3,}", "\n\n");
        return text.trim();
    }

    private static String replaceVideos(String html, String baseUrl) {
        String text = Pattern.compile("(?is)<video\\b([^>]*)>(.*?)</video>")
                .matcher(html)
                .replaceAll(match -> videoMarkdown(match.group(1), match.group(2), baseUrl));
        // 少数页面使用自闭合 video 标签。
        return Pattern.compile("(?is)<video\\b([^>]*?)/?>")
                .matcher(text)
                .replaceAll(match -> videoMarkdown(match.group(1), "", baseUrl));
    }

    private static String videoMarkdown(String attrs, String content, String baseUrl) {
        String src = attr(attrs, "src");
        if (src.isBlank()) {
            src = attr(content, "src");
        }
        if (src.isBlank()) {
            return "";
        }
        String poster = attr(attrs, "poster");
        StringBuilder markdown = new StringBuilder("\n\n");
        if (!poster.isBlank()) {
            markdown.append("![视频封面](").append(absoluteUrl(baseUrl, poster)).append(")\n\n");
        }
        markdown.append("[▶ 播放视频](").append(absoluteUrl(baseUrl, src)).append(")\n\n");
        return markdown.toString();
    }

    private static String replaceIframes(String html, String baseUrl) {
        return Pattern.compile("(?is)<iframe\\b([^>]*)>.*?</iframe>")
                .matcher(html)
                .replaceAll(match -> {
                    String src = attr(match.group(1), "src");
                    return src.isBlank()
                            ? ""
                            : "\n\n[▶ 观看视频](" + absoluteUrl(baseUrl, src) + ")\n\n";
                });
    }

    private static String replaceImages(String html, String baseUrl) {
        return Pattern.compile("(?is)<img\\b([^>]*)>")
                .matcher(html)
                .replaceAll(match -> {
                    String src = attr(match.group(1), "src");
                    if (src.isBlank() || src.startsWith("data:")) {
                        return "";
                    }
                    String alt = cleanAlt(attr(match.group(1), "alt"));
                    return "\n\n![" + alt + "](" + absoluteUrl(baseUrl, src) + ")\n\n";
                });
    }

    private static String attr(String attrs, String name) {
        if (attrs == null || attrs.isBlank()) {
            return "";
        }
        Matcher matcher = Pattern.compile("(?is)\\b" + Pattern.quote(name)
                        + "\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))")
                .matcher(attrs);
        if (!matcher.find()) {
            return "";
        }
        String value = matcher.group(1) != null ? matcher.group(1)
                : matcher.group(2) != null ? matcher.group(2) : matcher.group(3);
        return value == null ? "" : value.trim();
    }

    private static String cleanAlt(String alt) {
        String value = alt == null ? "" : alt.trim();
        return value.replace("[", " ").replace("]", " ")
                .replace("\r", " ").replace("\n", " ");
    }

    private static String absoluteUrl(String baseUrl, String url) {
        if (url == null || url.isBlank()) {
            return "";
        }
        String value = url.trim();
        if (value.startsWith("//")) {
            return "https:" + value;
        }
        if (value.startsWith("http://") || value.startsWith("https://")) {
            return value;
        }
        if (baseUrl == null || baseUrl.isBlank()) {
            return value;
        }
        String base = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        return value.startsWith("/") ? base + value : base + "/" + value;
    }

    /** 页面底部的分享区不属于正文：从「分享这个故事 / Share this story」所在的标题开始截断。 */
    private static String stripShareSection(String html) {
        String lower = html.toLowerCase(Locale.ROOT);
        int cut = lower.indexOf("分享这个故事");
        int english = lower.indexOf("share this story");
        if (cut < 0 || (english >= 0 && english < cut)) {
            cut = english;
        }
        if (cut < 0) {
            return html;
        }
        int heading = lower.lastIndexOf("<h2", cut);
        if (heading >= 0) {
            int tagEnd = html.indexOf('>', heading);
            if (tagEnd >= 0 && tagEnd < cut) {
                return html.substring(0, heading);
            }
        }
        return html.substring(0, cut);
    }

    private static final Map<String, String> NAMED_ENTITIES = Map.ofEntries(
            Map.entry("&amp;", "&"), Map.entry("&lt;", "<"), Map.entry("&gt;", ">"),
            Map.entry("&quot;", "\""), Map.entry("&apos;", "'"), Map.entry("&nbsp;", " "),
            Map.entry("&copy;", "©"), Map.entry("&reg;", "®"), Map.entry("&hellip;", "…"),
            Map.entry("&mdash;", "—"), Map.entry("&rsquo;", "'"), Map.entry("&lsquo;", "'"),
            Map.entry("&ldquo;", "“"), Map.entry("&rdquo;", "”"));

    static String unescapeEntities(String text) {
        if (text.indexOf('&') < 0) {
            return text;
        }
        String result = text;
        for (Map.Entry<String, String> entry : NAMED_ENTITIES.entrySet()) {
            result = result.replace(entry.getKey(), entry.getValue());
        }
        result = Pattern.compile("&#(\\d+);").matcher(result)
                .replaceAll(match -> {
                    int code = Integer.parseInt(match.group(1));
                    return code > 0 && code < Character.MAX_VALUE ? String.valueOf((char) code) : "";
                });
        result = Pattern.compile("&#x([0-9a-fA-F]+);").matcher(result)
                .replaceAll(match -> {
                    try {
                        int code = Integer.parseInt(match.group(1), 16);
                        return code > 0 && code < Character.MAX_VALUE ? String.valueOf((char) code) : "";
                    }
                    catch (NumberFormatException e) {
                        return "";
                    }
                });
        return result;
    }

    private List<NewsArticle> parseMcnet(NewsSource source, JsonNode root, long now) {
        List<NewsArticle> items = new ArrayList<>();
        for (JsonNode node : root.path("article_grid")) {
            JsonNode tile = node.path("default_tile");
            String articleUrl = node.path("article_url").asText("");
            String title = tile.path("title").asText("");
            if (articleUrl.isBlank() || title.isBlank()) {
                continue;
            }
            String slug = articleSlug(articleUrl);
            String imageUrl = tile.path("image").path("imageURL").asText("");
            items.add(new NewsArticle("mcnet:" + slug,
                    source.id(), source.name(), title,
                    tile.path("sub_header").asText(""),
                    "", "", node.path("primary_category").asText(""),
                    MCNET_ORIGIN + articleUrl,
                    imageUrl.startsWith("/") ? MCNET_ORIGIN + imageUrl : imageUrl,
                    now, now, 0, NewsArticle.STATE_PENDING, "", true));
        }
        return items;
    }

    private List<NewsArticle> parseZendesk(NewsSource source, JsonNode root, long now) {
        List<NewsArticle> items = new ArrayList<>();
        for (JsonNode node : root.path("articles")) {
            String id = node.path("id").asText("");
            String title = node.path("title").asText("");
            if (id.isBlank() || title.isBlank()) {
                continue;
            }
            items.add(new NewsArticle("zendesk:" + id,
                    source.id(), source.name(), title,
                    "", "", "", "",
                    node.path("html_url").asText(""),
                    "",
                    parseInstant(node.path("created_at").asText(""), now),
                    now, 0, NewsArticle.STATE_PENDING, "", true));
        }
        return items;
    }

    /**
     * 关键词模板过滤：命中任一收录模板即保留；命中任一排除模板直接丢弃。
     */
    static List<NewsArticle> filterKeywords(List<NewsArticle> items, List<String> keywords) {
        return NewsKeywordFilter.lenient(keywords).filter(items);
    }

    /** 关键词模板的逐条命中统计与非法模板清单，供管理端「测试抓取」诊断。 */
    public static NewsKeywordFilter.Stats keywordStats(List<NewsArticle> items, List<String> keywords,
                                                       List<String> invalid) {
        return NewsKeywordFilter.lenient(keywords, invalid).stats(items);
    }

    /** 文章稳定 ID：去掉语言前缀，避免切换官网语言导致整源重新推送。 */
    static String articleSlug(String articleUrl) {
        Matcher matcher = MCNET_ARTICLE_PATH.matcher(articleUrl);
        return matcher.matches() ? matcher.group(1).substring(1) : articleUrl;
    }

    static long parseInstant(String iso, long fallback) {
        if (iso == null || iso.isBlank()) {
            return fallback;
        }
        try {
            return Instant.parse(iso).toEpochMilli();
        }
        catch (DateTimeParseException e) {
            return fallback;
        }
    }

    /**
     * HttpClient 自带的 request timeout 在部分 Windows / JDK 组合上可能不触发，
     * 这里再用 Future.get 加一层硬超时，保证轮询线程不会无限等待。
     */
    private HttpResponse<byte[]> send(HttpRequest request, Duration timeout) throws IOException, InterruptedException {
        CompletableFuture<HttpResponse<byte[]>> future =
                http.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray());
        try {
            return future.get(timeout.toMillis() + 1500, TimeUnit.MILLISECONDS);
        }
        catch (TimeoutException e) {
            future.cancel(true);
            throw new IOException("请求超时", e);
        }
        catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof IOException io) {
                throw io;
            }
            throw new IOException(cause == null ? "请求失败" : cause.getMessage(), cause);
        }
        catch (InterruptedException e) {
            future.cancel(true);
            throw e;
        }
    }

    private JsonNode getJson(String url) {
        return getJson(url, LIST_TIMEOUT);
    }

    private JsonNode getJson(String url, Duration timeout) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(timeout)
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            HttpResponse<byte[]> response = send(request, timeout);
            if (response.statusCode() != 200) {
                throw new IllegalStateException("新闻源返回 HTTP " + response.statusCode());
            }
            return mapper.readTree(response.body());
        }
        catch (IOException e) {
            throw new IllegalStateException("新闻源请求失败：" + e.getMessage(), e);
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("新闻源请求被中断", e);
        }
    }
}
