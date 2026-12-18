package cn.edu.swust.mc.skin.plugins.mcnews;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

/**
 * AI 正文翻译：按正文空行切成段落，只生成一份逐段译文；全文翻译、逐段翻译和双文对比
 * 都复用这份结果，并持久化到插件数据目录。
 *
 * <p>翻译在正文抓取完成后就异步启动；同一篇文章的多个翻译请求共享一个后台任务，
 * 接口按已完成段落逐步返回，前端可以边等边显示，而不是等整篇译完。
 */
final class NewsTranslationService {
    private static final int MAX_SEGMENTS = 80;
    private static final int MAX_JOBS = 200;
    private static final long MAX_JOB_MILLIS = 5L * 60 * 1000;
    private static final Pattern BLOCK_SEPARATOR = Pattern.compile("\\n\\s*\\n");

    private final McNewsStore store;
    private final McNewsSettings settings;
    private final NewsAiSummarizer ai;
    private final NewsFeedService feed;
    private final NewsFetchService fetch;
    private final ExecutorService executor;
    private final Map<String, Job> jobs = new ConcurrentHashMap<>();

    NewsTranslationService(McNewsStore store, McNewsSettings settings, NewsAiSummarizer ai,
                           NewsFeedService feed, NewsFetchService fetch, ExecutorService executor) {
        this.store = store;
        this.settings = settings;
        this.ai = ai;
        this.feed = feed;
        this.fetch = fetch;
        this.executor = executor;
    }

    /**
     * 返回当前翻译进度快照。首次调用会启动后台任务；后续调用只读取同一任务。
     * status=running 时 segments 只包含已完成段落，status=done 时为完整译文。
     */
    Map<String, Object> translate(String id, String mode) {
        String content = contentFor(id);
        return snapshot(id, content);
    }

    /** 正文刚爬取完成时调用：后台启动翻译，不阻塞轮询/推送。 */
    void prefetch(String id, String content) {
        if (id == null || id.isBlank() || !settings.aiTranslationConfigured() || content == null || content.isBlank()) {
            return;
        }
        String contentHash = sha256(content);
        if (store.find(McNewsStore.COL_TRANSLATIONS, id)
                .filter(doc -> contentHash.equals(McNewsStore.str(doc, "contentHash")))
                .filter(doc -> !McNewsStore.mapList(doc, "segments").isEmpty())
                .isPresent()) {
            return;
        }
        jobs.computeIfAbsent(jobKey(id, contentHash), key -> startJob(id, contentHash, content));
        trimJobs();
    }

    private Map<String, Object> snapshot(String id, String content) {
        String contentHash = sha256(content);
        Map<String, Object> stored = store.find(McNewsStore.COL_TRANSLATIONS, id).orElse(null);
        List<Map<String, String>> persisted = segmentsFrom(stored, contentHash);
        if (persisted != null) {
            long translatedAt = stored == null ? 0 : McNewsStore.longOr(stored, "translatedAt", 0);
            return view("done", persisted, persisted.size(), translatedAt, "");
        }

        String key = jobKey(id, contentHash);
        Job existing = jobs.get(key);
        if (existing != null && existing.hasError()) {
            jobs.remove(key, existing);
            existing = null;
        }
        Job job = existing != null ? existing
                : jobs.computeIfAbsent(key, ignored -> startJob(id, contentHash, content));
        if (job.expired()) {
            job.fail("翻译超时，请稍后重试");
        }
        Map<String, Object> view = job.view();
        if (job.isDone()) {
            jobs.remove(key, job);
        }
        return view;
    }

