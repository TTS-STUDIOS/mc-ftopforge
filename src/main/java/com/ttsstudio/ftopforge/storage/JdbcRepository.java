package com.ttsstudio.ftopforge.storage;

import com.ttsstudio.sdk.db.DbLine;
import com.zaxxer.hikari.HikariPoolMXBean;
import org.bukkit.Bukkit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.plugin.java.JavaPlugin;

import javax.sql.DataSource;
import java.io.File;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

public class JdbcRepository {

    private final HikariDataSource ds;
    private final Dialect dialect;
    private DbLine line;
    private static final long WATCH_MS = 2_000L;

    public JdbcRepository(HikariDataSource ds, Dialect dialect) {
        this.ds = ds;
        this.dialect = dialect;
    }

    public Connection connection() throws SQLException {
        return line == null ? ds.getConnection() : line.connection();
    }

    public DataSource getDataSource() {
        return line == null ? ds : new WatchedDataSource(this);
    }

    public boolean down() {
        return line != null && line.down();
    }

    public void later(String what, Runnable write) {
        if (line == null || !line.later(what, write)) write.run();
    }

    private void watch(final JavaPlugin plugin) {
        final AtomicBoolean playing = new AtomicBoolean();
        Bukkit.getScheduler().runTaskLater(plugin, () -> playing.set(true), 1L);
        line = new DbLine("FTopForge", new DbLine.Source() {
            public Connection open() throws SQLException { return ds.getConnection(); }

            public boolean busy() {
                HikariPoolMXBean pool = ds.getHikariPoolMXBean();
                return pool != null && pool.getActiveConnections() >= ds.getMaximumPoolSize();
            }
        }, WATCH_MS, () -> playing.get() && plugin.isEnabled() && Bukkit.isPrimaryThread(), plugin.getLogger()::warning,
            (what, error) -> plugin.getLogger().log(Level.WARNING, "Storage: " + what, error));
    }

    public Dialect dialect() {
        return dialect;
    }

    public void shutdown() {
        if (line != null) line.close(10_000L);
        if (!ds.isClosed()) ds.close();
    }

    public static JdbcRepository init(JavaPlugin plugin) throws SQLException {
        ConfigurationSection storage = plugin.getConfig().getConfigurationSection("storage");
        String type = storage != null ? storage.getString("type", "sqlite") : "sqlite";
        Dialect dialect = Dialect.byName(type);
        HikariConfig cfg = new HikariConfig();
        cfg.setPoolName("FTopForge-Hikari");
        if (dialect == Dialect.SQLITE) {
            File db = new File(plugin.getDataFolder(), "ftopforge.db");
            plugin.getDataFolder().mkdirs();
            cfg.setDriverClassName("org.sqlite.JDBC");
            cfg.setJdbcUrl("jdbc:sqlite:" + db.getAbsolutePath());
            cfg.setMaximumPoolSize(1);
            cfg.setConnectionTestQuery("SELECT 1");
        } else {
            ConfigurationSection my = storage.getConfigurationSection("mysql");
            if (my == null) throw new SQLException("storage.mysql section missing");
            cfg.setDriverClassName("com.mysql.cj.jdbc.Driver");
            cfg.setJdbcUrl("jdbc:mysql://" + my.getString("host") + ":" + my.getInt("port") +
                    "/" + my.getString("database") + "?useSSL=" + my.getBoolean("use-ssl", false));
            cfg.setUsername(my.getString("user"));
            cfg.setPassword(my.getString("password", ""));
            cfg.setMaximumPoolSize(5);
            cfg.setConnectionTimeout(DbLine.CONNECT_MS);
            cfg.setValidationTimeout(DbLine.VALIDATE_MS);
            cfg.setInitializationFailTimeout(10_000L);
        }
        HikariDataSource ds = new HikariDataSource(cfg);
        JdbcRepository repo = new JdbcRepository(ds, dialect);
        repo.bootstrapSchema();
        if (dialect == Dialect.MYSQL) repo.watch(plugin);
        return repo;
    }

    private void bootstrapSchema() throws SQLException {
        try (Connection c = connection(); Statement s = c.createStatement()) {
            s.executeUpdate(dialect.recalcsDdl());
            s.executeUpdate(dialect.snapshotsCurrentDdl());
        }
    }
}
