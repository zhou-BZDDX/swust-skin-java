package cn.edu.swust.mc.report.forge16;

import cn.edu.swust.mc.report.LegacyReflect;
import cn.edu.swust.mc.report.OnlinePlayer;
import cn.edu.swust.mc.report.PlaytimeLedger;
import cn.edu.swust.mc.report.ReportConfig;
import cn.edu.swust.mc.report.Reporter;
import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.event.FMLServerStartedEvent;
import cpw.mods.fml.common.event.FMLServerStoppingEvent;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;

/** Forge 1.6–1.7 adapter; avoids version-specific events and reads player list reflectively. */
@Mod(modid = "minecraft_server_report", name = "Minecraft Server Report",
        version = "1.0.0", acceptedMinecraftVersions = "[1.6,1.8)",
        acceptableRemoteVersions = "*")
public final class Forge16ReportMod {
    private static final Map<String, OnlinePlayer> ONLINE = new ConcurrentHashMap<String, OnlinePlayer>();
    private static final Map<String, Look> LOOKS = new ConcurrentHashMap<String, Look>();

    private final Object lock = new Object();
    private volatile Object server;
    private PlaytimeLedger ledger;
    private Reporter reporter;
    private ScheduledExecutorService ticker;

    @Mod.EventHandler
    public void onServerStarted(FMLServerStartedEvent event) {
        Object currentServer = LegacyReflect.fmlServerInstance();
        if (currentServer == null) return;
        synchronized (lock) {
            server = currentServer;
            try {
                Path dir = new File("config", "minecraft-server-report").toPath();
                ReportConfig config = ReportConfig.load(dir.resolve("config.properties"));
                ledger = new PlaytimeLedger(dir.resolve("playtime.properties"), config.afkTimeoutMillis());
                reporter = new Reporter(config, ledger,
                        new Reporter.OnlineSupplier() {
                            @Override
                            public List<OnlinePlayer> get() {
                                return new ArrayList<OnlinePlayer>(ONLINE.values());
                            }
                        },
                        new Reporter.MaxPlayersSupplier() {
                            @Override
                            public int getAsInt() {
                                return LegacyReflect.maxPlayers(server);
                            }
                        },
                        LegacyReflect.minecraftVersion(), "forge");
                reporter.start();
                ticker = Executors.newSingleThreadScheduledExecutor(new ThreadFactory() {
                    @Override
                    public Thread newThread(Runnable runnable) {
                        Thread thread = new Thread(runnable, "minecraft-server-report-activity");
                        thread.setDaemon(true);
                        return thread;
                    }
                });
                ticker.scheduleAtFixedRate(new Runnable() {
                    @Override
                    public void run() {
                        poll();
                    }
                }, 1, 1, TimeUnit.SECONDS);
            } catch (Exception e) {
                System.out.println("[minecraft-server-report] 启动上报失败：" + e.getMessage());
            }
        }
    }

    @Mod.EventHandler
    public void onServerStopping(FMLServerStoppingEvent event) {
        synchronized (lock) {
            if (ticker != null) {
                ticker.shutdownNow();
                ticker = null;
            }
            if (reporter != null) reporter.stop();
            reporter = null;
            ledger = null;
            server = null;
            ONLINE.clear();
            LOOKS.clear();
        }
    }

    private void poll() {
        Object currentServer = server;
        PlaytimeLedger currentLedger = ledger;
        if (currentServer == null || currentLedger == null) return;
        try {
            long now = System.currentTimeMillis();
            Set<String> current = new LinkedHashSet<String>();
            List<Object> players = LegacyReflect.players(currentServer);
            for (Object player : players) {
                String key = key(player);
                if (key.isEmpty()) continue;
                String name = LegacyReflect.name(player);
                current.add(key);
                if (!ONLINE.containsKey(key)) {
                    ONLINE.put(key, new OnlinePlayer(key, name));
                    currentLedger.join(key, name, now);
                }
                double[] pos = LegacyReflect.position(player);
                Look look = new Look(pos[0], pos[1], pos[2],
                        LegacyReflect.yaw(player), LegacyReflect.pitch(player));
                Look previous = LOOKS.put(key, look);
                if (previous == null || previous.changed(look)) {
                    currentLedger.markActivity(key, name, now);
                }
            }
            for (String key : new ArrayList<String>(ONLINE.keySet())) {
                if (current.contains(key)) continue;
                OnlinePlayer player = ONLINE.remove(key);
                LOOKS.remove(key);
                if (player != null) currentLedger.leave(key, player.name(), now);
            }
        } catch (Exception ignored) {
            // 玩家列表在登录/退出时可能短暂变化，下个周期继续采样。
        }
    }

    private static String key(Object player) {
        String uuid = LegacyReflect.uuid(player);
        if (!uuid.isEmpty()) return uuid;
        return "name:" + LegacyReflect.name(player).toLowerCase(Locale.ROOT);
    }

    private static final class Look {
        final double x;
        final double y;
        final double z;
        final float yaw;
        final float pitch;

        Look(double x, double y, double z, float yaw, float pitch) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.yaw = yaw;
            this.pitch = pitch;
        }

        boolean changed(Look other) {
            return Math.abs(x - other.x) > 0.0001 || Math.abs(y - other.y) > 0.0001
                    || Math.abs(z - other.z) > 0.0001
                    || Math.abs(yaw - other.yaw) > 0.5 || Math.abs(pitch - other.pitch) > 0.5;
        }
    }
}
