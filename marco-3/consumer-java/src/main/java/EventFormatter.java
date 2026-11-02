import org.json.JSONObject;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Builds the colored terminal line shown for each event.
 */
public final class EventFormatter {

    private static final Map<String, String> COLOR_MAP = new HashMap<>();
    static {
        COLOR_MAP.put("NORMAL",   "\u001B[92m");
        COLOR_MAP.put("ATENCAO",  "\u001B[93m");
        COLOR_MAP.put("CRITICO",  "\u001B[91m");
        COLOR_MAP.put("INVALIDO", "\u001B[90m");
    }

    private static final String RESET = "\u001B[0m";
    private static final String BOLD  = "\u001B[1m";
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss");

    private EventFormatter() {
    }

    public static String format(JSONObject payload) {
        String state = payload.optString("state", "UNKNOWN");
        String color = COLOR_MAP.getOrDefault(state, "");
        String timestamp = LocalTime.now().format(TIME_FORMAT);

        return BOLD + "[" + timestamp + "]" + RESET + " "
                + payload.optString("entityId", "?") + " | "
                + payload.optString("reason", "?") + " | "
                + color + BOLD + state + RESET + " | "
                + "ultimo=" + formatGrams(payload, "lastValue", false) + " "
                + "media=" + formatGrams(payload, "avgValue", true) + " "
                + "min=" + formatGrams(payload, "minValue", false) + " "
                + "max=" + formatGrams(payload, "maxValue", false) + " | "
                + "leituras=" + payload.optInt("readingsCount", 0) + " "
                + "invalidas=" + payload.optInt("invalidCount", 0) + " | "
                + "janela " + timeOnly(payload.optString("windowStart", "?"))
                + " a " + timeOnly(payload.optString("windowEnd", "?")) + " UTC | "
                + "seq=" + payload.optInt("sequence", 0);
    }

    private static String formatGrams(JSONObject payload, String key, boolean decimal) {
        if (payload.isNull(key)) return "n/a";
        if (decimal) return String.format(Locale.ROOT, "%.1fg", payload.optDouble(key));
        return payload.optInt(key) + "g";
    }

    // "2026-11-01T20:30:00Z" -> "20:30:00"
    private static String timeOnly(String iso) {
        int t = iso.indexOf('T');
        int z = iso.indexOf('Z');
        if (t < 0 || z < 0 || z <= t) return iso;
        return iso.substring(t + 1, z);
    }
}