package cn.edu.swust.mc.skin;

import com.fasterxml.jackson.core.type.TypeReference;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 平台统一通知服务：内置邮件通道与可扩展的群机器人通道。
 *
 * <p>通道配置、模板与发送记录保存在 SQLite；事件由 {@link Plugins#emit} 统一分发。
 * 实际投递在后台线程执行，后台管理页的测试发送同步返回结果并写入发送记录。</p>
 */
public final class Notifications {
    public static final String CHANNEL_EMAIL = "email";
    public static final String EVENT_TEST = "system.test";
    public static final String WILDCARD = "*";

    private static final int MAX_BOTS = 50;
    private static final int MAX_LOGS = 1000;
    private static final Duration HTTP_CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration HTTP_REQUEST_TIMEOUT = Duration.ofSeconds(10);

    private static final String DEFAULT_TITLE_TEMPLATE = "【{siteName}】{title}";
    private static final String DEFAULT_BODY_TEMPLATE = """
            {content}

            时间：{time}
            查看详情：{url}""";

    private static final String KEY_TITLE_TEMPLATE = "notify_title_template";
    private static final String KEY_BODY_TEMPLATE = "notify_body_template";

    private static final DateTimeFormatter DISPLAY_TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());

    private static final List<EventDef> EVENTS = List.of(
            new EventDef("user.registered", "新用户注册", "新账号完成注册后触发"),
            new EventDef("user.password_reset", "密码重置", "用户通过邮箱验证重置密码后触发"),
            new EventDef("user.email.changed", "邮箱变更", "用户更换账号邮箱后触发"),
            new EventDef("texture.uploaded", "新材质上传", "用户上传新的皮肤或披风后触发"),
            new EventDef("player.created", "新角色创建", "用户创建新的游戏角色后触发")
    );

    private static final Map<String, BotType> BOT_TYPES = new LinkedHashMap<>();

    static {
        BOT_TYPES.put("qqbot", new BotType("qqbot", "梦璃（QQ 机器人）",
                "使用 QQ 开放平台机器人 AppID / AppSecret 主动发送消息，可投递到群聊或私聊 OpenID。", false));
    }

    private static final List<TemplateVar> TEMPLATE_VARIABLES = List.of(
            new TemplateVar("siteName", "站点简称"),
            new TemplateVar("title", "事件标题"),
            new TemplateVar("content", "事件摘要"),
            new TemplateVar("event", "事件标识"),
            new TemplateVar("eventLabel", "事件名称"),
            new TemplateVar("time", "发送时间"),
            new TemplateVar("url", "详情链接"),
            new TemplateVar("username", "用户名（用户事件）"),
            new TemplateVar("nickname", "昵称（用户事件）"),
            new TemplateVar("email", "邮箱（用户事件）"),
            new TemplateVar("textureName", "材质名称（材质事件）"),
            new TemplateVar("textureType", "材质类型（材质事件）"),
            new TemplateVar("playerName", "角色名称（角色事件）")
    );

    private final App app;
    private final Database db;
    private final Config config;
    private final MailService mail;
    private final NotificationBusiness business;
    private final HttpClient http;
    private final ExecutorService executor;
    private final Map<String, QqToken> qqTokens = new ConcurrentHashMap<>();
    private final Map<String, PluginEvent> pluginEvents = new ConcurrentHashMap<>();
    private final AtomicInteger qqSequence = new AtomicInteger();

    public Notifications(App app) {
        this.app = app;
        this.db = app.db;
        this.config = app.config;
        this.mail = app.mail;
        this.business = new NotificationBusiness(app);
        try {
            db.update("UPDATE notification_bots SET sandbox = 0 WHERE sandbox <> 0");
        } catch (Exception e) {
            Log.warn("清理旧 QQ 机器人沙箱标记失败：" + e.getMessage());
        }
        this.http = HttpClient.newBuilder()
                .connectTimeout(HTTP_CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        this.executor = new ThreadPoolExecutor(2, 4, 60L, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(200), runnable -> {
            Thread thread = new Thread(runnable, "notifications");
            thread.setDaemon(true);
            return thread;
        }, new ThreadPoolExecutor.AbortPolicy());
    }

    public void shutdown() {
        executor.shutdownNow();
    }

    public NotificationBusiness business() {
        return business;
    }

    // ------------------------------------------------------------------ 概览

    public Map<String, Object> overview(AuthUser operator) {
        boolean botAvailable = botNotificationsAvailable();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("email", emailView());
        data.put("botAvailable", botAvailable);
        data.put("bots", botAvailable ? botViews() : List.of());
        data.put("events", eventOptions());
        data.put("botCredentials", botCredentialsView());
        data.put("botTypes", botTypeOptions());
        data.put("templateVariables", templateVariableOptions());
        data.put("templates", templatesView());
        data.put("business", business.view());
        data.put("summary", summary());
        data.put("testEmail", testEmailFor(operator));
        data.put("siteName", siteName());
        return data;
    }

    public Map<String, Object> summary() {
        List<Map<String, Object>> bots = botViews();
        long enabledBots = bots.stream().filter(bot -> Boolean.TRUE.equals(bot.get("enabled"))).count();
        String todayStart = LocalDate.now(ZoneId.systemDefault())
                .atStartOfDay(ZoneId.systemDefault()).toInstant().toString();
        int sentToday = count("SELECT COUNT(*) AS count FROM notification_logs WHERE event LIKE 'mail.%' "
                + "AND status = 'SUCCESS' AND created_at >= ?", todayStart);
        int failedToday = count("SELECT COUNT(*) AS count FROM notification_logs WHERE event LIKE 'mail.%' "
                + "AND status = 'FAILED' AND created_at >= ?", todayStart);
        int totalLogs = count("SELECT COUNT(*) AS count FROM notification_logs WHERE event LIKE 'mail.%'");
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("mailReady", mail.ready());
        summary.put("mailEnabled", config.mailEnabled);
        summary.put("bots", bots.size());
        summary.put("enabledBots", enabledBots);
        summary.put("sentToday", sentToday);
        summary.put("failedToday", failedToday);
        summary.put("totalLogs", totalLogs);
        return summary;
    }

    private List<Map<String, Object>> eventOptions() {
        List<Map<String, Object>> items = new ArrayList<>();
        for (EventDef event : EVENTS) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("key", event.key());
            item.put("label", event.label());
            item.put("description", event.description());
            item.put("source", "builtin");
            items.add(item);
        }
        Map<String, String> pluginNames = new LinkedHashMap<>();
        try {
            for (Map<String, Object> row : db.query("SELECT id, name FROM plugins")) {
                String id = Authz.str(row.get("id")).trim();
                if (!id.isEmpty()) pluginNames.put(id, Authz.str(row.get("name")).trim());
            }
        } catch (Exception ignored) {
        }
        List<PluginEvent> plugins = new ArrayList<>(pluginEvents.values());
        plugins.sort((a, b) -> a.key().compareTo(b.key()));
        for (PluginEvent event : plugins) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("key", event.key());
            item.put("label", event.label());
            item.put("description", event.description());
            item.put("pluginId", event.pluginId());
            String pluginName = pluginNames.getOrDefault(event.pluginId(), "");
            item.put("pluginName", pluginName.isEmpty() ? event.pluginId() : pluginName);
            item.put("source", "plugin");
            items.add(item);
        }
        return items;
    }

    // ------------------------------------------------------------------ 插件通知事件

    /**
     * 允许插件注册通知事件。事件只保存在当前进程内，插件停用 / 卸载后自动移除；
     * 已注册事件会随平台事件一起推送给所有启用的通知渠道。
     */
    public void registerPluginEvent(String pluginId, String event, String label, String description) {
        String owner = pluginId == null ? "" : pluginId.trim();
        if (owner.isEmpty()) throw new IllegalArgumentException("插件 ID 不能为空");
        String key = normalizeEventKey(event);
        if (isBuiltinEvent(key)) {
            throw new IllegalArgumentException("不能覆盖平台内置通知事件：" + key);
        }
        String cleanLabel = Authz.str(label).trim();
        if (cleanLabel.length() > 80) cleanLabel = cleanLabel.substring(0, 80);
        if (cleanLabel.isEmpty()) cleanLabel = key;
        String cleanDescription = Authz.str(description).trim();
        if (cleanDescription.length() > 200) cleanDescription = cleanDescription.substring(0, 200);
        if (cleanDescription.isEmpty()) cleanDescription = "由插件 " + owner + " 注册的通知事件";
        pluginEvents.put(key, new PluginEvent(key, cleanLabel, cleanDescription, owner));
    }

    public void unregisterPluginEvents(String pluginId) {
        if (pluginId == null || pluginId.isBlank()) return;
        pluginEvents.values().removeIf(event -> event.pluginId().equals(pluginId));
    }

    /** 触发插件已注册的通知事件；未注册或事件不属于该插件时拒绝。 */
    public void emitPluginEvent(String pluginId, String event, Map<String, Object> payload) {
        String key = normalizeEventKey(event);
        PluginEvent def = pluginEvents.get(key);
        if (def == null) throw new IllegalArgumentException("通知事件尚未注册：" + key);
        if (pluginId == null || !def.pluginId().equals(pluginId)) {
            throw new IllegalArgumentException("不能触发其他插件注册的通知事件：" + key);
        }
        emit(key, payload == null ? Map.of() : payload);
    }

    private static String normalizeEventKey(String event) {
        String key = event == null ? "" : event.trim().toLowerCase(Locale.ROOT);
        if (key.isEmpty() || key.length() > 80 || !key.matches("^[a-z][a-z0-9_-]*(\\.[a-z0-9_-]+)*$")) {
            throw new IllegalArgumentException("通知事件标识格式不正确：" + (event == null ? "" : event));
        }
        return key;
    }

    private static boolean isBuiltinEvent(String key) {
        if (EVENT_TEST.equals(key)) return true;
        for (EventDef def : EVENTS) {
            if (def.key().equals(key)) return true;
        }
        return MailService.isMailEvent(key);
    }

    private Map<String, Object> botCredentialsView() {
        QqCredentials creds = resolveQqCredentials();
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("configured", !creds.appId().isEmpty() && !creds.appSecret().isEmpty());
        item.put("appId", creds.appId());
        item.put("appSecretConfigured", !creds.appSecret().isEmpty());
        item.put("source", creds.source());
        item.put("sourceLabel", credentialSourceLabel(creds.source()));
        item.put("message", creds.message());
        return item;
    }

    private List<Map<String, Object>> botTypeOptions() {
        List<Map<String, Object>> items = new ArrayList<>();
        for (BotType type : BOT_TYPES.values()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("value", type.value());
            item.put("label", type.label());
            item.put("hint", type.hint());
            item.put("needsSecret", type.needsSecret());
            items.add(item);
        }
        return items;
    }

    private List<Map<String, Object>> templateVariableOptions() {
        List<Map<String, Object>> items = new ArrayList<>();
        for (TemplateVar variable : TEMPLATE_VARIABLES) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("key", variable.key());
            item.put("label", variable.label());
            items.add(item);
        }
        return items;
    }

    // ------------------------------------------------------------------ 邮件通道

    public Map<String, Object> emailView() {
        Map<String, Object> email = new LinkedHashMap<>();
        email.put("serviceEnabled", config.mailEnabled);
        email.put("smtpReady", mail.configured());
        email.put("ready", mail.ready());
        email.put("host", config.mailHost);
        email.put("port", config.mailPort);
        email.put("ssl", config.mailSsl);
        email.put("username", config.mailUsername);
        email.put("passwordConfigured", config.mailPassword != null && !config.mailPassword.isBlank());
        email.put("from", config.mailFrom);
        email.put("fromName", config.mailFromName);
        email.put("userSendLimit", emailLimit(MailService.KEY_USER_SEND_LIMIT));
        email.put("receiveLimit", emailLimit(MailService.KEY_RECEIVE_LIMIT));
        email.put("platformSendLimit", emailLimit(MailService.KEY_PLATFORM_SEND_LIMIT));
        email.put("sentToday", mail.platformSentToday());
        email.put("defaultRecipient", config.adminEmail);
        return email;
    }

    public synchronized Map<String, Object> saveEmail(Map<String, Object> body) {
        boolean serviceEnabled = body.containsKey("serviceEnabled")
                ? Authz.bool(body.get("serviceEnabled")) : config.mailEnabled;
        String host = cleanLine(Authz.str(body.get("host")), 200, "SMTP 服务器");
        if (!host.isEmpty() && !host.matches("^[A-Za-z0-9._:\\-\\[\\]]+$")) {
            throw Web.badRequest("SMTP 服务器地址格式不正确");
        }
        int port = intInRange(body.get("port"), 465, 1, 65535, "SMTP 端口");
        boolean ssl = !body.containsKey("ssl") || Authz.bool(body.get("ssl"));
        String username = cleanLine(Authz.str(body.get("username")), 200, "SMTP 用户名");
        String password = Authz.str(body.get("password"));
        if (password.length() > 500) throw Web.badRequest("SMTP 密码不能超过 500 个字符");
        boolean clearPassword = Authz.bool(body.get("clearPassword"));
        String from = cleanLine(Authz.str(body.get("from")), 200, "发件地址");
        if (!from.isEmpty() && !Security.validEmail(from)) {
            throw Web.badRequest("发件地址格式不正确");
        }
        String fromName = cleanLine(Authz.str(body.get("fromName")), 60, "发件人名称");
        if (fromName.isEmpty()) fromName = "星空社皮肤站";
        int userSendLimit = body.containsKey("userSendLimit")
                ? intInRange(body.get("userSendLimit"), emailLimit(MailService.KEY_USER_SEND_LIMIT),
                1, 1000, "单用户单日发送上限")
                : emailLimit(MailService.KEY_USER_SEND_LIMIT);
        int receiveLimit = body.containsKey("receiveLimit")
                ? intInRange(body.get("receiveLimit"), emailLimit(MailService.KEY_RECEIVE_LIMIT),
                1, 1000, "单邮箱单日接收上限")
                : emailLimit(MailService.KEY_RECEIVE_LIMIT);
        int platformSendLimit = body.containsKey("platformSendLimit")
                ? intInRange(body.get("platformSendLimit"), emailLimit(MailService.KEY_PLATFORM_SEND_LIMIT),
                1, 1000, "平台单日发送上限")
                : emailLimit(MailService.KEY_PLATFORM_SEND_LIMIT);

        Settings.set(db, MailService.KEY_USER_SEND_LIMIT, String.valueOf(userSendLimit));
        Settings.set(db, MailService.KEY_RECEIVE_LIMIT, String.valueOf(receiveLimit));
        Settings.set(db, MailService.KEY_PLATFORM_SEND_LIMIT, String.valueOf(platformSendLimit));
        Settings.set(db, "mail_enabled", serviceEnabled ? "1" : "0");
        Settings.set(db, "mail_host", host);
        Settings.set(db, "mail_port", String.valueOf(port));
        Settings.set(db, "mail_ssl", ssl ? "1" : "0");
        Settings.set(db, "mail_username", username);
        Settings.set(db, "mail_from", from);
        Settings.set(db, "mail_from_name", fromName);
        if (clearPassword) {
            Settings.set(db, "mail_password", "");
        } else if (!password.isEmpty()) {
            Settings.set(db, "mail_password", password);
        }
        mail.reload();
        return emailView();
    }

    private int emailLimit(String key) {
        String raw = setting(key, null);
        if (raw == null || raw.isBlank()) return MailService.DEFAULT_DAILY_LIMIT;
        try {
            return Math.max(1, Math.min(1000, Integer.parseInt(raw.trim())));
        } catch (NumberFormatException e) {
            return MailService.DEFAULT_DAILY_LIMIT;
        }
    }

    public Map<String, Object> testEmail(String rawTo, AuthUser operator) {
        String to = rawTo == null ? "" : rawTo.trim().toLowerCase(Locale.ROOT);
        if (to.isEmpty()) to = testEmailFor(operator).toLowerCase(Locale.ROOT);
        if (!Security.validEmail(to)) {
            throw Web.badRequest("请填写有效的测试收件邮箱");
        }
        Message message = testMessage("这是一封来自「" + siteName() + "」通知管理的测试邮件，收到即表示 SMTP 配置与邮件服务工作正常。");
        String subject = "【" + siteName() + "】测试邮件";
        String html = testEmailHtml(siteName(), message.content);
        try {
            mail.sendTest(to, subject, html);
        } catch (Exception e) {
            String error = errorText(e);
            if (!mail.ready()) {
                throw new Web.HttpError(503, "mail_disabled", "邮件服务未启用或 SMTP 配置不完整，请先完善并启用邮件配置");
            }
            throw new Web.HttpError(502, "mail_send_failed", "测试邮件发送失败：" + error);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("message", "测试邮件已发送至 " + to);
        result.put("to", to);
        return result;
    }

    private static String testEmailHtml(String siteName, String text) {
        String site = escapeHtml(siteName);
        return """
                <!doctype html>
                <html lang="zh-CN">
                <body style="margin:0;padding:24px;background:#f3f7fb;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI','Microsoft YaHei',sans-serif;color:#1d2b3a">
                  <div style="max-width:600px;margin:0 auto;padding:28px 30px;background:#ffffff;border:1px solid #dbe6f0;border-radius:14px">
                    <p style="margin:0 0 14px;font-size:12px;letter-spacing:2px;color:#5b7892">%s · 邮件服务</p>
                    <div style="font-size:14px;line-height:1.8;color:#1f2d3d">%s</div>
                    <p style="margin:22px 0 0;padding-top:14px;border-top:1px solid #e6eef5;color:#7a8794;font-size:12px">此邮件由 %s 通知管理发送，用于验证 SMTP 配置，请勿直接回复。</p>
                  </div>
                </body>
                </html>
                """.formatted(site, escapeHtml(text), site);
    }

    // ------------------------------------------------------------------ 模板

    public Map<String, Object> templatesView() {
        Map<String, Object> templates = new LinkedHashMap<>();
        templates.put("titleTemplate", setting(KEY_TITLE_TEMPLATE, DEFAULT_TITLE_TEMPLATE));
        templates.put("bodyTemplate", setting(KEY_BODY_TEMPLATE, DEFAULT_BODY_TEMPLATE));
        return templates;
    }

    public synchronized Map<String, Object> saveTemplates(Map<String, Object> body) {
        String title = normalizeTemplate(body.get("titleTemplate"), 240, "标题模板", DEFAULT_TITLE_TEMPLATE);
        String bodyTemplate = normalizeTemplate(body.get("bodyTemplate"), 10000, "正文模板", DEFAULT_BODY_TEMPLATE);
        Settings.set(db, KEY_TITLE_TEMPLATE, title);
        Settings.set(db, KEY_BODY_TEMPLATE, bodyTemplate);
        return templatesView();
    }

    // ------------------------------------------------------------------ 机器人通道

    /** 机器人通知依赖「梦璃」插件，仅在该插件启用并加载成功时开放。 */
    public boolean botNotificationsAvailable() {
        return app.plugins.isActive("mengli");
    }

    private void assertBotAvailable() {
        if (!botNotificationsAvailable()) {
            throw new Web.HttpError(409, "mengli_disabled", "机器人通知依赖「梦璃」插件，请先在「插件管理」中启用梦璃插件");
        }
    }

    public List<Map<String, Object>> botViews() {
        List<Map<String, Object>> items = new ArrayList<>();
        for (Map<String, Object> row : db.query(
                "SELECT * FROM notification_bots WHERE type = 'qqbot' ORDER BY created_at ASC, id ASC")) {
            items.add(botView(row));
        }
        return items;
    }

    private Map<String, Object> botView(Map<String, Object> row) {
        String id = Authz.str(row.get("id"));
        String type = Authz.str(row.get("type"));
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", id);
        item.put("name", Authz.str(row.get("name")));
        item.put("type", type);
        item.put("typeLabel", botTypeLabel(type));
        item.put("enabled", Authz.bool(row.get("enabled")));
        item.put("events", storedEvents(row.get("events"), List.of(WILDCARD)));
        item.put("remark", Authz.str(row.get("remark")));
        item.put("createdAt", Authz.str(row.get("created_at")));
        item.put("updatedAt", Authz.str(row.get("updated_at")));
        QqCredentials creds = resolveQqCredentials();
        String appId = creds.appId();
        String targetType = Authz.str(row.get("target_type"));
        String targetId = Authz.str(row.get("target_id"));
        List<String> targetIds = parseTargetIds(row.get("target_ids"));
        boolean targetAll = Authz.bool(row.get("target_all"));
        item.put("webhookUrl", "");
        item.put("webhookUrlMasked", botTargetSummary(appId, targetType, targetId, targetIds, targetAll));
        item.put("secretConfigured", false);
        item.put("appId", appId);
        item.put("appSecretConfigured", !creds.appSecret().isEmpty());
        item.put("credentialSource", creds.source());
        item.put("targetType", targetType);
        item.put("targetId", targetId);
        item.put("targetIds", targetIds);
        item.put("targetAll", targetAll);
        Map<String, Object> last = db.one("""
                SELECT status, error, created_at, duration_ms
                FROM notification_logs WHERE channel_id = ? ORDER BY id DESC LIMIT 1
                """, id);
        if (last != null) {
            item.put("lastStatus", Authz.str(last.get("status")));
            item.put("lastError", last.get("error") == null ? null : Authz.str(last.get("error")));
            item.put("lastSentAt", Authz.str(last.get("created_at")));
            item.put("lastDurationMs", Authz.num(last.get("duration_ms")));
        }
        return item;
    }

    public synchronized Map<String, Object> createBot(Map<String, Object> body) {
        assertBotAvailable();
        int count = count("SELECT COUNT(*) AS count FROM notification_bots WHERE type = 'qqbot'");
        if (count >= MAX_BOTS) throw Web.conflict("机器人通知渠道数量已达上限（" + MAX_BOTS + "）");
        BotDraft draft = resolveBotDraft(body, null);
        String now = Security.isoNow();
        String id = Security.nextId(config.snowflakeDataCenter, config.snowflakeMachine);
        db.update("""
                INSERT INTO notification_bots
                (id, name, type, enabled, webhook_url, secret, app_id, app_secret, target_type, target_id,
                 target_ids, target_all, sandbox, events, remark, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, draft.name(), draft.type(), draft.enabled() ? 1 : 0, draft.webhookUrl(), draft.secret(),
                "", "", draft.targetType(), draft.targetId(), Json.stringify(draft.targetIds()),
                draft.targetAll() ? 1 : 0, 0, Json.stringify(draft.events()), draft.remark(), now, now);
        return botView(botRow(id));
    }

    public synchronized Map<String, Object> updateBot(String id, Map<String, Object> body) {
        assertBotAvailable();
        Map<String, Object> existing = botRow(id);
        if (existing == null) throw Web.notFound("机器人渠道不存在");
        BotDraft draft = resolveBotDraft(body, existing);
        db.update("""
                UPDATE notification_bots
                SET name = ?, type = ?, enabled = ?, webhook_url = ?, secret = ?, app_id = ?, app_secret = ?,
                    target_type = ?, target_id = ?, target_ids = ?, target_all = ?, sandbox = ?, events = ?,
                    remark = ?, updated_at = ?
                WHERE id = ?
                """, draft.name(), draft.type(), draft.enabled() ? 1 : 0, draft.webhookUrl(), draft.secret(),
                "", "", draft.targetType(), draft.targetId(), Json.stringify(draft.targetIds()),
                draft.targetAll() ? 1 : 0, 0, Json.stringify(draft.events()), draft.remark(), Security.isoNow(), id);
        return botView(botRow(id));
    }

    public synchronized void deleteBot(String id) {
        assertBotAvailable();
        int changed = db.update("DELETE FROM notification_bots WHERE id = ?", id);
        if (changed == 0) throw Web.notFound("机器人渠道不存在");
    }

    /** 读取「梦璃」插件最近的群聊 / 私聊会话，供 QQ 机器人通知选择推送目标。 */
    public Map<String, Object> botTargets() {
        assertBotAvailable();
        Map<String, Object> row = db.one(
                "SELECT value FROM plugin_data WHERE plugin_id = 'mengli' AND key = 'logs'");
        Map<String, Map<String, Object>> byKey = new LinkedHashMap<>();
        if (row != null) {
            try {
                List<Object> logs = Json.MAPPER.readValue(Authz.str(row.get("value")),
                        new TypeReference<List<Object>>() {
                        });
                for (Object item : logs) {
                    if (!(item instanceof Map<?, ?> raw)) continue;
                    Map<String, Object> event = mapOf(raw);
                    String name = Authz.str(event.get("event"));
                    if (!name.isEmpty() && !"inbound".equals(name)) continue;
                    String kind = Authz.str(event.get("kind"));
                    if (!"group".equals(kind) && !"c2c".equals(kind)) continue;
                    String peerId = Authz.str(event.get("peerId")).trim();
                    if (peerId.length() < 2 || peerId.length() > 200) continue;
                    String key = kind + ":" + peerId;
                    long ts = 0L;
                    Object rawTs = event.get("ts");
                    if (rawTs instanceof Number number) {
                        ts = number.longValue();
                    } else {
                        try {
                            ts = Long.parseLong(Authz.str(rawTs));
                        } catch (Exception ignored) {
                        }
                    }
                    Map<String, Object> entry = byKey.get(key);
                    if (entry == null) {
                        String kindLabel = "group".equals(kind) ? "群聊" : "私聊";
                        String masked = maskQqTarget("", kind, peerId);
                        String tail = masked.startsWith("QQ " + kindLabel + " · ")
                                ? masked.substring(("QQ " + kindLabel + " · ").length()) : masked;
                        entry = new LinkedHashMap<>();
                        entry.put("targetType", kind);
                        entry.put("targetId", peerId);
                        entry.put("label", kindLabel + " · " + tail);
                        entry.put("count", 0);
                        entry.put("lastTs", 0L);
                        byKey.put(key, entry);
                    }
                    entry.put("count", Authz.num(entry.get("count")) + 1);
                    if (ts > ((Number) entry.get("lastTs")).longValue()) entry.put("lastTs", ts);
                }
            } catch (Exception e) {
                Log.warn("读取梦璃最近会话失败：" + e.getMessage());
            }
        }
        List<Map<String, Object>> items = new ArrayList<>(byKey.values());
        for (Map<String, Object> entry : items) {
            long ts = ((Number) entry.remove("lastTs")).longValue();
            entry.put("lastAt", ts > 0 ? Instant.ofEpochMilli(ts).toString() : "");
        }
        items.sort((a, b) -> {
            long ta = parseInstant(a.get("lastAt"));
            long tb = parseInstant(b.get("lastAt"));
            if (ta != tb) return Long.compare(tb, ta);
            return Integer.compare(Authz.num(b.get("count")), Authz.num(a.get("count")));
        });
        if (items.size() > 50) items = new ArrayList<>(items.subList(0, 50));
        List<Map<String, Object>> boundUsers = boundUsers();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("items", items);
        result.put("total", items.size());
        result.put("boundUsers", boundUsers);
        result.put("boundTotal", boundUsers.size());
        return result;
    }

    /** 读取梦璃插件「绑定QQ」中的已绑定用户，供 QQ 机器人私聊推送目标选择。 */
    private List<Map<String, Object>> boundUsers() {
        Map<String, Map<String, Object>> byUser = new LinkedHashMap<>();
        Map<String, Boolean> c2cBindingByUser = new LinkedHashMap<>();
        Map<String, Long> timeByUser = new LinkedHashMap<>();
        try {
            Map<String, Object> row = db.one(
                    "SELECT value FROM plugin_data WHERE plugin_id = 'mengli' AND key = 'bindings'");
            if (row != null) {
                Map<String, Object> bindings = Json.MAPPER.readValue(Authz.str(row.get("value")),
                        new TypeReference<Map<String, Object>>() {
                        });
                if (bindings != null) {
                    for (Map.Entry<String, Object> entry : bindings.entrySet()) {
                        if (!(entry.getValue() instanceof Map<?, ?> raw)) continue;
                        Map<String, Object> binding = mapOf(raw);
                        String bindingKey = Authz.str(binding.get("bindingKey")).trim();
                        if (bindingKey.isEmpty()) bindingKey = Authz.str(entry.getKey()).trim();
                        String userId = Authz.str(binding.get("userId")).trim();
                        if (userId.isEmpty() && bindingKey.startsWith("c2c:")) {
                            String[] parts = bindingKey.split(":");
                            if (parts.length >= 3) userId = parts[parts.length - 1].trim();
                        }
                        if (userId.length() < 2 || userId.length() > 200 || userId.matches(".*[\\s/?#].*")) continue;
                        String boundAt = Authz.str(binding.get("boundAt")).trim();
                        long boundAtMillis = parseInstant(boundAt);
                        boolean c2cBinding = bindingKey.startsWith("c2c:")
                                || "c2c".equals(Authz.str(binding.get("kind")).trim());
                        String siteUserId = Authz.str(binding.get("siteUserId")).trim();
                        // 同一站点账号只保留一条：优先私聊绑定（userId 为 c2c user_openid），其次取最近绑定。
                        String dedupeKey = !siteUserId.isEmpty() ? "site:" + siteUserId : "user:" + userId;
                        Long existingTime = timeByUser.get(dedupeKey);
                        if (existingTime != null) {
                            boolean existingC2c = Boolean.TRUE.equals(c2cBindingByUser.get(dedupeKey));
                            if (existingC2c && !c2cBinding) continue;
                            if (existingC2c == c2cBinding && boundAtMillis <= existingTime) continue;
                        }

                        String siteUsername = Authz.str(binding.get("siteUsername")).trim();
                        String siteNickname = Authz.str(binding.get("siteNickname")).trim();
                        String nickname = Authz.str(binding.get("nickname")).trim();
                        String display = !siteNickname.isEmpty() ? siteNickname
                                : (!nickname.isEmpty() ? nickname
                                : (!siteUsername.isEmpty() ? siteUsername : "已绑定用户"));
                        String account = !siteUsername.isEmpty() && !siteUsername.equals(display)
                                ? "（@" + siteUsername + "）" : "";
                        boolean canPrivate = c2cBinding;
                        String maskedTarget = "";
                        String label;
                        if (canPrivate) {
                            String masked = maskQqTarget("", "c2c", userId);
                            maskedTarget = masked.startsWith("QQ 私聊 · ")
                                    ? masked.substring(("QQ 私聊 · ").length()) : masked;
                            label = display + account + " · 私聊 " + maskedTarget;
                        } else {
                            label = display + account + " · 仅群聊绑定";
                        }
                        Map<String, Object> item = new LinkedHashMap<>();
                        item.put("userId", canPrivate ? userId : "");
                        item.put("canPrivate", canPrivate);
                        item.put("label", label);
                        item.put("maskedTarget", maskedTarget);
                        item.put("siteUserId", siteUserId);
                        item.put("siteUsername", siteUsername);
                        item.put("siteNickname", siteNickname);
                        item.put("nickname", nickname);
                        item.put("qq", Authz.str(binding.get("qq")).trim());
                        item.put("boundAt", boundAt);
                        byUser.put(dedupeKey, item);
                        c2cBindingByUser.put(dedupeKey, c2cBinding);
                        timeByUser.put(dedupeKey, boundAtMillis);
                    }
                }
            }
        } catch (Exception e) {
            Log.warn("读取梦璃已绑定用户失败：" + e.getMessage());
        }
        List<Map<String, Object>> users = new ArrayList<>(byUser.values());
        users.sort((a, b) -> {
            long ta = parseInstant(a.get("boundAt"));
            long tb = parseInstant(b.get("boundAt"));
            if (ta != tb) return Long.compare(tb, ta);
            return Authz.str(a.get("label")).compareTo(Authz.str(b.get("label")));
        });
        if (users.size() > 200) users = new ArrayList<>(users.subList(0, 200));
        return users;
    }

    private static long parseInstant(Object value) {
        try {
            String text = Authz.str(value).trim();
            return text.isEmpty() ? 0L : Instant.parse(text).toEpochMilli();
        } catch (Exception e) {
            return 0L;
        }
    }

    /**
     * 测试发送。id 为空时使用请求体中的临时配置；id 非空时未提交的字段沿用已保存配置，
     * 因此编辑弹窗可以在保存前直接验证当前表单。
     */
    public Map<String, Object> testBot(String id, Map<String, Object> body) {
        assertBotAvailable();
        Map<String, Object> existing = null;
        if (id != null && !id.isBlank()) {
            existing = botRow(id);
            if (existing == null) throw Web.notFound("机器人渠道不存在");
        }
        BotDraft draft = resolveBotDraft(body, existing);
        List<BotTargetRecipient> recipients = resolveTargetRecipients(draft.targetType(), draft.targetId(),
                draft.targetIds(), draft.targetAll());
        if (recipients.isEmpty()) {
            throw new Web.HttpError(409, "targets_unavailable", draft.targetType().equals("c2c")
                    && (draft.targetAll() || !draft.targetIds().isEmpty())
                    ? "所选已绑定用户不存在或已解绑，请刷新已绑定用户列表后重试"
                    : "机器人推送目标不能为空");
        }
        BotTargetRecipient first = recipients.get(0);
        BotChannel channel = new BotChannel(existing == null ? null : id, draft.name(), draft.type(),
                draft.webhookUrl(), draft.secret(), draft.appId(), draft.appSecret(), draft.targetType(),
                first.userId());
        String site = siteName();
        Message message = testMessage("这是一条来自「" + site + "」通知管理的测试消息，收到即表示「" + draft.name()
                + "」机器人通道配置可用。");
        DeliveryResult result = deliverBot(channel, message);
        log(channel.id, draft.name(), draft.type(), EVENT_TEST, message.title, message.content,
                botTargetLabel(channel), result.ok(), result.error(), result.durationMs());
        if (!result.ok()) {
            throw new Web.HttpError(502, "notification_test_failed", "测试消息发送失败：" + result.error());
        }
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("ok", true);
        response.put("message", "测试消息已发送至「" + draft.name() + "」"
                + (recipients.size() > 1 ? "（共 " + recipients.size() + " 个目标，测试仅发送首个）" : ""));
        response.put("durationMs", result.durationMs());
        return response;
    }

    private BotDraft resolveBotDraft(Map<String, Object> body, Map<String, Object> existing) {
        boolean has = existing != null;
        String name = body.containsKey("name") ? cleanBotName(body.get("name"))
                : (has ? Authz.str(existing.get("name")) : "");
        if (name.isBlank()) throw Web.badRequest("渠道名称不能为空");
        if (body.containsKey("type") && !Authz.str(body.get("type")).trim().isEmpty()) {
            validateBotType(body.get("type"));
        }
        String type = validateBotType("qqbot");
        boolean enabled = body.containsKey("enabled") ? Authz.bool(body.get("enabled"))
                : (!has || Authz.bool(existing.get("enabled")));
        List<String> fallbackEvents = has
                ? storedEvents(existing.get("events"), List.of(WILDCARD))
                : List.of(WILDCARD);
        List<String> events = body.containsKey("events")
                ? normalizeEvents(body.get("events"), fallbackEvents) : fallbackEvents;
        String remark = body.containsKey("remark") ? cleanRemark(body.get("remark"))
                : (has ? Authz.str(existing.get("remark")) : "");
        String targetType = body.containsKey("targetType") ? cleanQqTargetType(body.get("targetType"))
                : (has ? Authz.str(existing.get("target_type")) : "");
        if (targetType.isEmpty()) throw Web.badRequest("请选择 QQ 机器人推送目标类型");
        boolean targetPatch = body.containsKey("targetId") || body.containsKey("targetIds")
                || body.containsKey("targetAll") || body.containsKey("targetType");
        String targetId;
        List<String> targetIds;
        boolean targetAll;
        if (!targetPatch && has) {
            targetId = Authz.str(existing.get("target_id")).trim();
            targetIds = parseTargetIds(existing.get("target_ids"));
            targetAll = Authz.bool(existing.get("target_all"));
        } else {
            boolean inputAll = body.containsKey("targetAll")
                    ? Authz.bool(body.get("targetAll"))
                    : (has && Authz.bool(existing.get("target_all")));
            String rawTargetId = body.containsKey("targetId")
                    ? Authz.str(body.get("targetId")).trim()
                    : (has ? Authz.str(existing.get("target_id")).trim() : "");
            if ("group".equals(targetType)) {
                LinkedHashSet<String> groupIds = new LinkedHashSet<>();
                if (body.containsKey("targetIds")) {
                    groupIds.addAll(normalizeGroupTargetIds(body.get("targetIds")));
                } else if (has) {
                    groupIds.addAll(parseTargetIds(existing.get("target_ids")));
                }
                if (body.containsKey("targetId")) {
                    groupIds.addAll(normalizeGroupTargetIds(body.get("targetId")));
                } else if (!body.containsKey("targetIds") && has) {
                    String existingTargetId = Authz.str(existing.get("target_id")).trim();
                    if (!existingTargetId.isEmpty()) groupIds.addAll(normalizeGroupTargetIds(existingTargetId));
                }
                if (groupIds.isEmpty()) {
                    throw Web.badRequest("请填写至少一个 QQ 机器人群聊目标 OpenID");
                }
                if (groupIds.size() > 50) {
                    throw Web.badRequest("单个群聊通知渠道最多选择 50 个群");
                }
                targetIds = new ArrayList<>(groupIds);
                targetId = targetIds.get(0);
                targetAll = false;
            } else if (body.containsKey("targetIds")) {
                List<String> inputIds = normalizeTargetIds(body.get("targetIds"));
                if (inputAll) {
                    targetId = "";
                    targetIds = List.of();
                    targetAll = true;
                } else if (!inputIds.isEmpty()) {
                    validateBoundTargetIds(inputIds);
                    targetId = "";
                    targetIds = inputIds;
                    targetAll = false;
                } else {
                    if (rawTargetId.isEmpty()) throw Web.badRequest("请选择已绑定用户或填写 QQ 机器人私聊目标 OpenID");
                    targetId = cleanQqTargetId(rawTargetId);
                    targetIds = List.of();
                    targetAll = false;
                }
            } else {
                List<String> existingIds = has ? parseTargetIds(existing.get("target_ids")) : List.of();
                if (inputAll) {
                    targetId = "";
                    targetIds = List.of();
                    targetAll = true;
                } else if (!existingIds.isEmpty()) {
                    validateBoundTargetIds(existingIds);
                    targetId = "";
                    targetIds = existingIds;
                    targetAll = false;
                } else {
                    if (rawTargetId.isEmpty()) throw Web.badRequest("请选择已绑定用户或填写 QQ 机器人私聊目标 OpenID");
                    targetId = cleanQqTargetId(rawTargetId);
                    targetIds = List.of();
                    targetAll = false;
                }
            }
        }
        if ("group".equals(targetType) && targetId.isEmpty() && targetIds.isEmpty()) {
            throw Web.badRequest("请填写至少一个 QQ 机器人群聊目标 OpenID");
        }
        QqCredentials creds = resolveQqCredentials();
        if (creds.appId().isEmpty() || creds.appSecret().isEmpty()) {
            throw new Web.HttpError(409, "mengli_credentials_missing", creds.message());
        }
        return new BotDraft(name, type, enabled, "", "", creds.appId(), creds.appSecret(), targetType, targetId,
                targetIds, targetAll, events, remark);
    }

    // ------------------------------------------------------------------ QQ 机器人推送目标

    private List<BotTargetRecipient> resolveTargetRecipients(String targetType, String targetId,
                                                                    List<String> targetIds, boolean targetAll) {
        List<BotTargetRecipient> recipients = new ArrayList<>();
        if ("group".equals(targetType)) {
            LinkedHashSet<String> groupIds = new LinkedHashSet<>();
            if (targetIds != null) {
                for (String item : targetIds) {
                    String id = item == null ? "" : item.trim();
                    if (!id.isEmpty()) groupIds.add(id);
                }
            }
            if (groupIds.isEmpty()) {
                String id = targetId == null ? "" : targetId.trim();
                if (!id.isEmpty()) groupIds.add(id);
            }
            for (String groupId : groupIds) {
                recipients.add(new BotTargetRecipient("", groupId));
            }
            return recipients;
        }
        if (!"c2c".equals(targetType)) return recipients;
        if (targetAll || (targetIds != null && !targetIds.isEmpty())) {
            List<Map<String, Object>> bound = boundUsers();
            Map<String, Map<String, Object>> bySiteUser = new LinkedHashMap<>();
            for (Map<String, Object> user : bound) {
                String siteUserId = Authz.str(user.get("siteUserId")).trim();
                if (!siteUserId.isEmpty()) bySiteUser.put(siteUserId, user);
            }
            if (targetAll) {
                for (Map<String, Object> user : bound) {
                    if (!Boolean.TRUE.equals(user.get("canPrivate"))) continue;
                    String userId = Authz.str(user.get("userId")).trim();
                    if (!userId.isEmpty()) {
                        recipients.add(new BotTargetRecipient(Authz.str(user.get("siteUserId")).trim(), userId));
                    }
                }
            } else {
                for (String siteUserId : targetIds) {
                    Map<String, Object> user = bySiteUser.get(siteUserId);
                    if (user == null || !Boolean.TRUE.equals(user.get("canPrivate"))) continue;
                    String userId = Authz.str(user.get("userId")).trim();
                    if (userId.isEmpty()) continue;
                    if (recipients.stream().noneMatch(r -> r.userId().equals(userId))) {
                        recipients.add(new BotTargetRecipient(siteUserId, userId));
                    }
                }
            }
        } else {
            String id = targetId == null ? "" : targetId.trim();
            if (!id.isEmpty()) recipients.add(new BotTargetRecipient("", id));
        }
        return recipients;
    }

    private static Set<String> requiredNotifyUserIds(Map<String, Object> payload) {
        Set<String> ids = new LinkedHashSet<>();
        if (payload == null) return ids;
        for (String key : List.of("notifyUserIds", "recipientUserIds", "targetUserIds", "notifyUsers")) {
            addNotifyIds(ids, payload.get(key));
        }
        return ids;
    }

    private static void addNotifyIds(Set<String> ids, Object raw) {
        if (raw instanceof List<?> list) {
            for (Object item : list) addNotifyIds(ids, item);
            return;
        }
        if (raw instanceof Map<?, ?> map) {
            Map<String, Object> value = mapOf(map);
            for (String key : List.of("siteUserId", "id", "userId")) {
                String id = Authz.str(value.get(key)).trim();
                if (!id.isEmpty() && ids.add(id)) return;
            }
            return;
        }
        if (raw == null) return;
        for (String item : String.valueOf(raw).split("[,\\s]+")) {
            String id = item.trim();
            if (!id.isEmpty()) ids.add(id);
        }
    }

    private static List<String> normalizeTargetIds(Object raw) {
        List<Object> input = new ArrayList<>();
        if (raw instanceof List<?> list) {
            input.addAll(list);
        } else if (raw != null) {
            String text = Authz.str(raw).trim();
            if (text.startsWith("[")) {
                try {
                    List<Object> parsed = Json.MAPPER.readValue(text, new TypeReference<List<Object>>() {
                    });
                    if (parsed != null) input.addAll(parsed);
                } catch (Exception e) {
                    throw Web.badRequest("已绑定用户列表格式不正确");
                }
            } else {
                for (String item : text.split("[,\\s]+")) input.add(item);
            }
        }
        LinkedHashSet<String> ids = new LinkedHashSet<>();
        for (Object item : input) {
            String id = Authz.str(item).trim();
            if (id.isEmpty()) continue;
            if (id.length() > 100 || !id.matches("^[A-Za-z0-9_-]+$")) {
                throw Web.badRequest("已绑定用户标识格式不正确");
            }
            ids.add(id);
            if (ids.size() > 200) throw Web.badRequest("一次最多选择 200 位已绑定用户");
        }
        return new ArrayList<>(ids);
    }

    private static List<String> parseTargetIds(Object raw) {
        List<String> ids = new ArrayList<>();
        if (raw == null) return ids;
        try {
            Object parsed = raw instanceof String ? Authz.parseJson(raw, null) : raw;
            if (parsed instanceof List<?> list) {
                LinkedHashSet<String> set = new LinkedHashSet<>();
                for (Object item : list) {
                    String id = Authz.str(item).trim();
                    if (id.length() >= 2 && id.length() <= 200 && validTargetIdToken(id)) set.add(id);
                }
                ids.addAll(set);
            }
        } catch (Exception ignored) {
        }
        return ids;
    }

    private static List<String> normalizeGroupTargetIds(Object raw) {
        List<String> tokens = new ArrayList<>();
        if (raw instanceof List<?> list) {
            for (Object item : list) tokens.add(Authz.str(item));
        } else if (raw != null) {
            String text = Authz.str(raw).trim();
            if (text.startsWith("[")) {
                try {
                    List<Object> parsed = Json.MAPPER.readValue(text, new TypeReference<List<Object>>() {
                    });
                    if (parsed != null) {
                        for (Object item : parsed) tokens.add(Authz.str(item));
                    }
                } catch (Exception e) {
                    throw Web.badRequest("群聊目标列表格式不正确");
                }
            } else {
                for (String item : text.split("[,，;；\\s]+")) tokens.add(item);
            }
        }
        LinkedHashSet<String> ids = new LinkedHashSet<>();
        for (String token : tokens) {
            String id = token == null ? "" : token.trim();
            if (id.isEmpty()) continue;
            String cleaned = cleanQqTargetId(id);
            if (!validTargetIdToken(cleaned)) {
                throw Web.badRequest("QQ 机器人群聊目标 OpenID 格式不正确：" + id);
            }
            ids.add(cleaned);
            if (ids.size() > 50) throw Web.badRequest("单个群聊通知渠道最多选择 50 个群");
        }
        return new ArrayList<>(ids);
    }

    private static boolean validTargetIdToken(String id) {
        return id != null && id.length() >= 2 && id.length() <= 200
                && !id.matches(".*[\\s/?#<>].*");
    }

    private void validateBoundTargetIds(List<String> targetIds) {
        LinkedHashSet<String> available = new LinkedHashSet<>();
        LinkedHashSet<String> privateAvailable = new LinkedHashSet<>();
        for (Map<String, Object> user : boundUsers()) {
            String siteUserId = Authz.str(user.get("siteUserId")).trim();
            if (siteUserId.isEmpty()) continue;
            available.add(siteUserId);
            if (Boolean.TRUE.equals(user.get("canPrivate"))
                    && !Authz.str(user.get("userId")).trim().isEmpty()) {
                privateAvailable.add(siteUserId);
            }
        }
        for (String id : targetIds) {
            if (!available.contains(id)) {
                throw Web.badRequest("所选已绑定用户不存在或已解绑，请刷新已绑定用户列表后重试");
            }
            if (!privateAvailable.contains(id)) {
                throw Web.badRequest("所选用户仅在群聊中绑定，尚未在 QQ 私聊中联系梦璃机器人（未建立好友/私聊关系），无法接收私聊主动消息");
            }
        }
    }

    private static String botTargetSummary(String appId, String targetType, String targetId,
                                           List<String> targetIds, boolean targetAll) {
        String app = appId == null ? "" : appId.trim();
        String suffix = app.isEmpty() ? "" : " · AppID " + app;
        if ("c2c".equals(targetType)) {
            if (targetAll) return "QQ 私聊 · 全部已绑定用户" + suffix;
            if (targetIds != null && !targetIds.isEmpty()) {
                return "QQ 私聊 · 已选 " + targetIds.size() + " 位绑定用户" + suffix;
            }
        }
        if ("group".equals(targetType)) {
            int count = targetIds == null ? 0 : targetIds.size();
            if (count == 0 && targetId != null && !targetId.isBlank()) count = 1;
            if (count > 1) return "QQ 群聊 · 已选 " + count + " 个群" + suffix;
        }
        return maskQqTarget(appId, targetType, targetId);
    }

    // ------------------------------------------------------------------ 梦璃机器人凭据

    /**
     * 读取 QQ 机器人 AppID / AppSecret 的优先级：
     * 1. 梦璃桥接共用的 qqbot.env（显式 QQBOT_ENV_FILE，或 ~/.config/mengli/qqbot.env、/home/swustmc/.config/mengli/qqbot.env）
     * 2. 环境变量 / .env（QQBOT_APPID + QQBOT_SECRET，兼容 QQBOT_APP_ID + QQBOT_APP_SECRET）
     * 3. 梦璃插件专用字段：plugin_data(mengli, credentials) 或 plugin_data(mengli, settings).qqbot
     *
     * 通知渠道表不再保存凭据快照，每次发送都按以上来源实时解析。
     */
    private QqCredentials resolveQqCredentials() {
        List<String> problems = new ArrayList<>();

        // 1. 梦璃桥接配置文件（与机器人桥接共用同一份明文凭据）
        for (Path file : qqbotEnvCandidates()) {
            if (!Files.isRegularFile(file)) continue;
            try {
                Map<String, String> values = parseEnvFile(Files.readAllLines(file, StandardCharsets.UTF_8));
                String appId = firstNonBlank(values.get("QQBOT_APPID"), values.get("QQBOT_APP_ID"));
                String appSecret = firstNonBlank(values.get("QQBOT_SECRET"), values.get("QQBOT_APP_SECRET"));
                if (!appId.isEmpty() && !appSecret.isEmpty()) {
                    return new QqCredentials(appId, appSecret, "qqbot_env_file", "");
                }
                problems.add("配置文件 " + file + " 缺少 " + missingCredentialFields(appId, appSecret));
            } catch (Exception e) {
                problems.add("读取配置文件 " + file + " 失败：" + errorText(e));
            }
            break;
        }

        // 2. 环境变量 / .env
        String envAppId = firstNonBlank(config.qqBotAppId);
        String envAppSecret = firstNonBlank(config.qqBotAppSecret);
        if (!envAppId.isEmpty() && !envAppSecret.isEmpty()) {
            return new QqCredentials(envAppId, envAppSecret, "env", "");
        }
        if (!envAppId.isEmpty() || !envAppSecret.isEmpty()) {
            problems.add("环境变量缺少 " + missingCredentialFields(envAppId, envAppSecret));
        }

        // 3. 梦璃插件专用字段（不做全量递归匹配）
        PluginCredentials plugin = pluginDataCredentials(problems);
        if (!plugin.appId().isEmpty() && !plugin.appSecret().isEmpty()) {
            return new QqCredentials(plugin.appId(), plugin.appSecret(), "mengli", "");
        }
        if (!plugin.appId().isEmpty() || !plugin.appSecret().isEmpty()) {
            problems.add("梦璃插件专用字段缺少 " + missingCredentialFields(plugin.appId(), plugin.appSecret()));
        }

        String message = "未找到可用的 QQ 机器人 AppID / AppSecret。已检查：梦璃桥接 qqbot.env、环境变量 "
                + "QQBOT_APPID / QQBOT_SECRET（兼容 QQBOT_APP_ID / QQBOT_APP_SECRET）、梦璃插件 "
                + "settings.qqbot 或 credentials。";
        if (!problems.isEmpty()) message += " " + String.join("；", problems);
        return new QqCredentials("", "", "missing", message);
    }

    private List<Path> qqbotEnvCandidates() {
        List<Path> files = new ArrayList<>();
        if (config.qqBotEnvFile != null && !config.qqBotEnvFile.isBlank()) {
            try {
                files.add(Path.of(config.qqBotEnvFile).toAbsolutePath().normalize());
            } catch (Exception e) {
                Log.warn("QQBOT_ENV_FILE 路径无效：" + e.getMessage());
            }
            return files;
        }
        String home = System.getProperty("user.home", "");
        if (!home.isBlank()) {
            try {
                files.add(Path.of(home, ".config", "mengli", "qqbot.env").toAbsolutePath().normalize());
            } catch (Exception ignored) {
            }
        }
        try {
            Path shared = Path.of("/home/swustmc/.config/mengli/qqbot.env");
            if (!files.contains(shared)) files.add(shared);
        } catch (Exception ignored) {
        }
        return files;
    }

    private static Map<String, String> parseEnvFile(List<String> lines) {
        Map<String, String> values = new LinkedHashMap<>();
        for (String raw : lines) {
            if (raw == null) continue;
            String line = raw.replace("\uFEFF", "").trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            if (line.startsWith("export ")) line = line.substring(7).trim();
            int eq = line.indexOf('=');
            if (eq <= 0) continue;
            String key = line.substring(0, eq).trim();
            String value = line.substring(eq + 1).trim();
            if (value.length() >= 2) {
                char first = value.charAt(0);
                char last = value.charAt(value.length() - 1);
                if ((first == '"' && last == '"') || (first == '\'' && last == '\'')) {
                    value = value.substring(1, value.length() - 1);
                }
            }
            if (!key.isEmpty()) values.put(key, value);
        }
        return values;
    }

    private PluginCredentials pluginDataCredentials(List<String> problems) {
        String appId = "";
        String appSecret = "";

        Map<String, Object> credentials = pluginDataMap("credentials", problems);
        if (credentials != null) {
            ScopedCredential scoped = scopedCredential(credentials);
            appId = scoped.appId();
            appSecret = scoped.appSecret();
            if (!appId.isEmpty() && !appSecret.isEmpty()) return new PluginCredentials(appId, appSecret);
        }

        Map<String, Object> settings = pluginDataMap("settings", problems);
        if (settings != null) {
            for (Map.Entry<String, Object> entry : settings.entrySet()) {
                if (!"qqbot".equals(normalizeCredentialKey(entry.getKey()))) continue;
                if (!(entry.getValue() instanceof Map<?, ?> nested)) continue;
                ScopedCredential scoped = scopedCredential(mapOf(nested));
                if (appId.isEmpty()) appId = scoped.appId();
                if (appSecret.isEmpty()) appSecret = scoped.appSecret();
                break;
            }
        }
        return new PluginCredentials(appId, appSecret);
    }

    private Map<String, Object> pluginDataMap(String key, List<String> problems) {
        Map<String, Object> row = db.one(
                "SELECT value FROM plugin_data WHERE plugin_id = 'mengli' AND key = ?", key);
        if (row == null) return null;
        String raw = Authz.str(row.get("value"));
        if (raw.isBlank()) return null;
        try {
            Object parsed = Json.MAPPER.readValue(raw, Object.class);
            if (parsed instanceof Map<?, ?> map) return mapOf(map);
            problems.add("梦璃插件字段 " + key + " 不是 JSON 对象");
        } catch (Exception e) {
            problems.add("解析梦璃插件字段 " + key + " 失败");
        }
        return null;
    }

    private static ScopedCredential scopedCredential(Map<String, Object> map) {
        String appId = "";
        String appSecret = "";
        for (Map.Entry<String, Object> entry : map.entrySet()) {
            String key = normalizeCredentialKey(entry.getKey());
            String value = credentialScalar(entry.getValue());
            if (value == null) continue;
            if (appId.isEmpty() && isQqAppIdKey(key)) appId = value;
            if (appSecret.isEmpty() && isQqAppSecretKey(key)) appSecret = value;
        }
        return new ScopedCredential(appId, appSecret);
    }

    private static boolean isQqAppIdKey(String key) {
        return "appid".equals(key) || "qqappid".equals(key) || "qqbotappid".equals(key);
    }

    private static boolean isQqAppSecretKey(String key) {
        return "appsecret".equals(key) || "qqappsecret".equals(key)
                || "qqbotappsecret".equals(key) || "qqbotsecret".equals(key);
    }

    private static String normalizeCredentialKey(Object key) {
        if (key == null) return "";
        return String.valueOf(key).toLowerCase(Locale.ROOT)
                .replace("_", "").replace("-", "").replace(" ", "").replace(".", "");
    }

    private static String credentialScalar(Object value) {
        if (value instanceof String || value instanceof Number || value instanceof Boolean) {
            String text = String.valueOf(value).trim();
            return text.isEmpty() ? null : text;
        }
        return null;
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.trim().isEmpty()) return value.trim();
        }
        return "";
    }

    private static String missingCredentialFields(String appId, String appSecret) {
        if (appId.isEmpty() && appSecret.isEmpty()) return "AppID 与 AppSecret";
        return appId.isEmpty() ? "AppID" : "AppSecret";
    }

    private static String credentialSourceLabel(String source) {
        if (source == null) return "未配置";
        return switch (source) {
            case "qqbot_env_file" -> "梦璃桥接配置 qqbot.env";
            case "env" -> "环境变量";
            case "mengli" -> "梦璃插件专用字段";
            default -> "未配置";
        };
    }

    // ------------------------------------------------------------------ 发送记录

    public Map<String, Object> logs(Map<String, String> query) {
        int page = Math.max(1, Users.parseInt(query.get("page"), 1));
        int perPage = Math.max(1, Math.min(100, Users.parseInt(
                query.containsKey("perPage") ? query.get("perPage") : query.get("size"), 20)));
        List<String> conditions = new ArrayList<>();
        conditions.add("event LIKE 'mail.%'");
        List<Object> params = new ArrayList<>();
        String status = query.getOrDefault("status", "").trim().toUpperCase(Locale.ROOT);
        if ("SUCCESS".equals(status) || "FAILED".equals(status)) {
            conditions.add("status = ?");
            params.add(status);
        }
        String keyword = query.getOrDefault("q", query.getOrDefault("keyword", "")).trim();
        if (!keyword.isEmpty()) {
            String pattern = Security.likePattern(keyword);
            conditions.add("(title LIKE ? ESCAPE '\\' OR content LIKE ? ESCAPE '\\' OR channel_name LIKE ? ESCAPE '\\' "
                    + "OR event LIKE ? ESCAPE '\\' OR target LIKE ? ESCAPE '\\')");
            for (int i = 0; i < 5; i++) params.add(pattern);
        }
        String where = conditions.isEmpty() ? "" : "WHERE " + String.join(" AND ", conditions);
        int total = count("SELECT COUNT(*) AS count FROM notification_logs " + where, params.toArray());
        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(perPage);
        pageParams.add((page - 1) * perPage);
        List<Map<String, Object>> rows = db.query("""
                SELECT * FROM notification_logs
                %s
                ORDER BY id DESC
                LIMIT ? OFFSET ?
                """.formatted(where), pageParams.toArray());
        List<Map<String, Object>> items = rows.stream().map(this::logView).toList();
        return Page.of(items, total, page, perPage);
    }

    public synchronized int clearLogs() {
        return db.update("DELETE FROM notification_logs WHERE event LIKE 'mail.%'");
    }

    private Map<String, Object> logView(Map<String, Object> row) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", Authz.num(row.get("id")));
        String channelId = row.get("channel_id") == null ? null : Authz.str(row.get("channel_id"));
        String channelType = Authz.str(row.get("channel_type"));
        String status = Authz.str(row.get("status"));
        item.put("channelId", channelId);
        item.put("channelName", Authz.str(row.get("channel_name")));
        item.put("channelType", channelType);
        item.put("channelTypeLabel", CHANNEL_EMAIL.equals(channelType) ? "平台邮件" : botTypeLabel(channelType));
        item.put("event", Authz.str(row.get("event")));
        item.put("eventLabel", eventLabel(Authz.str(row.get("event"))));
        item.put("title", Authz.str(row.get("title")));
        item.put("content", Authz.str(row.get("content")));
        item.put("target", Authz.str(row.get("target")));
        item.put("status", status);
        item.put("success", "SUCCESS".equals(status));
        item.put("error", row.get("error") == null ? null : Authz.str(row.get("error")));
        item.put("durationMs", Authz.num(row.get("duration_ms")));
        item.put("createdAt", Authz.str(row.get("created_at")));
        return item;
    }

    // ------------------------------------------------------------------ 事件分发

    /**
     * 将平台事件（含插件注册的通知事件）推送给所有启用的梦璃（QQ 机器人）通知渠道。
     * 该方法只入队，不阻塞调用方。
     */
    public void emit(String event, Map<String, Object> payload) {
        if (event == null || event.isBlank()) return;
        String key = event.trim();
        try {
            Map<String, Object> eventPayload = payload == null ? Map.of() : payload;
            Message message = describe(key, eventPayload);
            Set<String> requiredUserIds = requiredNotifyUserIds(eventPayload);
            if (botNotificationsAvailable()) {
                for (Map<String, Object> row : db.query(
                        "SELECT * FROM notification_bots WHERE enabled = 1 AND type = 'qqbot' ORDER BY created_at ASC, id ASC")) {
                    List<String> events = storedEvents(row.get("events"), List.of(WILDCARD));
                    if (!subscribed(events, key)) continue;
                    String targetType = Authz.str(row.get("target_type"));
                    List<BotTargetRecipient> recipients = resolveTargetRecipients(targetType,
                            Authz.str(row.get("target_id")), parseTargetIds(row.get("target_ids")),
                            Authz.bool(row.get("target_all")));
                    if (recipients.isEmpty()) continue;
                    // 按事件指定需要通知的用户筛选：群聊与手动 OpenID 目标不受影响，绑定用户仅保留命中目标。
                    if (!requiredUserIds.isEmpty() && "c2c".equals(targetType)) {
                        recipients.removeIf(recipient -> !recipient.siteUserId().isEmpty()
                                && !requiredUserIds.contains(recipient.siteUserId()));
                    }
                    if (recipients.isEmpty()) continue;
                    QqCredentials creds = resolveQqCredentials();
                    for (BotTargetRecipient recipient : recipients) {
                        BotChannel channel = new BotChannel(
                                Authz.str(row.get("id")),
                                Authz.str(row.get("name")),
                                Authz.str(row.get("type")),
                                "",
                                "",
                                creds.appId(),
                                creds.appSecret(),
                                targetType,
                                recipient.userId());
                        submit(() -> deliverBotAndLog(channel, message));
                    }
                }
            }
        } catch (Exception e) {
            Log.error("通知事件分发失败（" + key + "）：" + e.getMessage());
        }
    }

    private void submit(Runnable task) {
        try {
            executor.execute(() -> {
                try {
                    task.run();
                } catch (Exception e) {
                    Log.error("通知发送任务失败：" + e.getMessage());
                }
            });
        } catch (RejectedExecutionException e) {
            Log.warn("通知发送队列已满，已丢弃一条通知");
        }
    }

    private void deliverBotAndLog(BotChannel channel, Message message) {
        DeliveryResult result = deliverBot(channel, message);
        log(channel.id, channel.name, channel.type, message.event, message.title, message.content,
                botTargetLabel(channel), result.ok(), result.error(), result.durationMs());
        if (!result.ok()) {
            Log.warn("机器人通知发送失败（" + channel.name + "）：" + result.error());
        }
    }

    // ------------------------------------------------------------------ 机器人协议

    private DeliveryResult deliverBot(BotChannel channel, Message message) {
        if (isQqBot(channel.type)) return deliverQqBot(channel, message);
        long start = System.nanoTime();
        try {
            String titleTemplate = setting(KEY_TITLE_TEMPLATE, DEFAULT_TITLE_TEMPLATE);
            String bodyTemplate = setting(KEY_BODY_TEMPLATE, DEFAULT_BODY_TEMPLATE);
            String title = renderTitle(titleTemplate, message, "");
            String body = renderTemplate(bodyTemplate, message, null);
            String url = channel.webhookUrl;
            String payload;
            switch (channel.type) {
                case "dingtalk" -> {
                    if (!channel.secret.isBlank()) {
                        String timestamp = String.valueOf(System.currentTimeMillis());
                        String sign = dingTalkSign(timestamp, channel.secret);
                        url = appendQuery(url, "timestamp=" + timestamp + "&sign="
                                + URLEncoder.encode(sign, StandardCharsets.UTF_8));
                    }
                    String markdown = "### " + title + "\n\n" + truncate(body, 3500);
                    Map<String, Object> markdownBody = new LinkedHashMap<>();
                    markdownBody.put("title", title);
                    markdownBody.put("text", markdown);
                    Map<String, Object> root = new LinkedHashMap<>();
                    root.put("msgtype", "markdown");
                    root.put("markdown", markdownBody);
                    payload = Json.stringify(root);
                }
                case "feishu" -> {
                    Map<String, Object> root = new LinkedHashMap<>();
                    if (!channel.secret.isBlank()) {
                        String timestamp = String.valueOf(Instant.now().getEpochSecond());
                        root.put("timestamp", timestamp);
                        root.put("sign", feishuSign(timestamp, channel.secret));
                    }
                    root.put("msg_type", "text");
                    String text = title + "\n\n" + truncate(body, 3500);
                    root.put("content", Map.of("text", text));
                    payload = Json.stringify(root);
                }
                case "wecom" -> {
                    String markdown = "**" + title + "**\n" + truncateBytes(body, 3800);
                    Map<String, Object> root = new LinkedHashMap<>();
                    root.put("msgtype", "markdown");
                    root.put("markdown", Map.of("content", markdown));
                    payload = Json.stringify(root);
                }
                default -> {
                    Map<String, Object> root = new LinkedHashMap<>();
                    root.put("source", "swust-skin");
                    root.put("event", message.event);
                    root.put("eventLabel", eventLabel(message.event));
                    root.put("title", title);
                    root.put("content", body);
                    root.put("text", title + "\n\n" + body);
                    root.put("url", message.url);
                    root.put("siteName", siteName());
                    root.put("timestamp", Instant.now().toString());
                    root.put("data", message.data);
                    payload = Json.stringify(root);
                }
            }
            URI uri;
            try {
                uri = URI.create(url);
            } catch (Exception e) {
                return DeliveryResult.fail("Webhook 地址格式不正确", elapsedMs(start));
            }
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(HTTP_REQUEST_TIMEOUT)
                    .header("Content-Type", "application/json; charset=utf-8")
                    .header("User-Agent", "SWUST-Skin-Notify/1.0")
                    .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            int status = response.statusCode();
            String responseBody = response.body() == null ? "" : response.body();
            long duration = elapsedMs(start);
            if (status < 200 || status >= 300) {
                String detail = responseBody.isBlank() ? ""
                        : "：" + truncate(responseBody.replaceAll("\\s+", " ").trim(), 180);
                return DeliveryResult.fail("HTTP " + status + detail, duration);
            }
            String businessError = businessError(channel.type, responseBody);
            if (businessError != null) return DeliveryResult.fail(businessError, duration);
            return DeliveryResult.ok(duration);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return DeliveryResult.fail("发送被中断", elapsedMs(start));
        } catch (Exception e) {
            return DeliveryResult.fail(errorText(e), elapsedMs(start));
        }
    }

    // ------------------------------------------------------------------ QQ 官方机器人

    private DeliveryResult deliverQqBot(BotChannel channel, Message message) {
        long start = System.nanoTime();
        if (channel.appId == null || channel.appId.isBlank()
                || channel.appSecret == null || channel.appSecret.isBlank()) {
            return DeliveryResult.fail("未配置梦璃 QQ 机器人 AppID / AppSecret", elapsedMs(start));
        }
        try {
            String title = renderTitle(setting(KEY_TITLE_TEMPLATE, DEFAULT_TITLE_TEMPLATE), message, "");
            String body = renderTemplate(setting(KEY_BODY_TEMPLATE, DEFAULT_BODY_TEMPLATE), message, null).trim();
            String text = (title + "\n\n" + body).trim();
            String customMarkdown = message.data == null ? ""
                    : Authz.str(message.data.get("markdown")).trim();
            String markdown = customMarkdown.isEmpty() ? toQqMarkdown(title, body) : customMarkdown;
            if ("group".equals(channel.targetType)) {
                String mentionLine = groupMentionLine(channel.targetId, requiredNotifyUserIds(message.data));
                if (!mentionLine.isEmpty()) {
                    markdown = mentionLine + "\n\n" + markdown;
                    text = mentionLine + "\n" + text;
                }
            }
            List<String> chunks = splitQqMessage(markdown, 1400);
            List<String> textChunks = splitQqMessage(text, 1400);
            // QQ 官方沙箱 API 不开放群聊 / 私聊主动消息（返回 HTTP 400「沙箱环境不能访问此资源」），统一使用正式环境。
            String apiBase = config.qqBotApiBase;
            String segment = "c2c".equals(channel.targetType) ? "users" : "groups";
            String encodedTarget = URLEncoder.encode(channel.targetId, StandardCharsets.UTF_8).replace("+", "%20");
            String url = apiBase + "/v2/" + segment + "/" + encodedTarget + "/messages";
            for (int i = 0; i < chunks.size(); i++) {
                String chunk = chunks.get(i);
                Map<String, Object> markdownPayload = new LinkedHashMap<>();
                markdownPayload.put("msg_type", 2);
                markdownPayload.put("markdown", Map.of("content", chunk));
                markdownPayload.put("msg_seq", qqSequence.incrementAndGet());
                try {
                    qqApiPost(channel, url, markdownPayload);
                }
                catch (Exception markdownError) {
                    if (markdownError instanceof InterruptedException) {
                        throw markdownError;
                    }
                    // 兼容不支持原生 Markdown 的机器人/通道：失败时回退为纯文本，避免通知丢失。
                    Map<String, Object> textPayload = new LinkedHashMap<>();
                    textPayload.put("msg_type", 0);
                    textPayload.put("content", i < textChunks.size() ? textChunks.get(i) : chunk);
                    textPayload.put("msg_seq", qqSequence.incrementAndGet());
                    qqApiPost(channel, url, textPayload);
                }
            }
            return DeliveryResult.ok(elapsedMs(start));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return DeliveryResult.fail("发送被中断", elapsedMs(start));
        } catch (Exception e) {
            String error = errorText(e);
            if (error.contains("无好友关系")) {
                error = "目标用户与梦璃机器人没有 QQ 好友关系，无法发送私聊主动消息；请让用户先添加机器人好友并在 QQ 私聊中联系一次机器人后再试";
            }
            return DeliveryResult.fail(error, elapsedMs(start));
        }
    }

    /** 群聊事件指定了通知用户时，按目标群内绑定的群成员 OpenID 生成 @ 文本。 */
    private String groupMentionLine(String groupOpenId, Set<String> notifyUserIds) {
        if (notifyUserIds == null || notifyUserIds.isEmpty()) return "";
        String groupId = groupOpenId == null ? "" : groupOpenId.trim();
        if (groupId.isEmpty()) return "";
        List<String> mentionIds = new ArrayList<>();
        try {
            Map<String, Object> row = db.one(
                    "SELECT value FROM plugin_data WHERE plugin_id = 'mengli' AND key = 'bindings'");
            if (row == null) return "";
            Map<String, Object> bindings = Json.MAPPER.readValue(Authz.str(row.get("value")),
                    new TypeReference<Map<String, Object>>() {
                    });
            if (bindings == null) return "";
            for (Map.Entry<String, Object> entry : bindings.entrySet()) {
                if (!(entry.getValue() instanceof Map<?, ?> raw)) continue;
                Map<String, Object> binding = mapOf(raw);
                String bindingKey = Authz.str(binding.get("bindingKey")).trim();
                if (bindingKey.isEmpty()) bindingKey = Authz.str(entry.getKey()).trim();
                String kind = Authz.str(binding.get("kind")).trim();
                String peerId = Authz.str(binding.get("peerId")).trim();
                if (kind.isEmpty() || peerId.isEmpty()) {
                    int first = bindingKey.indexOf(':');
                    int last = bindingKey.lastIndexOf(':');
                    if (kind.isEmpty() && first > 0) kind = bindingKey.substring(0, first);
                    if (peerId.isEmpty() && first >= 0 && last > first) {
                        peerId = bindingKey.substring(first + 1, last);
                    }
                }
                if (!"group".equals(kind) || !groupId.equals(peerId)) continue;
                String siteUserId = Authz.str(binding.get("siteUserId")).trim();
                String userId = Authz.str(binding.get("userId")).trim();
                if (siteUserId.isEmpty() || !notifyUserIds.contains(siteUserId)) continue;
                if (userId.length() < 2 || userId.length() > 200 || userId.matches(".*[\\s<>/?#].*")) continue;
                if (!mentionIds.contains(userId)) {
                    mentionIds.add(userId);
                    if (mentionIds.size() >= 10) break;
                }
            }
        } catch (Exception e) {
            Log.warn("生成群聊 @ 用户文本失败：" + e.getMessage());
        }
        if (mentionIds.isEmpty()) return "";
        StringBuilder line = new StringBuilder();
        for (String id : mentionIds) {
            if (line.length() > 0) line.append(' ');
            line.append("<@!").append(id).append('>');
        }
        return line.toString();
    }

    /** 把平台默认的纯文本通知转成 QQ 机器人可渲染的 Markdown。 */
    private static String toQqMarkdown(String title, String body) {
        StringBuilder markdown = new StringBuilder();
        if (title != null && !title.isBlank()) {
            markdown.append("# ").append(title.trim()).append("\n\n");
        }
        String text = body == null ? "" : body.replace("\r\n", "\n");
        for (String line : text.split("\n", -1)) {
            String trimmed = line.strip();
            if (trimmed.startsWith("• ")) {
                markdown.append("- ").append(trimmed.substring(2)).append("\n");
            }
            else if (trimmed.startsWith("来源：")) {
                markdown.append("> ").append(trimmed).append("\n");
            }
            else if (trimmed.startsWith("查看详情：")) {
                markdown.append("[查看详情](").append(trimmed.substring(5).trim()).append(")\n");
            }
            else if (trimmed.startsWith("原文：")) {
                markdown.append("[原文](").append(trimmed.substring(3).trim()).append(")\n");
            }
            else {
                markdown.append(line).append("\n");
            }
        }
        return markdown.toString().replaceAll("\n{3,}", "\n\n").trim();
    }

    private String qqAccessToken(BotChannel channel, boolean force) throws Exception {
        String cacheKey = channel.appId + "|" + channel.appSecret;
        if (!force) {
            QqToken cached = qqTokens.get(cacheKey);
            if (cached != null && System.currentTimeMillis() < cached.expiresAt()) return cached.value();
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("appId", channel.appId);
        payload.put("clientSecret", channel.appSecret);
        HttpRequest request = HttpRequest.newBuilder(URI.create(config.qqBotTokenUrl))
                .timeout(HTTP_REQUEST_TIMEOUT)
                .header("Content-Type", "application/json; charset=utf-8")
                .header("User-Agent", "SWUST-Skin-Notify/1.0")
                .POST(HttpRequest.BodyPublishers.ofString(Json.stringify(payload), StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        String text = response.body() == null ? "" : response.body();
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IOException("QQ 机器人获取 token 失败：HTTP " + response.statusCode() + errorDetail(text));
        }
        Map<String, Object> data = parseJsonMap(text);
        String token = Authz.str(data.get("access_token")).trim();
        if (token.isEmpty()) throw new IOException("QQ 机器人 token 响应缺少 access_token");
        int ttlSeconds;
        try {
            ttlSeconds = Integer.parseInt(Authz.str(data.get("expires_in")).trim());
        } catch (NumberFormatException e) {
            ttlSeconds = 7200;
        }
        long ttlMillis = Math.max(10L, Math.max(60, ttlSeconds) - 60L) * 1000L;
        qqTokens.put(cacheKey, new QqToken(token, System.currentTimeMillis() + ttlMillis));
        return token;
    }

    private void qqApiPost(BotChannel channel, String url, Object payload) throws Exception {
        String body = Json.stringify(payload);
        for (int attempt = 0; attempt < 2; attempt++) {
            String token = qqAccessToken(channel, attempt > 0);
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(HTTP_REQUEST_TIMEOUT)
                    .header("Authorization", "QQBot " + token)
                    .header("X-Union-Appid", channel.appId)
                    .header("Content-Type", "application/json; charset=utf-8")
                    .header("User-Agent", "SWUST-Skin-Notify/1.0")
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            int status = response.statusCode();
            if (status == 401 && attempt == 0) {
                qqTokens.remove(channel.appId + "|" + channel.appSecret);
                continue;
            }
            String text = response.body() == null ? "" : response.body();
            if (status < 200 || status >= 300) {
                throw new IOException("QQ 机器人接口 HTTP " + status + errorDetail(text));
            }
            return;
        }
        throw new IOException("QQ 机器人鉴权失败");
    }

    private static List<String> splitQqMessage(String text, int limit) {
        String rest = text == null ? "" : text.trim();
        List<String> chunks = new ArrayList<>();
        while (rest.length() > limit && chunks.size() < 8) {
            int cut = rest.lastIndexOf('\n', limit);
            if (cut < limit / 2) cut = limit;
            if (cut > 0 && Character.isHighSurrogate(rest.charAt(cut - 1))) cut--;
            chunks.add(rest.substring(0, cut).trim());
            rest = rest.substring(cut).trim();
        }
        if (rest.length() > limit) rest = rest.substring(0, limit - 1) + "…";
        if (!rest.isEmpty()) chunks.add(rest);
        return chunks.isEmpty() ? List.of("（空消息）") : chunks;
    }

    private static Map<String, Object> parseJsonMap(String text) {
        if (text == null || text.isBlank()) return Map.of();
        try {
            Map<String, Object> map = Json.MAPPER.readValue(text, new TypeReference<Map<String, Object>>() {
            });
            return map == null ? Map.of() : map;
        } catch (Exception e) {
            return Map.of();
        }
    }

    private static String errorDetail(String body) {
        if (body == null || body.isBlank()) return "";
        Map<String, Object> map = parseJsonMap(body);
        String detail = Authz.str(map.get("message"));
        if (detail.isBlank()) detail = Authz.str(map.get("msg"));
        if (detail.isBlank()) detail = Authz.str(map.get("error"));
        if (detail.isBlank()) detail = body.replaceAll("\\s+", " ").trim();
        detail = truncate(detail, 180);
        return detail.isBlank() ? "" : "：" + detail;
    }

    private static boolean isQqBot(String type) {
        return "qqbot".equals(type);
    }

    static String botTargetLabel(BotChannel channel) {
        if (isQqBot(channel.type)) {
            return maskQqTarget(channel.appId, channel.targetType, channel.targetId);
        }
        return maskUrl(channel.webhookUrl);
    }

    static String maskQqTarget(String appId, String targetType, String targetId) {
        String kind = "c2c".equals(targetType) ? "私聊" : "群聊";
        String id = targetId == null ? "" : targetId.trim();
        if (id.length() > 7) id = id.substring(0, 4) + "…" + id.substring(id.length() - 2);
        String app = appId == null ? "" : appId.trim();
        return "QQ " + kind + " · " + (id.isEmpty() ? "未设置" : id)
                + (app.isEmpty() ? "" : " · AppID " + app);
    }

    private static String businessError(String type, String body) {
        if (body == null || body.isBlank()) return null;
        Map<String, Object> map;
        try {
            map = Json.MAPPER.readValue(body, new TypeReference<Map<String, Object>>() {
            });
        } catch (Exception e) {
            return null;
        }
        switch (type) {
            case "dingtalk", "wecom" -> {
                if (map.get("errcode") != null && Authz.num(map.get("errcode")) != 0) {
                    String msg = Authz.str(map.get("errmsg"));
                    return "机器人返回错误 " + Authz.str(map.get("errcode")) + (msg.isBlank() ? "" : "：" + msg);
                }
            }
            case "feishu" -> {
                Object code = map.containsKey("code") ? map.get("code") : map.get("StatusCode");
                if (code != null && Authz.num(code) != 0) {
                    String msg = Authz.str(map.containsKey("msg") ? map.get("msg") : map.get("StatusMessage"));
                    return "机器人返回错误 " + Authz.str(code) + (msg.isBlank() ? "" : "：" + msg);
                }
            }
            default -> {
                return null;
            }
        }
        return null;
    }

    private static String dingTalkSign(String timestamp, String secret) throws Exception {
        String stringToSign = timestamp + "\n" + secret;
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return Base64.getEncoder().encodeToString(mac.doFinal(stringToSign.getBytes(StandardCharsets.UTF_8)));
    }

    private static String feishuSign(String timestamp, String secret) throws Exception {
        String stringToSign = timestamp + "\n" + secret;
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(stringToSign.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return Base64.getEncoder().encodeToString(mac.doFinal(new byte[0]));
    }

    private static String appendQuery(String url, String query) {
        return url + (url.contains("?") ? "&" : "?") + query;
    }

    // ------------------------------------------------------------------ 事件内容

    private Message describe(String event, Map<String, Object> payload) {
        Map<String, String> vars = new LinkedHashMap<>();
        Map<String, Object> data = payload;
        String url = config.baseUrl;
        String title;
        String content;
        switch (event) {
            case "user.registered" -> {
                Map<String, Object> user = firstMap(payload.get("user"), payload);
                String username = Authz.str(user.get("username")).trim();
                String nickname = Authz.str(user.get("nickname")).trim();
                String email = Authz.str(user.get("email")).trim();
                String userId = Authz.str(user.get("id")).trim();
                String display = displayName(nickname, username);
                title = "新用户注册";
                content = joinLines(
                        displayWithHandle(display, username) + " 已完成注册。",
                        email.isEmpty() ? null : "邮箱：" + email,
                        userId.isEmpty() ? null : "用户 ID：" + userId);
                putUserVars(vars, user);
                vars.put("userId", userId);
                url = config.baseUrl + "/#/admin/users";
            }
            case "user.password_reset" -> {
                Map<String, Object> user = firstMap(payload.get("user"), payload);
                String username = Authz.str(user.get("username")).trim();
                String nickname = Authz.str(user.get("nickname")).trim();
                String email = Authz.str(user.get("email")).trim();
                String display = displayName(nickname, username);
                title = "密码重置提醒";
                content = joinLines(
                        displayWithHandle(display, username) + " 刚刚通过邮箱验证重置了账号密码。",
                        email.isEmpty() ? null : "邮箱：" + email,
                        "如非本人操作，请及时检查账号安全。");
                putUserVars(vars, user);
                url = config.baseUrl + "/#/admin/users";
            }
            case "user.email.changed" -> {
                Map<String, Object> user = firstMap(payload.get("user"), payload);
                String username = Authz.str(user.get("username")).trim();
                String nickname = Authz.str(user.get("nickname")).trim();
                String display = displayName(nickname, username);
                String oldEmail = Authz.str(user.get("oldEmail")).trim();
                String newEmail = Authz.str(user.get("newEmail")).trim();
                if (newEmail.isEmpty()) newEmail = Authz.str(user.get("email")).trim();
                title = "邮箱变更提醒";
                content = joinLines(
                        displayWithHandle(display, username) + " 更换了账号邮箱。",
                        oldEmail.isEmpty() ? null : "原邮箱：" + oldEmail,
                        newEmail.isEmpty() ? null : "新邮箱：" + newEmail);
                putUserVars(vars, user);
                vars.put("email", newEmail);
                url = config.baseUrl + "/#/admin/users";
            }
            case "texture.uploaded" -> {
                Map<String, Object> texture = firstMap(payload.get("texture"), Map.of());
                Map<String, Object> user = firstMap(payload.get("user"), firstMap(texture.get("uploader"), Map.of()));
                String username = Authz.str(user.get("username")).trim();
                String nickname = Authz.str(user.get("nickname")).trim();
                String display = displayName(nickname, username);
                String name = Authz.str(texture.get("name")).trim();
                String type = Authz.str(texture.get("type")).trim();
                String typeLabel = "cape".equals(type) ? "披风" : "皮肤";
                boolean isPublic = Authz.bool(texture.get("isPublic"));
                title = "新材质上传";
                content = joinLines(
                        displayWithHandle(display, username) + " 上传了新的" + typeLabel + "「"
                                + (name.isEmpty() ? "未命名" : name) + "」。",
                        "可见性：" + (isPublic ? "公开" : "私有"));
                putUserVars(vars, user);
                vars.put("textureName", name);
                vars.put("textureType", typeLabel);
                vars.put("textureVisibility", isPublic ? "公开" : "私有");
                url = config.baseUrl + "/#/admin/textures";
            }
            case "player.created" -> {
                Map<String, Object> player = firstMap(payload.get("player"), Map.of());
                Map<String, Object> user = firstMap(payload.get("user"), firstMap(player.get("owner"), Map.of()));
                String username = Authz.str(user.get("username")).trim();
                String nickname = Authz.str(user.get("nickname")).trim();
                String display = displayName(nickname, username);
                String playerName = Authz.str(player.get("name")).trim();
                title = "新角色创建";
                content = displayWithHandle(display, username) + " 创建了新的游戏角色「"
                        + (playerName.isEmpty() ? "未命名" : playerName) + "」。";
                putUserVars(vars, user);
                vars.put("playerName", playerName);
                url = config.baseUrl + "/#/admin/players";
            }
            case EVENT_TEST -> {
                title = "测试通知";
                content = "这是一条来自「" + siteName() + "」通知管理的测试消息。";
            }
            default -> {
                String label = eventLabel(event);
                String customTitle = Authz.str(payload.get("title")).trim();
                String customContent = Authz.str(payload.get("content")).trim();
                if (customContent.isEmpty()) customContent = Authz.str(payload.get("message")).trim();
                title = customTitle.isEmpty() ? label : customTitle;
                content = customContent.isEmpty()
                        ? "事件 " + event + " 触发了通知。\n" + truncate(Json.stringify(payload), 1200)
                        : customContent;
                String customUrl = Authz.str(payload.get("url")).trim();
                if (!customUrl.isEmpty()) url = customUrl;
                for (Map.Entry<String, Object> entry : payload.entrySet()) {
                    if (entry.getValue() instanceof String || entry.getValue() instanceof Number
                            || entry.getValue() instanceof Boolean) {
                        String value = String.valueOf(entry.getValue()).trim();
                        if (!value.isEmpty()) vars.putIfAbsent(entry.getKey(), value);
                    }
                }
            }
        }
        return new Message(event, title, content, url, data, vars);
    }

    private Message testMessage(String content) {
        return new Message(EVENT_TEST, "测试通知", content, config.baseUrl, Map.of(), new LinkedHashMap<>());
    }

    private static void putUserVars(Map<String, String> vars, Map<String, Object> user) {
        vars.put("username", Authz.str(user.get("username")).trim());
        vars.put("nickname", Authz.str(user.get("nickname")).trim());
        vars.put("email", Authz.str(user.get("email")).trim());
    }

    private static String displayName(String nickname, String username) {
        if (!nickname.isBlank()) return nickname;
        return username.isBlank() ? "用户" : username;
    }

    private static String displayWithHandle(String display, String username) {
        return username.isBlank() ? display : display + "（@" + username + "）";
    }

    private static String joinLines(String... lines) {
        StringJoiner joiner = new StringJoiner("\n");
        for (String line : lines) {
            if (line != null && !line.isBlank()) joiner.add(line);
        }
        return joiner.toString();
    }

    private static Map<String, Object> firstMap(Object first, Object fallback) {
        Map<String, Object> a = mapOf(first);
        if (!a.isEmpty()) return a;
        return mapOf(fallback);
    }

    private static Map<String, Object> mapOf(Object value) {
        if (!(value instanceof Map<?, ?> map)) return Map.of();
        Map<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            result.put(String.valueOf(entry.getKey()), entry.getValue());
        }
        return result;
    }

    // ------------------------------------------------------------------ 模板渲染

    private String renderTitle(String template, Message message, String recipient) {
        String title = renderTemplate(template, message, recipient)
                .replace("\r", " ").replace("\n", " ").replaceAll("\\s+", " ").trim();
        if (title.isEmpty()) title = message.title == null || message.title.isBlank() ? "通知" : message.title;
        return truncate(title, 240);
    }

    private String renderBody(String template, Message message, String recipient) {
        return renderTemplate(template, message, recipient).trim();
    }

    private String renderEmailHtml(String template, Message message, String recipient) {
        String text = renderBody(template, message, recipient);
        String html = escapeHtml(text).replace("\r\n", "\n").replace("\n", "<br>");
        String site = escapeHtml(siteName());
        return """
                <!doctype html>
                <html lang="zh-CN">
                <body style="margin:0;padding:24px;background:#f3f7fb;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI','Microsoft YaHei',sans-serif;color:#1d2b3a">
                  <div style="max-width:600px;margin:0 auto;padding:28px 30px;background:#ffffff;border:1px solid #dbe6f0;border-radius:14px">
                    <p style="margin:0 0 14px;font-size:12px;letter-spacing:2px;color:#5b7892">%s · 通知</p>
                    <div style="font-size:14px;line-height:1.8;color:#1f2d3d">%s</div>
                    <p style="margin:22px 0 0;padding-top:14px;border-top:1px solid #e6eef5;color:#7a8794;font-size:12px">此邮件由 %s 通知管理自动发送，请勿直接回复。</p>
                  </div>
                </body>
                </html>
                """.formatted(site, html, site);
    }

    private String renderTemplate(String template, Message message, String recipient) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("siteName", siteName());
        values.put("title", message.title == null ? "" : message.title);
        values.put("content", message.content == null ? "" : message.content);
        values.put("event", message.event == null ? "" : message.event);
        values.put("eventLabel", eventLabel(message.event));
        values.put("time", DISPLAY_TIME.format(Instant.now()));
        values.put("url", message.url == null ? "" : message.url);
        values.put("recipient", recipient == null ? "" : recipient);
        values.put("username", "");
        values.put("nickname", "");
        values.put("email", "");
        values.put("userId", "");
        values.put("textureName", "");
        values.put("textureType", "");
        values.put("textureVisibility", "");
        values.put("playerName", "");
        values.put("ownerName", "");
        values.putAll(message.vars);
        String result = template == null ? "" : template;
        for (Map.Entry<String, String> entry : values.entrySet()) {
            result = result.replace("{" + entry.getKey() + "}", entry.getValue() == null ? "" : entry.getValue());
        }
        return result;
    }

    // ------------------------------------------------------------------ 配置读取与校验

    private String setting(String key, String fallback) {
        Map<String, Object> row = db.one("SELECT value FROM settings WHERE key = ?", key);
        return row == null ? fallback : Authz.str(row.get("value"));
    }

    private static boolean subscribed(List<String> events, String event) {
        for (String item : events) {
            if (WILDCARD.equals(item) || item.equalsIgnoreCase(event)) return true;
        }
        return false;
    }

    private static List<String> normalizeEvents(Object raw, List<String> fallback) {
        if (raw == null) return new ArrayList<>(fallback);
        List<String> input = new ArrayList<>();
        if (raw instanceof List<?> list) {
            for (Object item : list) input.add(Authz.str(item));
        } else if (raw instanceof Boolean bool) {
            if (bool) input.add(WILDCARD);
        } else {
            for (String item : Authz.str(raw).split("[,\\s]+")) input.add(item);
        }
        LinkedHashSet<String> events = new LinkedHashSet<>();
        for (String item : input) {
            String key = item.trim().toLowerCase(Locale.ROOT);
            if (key.isEmpty()) continue;
            if (WILDCARD.equals(key)) return List.of(WILDCARD);
            if (key.length() > 80 || !key.matches("^[a-z][a-z0-9_-]*(\\.[a-z0-9_-]+)*$")) {
                throw Web.badRequest("不支持的通知事件：" + item.trim());
            }
            events.add(key);
            if (events.size() > 64) break;
        }
        return new ArrayList<>(events);
    }

    private static List<String> storedEvents(Object raw, List<String> fallback) {
        try {
            Object parsed = Authz.parseJson(raw, null);
            if (parsed instanceof List<?>) return normalizeEvents(parsed, fallback);
        } catch (RuntimeException ignored) {
        }
        return new ArrayList<>(fallback);
    }

    private static List<String> parseEvents(String json) {
        return parseStoredList(json).stream()
                .map(item -> item.trim().toLowerCase(Locale.ROOT))
                .filter(item -> !item.isEmpty())
                .toList();
    }

    private static List<String> parseStoredList(String json) {
        try {
            List<Object> parsed = Json.MAPPER.readValue(json == null ? "[]" : json, new TypeReference<List<Object>>() {
            });
            List<String> result = new ArrayList<>();
            for (Object item : parsed) result.add(Authz.str(item));
            return result;
        } catch (Exception e) {
            return List.of();
        }
    }

    private static String normalizeTemplate(Object raw, int max, String label, String fallback) {
        String text = raw == null ? "" : String.valueOf(raw).replace("\r\n", "\n").trim();
        if (text.isEmpty()) return fallback;
        if (text.length() > max) throw Web.badRequest(label + "不能超过 " + max + " 个字符");
        return text;
    }

    private static String cleanLine(String value, int max, String label) {
        String text = value == null ? "" : value.trim();
        if (text.indexOf('\r') >= 0 || text.indexOf('\n') >= 0) throw Web.badRequest(label + "不能包含换行");
        if (text.length() > max) throw Web.badRequest(label + "不能超过 " + max + " 个字符");
        return text;
    }

    private static String cleanBotName(Object raw) {
        String name = Security.sanitize(Authz.str(raw), 60);
        if (name.isEmpty()) throw Web.badRequest("渠道名称不能为空");
        return name;
    }

    private static String cleanRemark(Object raw) {
        return Security.sanitize(Authz.str(raw), 200);
    }

    private static String cleanSecret(Object raw) {
        String secret = Authz.str(raw).trim();
        if (secret.length() > 500) throw Web.badRequest("签名密钥不能超过 500 个字符");
        return secret;
    }

    private static String cleanAppId(Object raw) {
        String value = Authz.str(raw).trim();
        if (value.isEmpty()) throw Web.badRequest("请填写 QQ 机器人 AppID");
        if (value.length() > 64 || !value.matches("^[A-Za-z0-9_-]{3,64}$")) {
            throw Web.badRequest("QQ 机器人 AppID 格式不正确");
        }
        return value;
    }

    private static String cleanQqTargetType(Object raw) {
        String value = Authz.str(raw).trim().toLowerCase(Locale.ROOT);
        if (!"group".equals(value) && !"c2c".equals(value)) {
            throw Web.badRequest("QQ 机器人推送目标类型不合法");
        }
        return value;
    }

    private static String cleanQqTargetId(Object raw) {
        String value = Authz.str(raw).trim();
        if (value.isEmpty()) throw Web.badRequest("请填写 QQ 机器人目标 OpenID");
        if (value.length() < 2 || value.length() > 200 || value.matches(".*[\\s/?#].*")) {
            throw Web.badRequest("QQ 机器人目标 OpenID 格式不正确");
        }
        return value;
    }

    private static String validateBotType(Object raw) {
        String type = Authz.str(raw).trim().toLowerCase(Locale.ROOT);
        if (!BOT_TYPES.containsKey(type)) throw Web.badRequest("不支持的机器人类型");
        return type;
    }

    private static String validateWebhookUrl(String raw) {
        String url = raw == null ? "" : raw.trim();
        if (url.isEmpty()) throw Web.badRequest("Webhook 地址不能为空");
        if (url.length() > 2000) throw Web.badRequest("Webhook 地址过长");
        URI uri;
        try {
            uri = new URI(url);
        } catch (Exception e) {
            throw Web.badRequest("Webhook 地址格式不正确");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            throw Web.badRequest("Webhook 地址必须以 http:// 或 https:// 开头");
        }
        if (uri.getHost() == null || uri.getHost().isBlank()) throw Web.badRequest("Webhook 地址缺少主机名");
        if (uri.getUserInfo() != null) throw Web.badRequest("Webhook 地址不能包含用户名或密码");
        return url;
    }

    private static int intInRange(Object raw, int fallback, int min, int max, String label) {
        if (raw == null || String.valueOf(raw).isBlank()) return fallback;
        int value;
        try {
            value = Integer.parseInt(String.valueOf(raw).trim());
        } catch (NumberFormatException e) {
            throw Web.badRequest(label + "必须是整数");
        }
        if (value < min || value > max) throw Web.badRequest(label + "需在 " + min + "–" + max + " 之间");
        return value;
    }

    private Map<String, Object> botRow(String id) {
        if (id == null || id.isBlank()) return null;
        return db.one("SELECT * FROM notification_bots WHERE id = ? AND type = 'qqbot'", id);
    }

    // ------------------------------------------------------------------ 记录与工具

    private void log(String channelId, String channelName, String channelType, String event,
                     String title, String content, String target, boolean success, String error, long durationMs) {
        try {
            db.update("""
                    INSERT INTO notification_logs
                    (channel_id, channel_name, channel_type, event, title, content, target, status, error, duration_ms, created_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, channelId, truncate(channelName, 120), channelType, event, truncate(title, 240),
                    truncate(content, 2000), truncate(target, 300), success ? "SUCCESS" : "FAILED",
                    error == null ? null : truncate(error, 500), durationMs, Security.isoNow());
            db.update("DELETE FROM notification_logs WHERE event NOT LIKE 'mail.%' AND id NOT IN "
                    + "(SELECT id FROM notification_logs WHERE event NOT LIKE 'mail.%' ORDER BY id DESC LIMIT "
                    + MAX_LOGS + ")");
        } catch (Exception e) {
            Log.error("写入通知记录失败：" + e.getMessage());
        }
    }

    private int count(String sql, Object... params) {
        Map<String, Object> row = db.one(sql, params);
        return row == null ? 0 : Authz.num(row.get("count"));
    }

    private String testEmailFor(AuthUser operator) {
        if (operator != null && Security.validEmail(operator.email)) return operator.email;
        return config.adminEmail == null ? "" : config.adminEmail;
    }

    private String siteName() {
        String shortName = Authz.str(Settings.get(db, "site_short_name")).trim();
        if (!shortName.isEmpty()) return shortName;
        String name = Authz.str(Settings.get(db, "site_name")).trim();
        return name.isEmpty() ? "星空社" : name;
    }

    private String eventLabel(String event) {
        if (event == null) return "";
        if (MailService.isMailEvent(event)) return MailService.eventLabel(event);
        if (EVENT_TEST.equals(event)) return "测试通知";
        for (EventDef def : EVENTS) {
            if (def.key().equals(event)) return def.label();
        }
        PluginEvent pluginEvent = pluginEvents.get(event);
        if (pluginEvent != null) return pluginEvent.label();
        return event;
    }

    private static String botTypeLabel(String type) {
        BotType botType = BOT_TYPES.get(type);
        return botType == null ? type : botType.label();
    }

    private static long elapsedMs(long startNanos) {
        return Math.max(0, (System.nanoTime() - startNanos) / 1_000_000L);
    }

    private static String truncate(String value, int max) {
        if (value == null) return "";
        return value.length() <= max ? value : value.substring(0, max);
    }

    private static String truncateBytes(String value, int maxBytes) {
        if (value == null) return "";
        if (value.getBytes(StandardCharsets.UTF_8).length <= maxBytes) return value;
        StringBuilder builder = new StringBuilder();
        int bytes = 0;
        for (int i = 0; i < value.length(); ) {
            int cp = value.codePointAt(i);
            int size = new String(Character.toChars(cp)).getBytes(StandardCharsets.UTF_8).length;
            if (bytes + size > maxBytes - 3) break;
            builder.appendCodePoint(cp);
            bytes += size;
            i += Character.charCount(cp);
        }
        return builder + "…";
    }

    private static String errorText(Throwable error) {
        Throwable cause = error;
        while (cause.getCause() != null && cause.getCause() != cause) cause = cause.getCause();
        String message = cause.getMessage();
        if (message == null || message.isBlank()) message = cause.getClass().getSimpleName();
        return truncate(message.trim(), 300);
    }

    private static String escapeHtml(String value) {
        return String.valueOf(value == null ? "" : value)
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }

    static String maskEmail(String email) {
        if (email == null || email.isBlank()) return "—";
        int at = email.indexOf('@');
        if (at <= 0) return "…";
        return email.charAt(0) + "***" + email.substring(at);
    }

    static String maskUrl(String raw) {
        try {
            URI uri = URI.create(raw == null ? "" : raw);
            String host = uri.getHost();
            if (host == null) return "…";
            String path = uri.getRawPath() == null ? "" : uri.getRawPath();
            if (!path.isEmpty()) {
                int slash = path.lastIndexOf('/');
                String last = path.substring(slash + 1);
                if (last.length() > 4) path = path.substring(0, slash + 1) + last.substring(0, 4) + "…";
            }
            String query = uri.getRawQuery();
            String maskedQuery = "";
            if (query != null && !query.isEmpty()) {
                StringJoiner joiner = new StringJoiner("&");
                for (String pair : query.split("&")) {
                    int eq = pair.indexOf('=');
                    joiner.add((eq >= 0 ? pair.substring(0, eq) : pair) + "=…");
                }
                maskedQuery = "?" + joiner;
            }
            int port = uri.getPort();
            return uri.getScheme() + "://" + host + (port > 0 ? ":" + port : "") + path + maskedQuery;
        } catch (Exception e) {
            return "…";
        }
    }

    // ------------------------------------------------------------------ 数据载体

    private record EventDef(String key, String label, String description) {
    }

    private record PluginEvent(String key, String label, String description, String pluginId) {
    }

    private record QqCredentials(String appId, String appSecret, String source, String message) {
    }

    private record PluginCredentials(String appId, String appSecret) {
    }

    private record ScopedCredential(String appId, String appSecret) {
    }

    private record BotType(String value, String label, String hint, boolean needsSecret) {
    }

    private record TemplateVar(String key, String label) {
    }

    private record BotChannel(String id, String name, String type, String webhookUrl, String secret,
                              String appId, String appSecret, String targetType, String targetId) {
    }

    private record BotDraft(String name, String type, boolean enabled, String webhookUrl, String secret,
                            String appId, String appSecret, String targetType, String targetId,
                            List<String> targetIds, boolean targetAll, List<String> events, String remark) {
    }

    private record BotTargetRecipient(String siteUserId, String userId) {
    }

    private record QqToken(String value, long expiresAt) {
    }

    private record Message(String event, String title, String content, String url,
                           Map<String, Object> data, Map<String, String> vars) {
    }

    private record DeliveryResult(boolean ok, String error, long durationMs) {
        static DeliveryResult ok(long durationMs) {
            return new DeliveryResult(true, null, durationMs);
        }

        static DeliveryResult fail(String error, long durationMs) {
            return new DeliveryResult(false, error == null || error.isBlank() ? "发送失败" : error, durationMs);
        }
    }
}
