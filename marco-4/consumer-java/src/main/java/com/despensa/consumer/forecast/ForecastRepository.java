package com.despensa.consumer.forecast;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.sql.Timestamp;

/** Stores the forecasts the backend produced (insert only, like the telemetry events). */
@Repository
public class ForecastRepository {

    private static final String INSERT = "INSERT INTO forecasts (event_id, entity_id, based_on_event_id, "
            + "generated_at, valid_until, current_grams, avg_daily_grams, days_remaining, predicted_end_date, "
            + "state, priority, stale) VALUES (?,?,?,?,?,?,?,?,?,?,?,?) ON CONFLICT (event_id) DO NOTHING";

    private final JdbcTemplate jdbc;

    public ForecastRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void save(Forecast f) {
        jdbc.update(INSERT, f.eventId(), f.entityId(), f.basedOnEventId(),
                Timestamp.from(f.generatedAt()), Timestamp.from(f.validUntil()), f.currentGrams(),
                f.avgDailyConsumptionGrams(), f.daysRemaining(),
                f.predictedEndDate() == null ? null : Date.valueOf(f.predictedEndDate()),
                f.state(), f.priority() == null ? null : f.priority().name(), f.stale());
    }

    public long count() {
        Long total = jdbc.queryForObject("SELECT count(*) FROM forecasts", Long.class);
        return total == null ? 0 : total;
    }
}
