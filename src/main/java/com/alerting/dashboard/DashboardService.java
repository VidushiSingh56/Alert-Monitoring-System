package com.alerting.dashboard;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;

import com.alerting.config.Db;

/** Aggregated counts for the dashboard summary cards. */
public class DashboardService {

    public Map<String, Long> metrics() {
        String sql = """
                SELECT
                    (SELECT count(*) FROM alerts WHERE status = 'OPEN')                          AS open_alerts,
                    (SELECT count(*) FROM alerts WHERE status = 'RESOLVED')                      AS resolved_alerts,
                    (SELECT count(*) FROM rules  WHERE is_active = TRUE)                          AS active_rules,
                    (SELECT count(*) FROM events WHERE created_at >= now() - interval '1 hour')   AS events_last_hour
                """;
        try (Connection c = Db.conn(); PreparedStatement ps = c.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            rs.next();
            Map<String, Long> out = new LinkedHashMap<>();
            out.put("openAlerts", rs.getLong("open_alerts"));
            out.put("resolvedAlerts", rs.getLong("resolved_alerts"));
            out.put("activeRules", rs.getLong("active_rules"));
            out.put("eventsLastHour", rs.getLong("events_last_hour"));
            return out;
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }
}
