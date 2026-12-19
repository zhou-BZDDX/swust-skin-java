package cn.edu.swust.mc.skin.plugins.mcnews;

import cn.edu.swust.mc.skin.AuthUser;
import cn.edu.swust.mc.skin.Web;
import cn.edu.swust.mc.skin.plugin.PluginContext;
import cn.edu.swust.mc.skin.plugin.PluginRequest;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/**
 * HTTP 门面：请求解析（request → 调用参数）、视图组装（DTO → 响应），
 * 业务规则全部在 application 层。管理端 /admin/**、用户端 /me/** 分离。
 *
 * <p>宿主插件路由是精确匹配，所有动态参数通过查询串或 JSON body 传递，不使用路径参数。
 */
public final class McNewsApi {
    private static final int PAGE_FALLBACK = 10;
    private static final DateTimeFormatter DATE_TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

    private final McNewsSettings settings;
    private final NewsAiSummarizer ai;
    private final NewsTranslationService translation;
    private final NewsSourceService sources;
    private final NewsTargetService targets;
    private final NewsPipeline pipeline;
    private final NewsFeedService feed;
    private final NewsTemplateService templates;
    private final NewsFetchService fetch;
    private final NewsMediaService media;
    private final McNewsStore store;
    private final LocalWebhookSink localSink;
    private final String localWebhookUrl;
    private final Executor manualPollExecutor;

    public McNewsApi(McNewsSettings settings, NewsAiSummarizer ai, NewsTranslationService translation,
                     NewsSourceService sources, NewsTargetService targets, NewsPipeline pipeline,
                     NewsFeedService feed, NewsTemplateService templates, NewsFetchService fetch,
                     NewsMediaService media, McNewsStore store, LocalWebhookSink localSink, String localWebhookUrl,
                     Executor manualPollExecutor) {
        this.settings = settings;
        this.ai = ai;
        this.translation = translation;
        this.sources = sources;
        this.targets = targets;
        this.pipeline = pipeline;
        this.feed = feed;
        this.templates = templates;
        this.fetch = fetch;
        this.media = media;
        this.store = store;
        this.localSink = localSink;
        this.localWebhookUrl = localWebhookUrl;
        this.manualPollExecutor = manualPollExecutor;
    }

