package com.despensa.consumer.forecast;

import com.despensa.consumer.Config;
import com.despensa.consumer.store.WeightSample;
import com.despensa.consumer.store.WeightStore;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.List;
import java.util.Optional;

/** Computes forecasts from the in-memory history, always up to date (also right after a restart). */
@Service
public class ForecastService {

    private final WeightStore store;
    private final Clock clock;

    public ForecastService(WeightStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    public Optional<Forecast> forCell(String entityId) {
        List<WeightSample> history = store.history(entityId);
        return Optional.ofNullable(ForecastCalculator.compute(entityId, history, Config.TIME_ZONE, clock.instant()));
    }

    public List<Forecast> all() {
        return store.latestPerCell().stream()
                .map(sample -> forCell(sample.entityId()))
                .flatMap(Optional::stream)
                .toList();
    }
}
