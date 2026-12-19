package cn.edu.swust.mc.skin.plugins.mcnews;

import java.util.HashMap;
import java.util.Map;

/**
 * 插件全局设置（mc_news_settings/global）。空字符串模板/提示词表示使用内置默认值。
 * lastPollAt / lastPollSummary 由轮询服务回写，仅作状态展示。
 */
public final class McNewsSettings {
    public static final String DEFAULT_MESSAGE_TEMPLATE = """
            📰 {{title}}

            {{body}}

            🔗 {{url}}
            来源：{{sourceName}}｜{{category}}""";

    public static final String DEFAULT_AI_SYSTEM_PROMPT = """
            你是 Minecraft 社区的新闻编辑。基于给定的新闻标题与正文，用简体中文写一条面向玩家的推送正文：
            第一行用一句话说明这条新闻是什么；随后用『• 』开头的条目列出正文里的具体有用信息——修复了哪些 bug、新增或调整了哪些内容、重要版本号、对玩家和服务器管理员的实际影响，按正文顺序提炼，保留 MC-XXXXX 之类的编号与具体名词，有多少写多少，正文没有的不要编造。
            总长度控制在 300 字以内；不要标题行、不要链接、不要 emoji、不要任何解释或前后缀。正文缺失时只输出一句话概括。""";

    public static final String DEFAULT_AI_TRANSLATION_PROMPT = """
            你是 Minecraft 新闻的专业译者。请把用户提供的 Markdown 片段翻译成简体中文。
            要求：
            1. 保留 Markdown 结构：标题、列表、加粗、图片、视频链接、版本号、MC-XXXXXX 编号和 URL 原样保留，只翻译可读文字。
            2. 专有名词不要机翻：drop、snapshot、pre-release、release candidate、Realms、Marketplace、Bedrock、Java Edition、Minecraft 等保留原文或使用玩家社区常用说法。
            3. 不要添加解释、标题、前缀或后缀，只输出译文。""";

    public static final int MIN_POLL_INTERVAL = 5;
    public static final int MAX_POLL_INTERVAL = 1440;
    public static final int MIN_CACHE_SIZE = 5;
    public static final int MAX_CACHE_SIZE = 200;
    public static final int MIN_CRAWL_LIMIT = 1;
    public static final int MAX_CRAWL_LIMIT = 100;

    public static final String KEY_ENABLED = "enabled";
    public static final String KEY_INTERVAL = "pollIntervalMinutes";
    public static final String KEY_CACHE_SIZE = "cacheSize";
    public static final String KEY_CRAWL_LIMIT = "pollCrawlLimit";
    public static final String KEY_PUSH_ON_FIRST = "pushOnFirstPoll";
    public static final String KEY_BOT_NOTIFICATION = "botNotificationEnabled";
    public static final String KEY_AI_ENABLED = "aiEnabled";
    public static final String KEY_AI_SUMMARY_ENABLED = "aiSummaryEnabled";
    public static final String KEY_AI_TRANSLATION_ENABLED = "aiTranslationEnabled";
    public static final String KEY_AI_BASE_URL = "aiBaseUrl";
    public static final String KEY_AI_API_KEY = "aiApiKey";
    public static final String KEY_AI_MODEL = "aiModel";
    public static final String KEY_AI_PROMPT = "aiSystemPrompt";
    public static final String KEY_AI_TRANSLATION_PROMPT = "aiTranslationPrompt";
    public static final String KEY_TEMPLATE = "messageTemplate";
    public static final String KEY_LAST_POLL_AT = "lastPollAt";
    public static final String KEY_LAST_POLL_SUMMARY = "lastPollSummary";
    public static final String KEY_CONTENT_FORMAT = "contentFormatVersion";

    /** 旧版本字段：升级后从设置文档中移除，避免继续显示已经废弃的配置。 */
    private static final String LEGACY_AI_MAX_ITEMS = "aiMaxItems";
    private static final String LEGACY_AI_CONTENT_CHARS = "aiContentMaxChars";

    private final McNewsStore store;

    public McNewsSettings(McNewsStore store) {
        this.store = store;
    }

    private Map<String, Object> doc() {
        return store.find(McNewsStore.COL_SETTINGS, McNewsStore.DOC_SETTINGS).orElse(Map.of());
    }

    public boolean enabled() {
        return McNewsStore.bool(doc(), KEY_ENABLED, true);
    }

    public int pollIntervalMinutes() {
        return clamp(McNewsStore.intOr(doc(), KEY_INTERVAL, 30), MIN_POLL_INTERVAL, MAX_POLL_INTERVAL);
    }

    public int cacheSize() {
        return clamp(McNewsStore.intOr(doc(), KEY_CACHE_SIZE, 50), MIN_CACHE_SIZE, MAX_CACHE_SIZE);
    }

