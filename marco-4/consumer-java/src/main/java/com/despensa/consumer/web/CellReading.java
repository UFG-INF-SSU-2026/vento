package com.despensa.consumer.web;

import com.despensa.consumer.store.WeightSample;

import java.time.Instant;

/** A cell reading as the API returns it. {@code lastValue} and {@code avgValue} are null for an invalid window. */
public record CellReading(String entityId, Instant at, Integer lastValue, Double avgValue,
                          String state, String reason, String unit) {

    public static CellReading from(WeightSample sample) {
        return new CellReading(sample.entityId(), sample.at(), sample.lastValue(), sample.avgValue(),
                sample.state(), sample.reason(), "g");
    }
}
