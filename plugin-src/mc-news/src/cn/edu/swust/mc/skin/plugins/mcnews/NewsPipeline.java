package cn.edu.swust.mc.skin.plugins.mcnews;

import java.util.function.Consumer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 轮询编排：抓取全部启用源 → 与去重记忆（标题 / 链接指纹）对比 → 新条目经 AI 整合、模板渲染后推送到
 * 全局 Webhook 与用户个人 Webhook → 回写展示缓存、去重记忆与推送日志。
 *
 * <p>去重规则：候选条目的原始 id、规范化标题、规范化链接任一命中历史记录即视为同一篇，不再推送。
 * 但「见过」不等于「推过」：推送失败、或推送时没有任何可用目标的条目会记入未送达队列
 * （{@code pending}），后续轮询继续补推，直到至少一个目标送达成功。
 */
public final class NewsPipeline {
    /** 单轮最多补推的未送达条目数：目标长时间不可用时，避免一次补推把整轮轮询拖住。 */
    private static final int MAX_RETRY_PER_POLL = 20;

    private final McNewsStore store;
    private final McNewsSettings settings;
    private final NewsSourceService sources;
    private final NewsTargetService targets;
    private final NewsFetchService fetch;
    private final NewsTemplateService templates;
    private final NewsAiSummarizer ai;
    private final NewsTranslationService translation;
    private final NewsPushService push;
    private final NewsCacheStore cache;
    private final ExecutorService contentExecutor;
    private final Consumer<NewsArticle> onNewArticle;

    private final AtomicBoolean polling = new AtomicBoolean(false);
    private final AtomicReference<String> phase = new AtomicReference<>("idle");
    private final Set<String> contentFetching = ConcurrentHashMap.newKeySet();
    private final Set<String> aiSummaryFetching = ConcurrentHashMap.newKeySet();

    public NewsPipeline(McNewsStore store, McNewsSettings settings, NewsSourceService sources,
                        NewsTargetService targets, NewsFetchService fetch, NewsTemplateService templates,
                        NewsAiSummarizer ai, NewsTranslationService translation, NewsPushService push,
                        ExecutorService contentExecutor, Consumer<NewsArticle> onNewArticle) {
        this.store = store;
        this.settings = settings;
        this.sources = sources;
        this.targets = targets;
        this.fetch = fetch;
        this.templates = templates;
        this.ai = ai;
        this.translation = translation;
        this.push = push;
        this.cache = new NewsCacheStore(store);
        this.contentExecutor = contentExecutor;
        this.onNewArticle = onNewArticle == null ? article -> { } : onNewArticle;
    }

    public boolean polling() {
        return polling.get();
    }

    /** 当前轮询阶段：idle / discovering / fetching / pushing。 */
    public String phase() {
        return phase.get();
    }

    /** 是否还有后台正文预抓或 AI 摘要补全任务在跑（不阻塞轮询返回）。 */
    public boolean prefetching() {
        return !contentFetching.isEmpty() || !aiSummaryFetching.isEmpty();
    }

    /** 用最新缓存新闻（无则用示例数据）向指定目标发送测试推送，并记录 test 日志。 */
    public NewsPushLog.TargetResult testTarget(NewsTarget target) {
        NewsArticle sample = latestOrSample();
        String content = templates.render(settings.messageTemplate(), sample);
        NewsPushLog.TargetResult result = push.sendToTarget(target, content,
                push.webhookPayload("mc.news.test", sample, content));
        recordTestLog(sample, result);
        return result;
    }

    private NewsArticle latestOrSample() {
        List<NewsArticle> cached = cache.read().items();
        if (!cached.isEmpty()) {
            return cached.get(0);
        }
        return new NewsArticle("sample", "mcnet-news", "Minecraft 官网新闻",
                "Minecraft Java 版测试新闻",
                "A Minecraft Java Release",
                "这是一条测试推送：当前缓存还没有新闻，使用示例数据展示模板效果。",
                "",
                "News", "https://www.minecraft.net/zh-hans/article", "", 0,
                System.currentTimeMillis(), 0, NewsArticle.STATE_PENDING, "", true);
    }

    private void recordTestLog(NewsArticle sample, NewsPushLog.TargetResult result) {
        saveLog(new NewsPushLog(logId(System.currentTimeMillis()), System.currentTimeMillis(), "test",
                sample.id(), sample.title(), sample.url(), sample.sourceName(), 1, result.ok() ? 1 : 0,
                List.of(result)));
    }