    private String contentFor(String id) {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("新闻 ID 不能为空");
        }
        NewsArticle article = feed.find(id);
        if (article == null) {
            throw new IllegalArgumentException("该新闻不在动态缓存中，可能已被删除");
        }
        if (!settings.aiConfigured()) {
            throw new IllegalStateException("请先在推送设置中启用并配置 AI 能力");
        }
        if (!settings.aiTranslationEnabled()) {
            throw new IllegalStateException("翻译能力已关闭，请先在 AI 能力中启用");
        }
        String content = article.content();
        if (content == null || content.isBlank()) {
            content = fetch.fetchArticleContent(article);
            if (content == null || content.isBlank()) {
                throw new IllegalStateException("正文为空或抓取失败，暂时无法翻译");
            }
            feed.updateContent(id, content);
        }
        return content;
    }

    private Job startJob(String articleId, String contentHash, String content) {
        List<String> blocks = splitBlocks(content);
        while (blocks.size() > MAX_SEGMENTS) {
            List<String> merged = new ArrayList<>();
            for (int i = 0; i < blocks.size(); i += 2) {
                merged.add(i + 1 < blocks.size()
                        ? blocks.get(i) + "\n\n" + blocks.get(i + 1) : blocks.get(i));
            }
            blocks = merged;
        }
        Job job = new Job(articleId, contentHash, blocks);
        try {
            for (int i = 0; i < blocks.size(); i++) {
                String block = blocks.get(i);
                if (!isTranslatable(block)) {
                    job.set(i, block);
                    continue;
                }
                int index = i;
                executor.submit(() -> {
                    if (job.hasError() || job.expired()) {
                        if (!job.hasError()) {
                            job.fail("翻译超时，请稍后重试");
                        }
                        return;
                    }
                    try {
                        String translation = ai.complete(settings.aiTranslationPrompt(),
                                block, articleId + ":seg:" + index)
                                .map(this::stripFences)
                                .orElseThrow(() -> new IllegalStateException(
                                        "AI 翻译失败，请检查 AI 配置或稍后重试"));
                        if (job.expired()) {
                            job.fail("翻译超时，请稍后重试");
                            return;
                        }
                        job.set(index, translation);
                    }
                    catch (Exception e) {
                        job.fail(e.getMessage() == null || e.getMessage().isBlank()
                                ? "AI 翻译失败" : e.getMessage());
                    }
                });
            }
        }
        catch (RuntimeException e) {
            job.fail("翻译任务无法启动：" + e.getMessage());
        }
        return job;
    }

    private List<Map<String, String>> segmentsFrom(Map<String, Object> doc, String contentHash) {
        if (doc == null || !contentHash.equals(McNewsStore.str(doc, "contentHash"))) {
            return null;
        }
        List<Map<String, String>> segments = new ArrayList<>();
        for (Map<String, Object> entry : McNewsStore.mapList(doc, "segments")) {
            String original = McNewsStore.str(entry, "original");
            String translation = McNewsStore.str(entry, "translation");
            if (original.isBlank() || translation.isBlank()) {
                return null;
            }
            Map<String, String> segment = new LinkedHashMap<>();
            segment.put("index", String.valueOf(segments.size()));
            segment.put("original", original);
            segment.put("translation", translation);
            segments.add(segment);
        }
        return segments.isEmpty() ? null : segments;
    }

    private void save(String articleId, String contentHash, List<Map<String, String>> segments, long translatedAt) {
        Map<String, Object> doc = new LinkedHashMap<>();
        doc.put("contentHash", contentHash);
        doc.put("translatedAt", translatedAt);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (int i = 0; i < segments.size(); i++) {
            Map<String, String> segment = segments.get(i);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("index", i);
            row.put("original", segment.get("original"));
            row.put("translation", segment.get("translation"));
            rows.add(row);
        }
        doc.put("segments", rows);
        store.save(McNewsStore.COL_TRANSLATIONS, articleId, doc);
    }

    private static String joinTranslation(List<Map<String, String>> segments) {
        List<String> translations = new ArrayList<>();
        for (Map<String, String> segment : segments) {
            translations.add(segment.get("translation"));
        }
        return String.join("\n\n", translations);
    }

    private static List<Map<String, String>> sortedSegments(List<Map<String, String>> segments) {
        List<Map<String, String>> copy = new ArrayList<>(segments);
        copy.sort(Comparator.comparingInt(segment -> {
            Object index = segment.get("index");
            if (index instanceof Number number) {
                return number.intValue();
            }
            if (index instanceof String text) {
                try {
                    return Integer.parseInt(text);
                }
                catch (NumberFormatException ignored) {
                    return 0;
                }
            }
            return 0;
        }));
        return copy;
    }

    private static Map<String, Object> view(String status, List<Map<String, String>> segments,
                                            int total, long translatedAt, String error) {
        List<Map<String, String>> sorted = sortedSegments(segments);
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("status", status);
        view.put("total", total);
        view.put("completed", sorted.size());
        view.put("segments", sorted);
        view.put("translation", joinTranslation(sorted));
        view.put("translatedAt", translatedAt);
        if (error != null && !error.isBlank()) {
            view.put("error", error);
        }
        return view;
    }

    private List<String> splitBlocks(String content) {
        List<String> blocks = new ArrayList<>();
        for (String block : BLOCK_SEPARATOR.split(content)) {
            String trimmed = block.trim();
            if (!trimmed.isEmpty()) {
                blocks.add(trimmed);
            }
        }
        return blocks;
    }

    /** 只包含图片/视频/标点的块不需要调用 AI。 */
    private boolean isTranslatable(String block) {
        String text = block
                .replaceAll("!\\[[^\\]]*\\]\\([^)]*\\)", " ")
                .replaceAll("\\[[^\\]]*\\]\\([^)]*\\)", " ")
                .replaceAll("(?m)^#{1,6}\\s*", " ")
                .replaceAll("(?m)^[-*•]\\s*", " ");
        return text.codePoints().anyMatch(Character::isLetterOrDigit);
    }

    private String stripFences(String value) {
        String text = value == null ? "" : value.trim();
        if (!text.startsWith("```")) {
            return text;
        }
        int firstLine = text.indexOf('\n');
        int lastFence = text.lastIndexOf("```");
        if (firstLine >= 0 && lastFence > firstLine) {
            return text.substring(firstLine + 1, lastFence).trim();
        }
        return text;
    }

    private static String jobKey(String id, String contentHash) {
        return id + "|" + contentHash;
    }

    private void trimJobs() {
        if (jobs.size() <= MAX_JOBS) {
            return;
        }
        for (Map.Entry<String, Job> entry : jobs.entrySet()) {
            if (entry.getValue().isDone()) {
                jobs.remove(entry.getKey(), entry.getValue());
                if (jobs.size() <= MAX_JOBS) {
                    return;
                }
            }
        }
    }

    private final class Job {
        private final String articleId;
        private final String contentHash;
        private final List<String> originals;
        private final String[] translations;
        private final AtomicInteger completed = new AtomicInteger();
        private volatile String error = "";
        private volatile boolean done;
        private volatile long startedAt = System.currentTimeMillis();
        private volatile long finishedAt;

        private Job(String articleId, String contentHash, List<String> originals) {
            this.articleId = articleId;
            this.contentHash = contentHash;
            this.originals = List.copyOf(originals);
            this.translations = new String[originals.size()];
            if (originals.isEmpty()) {
                this.done = true;
                this.finishedAt = this.startedAt;
            }
        }

        private void set(int index, String translation) {
            boolean finished = false;
            synchronized (this) {
                if (index < 0 || index >= translations.length || translations[index] != null || !error.isEmpty()) {
                    return;
                }
                translations[index] = translation;
                if (completed.incrementAndGet() == translations.length) {
                    finished = true;
                    finishedAt = System.currentTimeMillis();
                }
            }
            if (finished) {
                finish();
                synchronized (this) {
                    done = true;
                }
            }
        }

        private synchronized void fail(String message) {
            if (!error.isEmpty() || done) {
                return;
            }
            error = message == null || message.isBlank() ? "AI 翻译失败" : message;
            done = true;
            finishedAt = System.currentTimeMillis();
        }

        private boolean hasError() {
            return !error.isEmpty();
        }

        private boolean isDone() {
            return done;
        }

        private boolean expired() {
            return !done && System.currentTimeMillis() - startedAt > MAX_JOB_MILLIS;
        }

        private Map<String, Object> view() {
            List<Map<String, String>> segments = new ArrayList<>();
            synchronized (this) {
                for (int i = 0; i < translations.length; i++) {
                    if (translations[i] == null) {
                        continue;
                    }
                    Map<String, String> segment = new LinkedHashMap<>();
                    segment.put("index", String.valueOf(i));
                    segment.put("original", originals.get(i));
                    segment.put("translation", translations[i]);
                    segments.add(segment);
                }
            }
            String status = hasError() ? "error" : done ? "done" : "running";
            Map<String, Object> view = NewsTranslationService.view(status, segments,
                    originals.size(), done ? finishedAt : startedAt, error);
            if ("error".equals(status)) {
                // 错误响应也带上已完成部分，便于前端先展示已有内容；最终仍会切回原文。
                view.put("error", error);
            }
            return view;
        }

        private void finish() {
            List<Map<String, String>> segments = new ArrayList<>();
            for (int i = 0; i < translations.length; i++) {
                Map<String, String> segment = new LinkedHashMap<>();
                segment.put("index", String.valueOf(i));
                segment.put("original", originals.get(i));
                segment.put("translation", translations[i] == null ? originals.get(i) : translations[i]);
                segments.add(segment);
            }
            try {
                save(articleId, contentHash, segments, finishedAt);
            }
            catch (RuntimeException e) {
                error = "翻译保存失败：" + e.getMessage();
            }
        }
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16));
                hex.append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        }
        catch (Exception e) {
            return Integer.toHexString(value.hashCode());
        }
    }
}
