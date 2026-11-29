package com.despensa.consumer.store;

import org.json.JSONObject;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Optional;

/**
 * One weight reading of a cell, taken from an event (end of its window).
 * {@code lastValue} and {@code avgValue} are null when the window had no valid reading.
 * {@code at} is the device clock (end of the window) and orders the history; {@code receivedAt} is the
 * backend clock when the event arrived and is what tells whether the device is still alive: the device
 * clock may drift or lag (the Wokwi simulator runs slower than real time), so it cannot judge freshness.
 */
public record WeightSample(String entityId, Instant at, Integer lastValue, Double avgValue,
                           String state, String reason, String eventId, Instant receivedAt) {

    /** Without a known arrival time, the device time stands in for it. */
    public WeightSample(String entityId, Instant at, Integer lastValue, Double avgValue,
                        String state, String reason, String eventId) {
        this(entityId, at, lastValue, avgValue, state, reason, eventId, at);
    }

    public static Optional<WeightSample> from(JSONObject payload) {
        return from(payload, Instant.now());
    }

    public static Optional<WeightSample> from(JSONObject payload, Instant receivedAt) {
        String entityId = payload.optString("entityId", "");
        if (entityId.isEmpty()) return Optional.empty();
        try {
            Instant at = Instant.parse(payload.optString("windowEnd", ""));
            Integer last = payload.isNull("lastValue") ? null : payload.optInt("lastValue");
            Double avg = payload.isNull("avgValue") ? null : payload.optDouble("avgValue");
            return Optional.of(new WeightSample(entityId, at, last, avg,
                    payload.optString("state", "UNKNOWN"),
                    payload.optString("reason", "?"),
                    payload.optString("eventId", ""), receivedAt));
        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
    }
}
