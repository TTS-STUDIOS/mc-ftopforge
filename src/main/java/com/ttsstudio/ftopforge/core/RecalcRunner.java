package com.ttsstudio.ftopforge.core;

import com.ttsstudio.sdk.db.DbLine;
import com.ttsstudio.ftopforge.storage.JdbcRepository;
import com.ttsstudio.ftopforge.storage.RecalcDao;
import com.ttsstudio.ftopforge.storage.SnapshotDao;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

import java.sql.SQLException;
import java.util.List;

public class RecalcRunner {

    public interface FinishCallback {
        void onFinish(long recalcId, long finishedAt, java.util.List<FactionSnapshot> orderedTop);
    }

    private final JavaPlugin plugin;
    private final CalculationEngine engine;
    private final RecalcDao recalcDao;
    private final SnapshotDao snapshotDao;
    private final TopCache cache;
    private final boolean broadcastStart, broadcastFinish;
    private final String startMsg, finishMsgTemplate;
    private final long recalcDelayMs;

    private final java.util.List<FinishCallback> finishCallbacks =
        new java.util.concurrent.CopyOnWriteArrayList<>();

    private volatile boolean running = false;
    private volatile long lastFinishedMs = 0L;

    public RecalcRunner(JavaPlugin plugin, CalculationEngine engine, JdbcRepository repo, TopCache cache,
                        boolean broadcastStart, boolean broadcastFinish,
                        String startMsg, String finishMsgTemplate) {
        this(plugin, engine, repo, cache, broadcastStart, broadcastFinish, startMsg, finishMsgTemplate, 1800L);
    }

    public RecalcRunner(JavaPlugin plugin, CalculationEngine engine, JdbcRepository repo, TopCache cache,
                        boolean broadcastStart, boolean broadcastFinish,
                        String startMsg, String finishMsgTemplate, long recalcDelaySeconds) {
        this.plugin = plugin;
        this.engine = engine;
        this.recalcDao = new RecalcDao(repo);
        this.snapshotDao = new SnapshotDao(repo);
        this.cache = cache;
        this.broadcastStart = broadcastStart;
        this.broadcastFinish = broadcastFinish;
        this.startMsg = startMsg;
        this.finishMsgTemplate = finishMsgTemplate;
        this.recalcDelayMs = recalcDelaySeconds * 1000L;
    }

    public boolean isRunning() { return running; }

    public long lastFinishedAt() { return lastFinishedMs; }

    public long nextScheduledAt() {
        if (lastFinishedMs <= 0) return 0L;
        return lastFinishedMs + recalcDelayMs;
    }

    public void onFinish(FinishCallback cb) {
        if (cb != null) finishCallbacks.add(cb);
    }

    private void save(final java.util.List<FactionSnapshot> snapshots, final long recalcId, final long ms) {
        saver.accept("ranking " + recalcId, () -> {
            try {
                for (FactionSnapshot s : snapshots) snapshotDao.upsert(s, recalcId);
            } catch (SQLException e) {
                if (DbLine.lost(e)) throw new IllegalStateException(e);
                plugin.getLogger().severe("Snapshot persist failed: " + e.getMessage());
            }
            try {
                recalcDao.markFinished(recalcId, ms, snapshots.size());
            } catch (SQLException e) {
                if (DbLine.lost(e)) throw new IllegalStateException(e);
                plugin.getLogger().warning("markFinished failed: " + e.getMessage());
            }
        });
    }

    private java.util.function.BiConsumer<String, Runnable> saver = (what, write) -> write.run();

    public void saver(java.util.function.BiConsumer<String, Runnable> saver) {
        this.saver = saver;
    }

    public boolean trigger() {
        if (engine.isRunning() || engine.isFrozen()) return false;

        running = true;
        long startedNanos = System.nanoTime();
        long recalcId;
        try {
            recalcId = recalcDao.startNew();
        } catch (SQLException e) {
            if (!DbLine.lost(e)) {
                plugin.getLogger().severe("Could not insert ftf_recalcs row: " + e.getMessage());
                running = false;
                return false;
            }
            plugin.getLogger().warning("The database does not answer: this ranking is counted but not saved.");
            recalcId = -1L;
        }

        if (broadcastStart && startMsg != null) Bukkit.broadcastMessage(startMsg);

        final long savedAs = recalcId;
        boolean ok = engine.tryStart(snapshots -> {
            cache.rebuild(snapshots);
            long ms = (System.nanoTime() - startedNanos) / 1_000_000L;
            if (savedAs >= 0) save(snapshots, savedAs, ms);
            if (broadcastFinish && finishMsgTemplate != null) {
                Bukkit.broadcastMessage(finishMsgTemplate.replace("%duration%", String.valueOf(ms / 1000L)));
            }
            plugin.getLogger().info("[recalc] done id=" + savedAs + " factions=" + snapshots.size() + " ms=" + ms);
            lastFinishedMs = System.currentTimeMillis();
            for (FinishCallback cb : finishCallbacks) {
                try { cb.onFinish(savedAs, lastFinishedMs, snapshots); }
                catch (Throwable t) {
                    plugin.getLogger().log(java.util.logging.Level.WARNING, "[recalc] onFinish callback failed", t);
                }
            }
            running = false;
        });
        if (!ok) running = false;
        return ok;
    }

    public int restoreOnEnable() {
        try {
            java.util.List<FactionSnapshot> saved = snapshotDao.loadLatest();
            if (!saved.isEmpty()) cache.rebuild(saved);
            return saved.size();
        } catch (SQLException e) {
            plugin.getLogger().warning("Could not restore the saved ranking: " + e.getMessage());
            return 0;
        }
    }

    public void recoverStaleOnEnable() {
        try {
            int n = recalcDao.markStaleAsAborted();
            if (n > 0) plugin.getLogger().info("Marked " + n + " stale recalc rows as aborted on startup");
        } catch (SQLException e) {
            plugin.getLogger().warning("recoverStaleOnEnable failed: " + e.getMessage());
        }
    }
}
