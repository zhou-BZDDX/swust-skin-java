package cn.edu.swust.mc.skin;

import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class MailService {
    public static final String EVENT_SEND = "mail.send";
    public static final String EVENT_TEST = "mail.test";
    public static final String EVENT_VERIFY_REGISTER = "mail.verify.register";
    public static final String EVENT_VERIFY_RESET = "mail.verify.reset";
    public static final String EVENT_VERIFY_CHANGE_PASSWORD = "mail.verify.change_password";
    public static final String EVENT_VERIFY_CHANGE_EMAIL = "mail.verify.change_email";
    public static final String KEY_USER_SEND_LIMIT = "notify_email_user_send_limit";
    public static final String KEY_RECEIVE_LIMIT = "notify_email_receive_limit";
    public static final String KEY_PLATFORM_SEND_LIMIT = "notify_email_send_limit";
    public static final int DEFAULT_DAILY_LIMIT = 10;
    private static final int MAX_DAILY_LIMIT = 1000;
    private static final int CONNECT_TIMEOUT_MS = 10000;
    private static final int READ_TIMEOUT_MS = 15000;
    private static final int MAX_LOGS = 1000;
    private static final String CHANNEL_NAME = "平台邮件";
    private static final String CHANNEL_TYPE = "email";

    private final Config config;
    private final Database db;

    public MailService(Config config) {
        this(config, null);
    }

    public MailService(Config config, Database db) {
        this.config = config;
        this.db = db;
        if (db != null) reload();
    }

    /** 重新读取后台保存的 SMTP 配置；未保存的项回退到环境变量。 */
    public void reload() {
        if (db == null) return;
        Map<String, String> overrides = new LinkedHashMap<>();
        for (String key : List.of("mail_enabled", "mail_host", "mail_port", "mail_ssl",
                "mail_username", "mail_password", "mail_from", "mail_from_name")) {
            Map<String, Object> row = db.one("SELECT value FROM settings WHERE key = ?", key);
            if (row != null) overrides.put(key, Authz.str(row.get("value")));
        }
        config.applyMailOverrides(overrides);
    }

    public boolean enabled() {
        return config.mailEnabled;
    }

    /** SMTP 是否已启用且必要配置完整，可用于实际发信。 */
    public boolean ready() {
        return enabled() && configured();
    }

    /** 发信所需 SMTP 配置是否完整（不考虑服务开关）。 */
    public boolean configured() {
        return config.mailHost != null && !config.mailHost.isBlank()
                && config.mailPort > 0
                && config.mailUsername != null && !config.mailUsername.isBlank()
                && config.mailPassword != null && !config.mailPassword.isBlank()
                && config.mailFrom != null && config.mailFrom.indexOf('@') > 0 && !hasLineBreak(config.mailFrom);
    }

    public enum VerifyPurpose {
        REGISTER("注册验证码", "你正在注册社团皮肤站账号，本次邮箱验证码为：", EVENT_VERIFY_REGISTER),
        RESET_PASSWORD("找回密码验证码", "你正在找回社团皮肤站账号密码，本次邮箱验证码为：", EVENT_VERIFY_RESET),
        CHANGE_PASSWORD("修改密码验证码", "你正在修改社团皮肤站账号密码，本次邮箱验证码为：", EVENT_VERIFY_CHANGE_PASSWORD),
        CHANGE_EMAIL("更换邮箱验证码", "你正在更换社团皮肤站账号的邮箱，本次邮箱验证码为：", EVENT_VERIFY_CHANGE_EMAIL);

        private final String subject;
        private final String action;
        private final String event;

        VerifyPurpose(String subject, String action, String event) {
            this.subject = subject;
            this.action = action;
            this.event = event;
        }
    }

    public static String eventLabel(String event) {
        if (event == null) return "";
        return switch (event) {
            case EVENT_SEND -> "平台邮件";
            case EVENT_TEST -> "测试邮件";
            case EVENT_VERIFY_REGISTER -> "注册验证码";
            case EVENT_VERIFY_RESET -> "找回密码验证码";
            case EVENT_VERIFY_CHANGE_PASSWORD -> "修改密码验证码";
            case EVENT_VERIFY_CHANGE_EMAIL -> "更换邮箱验证码";
            default -> event;
        };
    }

    public static boolean isMailEvent(String event) {
        return event != null && event.startsWith("mail.");
    }

    public void sendVerificationCode(String to, String code, int minutes,
                                     String siteName, String siteShortName) throws IOException {
        sendVerificationCode(to, code, minutes, siteName, siteShortName, VerifyPurpose.REGISTER);
    }

    public void sendVerificationCode(String to, String code, int minutes,
                                     String siteName, String siteShortName,
                                     VerifyPurpose purpose) throws IOException {
        sendVerificationCode(to, code, minutes, siteName, siteShortName, purpose, null);
    }

    /**
     * 发送验证码邮件。
     *
     * @param senderKey 触发发送的用户 / 请求身份（如 user:123、email:a@b.com），用于单用户单日发送上限；
     *                  为 null 时只校验单邮箱与平台上限。
     */
    public void sendVerificationCode(String to, String code, int minutes,
                                     String siteName, String siteShortName,
                                     VerifyPurpose purpose, String senderKey) throws IOException {
        VerifyPurpose kind = purpose == null ? VerifyPurpose.REGISTER : purpose;
        String shortName = siteShortName == null || siteShortName.isBlank() ? "星空社" : siteShortName;
        String title = siteName == null || siteName.isBlank() ? "星空社皮肤站" : siteName;
        String html = verificationHtml(title, code, minutes, kind.action);
        String subject = "【" + shortName + "】" + kind.subject;
        sendLogged(kind.event, subject, to, subject, html,
                kind.subject + "，验证码 " + minutes + " 分钟内有效，请勿泄露给他人。", senderKey, true);
    }

    /** 通过平台邮件服务发送任意 HTML 邮件（用于插件或平台其他模块），发送结果会记入通知记录。 */
    public void send(String to, String subject, String html) throws IOException {
        send(to, null, subject, html);
    }

    /**
     * 以指定发送身份通过平台邮件服务发送 HTML 邮件。
     *
     * @param senderKey 触发发送的用户 / 插件身份，用于单用户单日发送上限；为 null 时只校验单邮箱与平台上限。
     */
    public void send(String senderKey, String to, String subject, String html) throws IOException {
        sendLogged(EVENT_SEND, subject, to, subject, html, "通过平台邮件服务外发的 HTML 邮件。", senderKey, true);
    }

    /** 发送通知管理中的测试邮件，成功或失败都会记入通知记录，但不计入发送限额。 */
    public void sendTest(String to, String subject, String html) throws IOException {
        sendLogged(EVENT_TEST, subject, to, subject, html, "通知管理测试邮件，用于验证 SMTP 配置与邮件服务可用。", null, false);
    }

    private void sendLogged(String event, String logTitle, String to, String subject, String html, String content,
                            String senderKey, boolean enforceQuotas) throws IOException {
        long start = System.nanoTime();
        boolean success = false;
        String error = null;
        try {
            if (enforceQuotas) {
                String quotaError = consumeQuota(senderKey, to);
                if (quotaError != null) throw new IOException(quotaError);
            }
            deliver(to, subject, html);
            success = true;
        } catch (Exception e) {
            error = errorText(e);
            if (e instanceof IOException io) throw io;
            throw new IOException(error, e);
        } finally {
            long durationMs = Math.max(0, (System.nanoTime() - start) / 1_000_000L);
            logMail(event, logTitle, to, content, success, error, durationMs);
        }
    }

    /** 今日平台已发送邮件数（按平台单日发送上限计数，不含测试邮件）。 */
    public int platformSentToday() {
        if (db == null) return 0;
        try {
            return quotaUsed(LocalDate.now().toString(), "send_platform", "*");
        } catch (Exception e) {
            return 0;
        }
    }

    private synchronized String consumeQuota(String senderKey, String recipient) {
        if (db == null) return null;
        int userLimit = dailyLimit(KEY_USER_SEND_LIMIT);
        int receiveLimit = dailyLimit(KEY_RECEIVE_LIMIT);
        int platformLimit = dailyLimit(KEY_PLATFORM_SEND_LIMIT);
        String day = LocalDate.now().toString();
        String emailKey = normalizeQuotaKey(recipient);
        String userKey = normalizeQuotaKey(senderKey);
        if (!emailKey.isEmpty() && quotaUsed(day, "receive_email", emailKey) >= receiveLimit) {
            return "该邮箱今日接收邮件已达上限（" + receiveLimit + " 封）";
        }
        if (!userKey.isEmpty() && quotaUsed(day, "send_user", userKey) >= userLimit) {
            return "当前用户今日发送邮件已达上限（" + userLimit + " 封）";
        }
        if (quotaUsed(day, "send_platform", "*") >= platformLimit) {
            return "平台今日发送邮件已达上限（" + platformLimit + " 封）";
        }
        if (!emailKey.isEmpty()) incrementQuota(day, "receive_email", emailKey);
        if (!userKey.isEmpty()) incrementQuota(day, "send_user", userKey);
        incrementQuota(day, "send_platform", "*");
        try {
            db.update("DELETE FROM notification_quotas WHERE day < ?", LocalDate.now().minusDays(7).toString());
        } catch (Exception ignored) {
        }
        return null;
    }

    private int dailyLimit(String key) {
        try {
            Map<String, Object> row = db.one("SELECT value FROM settings WHERE key = ?", key);
            if (row == null) return DEFAULT_DAILY_LIMIT;
            String value = Authz.str(row.get("value")).trim();
            if (value.isEmpty()) return DEFAULT_DAILY_LIMIT;
            int parsed = Integer.parseInt(value);
            return Math.max(1, Math.min(MAX_DAILY_LIMIT, parsed));
        } catch (Exception e) {
            return DEFAULT_DAILY_LIMIT;
        }
    }

    private int quotaUsed(String day, String scope, String subject) {
        Map<String, Object> row = db.one(
                "SELECT used FROM notification_quotas WHERE day = ? AND scope = ? AND subject = ?",
                day, scope, subject);
        return row == null ? 0 : Authz.num(row.get("used"));
    }

    private void incrementQuota(String day, String scope, String subject) {
        db.update("""
                INSERT INTO notification_quotas (day, scope, subject, used) VALUES (?, ?, ?, 1)
                ON CONFLICT(day, scope, subject) DO UPDATE SET used = used + 1
                """, day, scope, subject);
    }

    private static String normalizeQuotaKey(String value) {
        if (value == null) return "";
        String key = value.trim().toLowerCase(java.util.Locale.ROOT);
        return key.length() > 240 ? key.substring(0, 240) : key;
    }

    private void logMail(String event, String title, String to, String content,
                         boolean success, String error, long durationMs) {
        if (db == null) return;
        try {
            db.update("""
                    INSERT INTO notification_logs
                    (channel_id, channel_name, channel_type, event, title, content, target, status, error, duration_ms, created_at)
                    VALUES (NULL, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, CHANNEL_NAME, CHANNEL_TYPE, event,
                    truncate(title == null || title.isBlank() ? eventLabel(event) : title, 240),
                    truncate(content, 2000), truncate(maskEmail(to), 300),
                    success ? "SUCCESS" : "FAILED", error == null ? null : truncate(error, 500),
                    durationMs, Security.isoNow());
            db.update("DELETE FROM notification_logs WHERE event LIKE 'mail.%' AND id NOT IN "
                    + "(SELECT id FROM notification_logs WHERE event LIKE 'mail.%' ORDER BY id DESC LIMIT " + MAX_LOGS + ")");
        } catch (Exception e) {
            Log.error("写入邮件发送记录失败：" + e.getMessage());
        }
    }

    private void deliver(String to, String subject, String html) throws IOException {
        if (!enabled()) throw new IOException("邮件服务未启用");
        if (config.mailHost == null || config.mailHost.isBlank() || config.mailUsername == null || config.mailUsername.isBlank()
                || config.mailPassword == null || config.mailPassword.isBlank() || config.mailFrom == null || config.mailFrom.isBlank()) {
            throw new IOException("SMTP 配置不完整");
        }
        if (to == null || to.isBlank() || to.indexOf('@') <= 0 || hasLineBreak(to)) {
            throw new IOException("收件地址不正确");
        }
        if (config.mailFrom.indexOf('@') <= 0 || hasLineBreak(config.mailFrom)) {
            throw new IOException("SMTP 发件地址配置不正确");
        }

        String fromName = config.mailFromName == null || config.mailFromName.isBlank() ? "星空社皮肤站" : config.mailFromName;
        String payload = buildMessage(to, fromName, subject, html);

        try (Socket socket = openSocket();
             BufferedReader reader = new BufferedReader(
                     new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
             BufferedWriter writer = new BufferedWriter(
                     new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.US_ASCII))) {
            Smtp smtp = new Smtp(reader, writer);
            smtp.expect(smtp.read(), 220);
            smtp.command("EHLO " + localHostName(), 250);

            smtp.command("AUTH LOGIN", 334);
            smtp.command(base64(config.mailUsername), 334);
            smtp.command(base64(config.mailPassword), 235);

            smtp.command("MAIL FROM:<" + config.mailFrom + ">", 250);
            smtp.command("RCPT TO:<" + to + ">", 250, 251);
            smtp.command("DATA", 354);
            smtp.writeData(payload);
            smtp.expect(smtp.read(), 250);
            try {
                smtp.command("QUIT", 221);
            } catch (IOException ignored) {
                // 邮件已经投递成功，QUIT 失败不影响结果。
            }
        }
    }

    private Socket openSocket() throws IOException {
        if (!config.mailSsl) {
            Socket socket = new Socket();
            socket.connect(new InetSocketAddress(config.mailHost, config.mailPort), CONNECT_TIMEOUT_MS);
            socket.setSoTimeout(READ_TIMEOUT_MS);
            return socket;
        }

        SSLSocketFactory factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
        SSLSocket socket = (SSLSocket) factory.createSocket();
        socket.connect(new InetSocketAddress(config.mailHost, config.mailPort), CONNECT_TIMEOUT_MS);
        SSLParameters parameters = socket.getSSLParameters();
        parameters.setServerNames(List.of(new SNIHostName(config.mailHost)));
        parameters.setEndpointIdentificationAlgorithm("HTTPS");
        socket.setSSLParameters(parameters);
        socket.setSoTimeout(READ_TIMEOUT_MS);
        socket.startHandshake();
        return socket;
    }

    private String buildMessage(String to, String fromName, String subject, String html) {
        int at = config.mailFrom.lastIndexOf('@');
        String domain = at >= 0 ? config.mailFrom.substring(at + 1) : "localhost";
        String encodedFromName = "=?UTF-8?B?" + base64(fromName) + "?=";
        String encodedSubject = "=?UTF-8?B?" + base64(subject) + "?=";
        String body = Base64.getMimeEncoder(76, new byte[]{'\r', '\n'})
                .encodeToString(html.getBytes(StandardCharsets.UTF_8));
        String date = DateTimeFormatter.RFC_1123_DATE_TIME
                .format(ZonedDateTime.now(ZoneOffset.UTC));
        return "From: " + encodedFromName + " <" + config.mailFrom + ">\r\n"
                + "To: " + to + "\r\n"
                + "Subject: " + encodedSubject + "\r\n"
                + "Date: " + date + "\r\n"
                + "Message-ID: <" + UUID.randomUUID() + "@" + domain + ">\r\n"
                + "MIME-Version: 1.0\r\n"
                + "Content-Type: text/html; charset=UTF-8\r\n"
                + "Content-Transfer-Encoding: base64\r\n"
                + "\r\n"
                + body;
    }

    private static String localHostName() {
        try {
            String name = InetAddress.getLocalHost().getHostName();
            return name == null || name.isBlank() ? "localhost" : name;
        } catch (Exception e) {
            return "localhost";
        }
    }

    private static boolean hasLineBreak(String value) {
        return value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0;
    }

    private static String base64(String value) {
        return Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String errorText(Throwable error) {
        Throwable cause = error;
        while (cause.getCause() != null && cause.getCause() != cause) cause = cause.getCause();
        String message = cause.getMessage();
        if (message == null || message.isBlank()) message = cause.getClass().getSimpleName();
        return truncate(message.trim(), 300);
    }

    private static String truncate(String value, int max) {
        if (value == null) return "";
        return value.length() <= max ? value : value.substring(0, max);
    }

    private static String maskEmail(String email) {
        if (email == null || email.isBlank()) return "—";
        int at = email.indexOf('@');
        if (at <= 0) return "…";
        return email.charAt(0) + "***" + email.substring(at);
    }

    private static String verificationHtml(String siteName, String code, int minutes, String action) {
        return """
                <!doctype html>
                <html lang="zh-CN">
                <body style="margin:0;padding:0;background:#f3f7fb;font-family:Arial,'Microsoft YaHei',sans-serif;color:#1d2b3a">
                  <div style="max-width:560px;margin:32px auto;padding:32px;background:#ffffff;border:1px solid #dbe6f0;border-radius:14px">
                    <p style="margin:0 0 8px;font-size:12px;letter-spacing:2px;color:#5b7892">SWUST MINECRAFT</p>
                    <h1 style="margin:0 0 20px;font-size:22px">%s</h1>
                    <p style="margin:0 0 12px">%s</p>
                    <div style="margin:20px 0;padding:16px 20px;border-radius:10px;background:#eef6fb;color:#0f6b8f;font-size:30px;font-weight:700;letter-spacing:8px;text-align:center">%s</div>
                    <p style="margin:0 0 8px">验证码 %d 分钟内有效，请勿泄露给他人。</p>
                    <p style="margin:0;color:#7a8794;font-size:12px">如果这不是你本人的操作，请忽略本邮件。</p>
                  </div>
                </body>
                </html>
                """.formatted(escapeHtml(siteName), escapeHtml(action), escapeHtml(code), minutes);
    }

    private static String escapeHtml(String value) {
        return String.valueOf(value == null ? "" : value)
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }

    private record Response(int code, String text) {
    }

    private static final class Smtp {
        private final BufferedReader reader;
        private final BufferedWriter writer;

        private Smtp(BufferedReader reader, BufferedWriter writer) {
            this.reader = reader;
            this.writer = writer;
        }

        private Response read() throws IOException {
            StringBuilder text = new StringBuilder();
            while (true) {
                String line = reader.readLine();
                if (line == null) throw new EOFException("SMTP 连接已断开");
                text.append(line).append('\n');
                if (line.length() < 4 || line.charAt(3) != '-') {
                    int code;
                    try {
                        code = Integer.parseInt(line.substring(0, 3));
                    } catch (RuntimeException e) {
                        throw new IOException("SMTP 响应格式异常：" + line);
                    }
                    return new Response(code, text.toString().trim());
                }
            }
        }

        private Response command(String command, int... expected) throws IOException {
            writer.write(command);
            writer.write("\r\n");
            writer.flush();
            Response response = read();
            expect(response, expected);
            return response;
        }

        private void writeData(String payload) throws IOException {
            for (String line : payload.split("\r\n", -1)) {
                if (line.startsWith(".")) writer.write(".");
                writer.write(line);
                writer.write("\r\n");
            }
            writer.write(".\r\n");
            writer.flush();
        }

        private void expect(Response response, int... expected) throws IOException {
            for (int code : expected) {
                if (response.code() == code) return;
            }
            throw new IOException("SMTP 返回 " + response.code() + "：" + response.text());
        }
    }
}
