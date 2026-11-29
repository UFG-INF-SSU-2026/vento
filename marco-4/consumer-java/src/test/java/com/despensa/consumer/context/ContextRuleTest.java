package com.despensa.consumer.context;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Unit tests of the context rule: places, hysteresis, validity and accuracy. No Spring involved. */
class ContextRuleTest {

    private static final Instant NOW = Instant.parse("2026-11-26T15:00:00Z");
    // home at (0,0) and market at (0, 0.0100 deg) = about 1.1 km east; 1 deg of longitude at the equator = 111.2 km
    private static final ContextProperties PROPS = new ContextProperties(
            new ContextProperties.Place(0, 0, 150), java.util.List.of(new ContextProperties.Place(0, 0.0100, 150)), 300, 100, 1.2);
    private final ContextRule rule = new ContextRule(PROPS);

    private static LocationSample at(double lon, double accuracy, Instant sampledAt) {
        return new LocationSample(0, lon, accuracy, sampledAt);
    }

    @Test
    void insideTheMarketRadiusIsNoMercado() {
        ContextDecision d = rule.decide(at(0.0100, 10, NOW), UserContext.EM_TRANSITO, NOW);
        assertEquals(UserContext.NO_MERCADO, d.context());
        assertTrue(d.accepted());
    }

    @Test
    void anyOfSeveralMarketsCountsAsNoMercado() {
        ContextProperties two = new ContextProperties(new ContextProperties.Place(0, 0, 150),
                java.util.List.of(new ContextProperties.Place(0, 0.0100, 150), new ContextProperties.Place(0, 0.0200, 150)),
                300, 100, 1.2);
        ContextRule multi = new ContextRule(two);
        assertEquals(UserContext.NO_MERCADO, multi.decide(at(0.0100, 10, NOW), UserContext.EM_TRANSITO, NOW).context());
        assertEquals(UserContext.NO_MERCADO, multi.decide(at(0.0200, 10, NOW), UserContext.EM_TRANSITO, NOW).context());
        assertEquals(UserContext.EM_TRANSITO, multi.decide(at(0.0150, 10, NOW), UserContext.EM_TRANSITO, NOW).context());
    }

    @Test
    void insideTheHomeRadiusIsEmCasa() {
        assertEquals(UserContext.EM_CASA, rule.decide(at(0.0005, 10, NOW), UserContext.DESCONHECIDO, NOW).context());
    }

    @Test
    void betweenThePlacesIsEmTransito() {
        assertEquals(UserContext.EM_TRANSITO, rule.decide(at(0.0050, 10, NOW), UserContext.EM_CASA, NOW).context());
    }

    @Test
    void hysteresisKeepsTheUserInsideJustBeyondTheRadius() {
        // 0.0015 deg = 167 m from home: outside 150 m, inside 150 x 1.2 = 180 m
        LocationSample border = at(0.0015, 10, NOW);
        assertEquals(UserContext.EM_CASA, rule.decide(border, UserContext.EM_CASA, NOW).context());
        // the same point does not let someone who was in transit enter
        assertEquals(UserContext.EM_TRANSITO, rule.decide(border, UserContext.EM_TRANSITO, NOW).context());
    }

    @Test
    void farBeyondTheExitMarginLeavesThePlace() {
        // 0.0020 deg = 222 m from home: beyond 180 m
        assertEquals(UserContext.EM_TRANSITO, rule.decide(at(0.0020, 10, NOW), UserContext.EM_CASA, NOW).context());
    }

    @Test
    void staleSampleIsIgnoredAndKeepsThePreviousContext() {
        Instant old = NOW.minusSeconds(301);
        ContextDecision d = rule.decide(at(0.0100, 10, old), UserContext.EM_CASA, NOW);
        assertFalse(d.accepted());
        assertEquals("STALE_SAMPLE", d.ignoredReason());
        assertEquals(UserContext.EM_CASA, d.context());
    }

    @Test
    void sampleExactlyAtTheValidityLimitStillCounts() {
        assertTrue(rule.decide(at(0.0100, 10, NOW.minusSeconds(300)), UserContext.EM_CASA, NOW).accepted());
    }

    @Test
    void lowAccuracySampleIsInconclusive() {
        ContextDecision d = rule.decide(at(0.0100, 101, NOW), UserContext.EM_TRANSITO, NOW);
        assertEquals("LOW_ACCURACY", d.ignoredReason());
        assertEquals(UserContext.EM_TRANSITO, d.context());
    }

    @Test
    void sampleContractRejectsInvalidValues() {
        assertThrows(IllegalArgumentException.class, () -> new LocationSample(91, 0, 5, NOW));
        assertThrows(IllegalArgumentException.class, () -> new LocationSample(0, 181, 5, NOW));
        assertThrows(IllegalArgumentException.class, () -> new LocationSample(0, 0, -1, NOW));
        assertThrows(IllegalArgumentException.class, () -> new LocationSample(Double.NaN, 0, 5, NOW));
        assertThrows(IllegalArgumentException.class, () -> new LocationSample(0, 0, 5, null));
    }

    @Test
    void haversineDistanceIsReasonable() {
        // 0.01 deg of longitude at the equator is about 1112 m
        assertEquals(1112, Geo.distanceMeters(0, 0, 0, 0.01), 5);
    }
}