    /** 每轮按动态去重后最多处理的新条目数，同时也是每轮 AI 处理条数上限。 */
    public int pollCrawlLimit() {
        return clamp(McNewsStore.intOr(doc(), KEY_CRAWL_LIMIT, 20), MIN_CRAWL_LIMIT, MAX_CRAWL_LIMIT);
    }

    public boolean pushOnFirstPoll() {
        return McNewsStore.bool(doc(), KEY_PUSH_ON_FIRST, false);
    }

    /** 推送新闻时是否同时通过平台机器人通知发送；默认开启。 */
    public boolean botNotificationEnabled() {
        return McNewsStore.bool(doc(), KEY_BOT_NOTIFICATION, true);
    }

    public boolean aiEnabled() {
        return McNewsStore.bool(doc(), KEY_AI_ENABLED, false);
    }

    public String aiBaseUrl() {
        return McNewsStore.str(doc(), KEY_AI_BASE_URL);
    }

    public String aiApiKey() {
        return McNewsStore.str(doc(), KEY_AI_API_KEY);
    }

    public String aiModel() {
        return McNewsStore.str(doc(), KEY_AI_MODEL);
    }

    /** AI 是否具备可用的最小配置。 */
    public boolean aiConfigured() {
        return aiEnabled() && !aiBaseUrl().isBlank() && !aiModel().isBlank();
    }

    /** 摘要能力：默认开启，只有显式关闭时才停止生成。 */
    public boolean aiSummaryEnabled() {
        return McNewsStore.bool(doc(), KEY_AI_SUMMARY_ENABLED, true);
    }

    /** 翻译能力：默认开启，只有显式关闭时才停止翻译与正文页入口。 */
    public boolean aiTranslationEnabled() {
        return McNewsStore.bool(doc(), KEY_AI_TRANSLATION_ENABLED, true);
    }

    public boolean aiSummaryConfigured() {
        return aiConfigured() && aiSummaryEnabled();
    }

    public boolean aiTranslationConfigured() {
        return aiConfigured() && aiTranslationEnabled();
    }

    /** AI 系统提示词：未配置时返回内置默认。 */
    public String aiSystemPrompt() {
        return McNewsStore.strOr(doc(), KEY_AI_PROMPT, DEFAULT_AI_SYSTEM_PROMPT);
    }

    /** AI 翻译提示词：未配置时返回内置默认。 */
    public String aiTranslationPrompt() {
        return McNewsStore.strOr(doc(), KEY_AI_TRANSLATION_PROMPT, DEFAULT_AI_TRANSLATION_PROMPT);
    }

    /** 推送消息模板：未配置时返回内置默认。 */
    public String messageTemplate() {
        return McNewsStore.strOr(doc(), KEY_TEMPLATE, DEFAULT_MESSAGE_TEMPLATE);
    }

    /** 管理端编辑用原始模板；为空表示使用默认值。 */
    public String rawMessageTemplate() {
        return McNewsStore.str(doc(), KEY_TEMPLATE);
    }

    public String rawAiSystemPrompt() {
        return McNewsStore.str(doc(), KEY_AI_PROMPT);
    }

    public String rawAiTranslationPrompt() {
        return McNewsStore.str(doc(), KEY_AI_TRANSLATION_PROMPT);
    }

    public int contentFormatVersion() {
        return McNewsStore.intOr(doc(), KEY_CONTENT_FORMAT, 0);
    }

    public void setContentFormatVersion(int version) {
        Map<String, Object> doc = new HashMap<>(doc());
        doc.remove("_id");
        doc.remove("pluginCode");
        doc.put(KEY_CONTENT_FORMAT, version);
        store.save(McNewsStore.COL_SETTINGS, McNewsStore.DOC_SETTINGS, doc);
    }

    public long lastPollAt() {
        return McNewsStore.longOr(doc(), KEY_LAST_POLL_AT, 0);
    }

    public String lastPollSummary() {
        return McNewsStore.str(doc(), KEY_LAST_POLL_SUMMARY);
    }

    public void recordPoll(long at, String summary) {
        Map<String, Object> doc = new HashMap<>(doc());
        doc.remove("_id");
        doc.remove("pluginCode");
        doc.put(KEY_LAST_POLL_AT, at);
        doc.put(KEY_LAST_POLL_SUMMARY, summary);
        store.save(McNewsStore.COL_SETTINGS, McNewsStore.DOC_SETTINGS, doc);
    }

