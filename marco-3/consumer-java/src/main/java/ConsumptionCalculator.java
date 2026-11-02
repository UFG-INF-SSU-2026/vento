import org.json.JSONArray;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Daily consumption of a cell: the sum of the weight drops between consecutive valid readings.
 * A rise in weight is a refill and is reported apart, never subtracted from the consumption.
 */
public final class ConsumptionCalculator {

    private ConsumptionCalculator() {
    }

    /** Returns one entry per day, oldest first, ending today, including days with no data. */
    public static JSONArray daily(List<WeightSample> history, ZoneId zone, int days) {
        LocalDate today = LocalDate.now(zone);
        Map<LocalDate, int[]> byDay = new TreeMap<>(); // [consumed, refilled, readings]
        for (int i = 0; i < days; i++) {
            byDay.put(today.minusDays(days - 1 - i), new int[3]);
        }

        WeightSample previous = null;
        for (WeightSample sample : history) {
            if (sample.lastValue() == null) continue; // invalid window: no weight to compare
            int[] day = byDay.get(sample.at().atZone(zone).toLocalDate());
            if (previous != null && day != null) {
                int delta = sample.lastValue() - previous.lastValue();
                if (delta < 0) day[0] += -delta;
                else day[1] += delta;
            }
            if (day != null) day[2]++;
            previous = sample;
        }

        JSONArray result = new JSONArray();
        byDay.forEach((date, v) -> result.put(new JSONObject()
                .put("date", date.toString())
                .put("consumedGrams", v[0])
                .put("refilledGrams", v[1])
                .put("readings", v[2])));
        return result;
    }
}
