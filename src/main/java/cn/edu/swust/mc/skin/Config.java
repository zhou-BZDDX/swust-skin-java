package cn.edu.swust.mc.skin;

import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class Config {
    public final Path root;
    public final String host;
    public final int port;
    public final String baseUrl;
    public final boolean https;
    public final Path dataDir;
    public final Path publicDir;
    public final Path pluginsDir;
    /** 仅扫描指定插件目录（逗号分隔，按插件目录名匹配）；为空时扫描全部。 */
    public final Set<String> pluginsOnly;
    /** 扫描并展示这些插件（含前端资源），但不在当前服务中加载其 Java 主类。 */
    public final Set<String> pluginsServerDisabled;
    public final String sessionCookie = "swust_session";
    public final int sessionDays = 14;
    public final boolean trustProxy;
    public final boolean seedDemo;
    public final long jsonLimit = 1024 * 1024;
    public final long textureLimit = 20 * 1024 * 1024;
    public final long pluginLimit = 32 * 1024 * 1024;
    public final String adminUsername;
    public final String adminEmail;
    public final String adminPassword;
    /** 以下邮件配置可被后台「通知管理」动态覆盖，因此保持 volatile 而非 final。 */
    public volatile boolean mailEnabled;
    public volatile String mailHost;
    public volatile int mailPort;
    public volatile boolean mailSsl;
    public volatile String mailUsername;
    public volatile String mailPassword;
    public volatile String mailFrom;
    public volatile String mailFromName;
    private final boolean envMailEnabled;
    private final String envMailHost;
    private final int envMailPort;
    private final boolean envMailSsl;
    private final String envMailUsername;
    private final String envMailPassword;
    private final String envMailFrom;
    private final String envMailFromName;
    /** QQ 官方机器人 API 地址，可通过环境变量指向代理或本地测试服务。 */
    public final String qqBotApiBase;
    public final String qqBotTokenUrl;
    public final String qqBotAppId;
    public final String qqBotAppSecret;
    public final String qqBotEnvFile;
    public final long snowflakeDataCenter;
    public final long snowflakeMachine;

    public Config() {
        this.root = Path.of(System.getProperty("user.dir")).toAbsolutePath().normalize();
        loadDotEnv(root.resolve(".env"));
        this.host = env("HOST", "0.0.0.0");
        this.port = parseInt(env("PORT", "3000"), 3000);
        String rawBase = env("BASE_URL", "http://localhost:" + port).replaceAll("/+$", "");
        this.baseUrl = rawBase.matches("(?i)^https?://.*") ? rawBase : "http://" + rawBase;
        this.https = baseUrl.toLowerCase().startsWith("https://");
        this.dataDir = root.resolve(env("DATA_DIR", "data")).normalize();
        this.publicDir = root.resolve("public").normalize();
        this.pluginsDir = root.resolve(env("PLUGINS_DIR", "plugins")).normalize();
        this.pluginsOnly = csvSet(env("PLUGINS_ONLY", ""));
        this.pluginsServerDisabled = csvSet(env("PLUGINS_SERVER_DISABLED", ""));
        this.trustProxy = "1".equals(env("TRUST_PROXY", "0"));
        this.seedDemo = !"0".equals(env("SEED_DEMO", "1"));
        this.adminUsername = env("ADMIN_USERNAME", "admin").trim();
        this.adminEmail = env("ADMIN_EMAIL", "admin@example.com").trim().toLowerCase();
        this.adminPassword = env("ADMIN_PASSWORD", "swustmc2026");
        this.envMailEnabled = "1".equals(env("MAIL_ENABLED", "0"));
        this.envMailHost = env("MAIL_HOST", "").trim();
        this.envMailPort = clampPort(env("MAIL_PORT", "465"), 465);
        this.envMailSsl = !"0".equals(env("MAIL_SSL", "1"));
        this.envMailUsername = env("MAIL_USERNAME", "").trim();
        this.envMailPassword = env("MAIL_PASSWORD", "");
        this.envMailFrom = env("MAIL_FROM", this.envMailUsername).trim();
        this.envMailFromName = env("MAIL_FROM_NAME", "星空社皮肤站").trim();
        applyMailOverrides(Map.of());
        this.qqBotApiBase = stripTrailingSlash(env("QQBOT_API_BASE", "https://api.bot.qq.com").trim());
        this.qqBotTokenUrl = env("QQBOT_TOKEN_URL", "https://bots.qq.com/app/getAppAccessToken").trim();
        this.qqBotAppId = firstNonBlank(env("QQBOT_APPID", ""), env("QQBOT_APP_ID", ""));
        this.qqBotAppSecret = firstNonBlank(env("QQBOT_SECRET", ""), env("QQBOT_APP_SECRET", ""));
        this.qqBotEnvFile = env("QQBOT_ENV_FILE", "").trim();
        this.snowflakeDataCenter = Math.max(0, Math.min(31, parseInt(env("SNOWFLAKE_DATA_CENTER_ID", "1"), 1)));
        this.snowflakeMachine = Math.max(0, Math.min(31, parseInt(env("SNOWFLAKE_MACHINE_ID", "1"), 1)));
        try {
            Files.createDirectories(dataDir.resolve("textures"));
            Files.createDirectories(dataDir.resolve("keys"));
            Files.createDirectories(dataDir.resolve("tmp"));
            Files.createDirectories(dataDir.resolve("branding"));
            Files.createDirectories(pluginsDir);
        } catch (IOException e) {
            throw new IllegalStateException("无法创建数据目录", e);
        }
    }

    /**
     * 用数据库设置覆盖 SMTP 配置；未保存的设置继续回退到 .env / 系统环境变量。
     */
    public synchronized void applyMailOverrides(Map<String, String> overrides) {
        Map<String, String> values = overrides == null ? Map.of() : overrides;
        mailEnabled = flag(values.get("mail_enabled"), envMailEnabled);
        mailHost = values.containsKey("mail_host") ? values.get("mail_host").trim() : envMailHost;
        mailPort = clampPort(values.get("mail_port"), envMailPort);
        mailSsl = flag(values.get("mail_ssl"), envMailSsl);
        mailUsername = values.containsKey("mail_username") ? values.get("mail_username").trim() : envMailUsername;
        mailPassword = values.containsKey("mail_password") ? String.valueOf(values.get("mail_password")) : envMailPassword;
        String from = values.containsKey("mail_from") ? values.get("mail_from").trim() : envMailFrom;
        mailFrom = from.isEmpty() ? mailUsername : from;
        String fromName = values.containsKey("mail_from_name") ? values.get("mail_from_name").trim() : envMailFromName;
        mailFromName = fromName.isEmpty() ? "星空社皮肤站" : fromName;
    }

    private static boolean flag(String value, boolean fallback) {
        if (value == null) return fallback;
        String text = value.trim();
        if (text.isEmpty()) return fallback;
        return "1".equals(text) || "true".equalsIgnoreCase(text) || "yes".equalsIgnoreCase(text)
                || "on".equalsIgnoreCase(text);
    }

    private static String stripTrailingSlash(String value) {
        String text = value == null ? "" : value.trim();
        while (text.endsWith("/")) text = text.substring(0, text.length() - 1);
        return text;
    }

    private static int clampPort(String value, int fallback) {
        int parsed = parseInt(value == null ? "" : value.trim(), fallback);
        return Math.max(1, Math.min(65535, parsed));
    }

    private static final Map<String, String> DOT_ENV = new HashMap<>();

    private static void loadDotEnv(Path file) {
        if (!Files.isRegularFile(file)) return;
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                String text = line.strip();
                if (text.isEmpty() || text.startsWith("#")) continue;
                int index = text.indexOf('=');
                if (index <= 0) continue;
                String key = text.substring(0, index).strip();
                String value = text.substring(index + 1).strip();
                if ((value.startsWith("\"") && value.endsWith("\"")) || (value.startsWith("'") && value.endsWith("'"))) {
                    value = value.substring(1, value.length() - 1);
                }
                DOT_ENV.putIfAbsent(key, value);
            }
        } catch (IOException ignored) {
        }
    }

    private static String env(String key, String fallback) {
        String value = System.getenv(key);
        if (value != null) return value;
        return DOT_ENV.getOrDefault(key, fallback);
    }

    private static Set<String> csvSet(String value) {
        Set<String> out = new LinkedHashSet<>();
        for (String part : String.valueOf(value == null ? "" : value).split(",")) {
            String id = part.trim().toLowerCase(Locale.ROOT);
            if (!id.isEmpty()) out.add(id);
        }
        return out;
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.trim().isEmpty()) return value.trim();
        }
        return "";
    }

    private static int parseInt(String value, int fallback) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public String url(String pathname) {
        return baseUrl + (pathname.startsWith("/") ? pathname : "/" + pathname);
    }

    public URL resource(String name) {
        return Config.class.getClassLoader().getResource(name);
    }
}