    /** 管理端手动重新生成 AI 摘要，不受轮询配额限制。 */
    public String regenerateAiSummary(String id) {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("新闻 ID 不能为空");
        }
        NewsArticle item = null;
        for (NewsArticle candidate : cache.read().items()) {
            if (id.equals(candidate.id())) {
                item = candidate;
                break;
            }
        }
        if (item == null) {
            throw new IllegalArgumentException("该新闻不在动态缓存中，可能已被删除");
        }
        if (!settings.aiConfigured()) {
            throw new IllegalStateException("请先在推送设置中启用并配置 AI 能力");
        }
        if (!settings.aiSummaryEnabled()) {
            throw new IllegalStateException("摘要能力已关闭，请先在 AI 能力中启用");
        }
        String content = item.content();
        if (content == null || content.isBlank()) {
            content = fetchContent(item);
            if (!content.isBlank()) {
                cache.updateContent(id, content);
            }
        }
        String summary = ai.summarize(item, content, "manual").orElse("");
        if (summary.isBlank()) {
            throw new IllegalStateException("AI 未返回摘要，请检查接口地址、Key、模型或稍后重试");
        }
        cache.updateAiSummary(id, summary);
        return summary;
    }

    /** 推送到全部可用目标。 */
    public PushOutcome pushArticle(String id) {
        return pushArticle(id, List.of());
    }

    /**
     * 手动推送单条动态（管理端「新闻动态 → 推送」）：复用轮询同一套消息模板与推送目标
     * （同样按端点去重，同一接收端不会收到两条），推送日志的 mode 记为 {@code push}。
     *
     * <p>{@code targetIds} 为空表示推送到全部可用目标；非空时只推送到勾选的目标。
     * 勾选按端点内部成员判定：同一端点被合并掉的次要目标 id 也认。
     */
    public PushOutcome pushArticle(String id, List<String> targetIds) {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("新闻 ID 不能为空");
        }
        NewsCacheStore.Snapshot snapshot = cache.read();
        NewsArticle item = null;
        for (NewsArticle candidate : snapshot.items()) {
            if (id.equals(candidate.id())) {
                item = candidate;
                break;
            }
        }
        if (item == null) {
            throw new IllegalArgumentException("该新闻不在动态缓存中，可能已被删除");
        }
        // 已删除/忽略只约束自动推送；手动推送是管理员显式操作，仅提示，不阻止。
        boolean wasIgnored = !Collections.disjoint(NewsFingerprint.keysOf(item), snapshot.ignoredKeys());
        List<EndpointGroup> available = endpointGroups(targets.listGlobalEnabled(),
                targets.listAllEnabled().stream().filter(target -> target.ownerUserId() != null).toList());
        boolean allTargets = targetIds == null || targetIds.isEmpty();
        Set<String> selectedIds = allTargets ? Set.of() : new HashSet<>(targetIds);
        List<NewsTarget> deliveryTargets = new ArrayList<>();
        for (EndpointGroup group : available) {
            if (allTargets || group.selectedBy(selectedIds)) {
                deliveryTargets.add(group.primary());
            }
        }
        if (deliveryTargets.isEmpty()) {
            throw new IllegalStateException(allTargets
                    ? "没有可用的推送目标，请先在「推送目标」中启用一个 Webhook"
                    : "所选推送目标都已停用或不存在，请重新选择");
        }
        boolean alreadyPushed = NewsArticle.STATE_PUSHED.equals(item.pushState());

        // 手动推送历史条目时缓存里可能还没有正文：先补抓一次，AI 摘要为空时直接使用正文原文。
        NewsArticle current = item;
        if (item.content() == null || item.content().isBlank()) {
            String articleContent = fetchContent(item);
            if (!articleContent.isBlank()) {
                current = withContent(item, articleContent, item.aiSummary());
            }
        }
        String content = templates.render(settings.messageTemplate(), current);
        Map<String, Object> payload = push.webhookPayload("mc.news.new", current, content);
        List<NewsPushLog.TargetResult> results = new ArrayList<>();
        for (NewsTarget target : deliveryTargets) {
            results.add(push.sendToTarget(target, content, payload));
        }
        int okCount = (int) results.stream().filter(NewsPushLog.TargetResult::ok).count();
        // 手动推送同样触发平台机器人通知（回调内部会检查设置与平台通知能力开关）。
        try {
            onNewArticle.accept(current);
        }
        catch (RuntimeException ignored) {
        }
        long pushedAt = System.currentTimeMillis();
        saveLog(new NewsPushLog(logId(pushedAt), pushedAt, "push", item.id(), item.title(), item.url(),
                item.sourceName(), results.size(), okCount, results));
        List<String> pending = new ArrayList<>(snapshot.pending());
        pending = okCount > 0 ? dropPending(pending, item) : addPending(pending, item);
        List<NewsArticle> currentItems = current == item ? snapshot.items() : replaceItem(snapshot.items(), current);
        cache.writePoll(withState(currentItems, item.id(),
                okCount > 0 ? NewsArticle.STATE_PUSHED : NewsArticle.STATE_FAILED, pushedAt),
                snapshot.seen(), pending);
        return new PushOutcome(item.id(), okCount, results.size(), results, alreadyPushed, wasIgnored);
    }

    /** 触发一次轮询（默认推送）；已有轮询进行中时抛出业务错误（手动触发场景提示重复）。 */
    public PollOutcome pollOnce(String mode) {
        return pollOnce(mode, true);
    }

    /**
     * 触发一次轮询；{@code pushEnabled=false} 时本轮只回填列表与重建去重记录，不发送任何推送。
     */
    public PollOutcome pollOnce(String mode, boolean pushEnabled) {
        if (!polling.compareAndSet(false, true)) {
            throw new IllegalStateException("已有一次轮询正在进行，请稍后再试");
        }
        phase.set("discovering");
        try {
            return doPoll(mode, pushEnabled);
        }
        finally {
            phase.set("idle");
            polling.set(false);
        }
    }

    private PollOutcome doPoll(String mode, boolean pushEnabled) {
        long startedAt = System.currentTimeMillis();
        List<NewsSource> enabledSources = sources.listEnabled();
        if (enabledSources.isEmpty()) {
            settings.recordPoll(startedAt, "没有启用的新闻源");
            return new PollOutcome(0, 0, 0);
        }

        NewsCacheStore.Snapshot snapshot = cache.read();
        List<NewsArticle> cached = new ArrayList<>(snapshot.items());
        List<String> seen = new ArrayList<>(snapshot.seen());
        Set<String> known = snapshot.knownKeys();
        // 展示列表内的条目一并计入已知：升级前的历史缓存没有记进去重记忆，不能误判为新内容重推
        for (NewsArticle item : cached) {
            known.addAll(NewsFingerprint.keysOf(item));
        }
        Set<String> ignored = snapshot.ignoredKeys();
        boolean firstRun = snapshot.fresh() && cached.isEmpty();
        // 清空轮询缓存时选择「下一次轮询不推送」留下的标记：只重建基线，与 pushOnFirstPoll 设置无关
        boolean baselineOnly = snapshot.baselineOnly() && cached.isEmpty();
        // 未送达队列：推送失败、或推送时没有可用目标的条目，本轮继续补推
        Set<String> undelivered = snapshot.pendingKeys();
        List<String> pending = new ArrayList<>(snapshot.pending());

        List<NewsArticle> newItems = new ArrayList<>();
        List<NewsArticle> candidates = new ArrayList<>();
        Set<String> candidateKeys = new HashSet<>();
        List<NewsArticle> repeats = new ArrayList<>();
        List<NewsArticle> retries = new ArrayList<>();
        Set<String> retryIds = new HashSet<>();
        Set<String> registeredIds = NewsFingerprint.entryIds(seen);
        int[] fetched = {0};
        int[] ignoredCount = {0};
        int[] deferredCount = {0};
        int crawlLimit = settings.pollCrawlLimit();
        List<String> failures = new ArrayList<>();
        final List<String> pendingAtDiscovery = pending;
        String earlyState = pushEnabled && !baselineOnly && !(firstRun && !settings.pushOnFirstPoll())
                ? NewsArticle.STATE_PENDING : NewsArticle.STATE_SKIPPED;

        /**
         * 每个源返回后立即去重并写入展示列表：慢源不再阻塞快源的标题展示。
         * 去重记忆只登记本轮真正接收的新条目和重复条目；超出「每轮爬取条数」的条目
         * 不登记去重记忆，留给下一轮继续处理。
         */
        class Discovery {
            void accept(List<NewsArticle> items) {
                fetched[0] += items.size();
                Set<String> registerIds = new HashSet<>();
                Set<String> deferredKeys = new HashSet<>();
                for (NewsArticle item : items) {
                    Set<String> keys = NewsFingerprint.keysOf(item);
                    if (!Collections.disjoint(keys, ignored)) {
                        ignoredCount[0]++;
                        // 已删除只表示「不再推送」：仍加入回填列表，让首页继续正常更新。
                        repeats.add(item);
                        known.addAll(keys);
                        continue;
                    }
                    if (Collections.disjoint(keys, known)) {
                        if (!Collections.disjoint(keys, deferredKeys)) {
                            continue;
                        }
                        if (Collections.disjoint(keys, candidateKeys)) {
                            candidates.add(item);
                            candidateKeys.addAll(keys);
                        }
                        if (newItems.size() < crawlLimit) {
                            newItems.add(item);
                            registerIds.add(item.id());
                            known.addAll(keys);
                        }
                        else {
                            // 暂不登记去重记忆；最后统一按时间选出最新 N 条后，再登记最终结果。
                            deferredCount[0]++;
                            deferredKeys.addAll(keys);
                        }
                        continue;
                    }
                    repeats.add(item);
                    registerIds.add(item.id());
                    // 见过、但没送达成功：本轮补推（同一批内按 id 折叠一次）。
                    // 未送达队列中的条目视为管理员明确要求补投，即使当前规则是仅爬取也允许重试。
                    if (item.id() != null && !item.id().isBlank()
                            && !Collections.disjoint(keys, undelivered) && retryIds.add(item.id())) {
                        retries.add(item);
                    }
                    // 同一批候选内的重复（多语言前缀、多源同 feed）也一并折叠
                    known.addAll(keys);
                }
                // 去重记忆独立于展示缓存：只登记本轮接收/重复的条目，延后的条目下一轮再登记。
                for (NewsArticle item : items) {
                    if (item.id() == null || item.id().isBlank() || !registerIds.contains(item.id())
                            || !registeredIds.add(item.id())) {
                        continue;
                    }
                    if (Collections.disjoint(NewsFingerprint.keysOf(item), ignored)) {
                        seen.add(NewsFingerprint.entry(item));
                    }
                }
                // 多源完成顺序不固定，展示列表按发布时间重新排一次。
                newItems.sort((a, b) -> Long.compare(effectiveTime(b), effectiveTime(a)));
                if (!newItems.isEmpty()) {
                    cache.writePoll(mergeDisplay(annotateNewForDisplay(newItems, earlyState), cached,
                            backfill(repeats, cached, ignored), settings.cacheSize()), seen, pendingAtDiscovery);
                }
                settings.recordPoll(startedAt, summary("源返回 " + fetched[0] + " 条",
                        "本轮暂取 " + newItems.size() + " 条", limitSegment(crawlLimit), "正在等待其他新闻源",
                        countSegment(deferredCount[0], "超出本轮上限"),
                        countSegment(repeats.size(), "跳过重复"), countSegment(ignoredCount[0], "忽略"),
                        failureSegment(failures)));
            }
        }
        Discovery discovery = new Discovery();

        if (contentExecutor == null) {
            for (NewsSource source : enabledSources) {
                try {
                    discovery.accept(fetch.fetch(source));
                }
                catch (RuntimeException e) {
                    failures.add(source.name() + "：" + e.getMessage());
                }
            }
        }
        else {
            // 多个新闻源并发抓取，并按完成顺序处理：哪个源先返回就先展示哪个源的结果。
            ExecutorCompletionService<List<NewsArticle>> completion =
                    new ExecutorCompletionService<>(contentExecutor);
            Map<Future<List<NewsArticle>>, NewsSource> sourceByFuture = new IdentityHashMap<>();
            for (NewsSource source : enabledSources) {
                Future<List<NewsArticle>> future = completion.submit(() -> fetch.fetch(source));
                sourceByFuture.put(future, source);
            }
            for (int i = 0; i < enabledSources.size(); i++) {
                Future<List<NewsArticle>> future;
                try {
                    future = completion.take();
                }
                catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    failures.add("新闻源抓取被中断");
                    break;
                }
                NewsSource source = sourceByFuture.get(future);
                try {
                    discovery.accept(future.get());
                }
                catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    failures.add(source.name() + "：请求被中断");
                    break;
                }
                catch (ExecutionException e) {
                    Throwable cause = e.getCause();
                    failures.add(source.name() + "：" + (cause == null || cause.getMessage() == null
                            ? "抓取失败" : cause.getMessage()));
                }
            }
        }

        // 所有源返回后统一按发布时间排序，只保留最新 N 条；此前按源到达顺序暂存的条目在这里纠正。
        candidates.sort((a, b) -> Long.compare(effectiveTime(b), effectiveTime(a)));
        List<NewsArticle> selected = candidates.size() > crawlLimit
                ? new ArrayList<>(candidates.subList(0, crawlLimit))
                : candidates;
        Set<String> selectedIds = new HashSet<>();
        for (NewsArticle item : selected) {
            selectedIds.add(item.id());
        }
        for (NewsArticle item : new ArrayList<>(newItems)) {
            if (item.id() == null || selectedIds.contains(item.id())) {
                continue;
            }
            seen.removeIf(entry -> !Collections.disjoint(
                    NewsFingerprint.keysOfEntry(entry), NewsFingerprint.keysOf(item)));
            registeredIds.remove(item.id());
        }
        for (NewsArticle item : selected) {
            if (item.id() != null && !item.id().isBlank() && registeredIds.add(item.id())) {
                seen.add(NewsFingerprint.entry(item));
            }
        }
        newItems.clear();
        newItems.addAll(selected);
        deferredCount[0] = Math.max(0, candidates.size() - selected.size());

        List<NewsArticle> backfill = backfill(repeats, cached, ignored);
        if (newItems.isEmpty() && retries.isEmpty()) {
            cache.writePoll(mergeDisplay(List.of(), cached, backfill, settings.cacheSize()), seen, pending);
            prefetchContent(settings.pollCrawlLimit(), mode, cached, backfill);
            settings.recordPoll(startedAt, summary("源返回 " + fetched[0] + " 条", "无新内容", limitSegment(crawlLimit),
                    countSegment(repeats.size(), "跳过重复"), countSegment(ignoredCount[0], "忽略"),
                    failureSegment(failures)));
            return new PollOutcome(0, 0, fetched[0]);
        }

        long crawlOnlyCount = newItems.stream().filter(item -> !item.autoPush()).count();
        if (!pushEnabled) {
            // 手动轮询关闭推送：新条目只回填列表 + 登记去重记忆，一条都不发送；正文后台异步补齐。
            List<NewsArticle> kept = annotateNewForDisplay(newItems, NewsArticle.STATE_SKIPPED);
            List<NewsArticle> display = mergeDisplay(kept, cached, backfill, settings.cacheSize());
            cache.writePollBaseline(display, seen, pending);
            prefetchContent(settings.pollCrawlLimit(), mode, display);
            settings.recordPoll(startedAt, summary("源返回 " + fetched[0] + " 条",
                    "本轮取 " + newItems.size() + " 条", countSegment(deferredCount[0], "超出本轮上限"), "未推送（本次已关闭推送）", limitSegment(crawlLimit),
                    countSegment((int) crawlOnlyCount, "仅爬取"),
                    countSegment(repeats.size(), "跳过重复"), countSegment(ignoredCount[0], "忽略"),
                    failureSegment(failures)));
            return new PollOutcome(newItems.size(), 0, fetched[0]);
        }
        if (baselineOnly || (firstRun && !settings.pushOnFirstPoll())) {
            // 只建立基线（展示缓存 + 去重记忆）：首次运行避免装好即轰炸；正文后台异步补齐。
            List<NewsArticle> baseline = annotateNewForDisplay(newItems, NewsArticle.STATE_SKIPPED);
            if (baselineOnly) {
                cache.writePollBaseline(baseline, seen, pending);
            }
            else {
                cache.writePoll(baseline, seen, pending);
            }
            prefetchContent(settings.pollCrawlLimit(), mode, baseline, cached, backfill);
            settings.recordPoll(startedAt, summary(
                    (baselineOnly ? "清空缓存后仅重建基线 " : "首次运行仅建立基线 ") + newItems.size()
                            + " 条（未推送）",
                    countSegment((int) crawlOnlyCount, "仅爬取"), limitSegment(crawlLimit),
                    failureSegment(failures)));
            return new PollOutcome(newItems.size(), 0, fetched[0]);
        }

        // 先补推此前未送达的旧条目（单轮限量），再按时间正序推送本轮新内容。
        // 新条目中仅爬取规则命中的条目不进入自动推送队列，但仍保留在展示列表；
        // 未送达队列里的条目属于明确补推，不再按 autoPush 过滤。
        List<NewsArticle> retryCandidates = new ArrayList<>(retries);
        List<NewsArticle> retryQueue = retryCandidates.size() > MAX_RETRY_PER_POLL
                ? new ArrayList<>(retryCandidates.subList(0, MAX_RETRY_PER_POLL))
                : new ArrayList<>(retryCandidates);
        Collections.reverse(retryQueue);
        Set<String> queueRetryIds = new HashSet<>();
        for (NewsArticle item : retryQueue) {
            queueRetryIds.add(item.id());
        }
        List<NewsArticle> queue = new ArrayList<>(retryQueue);
        List<NewsArticle> oldestFirst = new ArrayList<>(newItems.stream().filter(NewsArticle::autoPush).toList());
        Collections.reverse(oldestFirst);
        queue.addAll(oldestFirst);
        for (NewsArticle item : newItems) {
            if (!item.autoPush()) {
                pending = dropPending(pending, item);
            }
        }

        List<NewsTarget> globalTargets = targets.listGlobalEnabled();
        List<NewsTarget> userWebhooks = targets.listAllEnabled().stream()
                .filter(target -> target.ownerUserId() != null).toList();
        // 同一篇新闻一轮只往「同一个端点」投一次
        List<NewsTarget> deliveryTargets = distinctEndpoints(globalTargets, userWebhooks);
        int duplicateTargets = globalTargets.size() + userWebhooks.size() - deliveryTargets.size();
        int aiQuota = settings.pollCrawlLimit();

        // 先把本轮新条目标题落库，正文随后异步抓取：用户无需等正文即可在列表看到新内容。
        List<NewsArticle> display = mergeDisplay(
                annotateNewForDisplay(newItems, NewsArticle.STATE_PENDING),
                cached, backfill, settings.cacheSize());
        cache.writePoll(display, seen, pending);
        settings.recordPoll(startedAt, summary("源返回 " + fetched[0] + " 条",
                "本轮取 " + newItems.size() + " 条", countSegment(deferredCount[0], "超出本轮上限"), "正在抓取正文并推送", limitSegment(crawlLimit),
                countSegment((int) crawlOnlyCount, "仅爬取"),
                countSegment(repeats.size(), "跳过重复"), countSegment(ignoredCount[0], "忽略"),
                failureSegment(failures)));

        // 正文抓取并发执行：单条最多 20 秒超时，串行会把一轮轮询拖到几分钟。
        phase.set("fetching");
        Map<String, Future<String>> contentFutures = new LinkedHashMap<>();
        for (NewsArticle item : queue) {
            if (item.id() == null || item.id().isBlank()) {
                continue;
            }
            try {
                contentFutures.put(item.id(), contentExecutor == null
                        ? java.util.concurrent.CompletableFuture.completedFuture(fetchContent(item))
                        : contentExecutor.submit(() -> fetchContent(item)));
            }
            catch (RuntimeException e) {
                // 线程池不可用时退回同步抓取，至少不丢正文。
                contentFutures.put(item.id(),
                        java.util.concurrent.CompletableFuture.completedFuture(fetchContent(item)));
            }
        }

        phase.set("pushing");
        int pushCount = 0;
        int pushOk = 0;
        int retryOk = 0;
        for (NewsArticle item : queue) {
            // 推送前复查忽略名单：轮询途中被手动删除的条目不推送（只删一次即彻底生效）
            if (!Collections.disjoint(NewsFingerprint.keysOf(item), cache.ignoredKeys())) {
                continue;
            }
            // 补推的条目此前已进过列表：成功后只刷新状态，不再把它顶到列表最前面
            boolean retry = queueRetryIds.contains(item.id());
            // 正文已由并发任务抓取；AI 可用时交给它提炼，不可用时正文原文直接作为推送正文。
            String articleContent = awaitContent(contentFutures.get(item.id()));
            if (settings.aiTranslationConfigured() && !articleContent.isBlank()) {
                // 爬到正文就异步启动翻译，用户打开正文页时通常已有部分译文。
                translation.prefetch(item.id(), articleContent);
            }
            String aiSummary = "";
            if (settings.aiSummaryConfigured() && aiQuota > 0) {
                aiQuota--;
                aiSummary = ai.summarize(item, articleContent, mode).orElse("");
            }
            NewsArticle enriched = withContent(item, articleContent, aiSummary);
            String content = templates.render(settings.messageTemplate(), enriched);
            // 载荷按条目生成一次：同一篇投给多个目标时内容完全一致，接收端可据此判重
            Map<String, Object> payload = push.webhookPayload("mc.news.new", enriched, content);
            List<NewsPushLog.TargetResult> results = new ArrayList<>();
            for (NewsTarget target : deliveryTargets) {
                results.add(push.sendToTarget(target, content, payload));
            }
            if (!retry) {
                try {
                    onNewArticle.accept(enriched);
                }
                catch (RuntimeException callbackError) {
                }
            }
            int okCount = (int) results.stream().filter(NewsPushLog.TargetResult::ok).count();
            String state = results.isEmpty() ? NewsArticle.STATE_SKIPPED
                    : (okCount > 0 ? NewsArticle.STATE_PUSHED : NewsArticle.STATE_FAILED);
            saveLog(new NewsPushLog(logId(startedAt), System.currentTimeMillis(), mode,
                    item.id(), item.title(), item.url(), item.sourceName(), results.size(), okCount, results));
            pushCount++;
            long pushedAt = System.currentTimeMillis();
            if (okCount > 0) {
                // 至少一个目标送达成功：移出未送达队列，下轮不再补推
                pending = dropPending(pending, item);
                pushOk++;
                if (retry) {
                    retryOk++;
                }
            }
            else {
                // 推送失败，或当前没有任何可用推送目标：记住「未送达」，下轮继续尝试
                pending = addPending(pending, item);
            }
            // 标题列表已经落库；推送完成后就地更新状态与正文，不改变列表顺序。
            display = withState(replaceItem(display, enriched), item.id(), state, pushedAt);
            cache.writePoll(display, seen, pending);
        }
        // 推送完成后继续后台补齐历史空白正文；新条目此时已经有正文，不会重复抓取。
        prefetchContent(aiQuota, mode, display);
        settings.recordPoll(startedAt, summary("源返回 " + fetched[0] + " 条",
                "本轮取 " + newItems.size() + " 条", countSegment(deferredCount[0], "超出本轮上限"), "推送 " + pushOk + "/" + pushCount, limitSegment(crawlLimit),
                countSegment((int) crawlOnlyCount, "仅爬取"),
                retrySegment(retryOk, retryQueue.size()), countSegment(repeats.size(), "跳过重复"),
                countSegment(ignoredCount[0], "忽略"), duplicateTargetSegment(duplicateTargets),
                failureSegment(failures)));
        return new PollOutcome(newItems.size(), pushOk, fetched[0]);
    }

    /**
     * 目标端点标识：同类型 + 同 Webhook 地址 + 同自定义 Header 才算同一端点。
     * 自定义 Header 不同意味着接收端行为可能不同（如不同的鉴权令牌），仍按两个端点分别投递。
     */
    static String endpointKey(NewsTarget target) {
        StringBuilder key = new StringBuilder(target.type());
        key.append("|url:").append(trimmed(target.webhookUrl()));
        List<String> headers = new ArrayList<>();
        for (NewsTarget.WebhookHeader header : target.headers()) {
            headers.add(trimmed(header.key()).toLowerCase(Locale.ROOT) + "=" + trimmed(header.value()));
        }
        Collections.sort(headers);
        return key.append('|').append(String.join(";", headers)).toString();
    }

    /** 端点相同的目标只保留第一个（全局目标在前、优先），避免同一份载荷重复送达同一接收端。 */
    @SafeVarargs
    static List<NewsTarget> distinctEndpoints(List<NewsTarget>... groups) {
        List<NewsTarget> result = new ArrayList<>();
        for (EndpointGroup group : endpointGroups(groups)) {
            result.add(group.primary());
        }
        return result;
    }

    /** 按端点分组：同端点的目标归为一组，primary 是实际投递目标（全局目标在前、优先）。 */
    @SafeVarargs
    public static List<EndpointGroup> endpointGroups(List<NewsTarget>... groups) {
        Map<String, List<NewsTarget>> grouped = new LinkedHashMap<>();
        for (List<NewsTarget> group : groups) {
            for (NewsTarget target : group) {
                grouped.computeIfAbsent(endpointKey(target), key -> new ArrayList<>()).add(target);
            }
        }
        List<EndpointGroup> result = new ArrayList<>();
        for (List<NewsTarget> sameEndpoint : grouped.values()) {
            List<String> ids = new ArrayList<>();
            for (NewsTarget target : sameEndpoint) {
                ids.add(target.id());
            }
            result.add(new EndpointGroup(sameEndpoint.get(0), List.copyOf(ids)));
        }
        return result;
    }

    private static String trimmed(String value) {
        return value == null ? "" : value.trim();
    }

    /** 展示排序用时间：源提供发布时间优先，官网新闻没有发布时间则用发现时间。 */
    private static long effectiveTime(NewsArticle item) {
        return item.publishedAt() > 0 ? item.publishedAt() : item.discoveredAt();
    }

    /**
     * 回填：源里仍在、但已不在展示列表里的旧条目——清空动态、展示缓存被裁剪后重建列表用。
     * 标记为重复未推，不发送任何推送。
     */
    private static List<NewsArticle> backfill(List<NewsArticle> repeats, List<NewsArticle> cached,
                                              Set<String> ignored) {
        Set<String> displayed = new HashSet<>();
        for (NewsArticle item : cached) {
            displayed.addAll(NewsFingerprint.keysOf(item));
        }
        List<NewsArticle> result = new ArrayList<>();
        for (NewsArticle item : repeats) {
            Set<String> keys = NewsFingerprint.keysOf(item);
            if (Collections.disjoint(keys, displayed)) {
                displayed.addAll(keys);
                String state = !Collections.disjoint(keys, ignored)
                        ? NewsArticle.STATE_IGNORED
                        : item.autoPush() ? NewsArticle.STATE_DEDUPED : NewsArticle.STATE_CRAWL_ONLY;
                result.add(new NewsArticle(item.id(), item.sourceId(), item.sourceName(), item.title(), item.summary(),
                        item.aiSummary(), item.content(), item.category(), item.url(), item.imageUrl(),
                        item.publishedAt(), item.discoveredAt(), 0, state,
                        item.keywordCategory(), item.autoPush()));
            }
        }
        return result;
    }

    /**
     * 合并展示列表：本轮新条目（新→旧）+ 现有缓存 + 回填条目，按 id 与指纹去重后裁到上限。
     */
    static List<NewsArticle> mergeDisplay(List<NewsArticle> head, List<NewsArticle> base,
                                          List<NewsArticle> backfill, int limit) {
        List<NewsArticle> merged = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        Set<String> keys = new HashSet<>();
        for (List<NewsArticle> batch : List.of(head, base, backfill)) {
            for (NewsArticle item : batch) {
                if (item.id() == null || item.id().isBlank() || !ids.add(item.id())) {
                    continue;
                }
                Set<String> itemKeys = NewsFingerprint.keysOf(item);
                if (!Collections.disjoint(itemKeys, keys)) {
                    continue;
                }
                keys.addAll(itemKeys);
                merged.add(item);
            }
        }
        while (merged.size() > limit && !merged.isEmpty()) {
            merged.remove(merged.size() - 1);
        }
        return merged;
    }

    /**
     * 记入未送达队列（按原始 id 去重，超出 {@link NewsCacheStore#MAX_PENDING_ENTRIES} 淘汰最旧）。
     * 条目在源里消失后无法再补推，由容量上限自然淘汰。
     */
    static List<String> addPending(List<String> pending, NewsArticle item) {
        if (item.id() == null || item.id().isBlank() || NewsFingerprint.entryIds(pending).contains(item.id())) {
            return pending;
        }
        List<String> next = new ArrayList<>(pending);
        next.add(NewsFingerprint.entry(item));
        return NewsCacheStore.capPending(next);
    }

    /** 送达成功：把该条目（连同同篇的标题/链接指纹变体）从队列里摘掉。 */
    static List<String> dropPending(List<String> pending, NewsArticle item) {
        Set<String> keys = NewsFingerprint.keysOf(item);
        List<String> next = new ArrayList<>();
        for (String entry : pending) {
            if (Collections.disjoint(NewsFingerprint.keysOfEntry(entry), keys)) {
                next.add(entry);
            }
        }
        return next.size() == pending.size() ? pending : next;
    }

    /** 就地刷新展示列表里某条目的推送状态（补推老条目时用，避免旧条目被顶到列表最前面）。 */
    private static List<NewsArticle> withState(List<NewsArticle> items, String id, String state, long pushedAt) {
        List<NewsArticle> result = new ArrayList<>(items.size());
        for (NewsArticle item : items) {
            if (id != null && id.equals(item.id())) {
                result.add(new NewsArticle(item.id(), item.sourceId(), item.sourceName(), item.title(), item.summary(),
                        item.aiSummary(), item.content(), item.category(), item.url(), item.imageUrl(),
                        item.publishedAt(), item.discoveredAt(), pushedAt, state,
                        item.keywordCategory(), item.autoPush()));
            }
            else {
                result.add(item);
            }
        }
        return result;
    }

    /** 轮询摘要：`·` 分隔的短句片段，零值片段由各 segment 方法自行省略。 */
    private static String summary(String head, String... extras) {
        StringBuilder text = new StringBuilder(head);
        for (String extra : extras) {
            if (extra != null && !extra.isEmpty()) {
                text.append(" · ").append(extra);
            }
        }
        return text.toString();
    }

    private static String countSegment(int count, String label) {
        return count > 0 ? label + " " + count + " 条" : "";
    }

    private static String limitSegment(int limit) {
        return "本轮上限 " + limit + " 条";
    }

    private static String retrySegment(int retried, int planned) {
        return planned > 0 ? "补推 " + retried + "/" + planned : "";
    }

    private static String duplicateTargetSegment(int duplicated) {
        return duplicated > 0 ? "合并重复目标 " + duplicated + " 个" : "";
    }

    private static String failureSegment(List<String> failures) {
        return failures.isEmpty() ? "" : "源失败：" + String.join("、", failures);
    }

    /**
     * 后台预抓正文并补全 AI 摘要：不阻塞轮询返回，抓到一条就回写一条。
     * 用于「不推送」轮询、首次基线和推送完成后的历史空白条目；
     * 不再自动推送的新闻（仅爬取 / 已忽略 / 未推送）只要本地没有 AI 摘要，也会在这里补生成。
     */
    @SafeVarargs
    private final void prefetchContent(int aiQuota, String mode, List<NewsArticle>... groups) {
        if (contentExecutor == null || groups == null) {
            return;
        }
        int prefetchLimit = settings.pollCrawlLimit();
        int submitted = 0;
        int[] aiRemaining = {Math.max(0, aiQuota)};
        Set<String> seenIds = new HashSet<>();
        for (List<NewsArticle> group : groups) {
            if (group == null) {
                continue;
            }
            for (NewsArticle item : group) {
                if (submitted >= prefetchLimit) {
                    return;
                }
                if (item.id() == null || item.id().isBlank() || !seenIds.add(item.id())) {
                    continue;
                }
                boolean contentMissing = item.content() == null || item.content().isBlank();
                boolean summarize = false;
                if (needsAiSummary(item) && aiRemaining[0] > 0 && aiSummaryFetching.add(item.id())) {
                    aiRemaining[0]--;
                    summarize = true;
                }
                if (!contentMissing && !summarize) {
                    continue;
                }
                if (contentMissing && !contentFetching.add(item.id())) {
                    if (summarize) {
                        aiSummaryFetching.remove(item.id());
                    }
                    continue;
                }
                submitted++;
                final boolean doSummary = summarize;
                try {
                    contentExecutor.submit(() -> {
                        try {
                            String content = item.content();
                            if (content == null || content.isBlank()) {
                                content = fetchContent(item);
                                if (!content.isBlank()) {
                                    cache.updateContent(item.id(), content);
                                }
                            }
                            if (contentMissing && !content.isBlank() && settings.aiTranslationConfigured()) {
                                // 正文刚抓到就后台启动翻译；与摘要并行，不阻塞轮询。
                                translation.prefetch(item.id(), content);
                            }
                            if (doSummary && !content.isBlank() && settings.aiSummaryConfigured()) {
                                String summary = ai.summarize(item, content, mode).orElse("");
                                if (!summary.isBlank()) {
                                    cache.updateAiSummary(item.id(), summary);
                                }
                            }
                        }
                        finally {
                            if (contentMissing) {
                                contentFetching.remove(item.id());
                            }
                            if (doSummary) {
                                aiSummaryFetching.remove(item.id());
                            }
                        }
                    });
                }
                catch (RuntimeException e) {
                    if (contentMissing) {
                        contentFetching.remove(item.id());
                    }
                    if (doSummary) {
                        aiSummaryFetching.remove(item.id());
                    }
                }
            }
        }
    }

    /** 不再自动推送、但缺少 AI 摘要的条目（已推送过的不重复生成）。 */
    private boolean needsAiSummary(NewsArticle item) {
        return settings.aiSummaryConfigured()
                && (item.aiSummary() == null || item.aiSummary().isBlank())
                && !NewsArticle.STATE_PUSHED.equals(item.pushState());
    }

    /**
     * 抓取完整正文，不再按字数截断缓存、推送或 AI 输入。
     */
    private String fetchContent(NewsArticle item) {
        if (item.content() != null && !item.content().isBlank()) {
            return item.content();
        }
        String content = fetch.fetchArticleContent(item);
        if (content == null || content.isBlank()) {
            // 单次请求可能被限流或超时：再试一次，仍失败才回退官方摘要。
            content = fetch.fetchArticleContent(item);
        }
        return content == null ? "" : content.trim();
    }

    private static String awaitContent(Future<String> future) {
        if (future == null) {
            return "";
        }
        try {
            return future.get();
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "";
        }
        catch (ExecutionException e) {
            return "";
        }
    }

    private static NewsArticle withContent(NewsArticle item, String content, String aiSummary) {
        return new NewsArticle(item.id(), item.sourceId(), item.sourceName(), item.title(), item.summary(),
                aiSummary, content, item.category(), item.url(), item.imageUrl(), item.publishedAt(), item.discoveredAt(),
                item.pushedAt(), item.pushState(), item.keywordCategory(), item.autoPush());
    }

    /** 用新版本替换列表中的同 id 条目，保持原位置；不存在时追加。 */
    private static List<NewsArticle> replaceItem(List<NewsArticle> items, NewsArticle replacement) {
        List<NewsArticle> result = new ArrayList<>(items.size());
        boolean replaced = false;
        for (NewsArticle item : items) {
            if (item.id() != null && item.id().equals(replacement.id())) {
                result.add(replacement);
                replaced = true;
            }
            else {
                result.add(item);
            }
        }
        if (!replaced) {
            result.add(replacement);
        }
        return result;
    }

    /** 新条目写入展示列表：仅爬取规则命中的条目使用独立状态，其余使用默认状态。 */
    private List<NewsArticle> annotateNewForDisplay(List<NewsArticle> items, String defaultState) {
        List<NewsArticle> result = new ArrayList<>();
        for (NewsArticle item : items) {
            String state = item.autoPush() ? defaultState : NewsArticle.STATE_CRAWL_ONLY;
            result.add(new NewsArticle(item.id(), item.sourceId(), item.sourceName(), item.title(), item.summary(),
                    item.aiSummary(), item.content(), item.category(), item.url(), item.imageUrl(),
                    item.publishedAt(), item.discoveredAt(), 0, state,
                    item.keywordCategory(), item.autoPush()));
        }
        return result;
    }

    private void saveLog(NewsPushLog log) {
        Map<String, Object> doc = new HashMap<>();
        doc.put("id", log.id());
        doc.put("createdAt", log.createdAt());
        doc.put("mode", log.mode());
        doc.put("articleId", log.articleId());
        doc.put("title", log.title());
        doc.put("url", log.url());
        doc.put("sourceName", log.sourceName());
        doc.put("total", log.total());
        doc.put("okCount", log.okCount());
        List<Map<String, Object>> results = new ArrayList<>();
        for (NewsPushLog.TargetResult result : log.results()) {
            Map<String, Object> entry = new HashMap<>();
            entry.put("targetId", result.targetId());
            entry.put("targetName", result.targetName());
            entry.put("targetType", result.targetType());
            entry.put("ok", result.ok());
            if (result.error() != null && !result.error().isBlank()) {
                entry.put("error", result.error());
            }
            results.add(entry);
        }
        doc.put("results", results);
        store.save(McNewsStore.COL_LOGS, log.id(), doc);
    }

    /** 字典序即时间倒序，findAll 第一页即最新记录。 */
    static String logId(long timestamp) {
        return String.format("%019d", Long.MAX_VALUE - timestamp) + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    public static NewsArticle articleFromDoc(Map<String, Object> doc) {
        String id = McNewsStore.str(doc, "id");
        if (id.isBlank()) {
            return null;
        }
        return new NewsArticle(id,
                McNewsStore.str(doc, "sourceId"),
                McNewsStore.str(doc, "sourceName"),
                McNewsStore.str(doc, "title"),
                McNewsStore.str(doc, "summary"),
                McNewsStore.str(doc, "aiSummary"),
                McNewsStore.str(doc, "content"),
                McNewsStore.str(doc, "category"),
                McNewsStore.str(doc, "url"),
                McNewsStore.str(doc, "imageUrl"),
                McNewsStore.longOr(doc, "publishedAt", 0),
                McNewsStore.longOr(doc, "discoveredAt", 0),
                McNewsStore.longOr(doc, "pushedAt", 0),
                McNewsStore.strOr(doc, "pushState", NewsArticle.STATE_PENDING),
                McNewsStore.str(doc, "keywordCategory"),
                McNewsStore.bool(doc, "autoPush", true));
    }

    public static Map<String, Object> articleToDoc(NewsArticle item) {
        Map<String, Object> doc = new HashMap<>();
        doc.put("id", item.id());
        doc.put("sourceId", item.sourceId());
        doc.put("sourceName", item.sourceName());
        doc.put("title", item.title());
        if (item.summary() != null && !item.summary().isBlank()) {
            doc.put("summary", item.summary());
        }
        if (item.aiSummary() != null && !item.aiSummary().isBlank()) {
            doc.put("aiSummary", item.aiSummary());
        }
        if (item.content() != null && !item.content().isBlank()) {
            doc.put("content", item.content());
        }
        if (item.category() != null && !item.category().isBlank()) {
            doc.put("category", item.category());
        }
        doc.put("url", item.url());
        if (item.imageUrl() != null && !item.imageUrl().isBlank()) {
            doc.put("imageUrl", item.imageUrl());
        }
        doc.put("publishedAt", item.publishedAt());
        doc.put("discoveredAt", item.discoveredAt());
        doc.put("pushedAt", item.pushedAt());
        doc.put("pushState", item.pushState());
        if (item.keywordCategory() != null && !item.keywordCategory().isBlank()) {
            doc.put("keywordCategory", item.keywordCategory());
        }
        doc.put("autoPush", item.autoPush());
        return doc;
    }

    /** 一次轮询的统计结果。 */
    public record PollOutcome(int newCount, int pushOk, int fetched) {
    }

    /**
     * 一次手动推送的结果：okCount 为送达成功的目标数，明细供管理端即时回显。
     * alreadyPushed / wasIgnored 仅用于前端提示，不会阻止手动推送。
     */
    public record PushOutcome(String articleId, int okCount, int total,
                              List<NewsPushLog.TargetResult> results, boolean alreadyPushed,
                              boolean wasIgnored) {
    }

    /** 同一端点的目标分组：primary 为实际投递目标，memberIds 为含它在内的全部同端点目标 id。 */
    public record EndpointGroup(NewsTarget primary, List<String> memberIds) {
        /** 勾选集合里出现该端点任一成员即视为选中（被合并的次要目标 id 也认）。 */
        public boolean selectedBy(Set<String> selectedIds) {
            for (String id : memberIds) {
                if (selectedIds.contains(id)) {
                    return true;
                }
            }
            return false;
        }
    }
}
