package cn.edu.swust.mc.report;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public final class Reporter {
    /** Java 7 友好的供应器接口，现代 Java 8+ 适配层仍可直接传 lambda。 */
    public interface OnlineSupplier {
        List<OnlinePlayer> get();
    }

    public interface MaxPlayersSupplier {
        int getAsInt();
    }

    private final ReportConfig config;
    private final PlaytimeLedger ledger;
    private final OnlineSupplier onlineSupplier;
    private final MaxPlayersSupplier maxPlayersSupplier;
    private final String version;
    private final String loader;
    private final ReportClient client;
    private final AtomicBoolean busy = new AtomicBoolean(false);
    private ScheduledExecutorService executor;

    public Reporter(ReportConfig config, PlaytimeLedger ledger,
                    OnlineSupplier onlineSupplier,
                    MaxPlayersSupplier maxPlayersSupplier,
                    String version, String loader) {
        this.config = config;
        this.ledger = ledger;
        this.onlineSupplier = onlineSupplier;
        this.maxPlayersSupplier = maxPlayersSupplier;
        this.version = version == null ? "" : version;
        this.loader = loader == null ? "" : loader;
        this.client = new ReportClient(config);
    }

    public void start() {
        executor = Executors.newSingleThreadScheduledExecutor(new ThreadFactory() {
            @Override
            public Thread newThread(Runnable runnable) {
                Thread thread = new Thread(runnable, "minecraft-server-report");
                thread.setDaemon(true);
                return thread;
            }
        });
        executor.scheduleAtFixedRate(new Runnable() {
            @Override
            public void run() {
                tick();
            }
        }, 5, config.reportIntervalSeconds, TimeUnit.SECONDS);
    }

    public void requestReport() {
        ScheduledExecutorService current = executor;
        if (current != null && !current.isShutdown()) {
            current.execute(new Runnable() {
                @Override
                public void run() {
                    tick();
                }
            });
        }
    }

    public void stop() {
        ScheduledExecutorService current = executor;
        executor = null;
        if (current != null) current.shutdownNow();
        try {
            // 关服前补最后一次采样，避免丢失最后一个上报周期。
            List<OnlinePlayer> online = onlineSupplier.get();
            ledger.sample(online == null
                    ? Collections.<OnlinePlayer>emptyList()
                    : new ArrayList<OnlinePlayer>(online), System.currentTimeMillis());
            ledger.save();
        } catch (Exception e) {
            if (config.debug) System.out.println("[minecraft-server-report] 保存时长失败：" + e.getMessage());
        }
    }

    private void tick() {
        if (!busy.compareAndSet(false, true)) return;
        try {
            long now = System.currentTimeMillis();
            List<OnlinePlayer> online = onlineSupplier.get();
            ledger.sample(online == null
                    ? Collections.<OnlinePlayer>emptyList()
                    : new ArrayList<OnlinePlayer>(online), now);
            List<PlayerTime> snapshot = ledger.snapshot();
            client.send(snapshot, maxPlayersSupplier.getAsInt(), version, loader, ledger.nextSequence());
        } catch (Exception e) {
            if (config.debug) System.out.println("[minecraft-server-report] 采样失败：" + e.getMessage());
        } finally {
            busy.set(false);
        }
    }
}
