import java.util.HashMap;
import java.util.Map;

final class StateMachine {

    private static class Tracker {
        State   state = State.NORMAL;
        long    stateEnteredMs = -1;
        long    conditionStartMs = 0;
        boolean conditionActive = false;
    }

    private final Map<String, Tracker> trackers = new HashMap<>();

    Classification classify(String entityId, int value, long eventMs) {
        boolean valid = value >= Config.WEIGHT_VALID_MIN && value <= Config.WEIGHT_VALID_MAX;
        Tracker tracker = trackers.computeIfAbsent(entityId, k -> new Tracker());
        if (tracker.stateEnteredMs < 0) tracker.stateEnteredMs = eventMs;

        if (!valid) {
            transitionTo(tracker, State.INVALIDO, eventMs);
        } else {
            if (tracker.state == State.INVALIDO) transitionTo(tracker, State.NORMAL, eventMs);
            evaluate(tracker, value, eventMs);
        }

        long persistedMs = Math.max(0L, eventMs - tracker.stateEnteredMs);
        return new Classification(tracker.state, valid, persistedMs);
    }

    private void transitionTo(Tracker tracker, State newState, long eventMs) {
        if (tracker.state == newState) return;
        tracker.state = newState;
        tracker.stateEnteredMs = eventMs;
        tracker.conditionActive = false;
    }

    private void evaluate(Tracker tracker, int value, long eventMs) {
        switch (tracker.state) {
            case NORMAL:
                if (value < Config.THRESHOLD_WARNING) {
                    if (persisted(tracker, eventMs)) transitionTo(tracker, State.ATENCAO, eventMs);
                } else {
                    tracker.conditionActive = false;
                }
                break;
            case ATENCAO:
                if (value > Config.THRESHOLD_NORMAL) {
                    transitionTo(tracker, State.NORMAL, eventMs);
                } else if (value < Config.THRESHOLD_CRITICAL) {
                    if (persisted(tracker, eventMs)) transitionTo(tracker, State.CRITICO, eventMs);
                } else {
                    tracker.conditionActive = false;
                }
                break;
            case CRITICO:
                if (value > Config.THRESHOLD_RECOVER) transitionTo(tracker, State.ATENCAO, eventMs);
                break;
            case INVALIDO:
                break;
        }
    }


    private boolean persisted(Tracker tracker, long eventMs) {
        if (!tracker.conditionActive) {
            tracker.conditionActive = true;
            tracker.conditionStartMs = eventMs;
            return false;
        }
        return eventMs - tracker.conditionStartMs >= Config.PERSIST_MS;
    }
}