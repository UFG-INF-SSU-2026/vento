import org.json.JSONObject;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Optional;

/**
 * One weight reading of a cell, taken from an event (end of its window).
 * {@code lastValue} and {@code avgValue} are null when the window had no valid reading.
 */
public record WeightSample(String entityId, Instant at, Integer lastValue, Double avgValue,
                           String state, String reason, String eventId) {

    public static Optional<WeightSample> from(JSONObject payload) {
        String entityId = payload.optString("entityId", "");
        if (entityId.isEmpty()) return Optional.empty();
        try {
            Instant at = Instant.parse(payload.optString("windowEnd", ""));
            Integer last = payload.isNull("lastValue") ? null : payload.optInt("lastValue");
            Double avg = payload.isNull("avgValue") ? null : payload.optDouble("avgValue");
            return Optional.of(new WeightSample(entityId, at, last, avg,
                    payload.optString("state", "UNKNOWN"),
                    payload.optString("reason", "?"),
                    payload.optString("eventId", "")));
        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
    }

    public JSONObject toJson() {
        return new JSONObject()
                .put("entityId", entityId)
                .put("at", at.toString())
                .put("lastValue", lastValue == null ? JSONObject.NULL : lastValue)
                .put("avgValue", avgValue == null ? JSONObject.NULL : avgValue)
                .put("state", state)
                .put("reason", reason)
                .put("unit", "g");
    }
}