    public Map<String, Object> view() {
        Map<String, Object> view = new HashMap<>();
        view.put(KEY_ENABLED, enabled());
        view.put(KEY_INTERVAL, pollIntervalMinutes());
        view.put(KEY_CACHE_SIZE, cacheSize());
        view.put(KEY_CRAWL_LIMIT, pollCrawlLimit());
        view.put(KEY_PUSH_ON_FIRST, pushOnFirstPoll());
        view.put(KEY_BOT_NOTIFICATION, botNotificationEnabled());
        view.put(KEY_AI_ENABLED, aiEnabled());
        view.put(KEY_AI_SUMMARY_ENABLED, aiSummaryEnabled());
        view.put(KEY_AI_TRANSLATION_ENABLED, aiTranslationEnabled());
        view.put(KEY_AI_BASE_URL, aiBaseUrl());
        view.put(KEY_AI_API_KEY, aiApiKey());
        view.put(KEY_AI_MODEL, aiModel());
        view.put(KEY_AI_PROMPT, rawAiSystemPrompt());
        view.put(KEY_AI_TRANSLATION_PROMPT, rawAiTranslationPrompt());
        view.put(KEY_TEMPLATE, rawMessageTemplate());
        view.put(KEY_LAST_POLL_AT, lastPollAt());
        view.put(KEY_LAST_POLL_SUMMARY, lastPollSummary());
        view.put("aiConfigured", aiConfigured());
        view.put("aiSummaryConfigured", aiSummaryConfigured());
        view.put("aiTranslationConfigured", aiTranslationConfigured());
        view.put("defaultTemplate", DEFAULT_MESSAGE_TEMPLATE);
        view.put("defaultAiPrompt", DEFAULT_AI_SYSTEM_PROMPT);
        view.put("defaultAiTranslationPrompt", DEFAULT_AI_TRANSLATION_PROMPT);
        return view;
    }

    /**
     * 合并更新：null 字段保持不变；模板/提示词/地址传空字符串表示恢复内置默认或清空。
     */
    public void update(Boolean enabled, Integer pollIntervalMinutes, Integer cacheSize, Integer pollCrawlLimit,
                       Boolean pushOnFirstPoll, Boolean botNotificationEnabled, Boolean aiEnabled,
                       Boolean aiSummaryEnabled, Boolean aiTranslationEnabled, String aiBaseUrl,
                       String aiApiKey, String aiModel, String aiSystemPrompt, String aiTranslationPrompt,
                       String messageTemplate) {
        Map<String, Object> doc = new HashMap<>(doc());
        doc.remove("_id");
        doc.remove("pluginCode");
        doc.remove(LEGACY_AI_MAX_ITEMS);
        doc.remove(LEGACY_AI_CONTENT_CHARS);
        if (enabled != null) {
            doc.put(KEY_ENABLED, enabled);
        }
        if (pollIntervalMinutes != null) {
            doc.put(KEY_INTERVAL, clamp(pollIntervalMinutes, MIN_POLL_INTERVAL, MAX_POLL_INTERVAL));
        }
        if (cacheSize != null) {
            doc.put(KEY_CACHE_SIZE, clamp(cacheSize, MIN_CACHE_SIZE, MAX_CACHE_SIZE));
        }
        if (pollCrawlLimit != null) {
            doc.put(KEY_CRAWL_LIMIT, clamp(pollCrawlLimit, MIN_CRAWL_LIMIT, MAX_CRAWL_LIMIT));
        }
        if (pushOnFirstPoll != null) {
            doc.put(KEY_PUSH_ON_FIRST, pushOnFirstPoll);
        }
        if (botNotificationEnabled != null) {
            doc.put(KEY_BOT_NOTIFICATION, botNotificationEnabled);
        }
        if (aiEnabled != null) {
            doc.put(KEY_AI_ENABLED, aiEnabled);
        }
        if (aiSummaryEnabled != null) {
            doc.put(KEY_AI_SUMMARY_ENABLED, aiSummaryEnabled);
        }
        if (aiTranslationEnabled != null) {
            doc.put(KEY_AI_TRANSLATION_ENABLED, aiTranslationEnabled);
        }
        if (aiBaseUrl != null) {
            applyOptional(doc, KEY_AI_BASE_URL, aiBaseUrl);
        }
        if (aiApiKey != null) {
            applyOptional(doc, KEY_AI_API_KEY, aiApiKey);
        }
        if (aiModel != null) {
            applyOptional(doc, KEY_AI_MODEL, aiModel);
        }
        if (aiSystemPrompt != null) {
            applyOptional(doc, KEY_AI_PROMPT, aiSystemPrompt);
        }
        if (aiTranslationPrompt != null) {
            applyOptional(doc, KEY_AI_TRANSLATION_PROMPT, aiTranslationPrompt);
        }
        if (messageTemplate != null) {
            applyOptional(doc, KEY_TEMPLATE, messageTemplate);
        }
        store.save(McNewsStore.COL_SETTINGS, McNewsStore.DOC_SETTINGS, doc);
    }

    private void applyOptional(Map<String, Object> doc, String key, String value) {
        if (value.isBlank()) {
            doc.remove(key);
        }
        else {
            doc.put(key, value.trim());
        }
    }

    private int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
