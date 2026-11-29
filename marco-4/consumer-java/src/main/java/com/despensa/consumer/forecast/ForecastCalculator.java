package com.despensa.consumer.forecast;

import com.despensa.consumer.store.ConsumptionCalculator;
import com.despensa.consumer.store.DailyConsumption;
import com.despensa.consumer.store.WeightSample;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/**
 * Predicts when a cell runs out from its recent consumption. Pure logic, no I/O.
 * <p>
 * Rate: average grams consumed per day over the last {@link #WINDOW_DAYS} days, counting only the days
 * with at least two valid readings (a day with one reading has nothing to compare). Without a positive
 * rate the forecast has no date.
 * <p>
 * Priority (docs/contract.md): ALTA when it ends in {@link #SOON_DAYS} days or less, NORMAL otherwise,
 * and null when there is no date.
 */
public final class ForecastCalculator {

    public static final int WINDOW_DAYS = 7;
    public static final double SOON_DAYS = 3;
    /** Readings arrive every 30 s; older than this means the device probably stopped. */
    public static final Duration STALE_AFTER = Duration.ofMinutes(2);
    public static final Duration VALIDITY = Duration.ofHours(1);

    private ForecastCalculator() {
    }

    /** Returns null when the cell has no history at all. */
    public static Forecast compute(String entityId, List<WeightSample> history, ZoneId zone, Instant now) {
        if (history.isEmpty()) return null;
        WeightSample last = history.get(history.size() - 1);

        Integer grams = null;
        for (int i = history.size() - 1; i >= 0 && grams == null; i--) grams = history.get(i).lastValue();

        Double rate = averageDailyConsumption(history, zone);
        Double daysRemaining = null;
        java.time.LocalDate emptyDate = null;
        if (grams != null && rate != null && rate > 0) {
            daysRemaining = Math.round(grams / rate * 10.0) / 10.0;
            emptyDate = now.atZone(zone).toLocalDate().plusDays((long) Math.floor(daysRemaining));
        }

        boolean stale = Duration.between(last.receivedAt(), now).compareTo(STALE_AFTER) > 0;
        return new Forecast(1, UUID.randomUUID().toString(), "previsao.estoque", "backend-java", entityId,
                now, now.plus(VALIDITY), last.eventId(), "g", grams,
                rate == null ? null : Math.round(rate * 10.0) / 10.0, daysRemaining, emptyDate,
                last.state(), priority(daysRemaining), stale);
    }

    static Double averageDailyConsumption(List<WeightSample> history, ZoneId zone) {
        List<DailyConsumption> days = ConsumptionCalculator.daily(history, zone, WINDOW_DAYS);
        int total = 0;
        int counted = 0;
        for (DailyConsumption day : days) {
            if (day.readings() >= 2) {
                total += day.consumedGrams();
                counted++;
            }
        }
        return counted == 0 ? null : (double) total / counted;
    }

    static Priority priority(Double daysRemaining) {
        if (daysRemaining == null) return null;
        return daysRemaining <= SOON_DAYS ? Priority.ALTA : Priority.NORMAL;
    }
}