    public void register(PluginContext ctx) {
        // ---------------- 公开 / 用户端 ----------------
        ctx.registerRoute("GET", "/news", request -> guard(() -> pageNews(request)));
        ctx.registerRoute("GET", "/news/content", request -> guard(() -> articleContent(request)));
        ctx.registerRoute("GET", "/media", request -> media.fetch(request.query("url")));
        ctx.registerRoute("GET", "/sources", request -> guard(this::sourceOptions));
        ctx.registerRoute("GET", "/categories", request -> guard(this::categoryOptions));
        ctx.registerRoute("POST", "/news/translate", request -> {
            JsonBody body = JsonBody.of(request.json());
            return guard(() -> translation.translate(body.text("id"), body.textOr("mode", "segments")));
        });
        // 本地测试接收器：推送目标指向该路径时由 NewsPushService 直接写入，不发起 HTTP 回环；
        // 外部也可以用 curl 手动投递。只保存最近 50 条，不进入正式推送记录。
        ctx.registerRoute("POST", "/dev/webhook", request -> {
            Object body = request.jsonAny();
            Map<String, Object> payload = new LinkedHashMap<>();
            if (body instanceof Map<?, ?> map) {
                for (Map.Entry<?, ?> entry : map.entrySet()) {
                    if (entry.getKey() != null) {
                        payload.put(String.valueOf(entry.getKey()), entry.getValue());
                    }
                }
            }
            else if (body != null) {
                payload.put("raw", body);
            }
            Map<String, Object> entry = localSink.record(payload, "http");
            return Map.of("ok", true, "received", true, "id", entry.get("id"), "url", localWebhookUrl);
        });
        ctx.registerRoute("GET", "/me/webhooks", request ->
                guard(() -> myWebhooks(requireUser(request))));
        ctx.registerRoute("POST", "/me/webhooks", request -> {
            JsonBody body = JsonBody.of(request.json());
            AuthUser user = requireUser(request);
            return guard(() -> targetView(targets.createUserWebhook(user.id,
                    body.text("name"), body.text("url"), body.headerList("headers"),
                    body.boolOr("enabled", true))));
        });
        ctx.registerRoute("PUT", "/me/webhooks", request -> {
            JsonBody body = JsonBody.of(request.json());
            AuthUser user = requireUser(request);
            String id = id(request, body);
            return guard(() -> targetView(targets.updateOwned(id, user.id,
                    body.textOpt("name"), body.textOpt("url"),
                    body.has("headers") ? body.headerList("headers") : null,
                    body.boolOpt("enabled"))));
        });
        ctx.registerRoute("DELETE", "/me/webhooks", request -> {
            AuthUser user = requireUser(request);
            String id = required(request.query("id"), "id");
            return guard(() -> {
                targets.deleteOwned(id, user.id);
                return Map.of("deleted", true);
            });
        });
        ctx.registerRoute("POST", "/me/webhooks/test", request -> {
            AuthUser user = requireUser(request);
            String id = required(request.query("id"), "id");
            return guard(() -> testView(pipeline.testTarget(targets.requireOwned(id, user.id))));
        });

        // ---------------- 管理端 ----------------
        ctx.registerAdminRoute("GET", "/admin/settings", request -> guard(this::getSettings));
        ctx.registerAdminRoute("PUT", "/admin/settings", request -> {
            JsonBody body = JsonBody.of(request.json());
            return guard(() -> saveSettings(body));
        });
        ctx.registerAdminRoute("POST", "/admin/ai/test", request -> {
            JsonBody body = JsonBody.of(request.json());
            return guard(() -> ai.test(
                    body.has("aiBaseUrl") ? body.textOpt("aiBaseUrl") : settings.aiBaseUrl(),
                    body.has("aiApiKey") ? body.textOpt("aiApiKey") : settings.aiApiKey(),
                    body.has("aiModel") ? body.textOpt("aiModel") : settings.aiModel(),
                    body.has("aiSystemPrompt") ? body.textOpt("aiSystemPrompt") : settings.aiSystemPrompt()));
        });
        ctx.registerAdminRoute("GET", "/admin/sources", request -> guard(this::listSources));
        ctx.registerAdminRoute("POST", "/admin/sources", request -> {
            JsonBody body = JsonBody.of(request.json());
            return guard(() -> sourceView(sources.create(body.text("name"), body.text("type"),
                    body.text("url"), body.stringList("keywords"), body.boolOr("enabled", true))));
        });
        ctx.registerAdminRoute("PUT", "/admin/sources", request -> {
            JsonBody body = JsonBody.of(request.json());
            String id = id(request, body);
            return guard(() -> sourceView(sources.update(id, body.textOpt("name"), body.textOpt("type"),
                    body.textOpt("url"), body.has("keywords") ? body.stringList("keywords") : null,
                    body.boolOpt("enabled"))));
        });
        ctx.registerAdminRoute("DELETE", "/admin/sources", request -> {
            String id = required(request.query("id"), "id");
            return guard(() -> {
                sources.delete(id);
                return Map.of("deleted", true);
            });
        });
        ctx.registerAdminRoute("POST", "/admin/sources/test", request -> {
            String id = required(request.query("id"), "id");
            return guard(() -> testSource(id));
        });
        ctx.registerAdminRoute("GET", "/admin/targets", request -> guard(this::listTargets));
        ctx.registerAdminRoute("POST", "/admin/targets", request -> {
            JsonBody body = JsonBody.of(request.json());
            return guard(() -> targetView(targets.createGlobal(body.text("name"),
                    body.boolOpt("enabled"), body.text("webhookUrl"),
                    body.headerList("headers"), body.boolOpt("markdown"))));
        });
        ctx.registerAdminRoute("PUT", "/admin/targets", request -> {
            JsonBody body = JsonBody.of(request.json());
            String id = id(request, body);
            return guard(() -> targetView(targets.updateGlobal(id, body.textOpt("name"),
                    body.boolOpt("enabled"), body.textOpt("webhookUrl"),
                    body.has("headers") ? body.headerList("headers") : null, body.boolOpt("markdown"))));
        });
        ctx.registerAdminRoute("DELETE", "/admin/targets", request -> {
            String id = required(request.query("id"), "id");
            return guard(() -> {
                targets.delete(id);
                return Map.of("deleted", true);
            });
        });
        ctx.registerAdminRoute("POST", "/admin/targets/test", request -> {
            String id = required(request.query("id"), "id");
            return guard(() -> {
                NewsTarget target = targets.require(id);
                if (!target.global()) {
                    throw new IllegalArgumentException("个人推送目标请由用户本人测试");
                }
                return testView(pipeline.testTarget(target));
            });
        });
        ctx.registerAdminRoute("GET", "/admin/news", request -> guard(() -> pageNewsAdmin(request)));
        ctx.registerAdminRoute("POST", "/admin/news/delete", request -> {
            JsonBody body = JsonBody.of(request.json());
            return guard(() -> {
                boolean repush = body.boolOr("repush", false);
                feed.deleteArticle(body.text("id"), repush);
                Map<String, Object> view = new LinkedHashMap<>();
                view.put("deleted", true);
                view.put("repush", repush);
                return view;
            });
        });
        ctx.registerAdminRoute("POST", "/admin/news/ai-summary", request -> {
            JsonBody body = JsonBody.of(request.json());
            return guard(() -> Map.of("summary", pipeline.regenerateAiSummary(body.text("id"))));
        });
        ctx.registerAdminRoute("POST", "/admin/news/clear", request -> {
            JsonBody body = JsonBody.of(request.json());
            return guard(() -> clearNews(body));
        });
        ctx.registerAdminRoute("POST", "/admin/news/push", request -> {
            JsonBody body = JsonBody.of(request.json());
            return guard(() -> pushNews(body));
        });
        ctx.registerAdminRoute("GET", "/admin/news/push-targets", request -> guard(this::pushTargetOptions));
        ctx.registerAdminRoute("POST", "/admin/news/tombstones/clear", request ->
                guard(() -> Map.of("cleared", feed.clearTombstones())));
        ctx.registerAdminRoute("GET", "/admin/dev/webhook", request -> guard(this::localInbox));
        ctx.registerAdminRoute("POST", "/admin/dev/webhook/clear", request -> guard(() -> {
            localSink.clear();
            return Map.of("cleared", true);
        }));
        ctx.registerAdminRoute("POST", "/admin/dev/webhook/ensure", request -> guard(() -> {
            NewsTarget target = targets.ensureLocalTestTarget(localWebhookUrl);
            return Map.of("target", targetView(target), "url", localWebhookUrl);
        }));
        ctx.registerAdminRoute("GET", "/admin/logs", request -> guard(() -> pageLogs(request)));
        ctx.registerAdminRoute("POST", "/admin/poll", request -> {
            JsonBody body = JsonBody.of(request.json());
            return guard(() -> triggerPoll(body.boolOr("push", true)));
        });
        ctx.registerAdminRoute("GET", "/admin/poll/status", request -> guard(this::pollStatus));
        ctx.registerAdminRoute("GET", "/admin/template/variables", request -> guard(this::templateVariables));
        ctx.registerAdminRoute("POST", "/admin/template/preview", request -> {
            JsonBody body = JsonBody.of(request.json());
            return guard(() -> Map.of("preview", templates.preview(body.textOr("template", currentTemplate()))));
        });
        ctx.registerAdminRoute("GET", "/admin/overview", request -> guard(this::overview));
    }

