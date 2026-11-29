package com.despensa.consumer.context;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

/**
 * Stores every location sample the app sent, with the context decided for it. Data minimization:
 * coordinates are rounded to 3 decimals (about 110 m) before they are stored; the rule itself uses
 * the exact values only in memory.
 */
@Repository
public class ContextRepository {

    public record Stored(long id, String username, Instant sampledAt, Instant receivedAt, double latRounded,
                         double lonRounded, double accuracyMeters, String context, boolean changed,
                         String ignoredReason) {
    }

    private static final String INSERT = "INSERT INTO context_events (username, sampled_at, lat_rounded, "
            + "lon_rounded, accuracy_m, context, changed, ignored_reason) VALUES (?,?,?,?,?,?,?,?)";

    private final JdbcTemplate jdbc;

    public ContextRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void save(String username, LocationSample sample, UserContext context, boolean changed,
                     String ignoredReason) {
        jdbc.update(INSERT, username, Timestamp.from(sample.sampledAt()),
                round(sample.lat()), round(sample.lon()), BigDecimal.valueOf(sample.accuracyMeters()).setScale(1, RoundingMode.HALF_UP),
                context.name(), changed, ignoredReason);
    }

    /** Newest first. */
    public List<Stored> history(int limit) {
        return jdbc.query("SELECT id, username, sampled_at, received_at, lat_rounded, lon_rounded, accuracy_m, "
                        + "context, changed, ignored_reason FROM context_events ORDER BY id DESC LIMIT ?",
                (rows, index) -> new Stored(rows.getLong("id"), rows.getString("username"),
                        rows.getTimestamp("sampled_at").toInstant(), rows.getTimestamp("received_at").toInstant(),
                        rows.getDouble("lat_rounded"), rows.getDouble("lon_rounded"),
                        rows.getDouble("accuracy_m"), rows.getString("context"), rows.getBoolean("changed"),
                        rows.getString("ignored_reason")),
                limit);
    }

    private static BigDecimal round(double value) {
        return BigDecimal.valueOf(value).setScale(3, RoundingMode.HALF_UP);
    }
}
