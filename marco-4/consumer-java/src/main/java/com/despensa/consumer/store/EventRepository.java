package com.despensa.consumer.store;

import org.json.JSONException;
import org.json.JSONObject;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.List;

/**
 * Stores events in PostgreSQL. Inserts are idempotent: the event id is the primary key,
 * so a repeated event is ignored.
 */
@Repository
public class EventRepository {

    private static final String INSERT = "INSERT INTO telemetry_events (event_id, device_id, entity_id, boot_id, "
            + "sequence, reason, window_start, window_end, unit, last_value, avg_value, min_value, max_value, "
            + "readings_count, invalid_count, state) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?) "
            + "ON CONFLICT (event_id) DO NOTHING";

    private static final String SELECT_ALL = "SELECT event_id, entity_id, window_end, last_value, avg_value, "
            + "state, reason, received_at FROM telemetry_events ORDER BY window_end";

    private final JdbcTemplate jdbc;

    public EventRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Inserts the event. Returns false if it was already stored.
     *
     * @throws DataAccessException if the database fails
     * @throws IllegalArgumentException if the event does not follow the contract
     */
    public boolean save(JSONObject event) {
        try {
            return jdbc.update(INSERT,
                    event.getString("eventId"),
                    event.getString("deviceId"),
                    event.getString("entityId"),
                    event.getString("bootId"),
                    event.getInt("sequence"),
                    event.getString("reason"),
                    Timestamp.from(Instant.parse(event.getString("windowStart"))),
                    Timestamp.from(Instant.parse(event.getString("windowEnd"))),
                    event.getString("unit"),
                    nullableInt(event, "lastValue"),
                    event.isNull("avgValue") ? null : new BigDecimal(event.get("avgValue").toString()),
                    nullableInt(event, "minValue"),
                    nullableInt(event, "maxValue"),
                    event.getInt("readingsCount"),
                    event.getInt("invalidCount"),
                    event.getString("state")) > 0;
        } catch (JSONException | DateTimeParseException e) {
            throw new IllegalArgumentException("Event does not follow the contract: " + e.getMessage(), e);
        }
    }

    /** Imports a JSONL log written before the database existed. Safe to repeat. Returns the new rows. */
    public int importJsonl(Path logFile) {
        if (!Files.exists(logFile)) return 0;
        int imported = 0;
        try {
            for (String line : Files.readAllLines(logFile)) {
                if (line.isBlank()) continue;
                try {
                    if (save(new JSONObject(line))) imported++;
                } catch (JSONException | IllegalArgumentException e) {
                    System.err.println("[WARN] Skipped a log line during import: " + e.getMessage());
                }
            }
        } catch (IOException e) {
            System.err.println("[WARN] Could not read " + logFile + " for import: " + e.getMessage());
        }
        return imported;
    }

    /** Every stored reading, oldest first. */
    public List<WeightSample> loadAll() {
        return jdbc.query(SELECT_ALL, (rows, index) -> {
            BigDecimal avg = rows.getBigDecimal("avg_value");
            return new WeightSample(rows.getString("entity_id"),
                    rows.getTimestamp("window_end").toInstant(),
                    rows.getObject("last_value", Integer.class),
                    avg == null ? null : avg.doubleValue(),
                    rows.getString("state"), rows.getString("reason"), rows.getString("event_id"),
                    rows.getTimestamp("received_at").toInstant());
        });
    }

    private static Integer nullableInt(JSONObject event, String key) {
        return event.isNull(key) ? null : event.getInt(key);
    }
}