    // ---------- 管理端：设置 ----------

    private Object getSettings() {
        Map<String, Object> view = new LinkedHashMap<>(settings.view());
        view.put("polling", pipeline.polling());
        return view;
    }

    private Object saveSettings(JsonBody body) {
        settings.update(
                body.boolOpt(McNewsSettings.KEY_ENABLED),
                body.intOpt(McNewsSettings.KEY_INTERVAL),
                body.intOpt(McNewsSettings.KEY_CACHE_SIZE),
                body.intOpt(McNewsSettings.KEY_CRAWL_LIMIT),
                body.boolOpt(McNewsSettings.KEY_PUSH_ON_FIRST),
                body.boolOpt(McNewsSettings.KEY_BOT_NOTIFICATION),
                body.boolOpt(McNewsSettings.KEY_AI_ENABLED),
                body.boolOpt(McNewsSettings.KEY_AI_SUMMARY_ENABLED),
                body.boolOpt(McNewsSettings.KEY_AI_TRANSLATION_ENABLED),
                body.textOpt(McNewsSettings.KEY_AI_BASE_URL),
                body.textOpt(McNewsSettings.KEY_AI_API_KEY),
                body.textOpt(McNewsSettings.KEY_AI_MODEL),
                body.textOpt(McNewsSettings.KEY_AI_PROMPT),
                body.textOpt(McNewsSettings.KEY_AI_TRANSLATION_PROMPT),
                body.textOpt(McNewsSettings.KEY_TEMPLATE));
        return getSettings();
    }

