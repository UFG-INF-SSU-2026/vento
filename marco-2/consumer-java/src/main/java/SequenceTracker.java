import java.util.HashMap;
import java.util.Map;

final class SequenceTracker {

    enum Result { OK, DUPLICATE, GAP, RESTART }

    private final Map<String, Long> lastSequence = new HashMap<>();

    Long last(String deviceId) {
        return lastSequence.get(deviceId);
    }

    Result check(String deviceId, long sequence) {
        Long previous = lastSequence.put(deviceId, sequence);
        if (previous == null) return Result.OK;
        if (sequence == previous) return Result.DUPLICATE;
        if (sequence < previous) return Result.RESTART;
        if (sequence > previous + 1) return Result.GAP;
        return Result.OK;
    }
}