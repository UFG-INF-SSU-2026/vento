import org.json.JSONObject;

import java.time.Instant;
import java.time.format.DateTimeParseException;


final class EventProcessor {

    private final SequenceTracker sequenceTracker;
    private final StateMachine stateMachine;

    EventProcessor(SequenceTracker sequenceTracker, StateMachine stateMachine) {
        this.sequenceTracker = sequenceTracker;
        this.stateMachine = stateMachine;
    }


    boolean process(JSONObject payload) {
        String deviceId = payload.optString("deviceId", "");
        String entityId = payload.optString("entityId", "");
        if (deviceId.isEmpty() || entityId.isEmpty()
                || !payload.has("sequence") || !payload.has("value") || !payload.has("eventTimestamp")) {
            System.err.println("[WARN] Event discarded: missing required fields");
            return false;
        }

        long sequence = payload.getLong("sequence");
        int  value    = payload.getInt("value");
        long eventMs;
        try {
            eventMs = Instant.parse(payload.getString("eventTimestamp")).toEpochMilli();
        } catch (DateTimeParseException e) {
            System.err.println("[WARN] Event discarded: invalid eventTimestamp");
            return false;
        }

        Long previous = sequenceTracker.last(deviceId);
        switch (sequenceTracker.check(deviceId, sequence)) {
            case DUPLICATE:
                System.err.println("[WARN] Duplicate event discarded: " + deviceId + " seq=" + sequence);
                return false;
            case RESTART:
                System.err.println("[WARN] Sequence went back (" + previous + " -> " + sequence + "), assuming device restart");
                break;
            case GAP:
                System.err.println("[WARN] Sequence gap on " + deviceId + ": expected " + (previous + 1) + ", got " + sequence);
                break;
            case OK:
                break;
        }

        Classification result = stateMachine.classify(entityId, value, eventMs);
        payload.put("state", result.state().name());
        payload.put("valid", result.valid());
        payload.put("persisted_ms", result.persistedMs());
        return true;
    }
}