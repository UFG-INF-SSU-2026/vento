package com.despensa.consumer.forecast;

import com.despensa.consumer.store.WeightSample;
import com.despensa.consumer.store.WeightStore;
import com.despensa.consumer.web.StreamBroadcaster;
import jakarta.annotation.PostConstruct;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/**
 * Second producer of the system: for each new telemetry reading it may produce a {@code previsao.estoque}
 * event, store it and push it to the open app streams (SSE event "forecast").
 * <p>
 * Backlog readings (older than {@link ForecastCalculator#STALE_AFTER}) do not produce forecasts.
 * <p>
 * To avoid one forecast per 30 s window, a cell gets a new forecast when its state changed or when
 * {@link #MIN_INTERVAL} passed since the last one.
 */
@Component
public class ForecastProducer {

    static final Duration MIN_INTERVAL = Duration.ofSeconds(60);

    private record Last(Instant at, String state) {
    }

    private final WeightStore store;
    private final ForecastService service;
    private final ForecastRepository repository;
    private final StreamBroadcaster broadcaster;
    private final Clock clock;
    private final Map<String, Last> lastByCell = new HashMap<>();

    public ForecastProducer(WeightStore store, ForecastService service, ForecastRepository repository,
                            StreamBroadcaster broadcaster, Clock clock) {
        this.store = store;
        this.service = service;
        this.repository = repository;
        this.broadcaster = broadcaster;
        this.clock = clock;
    }

    @PostConstruct
    void listen() {
        store.addListener(this::onSample);
    }

    /** Package-private so tests can call it without the MQTT flow. */
    synchronized void onSample(WeightSample sample) {
        Instant now = clock.instant();
        // a reading that is already stale is a backlog delivered after an outage or read from the database:
        // a forecast "now" built on it would only say the data is old, so wait for a live reading
        if (Duration.between(sample.receivedAt(), now).compareTo(ForecastCalculator.STALE_AFTER) > 0) return;
        Last last = lastByCell.get(sample.entityId());
        boolean due = last == null || !last.state().equals(sample.state())
                || Duration.between(last.at(), now).compareTo(MIN_INTERVAL) >= 0;
        if (!due) return;

        service.forCell(sample.entityId()).ifPresent(forecast -> {
            lastByCell.put(sample.entityId(), new Last(now, sample.state()));
            try {
                repository.save(forecast);
            } catch (DataAccessException e) {
                System.err.println("[ERROR] Could not save forecast " + forecast.eventId() + ": " + e.getMessage());
            }
            broadcaster.publish("forecast", forecast);
            System.out.println("[FORECAST] " + forecast.entityId() + " " + forecast.priority()
                    + " daysRemaining=" + forecast.daysRemaining());
        });
    }
}
