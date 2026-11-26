package com.despensa.consumer.store;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ConsumptionCalculatorTest {

    private static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");

    private static WeightSample sample(int minute, Integer lastValue) {
        Instant at = LocalDate.now(ZONE).atTime(12, minute).atZone(ZONE).toInstant();
        return new WeightSample("pote-cafe-01", at, lastValue, lastValue == null ? null : lastValue.doubleValue(),
                "NORMAL", "WINDOW_SUMMARY", "event-" + minute);
    }

    @Test
    void dropsAreConsumptionAndRisesAreRefills() {
        // 300 -> 280 (-20), invalid window skipped, 280 -> 270 (-10), 270 -> 400 (+130 refill), 400 -> 380 (-20)
        List<WeightSample> history = List.of(sample(0, 300), sample(1, 280), sample(2, null),
                sample(3, 270), sample(4, 400), sample(5, 380));

        List<DailyConsumption> days = ConsumptionCalculator.daily(history, ZONE, 3);

        assertEquals(3, days.size());
        DailyConsumption today = days.get(2);
        assertEquals(LocalDate.now(ZONE), today.date());
        assertEquals(50, today.consumedGrams());
        assertEquals(130, today.refilledGrams());
        assertEquals(5, today.readings());
        assertEquals(0, days.get(0).consumedGrams());
    }

    @Test
    void firstReadingHasNothingToCompareWith() {
        DailyConsumption today = ConsumptionCalculator.daily(List.of(sample(0, 300)), ZONE, 1).get(0);

        assertEquals(0, today.consumedGrams());
        assertEquals(0, today.refilledGrams());
        assertEquals(1, today.readings());
    }
}
