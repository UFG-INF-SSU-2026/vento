package com.despensa.consumer.context;

import com.despensa.consumer.forecast.ForecastService;
import com.despensa.consumer.forecast.Forecast;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Context flow with state and time, using a controllable clock and a mocked store. */
class ContextServiceTest {

    private static final Instant T0 = Instant.parse("2026-11-26T15:00:00Z");
    private static final ContextProperties PROPS = new ContextProperties(
            new ContextProperties.Place(0, 0, 150), java.util.List.of(new ContextProperties.Place(0, 0.0100, 150)), 300, 100, 1.2);

    private final MutableClock clock = new MutableClock(T0);
    private ContextRepository repository;
    private ForecastService forecasts;
    private ContextService service;

    /** Clock that tests can move forward. */
    static final class MutableClock extends Clock {
        private Instant now;
        MutableClock(Instant now) { this.now = now; }
        void advanceSeconds(long s) { now = now.plusSeconds(s); }
        @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    @BeforeEach
    void setUp() {
        repository = mock(ContextRepository.class);
        forecasts = mock(ForecastService.class);
        Forecast critical = new Forecast(1, "e", "previsao.estoque", "backend-java", "pote-cafe-01", T0, T0, "b", "g",
                30, 10.0, null, null, "CRITICO", null, false);
        when(forecasts.all()).thenReturn(List.of(critical));
        service = new ContextService(PROPS, repository, forecasts, clock);
    }

    private LocationSample market() { return new LocationSample(0, 0.0100, 10, clock.instant()); }
    private LocationSample home() { return new LocationSample(0, 0, 10, clock.instant()); }

    @Test
    void startsUnknown() {
        assertEquals(UserContext.DESCONHECIDO, service.current("app"));
    }

    @Test
    void enteringTheMarketChangesTheContextAndNotifiesAboutCriticalItems() {
        ContextResult atHome = service.submit("app", home());
        assertEquals(UserContext.EM_CASA, atHome.context());
        assertTrue(atHome.changed());
        assertFalse(atHome.atMarket());
        assertTrue(atHome.shoppingList().isEmpty()); // the list exists only at the market

        clock.advanceSeconds(60);
        ContextResult atMarket = service.submit("app", market());
        assertEquals(UserContext.NO_MERCADO, atMarket.context());
        assertTrue(atMarket.changed());
        assertTrue(atMarket.atMarket());
        assertTrue(atMarket.shouldNotify()); // the same data, another context, another response
        assertEquals(1, atMarket.shoppingList().size());
    }

    @Test
    void repeatedSampleInTheSamePlaceIsNotAChange() {
        service.submit("app", market());
        clock.advanceSeconds(30);
        assertFalse(service.submit("app", market()).changed());
    }

    @Test
    void contextExpiresWithoutNewSamples() {
        service.submit("app", market());
        clock.advanceSeconds(299);
        assertEquals(UserContext.NO_MERCADO, service.current("app"));
        clock.advanceSeconds(2); // 301 s after the sample
        assertEquals(UserContext.DESCONHECIDO, service.current("app"));
        assertFalse(service.shoppingList("app").shouldNotify());
        assertFalse(service.shoppingList("app").atMarket());
    }

    @Test
    void delayedSampleDoesNotMoveTheContextBack() {
        service.submit("app", market());
        clock.advanceSeconds(400);
        service.submit("app", market()); // fresh sample renews the context
        // the phone uploads an old "at home" sample that it kept while offline
        LocationSample old = new LocationSample(0, 0, 10, clock.instant().minusSeconds(350));
        ContextResult result = service.submit("app", old);
        assertEquals("STALE_SAMPLE", result.ignoredReason());
        assertFalse(result.changed());
        assertEquals(UserContext.NO_MERCADO, result.context());
    }

    @Test
    void olderSampleArrivingLateDoesNotReplaceTheNewerOne() {
        // left home at T0, arrived at the market 60 s later; the "at home" reading of T0+10 was stuck in the network
        service.submit("app", home());
        clock.advanceSeconds(60);
        service.submit("app", market());
        clock.advanceSeconds(5);
        LocationSample delayedHome = new LocationSample(0, 0, 10, T0.plusSeconds(10));

        ContextResult result = service.submit("app", delayedHome);

        assertEquals("OUT_OF_ORDER", result.ignoredReason());
        assertFalse(result.changed());
        assertEquals(UserContext.NO_MERCADO, result.context());
        assertEquals(UserContext.NO_MERCADO, service.current("app"));
        // the validity still counts from the newest sample, not from the late one
        assertEquals(T0.plusSeconds(60 + 300), result.validUntil());
        // the late reading is stored with the reason, and the context of the record stays the current one
        verify(repository).save(eq("app"), eq(delayedHome), eq(UserContext.NO_MERCADO), eq(false), eq("OUT_OF_ORDER"));
    }

    @Test
    void sampleWithTheSameTimeAsTheLastOneIsStillAccepted() {
        service.submit("app", market());
        LocationSample sameTime = new LocationSample(0, 0.0100, 10, clock.instant());
        assertEquals(null, service.submit("app", sameTime).ignoredReason());
    }

    @Test
    void lowAccuracySampleDoesNotAdvanceTheOrder() {
        service.submit("app", home());
        clock.advanceSeconds(30);
        // inconclusive newer sample: ignored, so it must not make an older but valid sample look late
        service.submit("app", new LocationSample(0, 0, 500, clock.instant()));
        LocationSample olderValid = new LocationSample(0, 0.0100, 10, T0.plusSeconds(10));
        assertEquals(null, service.submit("app", olderValid).ignoredReason());
    }

    @Test
    void usersDoNotShareContext() {
        service.submit("app", market());
        assertEquals(UserContext.DESCONHECIDO, service.current("someone-else"));
    }

    @Test
    void sampleFromTheFutureIsRejected() {
        LocationSample future = new LocationSample(0, 0, 10, clock.instant().plusSeconds(120));
        assertThrows(IllegalArgumentException.class, () -> service.submit("app", future));
    }

    @Test
    void everySampleIsStoredWithItsDecision() {
        service.submit("app", market());
        verify(repository).save(eq("app"), any(), eq(UserContext.NO_MERCADO), eq(true), eq(null));
    }

    @Test
    void databaseFailureDoesNotBreakTheAnswer() {
        doThrow(new DataAccessResourceFailureException("db down")).when(repository)
                .save(any(), any(), any(), anyBoolean(), any());
        assertEquals(UserContext.NO_MERCADO, service.submit("app", market()).context());
    }
}
