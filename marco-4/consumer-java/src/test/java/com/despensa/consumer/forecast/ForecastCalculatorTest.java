package com.despensa.consumer.forecast;

import com.despensa.consumer.context.UserContext;
import com.despensa.consumer.store.WeightSample;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ForecastCalculatorTest {

    private static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");

    private static Instant at(int daysAgo, int hour) {
        return LocalDate.now(ZONE).minusDays(daysAgo).atTime(hour, 0).atZone(ZONE).toInstant();
    }

    private static WeightSample sample(Instant at, Integer grams, String state) {
        return new WeightSample("pote-cafe-01", at, grams, grams == null ? null : grams.doubleValue(), state,
                "WINDOW_SUMMARY", "event-" + at.toEpochMilli());
    }

    /** 100 g consumed per day on each of the last 3 days: 400 -> 300 -> 200 -> 100. */
    private static List<WeightSample> consumingHundredPerDay() {
        List<WeightSample> history = new ArrayList<>();
        history.add(sample(at(2, 8), 400, "NORMAL"));
        history.add(sample(at(2, 20), 300, "NORMAL"));
        history.add(sample(at(1, 8), 300, "NORMAL"));
        history.add(sample(at(1, 20), 200, "NORMAL"));
        history.add(sample(at(0, 1), 200, "NORMAL"));
        history.add(sample(at(0, 2), 100, "NORMAL"));
        return history;
    }

    @Test
    void emptyHistoryHasNoForecast() {
        assertNull(ForecastCalculator.compute("x", List.of(), ZONE, Instant.now()));
    }

    @Test
    void predictsDaysRemainingFromTheAverageDailyConsumption() {
        List<WeightSample> history = consumingHundredPerDay();
        Instant now = history.get(history.size() - 1).at().plusSeconds(30);

        Forecast f = ForecastCalculator.compute("pote-cafe-01", history, ZONE, now);

        assertEquals(100, f.currentGrams());
        assertEquals(100.0, f.avgDailyConsumptionGrams(), 0.01);
        assertEquals(1.0, f.daysRemaining(), 0.01);
        assertEquals(now.atZone(ZONE).toLocalDate().plusDays(1), f.predictedEndDate());
        assertEquals(Priority.ALTA, f.priority()); // ends in 1 day (<= 3)
        assertFalse(f.stale());
        assertEquals("previsao.estoque", f.eventType());
        assertEquals("backend-java", f.producer());
        assertEquals(now.plus(java.time.Duration.ofHours(1)), f.validUntil()); // contract: valid for 1 hour
    }

    @Test
    void normalWithPlentyOfTimeIsLowPriority() {
        List<WeightSample> history = List.of(sample(at(0, 1), 480, "NORMAL"), sample(at(0, 2), 470, "NORMAL"));
        Forecast f = ForecastCalculator.compute("pote-cafe-01", history, ZONE, history.get(1).at().plusSeconds(10));
        assertEquals(Priority.NORMAL, f.priority());
        assertEquals(47.0, f.daysRemaining(), 0.01);
    }

    @Test
    void priorityDependsOnlyOnTheDaysRemaining() {
        assertEquals(Priority.ALTA, ForecastCalculator.priority(0.5));
        assertEquals(Priority.ALTA, ForecastCalculator.priority(3.0));
        assertEquals(Priority.NORMAL, ForecastCalculator.priority(3.1));
        assertNull(ForecastCalculator.priority(null));
    }

    @Test
    void withoutConsumptionThereIsNoDate() {
        List<WeightSample> history = List.of(sample(at(0, 1), 300, "NORMAL"), sample(at(0, 2), 300, "NORMAL"));
        Forecast f = ForecastCalculator.compute("pote-cafe-01", history, ZONE, history.get(1).at().plusSeconds(10));
        assertEquals(0.0, f.avgDailyConsumptionGrams(), 0.01);
        assertNull(f.daysRemaining());
        assertNull(f.predictedEndDate());
        assertNull(f.priority()); // no consumption measured: no priority either
    }

    @Test
    void singleReadingHasNoRate() {
        List<WeightSample> history = List.of(sample(at(0, 1), 300, "NORMAL"));
        Forecast f = ForecastCalculator.compute("pote-cafe-01", history, ZONE, history.get(0).at().plusSeconds(10));
        assertNull(f.avgDailyConsumptionGrams());
        assertNull(f.daysRemaining());
    }

    @Test
    void freshnessFollowsArrivalTimeNotTheDeviceClock() {
        // the device clock is 16 min behind (Wokwi runs slower than real time), but the event just arrived
        Instant now = Instant.parse("2026-11-28T00:24:00Z");
        WeightSample lagging = new WeightSample("x", now.minusSeconds(16 * 60), 100, 100.0, "NORMAL",
                "WINDOW_SUMMARY", "ev-lag", now.minusSeconds(5));
        assertFalse(ForecastCalculator.compute("x", List.of(lagging), ZONE, now).stale());
        assertTrue(ForecastCalculator.compute("x", List.of(lagging), ZONE, now.plusSeconds(200)).stale());
    }

    @Test
    void oldLastReadingIsStale() {
        List<WeightSample> history = consumingHundredPerDay();
        Instant lastAt = history.get(history.size() - 1).at();
        assertFalse(ForecastCalculator.compute("x", history, ZONE, lastAt.plusSeconds(120)).stale());
        assertTrue(ForecastCalculator.compute("x", history, ZONE, lastAt.plusSeconds(121)).stale());
    }

    @Test
    void invalidLastWindowKeepsTheLastValidWeight() {
        List<WeightSample> history = new ArrayList<>(consumingHundredPerDay());
        history.add(sample(history.get(history.size() - 1).at().plusSeconds(30), null, "INVALIDO"));
        Forecast f = ForecastCalculator.compute("x", history, ZONE, history.get(history.size() - 1).at());
        assertEquals(100, f.currentGrams());
        assertEquals("INVALIDO", f.state());
    }

    // ---- shopping list ----

    private static Forecast forecast(String id, String state, Double days, boolean stale) {
        return new Forecast(1, "e-" + id, "previsao.estoque", "backend-java", id, Instant.now(), Instant.now(), "b",
                "g", 100, 10.0, days, null, state, ForecastCalculator.priority(days), stale);
    }

    @Test
    void shoppingListKeepsOnlyAttentionAndCriticalItemsCriticalFirst() {
        List<Forecast> forecasts = List.of(forecast("c", "NORMAL", 30.0, false),
                forecast("b", "ATENCAO", 2.0, false), forecast("a", "CRITICO", null, false),
                forecast("d", "ATENCAO", 1.0, false), forecast("e", "INVALIDO", null, false));

        ShoppingList list = ShoppingListBuilder.build(UserContext.NO_MERCADO, forecasts, Instant.now());

        assertTrue(list.atMarket());
        assertEquals(List.of("a", "d", "b"), list.shoppingList().stream().map(ShoppingList.Item::entityId).toList());
    }

    @Test
    void listIsEmptyOutsideTheMarket() {
        List<Forecast> forecasts = List.of(forecast("a", "CRITICO", null, false));
        for (UserContext context : List.of(UserContext.EM_CASA, UserContext.EM_TRANSITO, UserContext.DESCONHECIDO)) {
            ShoppingList list = ShoppingListBuilder.build(context, forecasts, Instant.now());
            assertFalse(list.atMarket());
            assertTrue(list.shoppingList().isEmpty());
            assertFalse(list.shouldNotify());
        }
    }

    @Test
    void notifiesOnlyAtTheMarketWithFreshData() {
        List<Forecast> fresh = List.of(forecast("a", "CRITICO", null, false));
        List<Forecast> stale = List.of(forecast("a", "CRITICO", null, true));

        assertTrue(ShoppingListBuilder.build(UserContext.NO_MERCADO, fresh, Instant.now()).shouldNotify());
        assertFalse(ShoppingListBuilder.build(UserContext.NO_MERCADO, stale, Instant.now()).shouldNotify());
        assertFalse(ShoppingListBuilder.build(UserContext.NO_MERCADO, List.of(), Instant.now()).shouldNotify());
    }
}
