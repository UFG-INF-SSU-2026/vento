import org.json.JSONObject;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;


final class ConsoleFormatter {

    private static final Map<String, String> COLOR_MAP = new HashMap<>();
    static {
        COLOR_MAP.put("NORMAL",   "\u001B[92m");
        COLOR_MAP.put("ATENCAO",  "\u001B[93m");
        COLOR_MAP.put("CRITICO",  "\u001B[91m");
        COLOR_MAP.put("INVALIDO", "\u001B[90m");
    }
    private static final String RESET = "\u001B[0m";
    private static final String BOLD  = "\u001B[1m";

    private ConsoleFormatter() {
    }

    static String formatLine(JSONObject payload) {
        String state   = payload.optString("state", "UNKNOWN");
        String color   = COLOR_MAP.getOrDefault(state, "");
        String device  = payload.optString("deviceId", "?");
        int    seq     = payload.optInt("sequence", 0);
        int    value   = payload.optInt("value", 0);
        String unit    = payload.optString("unit", "g");
        String eventTs = payload.optString("eventTimestamp", "?");
        long   pMs     = payload.optLong("persisted_ms", 0);
        String eventId = payload.optString("eventId", "");

        String timestamp = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"));

        StringBuilder line = new StringBuilder();
        line.append(BOLD).append('[').append(timestamp).append(']').append(RESET).append(' ')
                .append(device).append(" | ")
                .append("seq=").append(seq).append(" | ")
                .append(color).append(BOLD).append(state).append(RESET).append(" | ")
                .append(value).append(unit).append(" | ")
                .append("persisted=").append(pMs).append("ms | ")
                .append("event_time=").append(eventTs);

        if (!eventId.isEmpty()) {
            line.append(" | id=").append(eventId);
        }
        return line.toString();
    }
}