    // ---------- 管理端：新闻源 ----------

    private Object listSources() {
        return pageView(sources.list().stream().map(McNewsApi::sourceView).toList());
    }

    private Object sourceOptions() {
        List<Map<String, Object>> items = new ArrayList<>();
        for (NewsSource source : sources.list()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", source.id());
            item.put("name", source.name());
            item.put("enabled", source.enabled());
            items.add(item);
        }
        return Map.of("items", items);
    }

    /** 新闻源关键词规则里配置的归类 + 当前动态里已出现的归类。 */
    private Object categoryOptions() {
        List<String> items = new ArrayList<>();
        for (String category : sources.categories()) {
            if (!items.contains(category)) {
                items.add(category);
            }
        }
        for (String category : feed.categories()) {
            if (!items.contains(category)) {
                items.add(category);
            }
        }
        return Map.of("items", items);
    }

    /** 在线抓取该源：返回源原始条数、关键词模板逐条命中情况与非法模板，供管理员调整模板。 */
    private Object testSource(String id) {
        NewsSource source = sources.require(id);
        long start = System.currentTimeMillis();
        List<NewsArticle> raw = fetch.parse(source);
        List<String> invalid = new ArrayList<>();
        NewsKeywordFilter filter = NewsKeywordFilter.lenient(source.keywords(), invalid);
        List<NewsArticle> items = filter.filter(raw);
        NewsKeywordFilter.Stats stats = filter.stats(raw);
        List<Map<String, Object>> titles = new ArrayList<>();
        for (NewsArticle item : items.subList(0, Math.min(5, items.size()))) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("title", item.title());
            entry.put("url", item.url());
            titles.add(entry);
        }
        List<Map<String, Object>> rules = new ArrayList<>();
        for (NewsKeywordFilter.RuleStat rule : stats.rules()) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("rule", rule.rule());
            entry.put("kind", rule.kind());
            entry.put("field", rule.field());
            entry.put("exclude", rule.exclude());
            entry.put("hits", rule.hits());
            rules.add(entry);
        }
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("ok", true);
        view.put("count", items.size());
        view.put("beforeFilter", stats.total());
        view.put("excluded", stats.excluded());
        view.put("rejected", stats.rejected());
        view.put("titles", titles);
        view.put("rules", rules);
        view.put("invalid", invalid);
        view.put("elapsedMs", System.currentTimeMillis() - start);
        return view;
    }

    // ---------- 管理端：推送目标 ----------

    private Object listTargets() {
        Map<String, Object> view = pageView(targets.listGlobal().stream().map(McNewsApi::targetView).toList());
        view.put("localWebhookUrl", localWebhookUrl);
        return view;
    }

    private Object localInbox() {
        List<Map<String, Object>> records = new ArrayList<>();
        for (Map<String, Object> doc : localSink.list()) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("id", McNewsStore.str(doc, "id"));
            long receivedAt = McNewsStore.longOr(doc, "receivedAt", 0);
            entry.put("receivedAt", receivedAt);
            entry.put("receivedAtLabel", label(receivedAt));
            entry.put("source", McNewsStore.str(doc, "source"));
            entry.put("event", McNewsStore.str(doc, "event"));
            entry.put("title", McNewsStore.str(doc, "title"));
            entry.put("content", McNewsStore.str(doc, "content"));
            entry.put("url", McNewsStore.str(doc, "url"));
            entry.put("payload", doc.get("payload"));
            records.add(entry);
        }
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("records", records);
        view.put("total", records.size());
        view.put("url", localWebhookUrl);
        return view;
    }

    // ---------- 管理端：新闻动态 / 推送记录 / 轮询 ----------

    private Object pageNews(PluginRequest request) {
        NewsFeedService.PageResult<NewsArticle> result = feed.pageNews(
                pageParam(request), sizeParam(request, PAGE_FALLBACK, 100),
                request.query("sourceId"), request.query("category"), request.query("keyword"));
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("records", result.records().stream().map(McNewsApi::articleView).toList());
        view.put("total", result.total());
        view.put("pending", feed.pendingCount());
        return view;
    }

    /** 按需返回新闻正文：已缓存则直接返回，否则实时抓取并回写缓存。 */
    private Object articleContent(PluginRequest request) {
        String id = required(request.query("id"), "id");
        NewsArticle article = feed.find(id);
        if (article == null) {
            throw Web.notFound("新闻不存在或已从动态缓存移除");
        }
        String content = article.content();
        boolean fetched = false;
        if (content == null || content.isBlank()) {
            content = fetch.fetchArticleContent(article);
            if (content == null || content.isBlank()) {
                content = fetch.fetchArticleContent(article);
            }
            fetched = true;
            if (content != null && !content.isBlank()) {
                article = feed.updateContent(id, content);
            }
        }
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", article.id());
        view.put("title", article.title());
        view.put("url", article.url());
        view.put("sourceName", article.sourceName());
        view.put("category", article.category());
        view.put("keywordCategory", article.keywordCategory());
        view.put("content", content == null ? "" : content);
        view.put("available", content != null && !content.isBlank());
        view.put("fetched", fetched);
        view.put("aiSummary", article.aiSummary());
        view.put("aiEnabled", settings.aiConfigured());
        view.put("summaryEnabled", settings.aiSummaryConfigured());
        view.put("translationEnabled", settings.aiTranslationConfigured());
        return view;
    }

    private Object pageNewsAdmin(PluginRequest request) {
        NewsFeedService.PageResult<NewsArticle> result = feed.pageNews(
                pageParam(request), sizeParam(request, PAGE_FALLBACK, 100),
                request.query("sourceId"), request.query("category"), request.query("keyword"));
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("records", result.records().stream().map(McNewsApi::articleView).toList());
        view.put("total", result.total());
        view.put("ignored", feed.tombstoneCount());
        view.put("seen", feed.seenCount());
        view.put("pending", feed.pendingCount());
        return view;
    }

    private Object clearNews(JsonBody body) {
        boolean clearCache = body.boolOr("clearCache", false);
        boolean pushOnNextPoll = clearCache && body.boolOr("pushOnNextPoll", false);
        NewsFeedService.ClearResult result = feed.clearArticles(clearCache, pushOnNextPoll);
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("cleared", result.cleared());
        view.put("cacheCleared", result.cacheCleared());
        view.put("pushOnNextPoll", result.pushOnNextPoll());
        return view;
    }

    /**
     * 手动推送单条动态。请求体：id 必填；targetIds 可选（缺省或空数组＝全部可用目标）。
     */
    private Object pushNews(JsonBody body) {
        List<String> targetIds = body.has("targetIds") ? body.stringList("targetIds") : List.of();
        NewsPipeline.PushOutcome outcome = pipeline.pushArticle(body.text("id"), targetIds);
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("ok", outcome.okCount() > 0);
        view.put("alreadyPushed", outcome.alreadyPushed());
        view.put("wasIgnored", outcome.wasIgnored());
        view.put("okCount", outcome.okCount());
        view.put("total", outcome.total());
        List<Map<String, Object>> results = new ArrayList<>();
        for (NewsPushLog.TargetResult result : outcome.results()) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("targetId", result.targetId());
            entry.put("targetName", result.targetName());
            entry.put("targetType", result.targetType());
            entry.put("ok", result.ok());
            entry.put("error", result.error());
            results.add(entry);
        }
        view.put("results", results);
        return view;
    }

    /** 手动推送的可选目标：与轮询同一套端点去重规则，被合并的次要目标数一并回传供前端提示。 */
    private Object pushTargetOptions() {
        Map<String, Object> view = new LinkedHashMap<>();
        List<Map<String, Object>> items = new ArrayList<>();
        List<NewsTarget> globalEnabled = targets.listGlobalEnabled();
        List<NewsTarget> userEnabled = targets.listAllEnabled().stream()
                .filter(target -> target.ownerUserId() != null).toList();
        for (NewsPipeline.EndpointGroup group : NewsPipeline.endpointGroups(globalEnabled, userEnabled)) {
            NewsTarget target = group.primary();
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", target.id());
            item.put("name", target.name());
            item.put("type", target.type());
            item.put("owner", target.global() ? "global" : "user");
            item.put("endpointLabel", target.webhookUrl());
            item.put("mergedCount", group.memberIds().size() - 1);
            items.add(item);
        }
        view.put("targets", items);
        return view;
    }

    private Object pageLogs(PluginRequest request) {
        NewsFeedService.PageResult<NewsPushLog> result = feed.pageLogs(
                pageParam(request), sizeParam(request, PAGE_FALLBACK, 100));
        return pageView(result.records().stream().map(McNewsApi::logView).toList(), result.total());
    }

    private Object triggerPoll(boolean push) {
        if (pipeline.polling()) {
            throw new IllegalStateException("已有一次轮询正在进行，请稍后再试");
        }
        manualPollExecutor.execute(() -> {
            try {
                pipeline.pollOnce("manual", push);
            }
            catch (RuntimeException ignored) {
                // 竞态下被并发轮询拒绝属正常，忽略；其余失败已由 pipeline 记录状态
            }
        });
        return Map.of("started", true);
    }

    private Object pollStatus() {
        Map<String, Object> view = new LinkedHashMap<>();
        long last = settings.lastPollAt();
        boolean enabled = settings.enabled();
        long next;
        if (!enabled) {
            next = 0;
        }
        else if (last <= 0) {
            // 从未轮询过：启用后首个检查点（1 分钟内）即触发
            next = System.currentTimeMillis();
        }
        else {
            next = last + settings.pollIntervalMinutes() * 60_000L;
        }
        long remainSeconds = enabled && next > 0 ? Math.max(0, (next - System.currentTimeMillis()) / 1000) : -1;
        view.put("lastPollAt", last);
        view.put("lastPollAtLabel", label(last));
        view.put("lastPollSummary", settings.lastPollSummary());
        view.put("polling", pipeline.polling());
        view.put("prefetching", pipeline.prefetching());
        String phase = pipeline.phase();
        view.put("phase", phase);
        view.put("phaseLabel", switch (phase) {
            case "discovering" -> "抓取新闻列表";
            case "fetching" -> "抓取正文";
            case "pushing" -> "推送";
            default -> "";
        });
        view.put("enabled", enabled);
        view.put("pollIntervalMinutes", settings.pollIntervalMinutes());
        view.put("nextPollAt", next);
        view.put("nextPollAtLabel", enabled && next > 0 ? label(next) : "");
        view.put("nextPollInSeconds", remainSeconds);
        return view;
    }

    private Object templateVariables() {
        List<Map<String, Object>> variables = new ArrayList<>();
        for (NewsTemplateService.Variable variable : NewsTemplateService.VARIABLES) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("name", variable.name());
            entry.put("description", variable.description());
            variables.add(entry);
        }
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("variables", variables);
        view.put("defaultTemplate", McNewsSettings.DEFAULT_MESSAGE_TEMPLATE);
        view.put("defaultAiPrompt", McNewsSettings.DEFAULT_AI_SYSTEM_PROMPT);
        view.put("preview", templates.preview(currentTemplate()));
        return view;
    }

    private Object overview() {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("sources", sources.list().size());
        view.put("enabledSources", sources.listEnabled().size());
        view.put("targets", store.count(McNewsStore.COL_TARGETS));
        view.put("enabledTargets", targets.listAllEnabled().size());
        view.put("cached", feed.cachedCount());
        view.put("pending", feed.pendingCount());
        view.put("seen", feed.seenCount());
        view.put("ignored", feed.tombstoneCount());
        view.put("logs", store.count(McNewsStore.COL_LOGS));
        view.put("inbox", localSink.count());
        view.put("localWebhookUrl", localWebhookUrl);
        view.put("poll", pollStatus());
        NewsFeedService.PageResult<NewsPushLog> recent = feed.pageLogs(1, 5);
        view.put("recentLogs", recent.records().stream().map(McNewsApi::logView).toList());
        return view;
    }

    // ---------- 用户端 ----------

    private Object myWebhooks(AuthUser user) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("webhooks", targets.listByOwner(user.id).stream().map(McNewsApi::targetView).toList());
        view.put("maxWebhooks", NewsTargetService.MAX_USER_TARGETS);
        return view;
    }

    // ---------- 视图组装 ----------

    private static Map<String, Object> pageView(List<Map<String, Object>> records) {
        return pageView(records, records.size());
    }

    private static Map<String, Object> pageView(List<Map<String, Object>> records, long total) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("records", records);
        view.put("total", total);
        return view;
    }

    private static Map<String, Object> sourceView(NewsSource source) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", source.id());
        view.put("name", source.name());
        view.put("type", source.type());
        view.put("url", source.url());
        view.put("keywords", source.keywords());
        view.put("enabled", source.enabled());
        view.put("builtin", source.builtin());
        view.put("createdAtLabel", label(source.createdAt()));
        return view;
    }

    private static Map<String, Object> targetView(NewsTarget target) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", target.id());
        view.put("name", target.name());
        view.put("type", target.type());
        view.put("enabled", target.enabled());
        view.put("ownerUserId", target.ownerUserId());
        view.put("webhookUrl", target.webhookUrl());
        view.put("localTest", NewsTargetService.LOCAL_TEST_ID.equals(target.id()));
        List<Map<String, Object>> headers = new ArrayList<>();
        for (NewsTarget.WebhookHeader header : target.headers()) {
            headers.add(Map.of("key", header.key(), "value", header.value()));
        }
        view.put("headers", headers);
        view.put("markdown", target.markdown());
        return view;
    }

    private static Map<String, Object> articleView(NewsArticle article) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", article.id());
        view.put("sourceId", article.sourceId());
        view.put("sourceName", article.sourceName());
        view.put("title", article.title());
        view.put("summary", article.summary());
        view.put("aiSummary", article.aiSummary());
        view.put("category", article.category());
        view.put("keywordCategory", article.keywordCategory());
        view.put("autoPush", article.autoPush());
        view.put("url", article.url());
        view.put("imageUrl", article.imageUrl());
        view.put("publishedAt", article.publishedAt());
        view.put("publishedAtLabel", label(article.publishedAt()));
        view.put("discoveredAt", article.discoveredAt());
        view.put("discoveredAtLabel", label(article.discoveredAt()));
        view.put("pushedAt", article.pushedAt());
        view.put("pushedAtLabel", label(article.pushedAt()));
        view.put("pushState", article.pushState());
        return view;
    }

    private static Map<String, Object> logView(NewsPushLog log) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", log.id());
        view.put("mode", log.mode());
        view.put("title", log.title());
        view.put("url", log.url());
        view.put("sourceName", log.sourceName());
        view.put("total", log.total());
        view.put("okCount", log.okCount());
        view.put("createdAt", log.createdAt());
        view.put("createdAtLabel", label(log.createdAt()));
        List<Map<String, Object>> results = new ArrayList<>();
        for (NewsPushLog.TargetResult result : log.results()) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("targetId", result.targetId());
            entry.put("targetName", result.targetName());
            entry.put("targetType", result.targetType());
            entry.put("ok", result.ok());
            entry.put("error", result.error());
            results.add(entry);
        }
        view.put("results", results);
        return view;
    }

    private static Map<String, Object> testView(NewsPushLog.TargetResult result) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("ok", result.ok());
        view.put("error", result.error());
        return view;
    }

    private String currentTemplate() {
        String raw = settings.rawMessageTemplate();
        return raw.isBlank() ? McNewsSettings.DEFAULT_MESSAGE_TEMPLATE : raw;
    }

    private static String label(long epochMillis) {
        if (epochMillis <= 0) {
            return "";
        }
        return DATE_TIME.format(Instant.ofEpochMilli(epochMillis));
    }

    private static AuthUser requireUser(PluginRequest request) {
        AuthUser user = request.user();
        if (user == null) {
            throw Web.unauthorized("请先登录");
        }
        return user;
    }

    private static String id(PluginRequest request, JsonBody body) {
        String id = request.query("id");
        if (id == null || id.isBlank()) {
            id = body.textOpt("id");
        }
        return required(id, "id");
    }

    private static String required(String value, String name) {
        if (value == null || value.isBlank()) {
            throw Web.badRequest("缺少参数：" + name);
        }
        return value.trim();
    }

    private static int pageParam(PluginRequest request) {
        return intQuery(request, "page", 1, 1, 100000);
    }

    private static int sizeParam(PluginRequest request, int fallback, int max) {
        return intQuery(request, "size", fallback, 1, max);
    }

    private static int intQuery(PluginRequest request, String name, int fallback, int min, int max) {
        String raw = request.query(name);
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            int value = Integer.parseInt(raw.trim());
            return Math.max(min, Math.min(max, value));
        }
        catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** 把业务参数错误映射成 400，其余异常继续冒泡给宿主（500）。 */
    private static Object guard(Supplier<Object> action) {
        try {
            return action.get();
        }
        catch (IllegalArgumentException | IllegalStateException e) {
            String message = e.getMessage();
            throw Web.badRequest(message == null || message.isBlank() ? "请求参数不合法" : message);
        }
    }
}
