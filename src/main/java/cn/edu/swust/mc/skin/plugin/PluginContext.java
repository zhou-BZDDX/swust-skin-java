package cn.edu.swust.mc.skin.plugin;

import cn.edu.swust.mc.skin.MailService;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 传给 Java 插件的上下文。插件可以注册路由、监听事件并读写自己的配置。
 */
public interface PluginContext {
    String id();

    Map<String, Object> manifest();

    void info(String message);

    void warn(String message);

    void error(String message, Throwable error);

    Map<String, Object> getConfig();

    Map<String, Object> setConfig(Map<String, Object> patch);

    Object getData(String key);

    void setData(String key, Object value);

    void deleteData(String key);

    void registerRoute(String method, String path, SkinPlugin.RouteHandler handler);

    void registerAdminRoute(String method, String path, SkinPlugin.RouteHandler handler);

    void on(String event, SkinPlugin.EventHandler handler);

    /**
     * 注册插件通知事件，供平台通知管理与梦璃（QQ 机器人）通知使用。
     * 插件卸载 / 停用后事件会自动移除。
     *
     * @param event       事件标识，如 feedback.created（小写字母、数字、点、下划线、连字符）
     * @param label       事件名称
     * @param description 事件说明
     */
    void registerNotificationEvent(String event, String label, String description);

    /**
     * 触发已注册的插件通知事件。payload 可包含 title、content、url 与自定义字段；
     * 未提供 title / content 时会使用事件名称与载荷摘要。
     */
    void emitNotification(String event, Map<String, Object> payload);

    /** 触发已注册的插件通知事件（标题 + 内容便捷重载）。 */
    default void emitNotification(String event, String title, String content) {
        Map<String, Object> payload = new java.util.LinkedHashMap<>();
        payload.put("title", title == null ? "" : title);
        payload.put("content", content == null ? "" : content);
        emitNotification(event, payload);
    }

    Map<String, Object> settings();

    Map<String, Object> stats();

    Map<String, Object> listPublicTextures(Map<String, String> query);

    /**
     * 插件私有数据目录（data/plugin-data/&lt;plugin-id&gt;/），用于独立数据库和持久化文件。
     */
    Path dataDir();

    /**
     * 按游戏 UUID 优先、角色名兜底匹配站点角色；未匹配返回 null。
     */
    Map<String, Object> findPlayer(String uuid, String name);

    /**
     * 读取站点用户资料：id、username、nickname、status、updateTime 以及未在公开页面展示的学籍字段
     * （school / college / major / className / realName / studentId）。用户不存在时返回 null。
     */
    Map<String, Object> findUserProfile(String userId);

    /**
     * 列出全部启用用户的资料摘要，字段与 {@link #findUserProfile(String)} 一致，按用户名排序。
     */
    List<Map<String, Object>> listUserProfiles();

    /** 校验 authlib/Yggdrasil accessToken，返回对应站点用户 ID；无效返回 null。 */
    String siteUserIdByYggdrasilToken(String accessToken);

    /**
     * 使用站点 SMTP 配置发送 HTML 邮件。
     * @return 发送成功返回 true；邮件未启用或发送失败返回 false。
     */
    boolean sendMail(String to, String subject, String html);

    /**
     * 宿主邮件服务（使用后台「通知管理」中维护的 SMTP 配置）。
     * 需要感知发送异常或检查 SMTP 是否可用时可使用该实例，而不是自行读取 .env 创建新的邮件服务。
     */
    MailService mailService();

    /**
     * 平台「通知管理 → 业务通知」中该插件的通知能力是否启用。
     * 未声明 notification 能力的插件始终返回 true；声明后由宿主总开关控制，可在自动发送前检查。
     */
    boolean notificationCapabilityEnabled();
}
