package com.alerting.config;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * Owns the connection pool and bootstraps the schema on startup.
 * Connection details come from env vars with local-dev defaults.
 */
public final class Db {

    private static HikariDataSource ds;

    private Db() {
    }

    public static void init() {
        HikariConfig cfg = new HikariConfig();
        cfg.setJdbcUrl(env("DB_URL", "jdbc:postgresql://localhost:5432/alerting"));
        cfg.setUsername(env("DB_USER", "alerting_user"));
        cfg.setPassword(env("DB_PASSWORD", ""));
        cfg.setMaximumPoolSize(Config.envInt("DB_MAX_POOL_SIZE", 30));
        ds = new HikariDataSource(cfg);
        runSchema();
    }

    public static Connection conn() throws SQLException {
        return ds.getConnection();
    }

    private static void runSchema() {
        String sql = readResource("/schema.sql");
        try (Connection c = ds.getConnection(); Statement st = c.createStatement()) {
            st.execute(sql);
        } catch (SQLException e) {
            throw new RuntimeException("Failed to apply schema", e);
        }
    }

    private static String readResource(String path) {
        try (InputStream in = Db.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("Resource not found: " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new RuntimeException("Failed to read " + path, e);
        }
    }

    private static String env(String key, String fallback) {
        String v = System.getenv(key);
        return (v == null || v.isBlank()) ? fallback : v;
    }
}
