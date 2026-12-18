package cn.edu.swust.mc.report.paper;

import cn.edu.swust.mc.report.OnlinePlayer;
import cn.edu.swust.mc.report.PlaytimeLedger;
import cn.edu.swust.mc.report.ReportConfig;
import cn.edu.swust.mc.report.Reporter;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class MinecraftServerReportPlugin extends JavaPlugin implements Listener {
    private final Map<String, OnlinePlayer> online = new ConcurrentHashMap<>();
    private PlaytimeLedger ledger;
    private Reporter reporter;

    @Override
    public void onEnable() {
        File dataFolder = getDataFolder();
        if (!dataFolder.exists() && !dataFolder.mkdirs()) {
            getLogger().warning("无法创建插件数据目录");
            return;
        }
        try {
            ReportConfig config = ReportConfig.load(new File(dataFolder, "config.properties").toPath());
            ledger = new PlaytimeLedger(new File(dataFolder, "playtime.properties").toPath(),
                    config.afkTimeoutMillis());
            if (!config.valid()) {
                getLogger().warning("请先在 plugins/MinecraftServerReport/config.properties 填写 base-url、server-id 和 api-key");
            }
            String version = getServer().getBukkitVersion().split("-")[0];
            reporter = new Reporter(config, ledger,
                    new Reporter.OnlineSupplier() {
                        @Override
                        public List<OnlinePlayer> get() {
                            return new ArrayList<OnlinePlayer>(online.values());
                        }
                    },
                    new Reporter.MaxPlayersSupplier() {
                        @Override
                        public int getAsInt() {
                            return getServer().getMaxPlayers();
                        }
                    },
                    version, "paper");
            getServer().getPluginManager().registerEvents(this, this);
            long now = System.currentTimeMillis();
            // 1.6/1.7 的 Bukkit.getOnlinePlayers() 返回数组，不能直接按 1.8+ 的 Collection 描述符调用。
            for (Player player : onlinePlayers()) {
                track(player, now);
                ledger.join(key(player), player.getName(), now);
            }
            reporter.start();
            getLogger().info("Minecraft 服务器上报已启动（Paper API " + version + "）");
        } catch (Exception e) {
            getLogger().severe("启动上报失败：" + e.getMessage());
        }
    }

    @Override
    public void onDisable() {
        if (reporter != null) reporter.stop();
        reporter = null;
        ledger = null;
        online.clear();
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (ledger == null || reporter == null) return;
        Player player = event.getPlayer();
        long now = System.currentTimeMillis();
        track(player, now);
        ledger.join(key(player), player.getName(), now);
        reporter.requestReport();
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        if (ledger == null || reporter == null) return;
        Player player = event.getPlayer();
        long now = System.currentTimeMillis();
        ledger.leave(key(player), player.getName(), now);
        online.remove(key(player));
        reporter.requestReport();
    }

    @EventHandler
    public void onMove(PlayerMoveEvent event) {
        if (ledger == null) return;
        Location from = event.getFrom();
        Location to = event.getTo();
        if (from == null || to == null) return;
        double dx = from.getX() - to.getX();
        double dy = from.getY() - to.getY();
        double dz = from.getZ() - to.getZ();
        if (from.getWorld() != to.getWorld()
                || dx * dx + dy * dy + dz * dz > 0.0001
                || Math.abs(from.getYaw() - to.getYaw()) > 0.5
                || Math.abs(from.getPitch() - to.getPitch()) > 0.5) {
            Player player = event.getPlayer();
            ledger.markActivity(key(player), player.getName(), System.currentTimeMillis());
        }
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        if (ledger == null) return;
        Player player = event.getPlayer();
        ledger.markActivity(key(player), player.getName(), System.currentTimeMillis());
    }

    @EventHandler
    public void onCommand(PlayerCommandPreprocessEvent event) {
        if (ledger == null) return;
        Player player = event.getPlayer();
        ledger.markActivity(key(player), player.getName(), System.currentTimeMillis());
    }

    private void track(Player player, long now) {
        String key = key(player);
        online.put(key, new OnlinePlayer(key, player.getName()));
        if (ledger != null) ledger.markActivity(key, player.getName(), now);
    }

    /** 反射兼容 1.6/1.7（Player[]）与 1.8+（Collection）的在线玩家返回类型。 */
    private static List<Player> onlinePlayers() {
        List<Player> result = new ArrayList<Player>();
        try {
            Method method = Bukkit.class.getMethod("getOnlinePlayers");
            Object value = method.invoke(null);
            if (value instanceof Player[]) {
                for (Player player : (Player[]) value) {
                    if (player != null) result.add(player);
                }
            } else if (value instanceof Iterable<?>) {
                for (Object item : (Iterable<?>) value) {
                    if (item instanceof Player) result.add((Player) item);
                }
            }
        } catch (Throwable ignored) {
        }
        return result;
    }

    /** 1.6.4 的 Player 没有 getUniqueId()，回退到站点同样支持的名字键。 */
    private static String key(Player player) {
        try {
            Method method = player.getClass().getMethod("getUniqueId");
            Object value = method.invoke(player);
            if (value != null) {
                String uuid = String.valueOf(value).replace("-", "").toLowerCase(Locale.ROOT);
                if (uuid.matches("^[0-9a-f]{32}$")) return uuid;
            }
        } catch (Throwable ignored) {
        }
        String name = player.getName();
        return "name:" + (name == null ? "player" : name.toLowerCase(Locale.ROOT));
    }
}
