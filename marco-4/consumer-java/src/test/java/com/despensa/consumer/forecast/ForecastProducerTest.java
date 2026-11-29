package com.despensa.consumer.forecast;

import com.despensa.consumer.store.WeightSample;
import com.despensa.consumer.store.WeightStore;
import com.despensa.consumer.web.StreamBroadcaster;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The backend as a producer: when it emits a forecast, where it sends it, and what survives a DB failure. */
class ForecastProducerTest {

    private ForecastService service;
    private ForecastRepository repository;
    private StreamBroadcaster broadcaster;
    private ForecastProducer producer;
    private Instant now = Instant.parse("2026-11-26T15:00:00Z");
    private final Clock clock = new Clock() {
        @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    };

    @BeforeEach
    void setUp() {
        service = mock(ForecastService.class);
        repository = mock(ForecastRepository.class);
        broadcaster = mock(StreamBroadcaster.class);
        Forecast forecast = new Forecast(1, "e1", "previsao.estoque", "backend-java", "pote-cafe-01", now, now, "b",
                "g", 100, 10.0, 10.0, null, "NORMAL", Priority.NORMAL, false);
        when(service.forCell("pote-cafe-01")).thenReturn(Optional.of(forecast));
        producer = new ForecastProducer(mock(WeightStore.class), service, repository, broadcaster, clock);
    }

    private WeightSample sample(String state) {
        return new WeightSample("pote-cafe-01", now, 100, 100.0, state, "WINDOW_SUMMARY", "ev-" + state + now);
    }

    @Test
    void firstReadingProducesAndPublishesAForecast() {
        producer.onSample(sample("NORMAL"));
        verify(repository).save(any());
        verify(broadcaster).publish(eq("forecast"), any());
    }

    @Test
    void readingsInsideTheIntervalAreThrottled() {
        producer.onSample(sample("NORMAL"));
        now = now.plusSeconds(30);
        producer.onSample(sample("NORMAL"));
        verify(repository, times(1)).save(any());

        now = now.plusSeconds(30); // 60 s after the first
        producer.onSample(sample("NORMAL"));
        verify(repository, times(2)).save(any());
    }

    @Test
    void backlogReadingsDoNotProduceForecasts() {
        WeightSample old = new WeightSample("pote-cafe-01", now.minusSeconds(3600), 100, 100.0, "NORMAL",
                "WINDOW_SUMMARY", "ev-old");
        producer.onSample(old);
        verify(repository, times(0)).save(any());
        verify(broadcaster, times(0)).publish(any(), any());
    }

    @Test
    void stateChangeProducesAtOnce() {
        producer.onSample(sample("NORMAL"));
        now = now.plusSeconds(5);
        producer.onSample(sample("CRITICO"));
        verify(repository, times(2)).save(any());
    }

    @Test
    void databaseFailureStillPublishesToTheApp() {
        doThrow(new DataAccessResourceFailureException("db down")).when(repository).save(any());
        producer.onSample(sample("NORMAL"));
        verify(broadcaster).publish(eq("forecast"), any());
    }
}
