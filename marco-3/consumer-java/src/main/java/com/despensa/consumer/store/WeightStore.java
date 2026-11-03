package com.despensa.consumer.store;

import com.despensa.consumer.mqtt.DuplicateFilter;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * In-memory history of weight readings per cell, rebuilt from the database at startup.
 */
@Component
public class WeightStore {

    private final Map<String, List<WeightSample>> historyByCell = new TreeMap<>();
    private final List<Consumer<WeightSample>> listeners = new CopyOnWriteArrayList<>();

    /** Loads past readings, also marking their ids as seen. */
    public void load(List<WeightSample> past, DuplicateFilter duplicateFilter) {
        int loaded = 0;
        for (WeightSample sample : past) {
            if (duplicateFilter.isDuplicate(sample.eventId())) continue;
            insert(sample);
            loaded++;
        }
        System.out.println("[INFO] Loaded " + loaded + " past events from the database");
    }

    public void add(WeightSample sample) {
        insert(sample);
        listeners.forEach(listener -> listener.accept(sample));
    }

    public void addListener(Consumer<WeightSample> listener) {
        listeners.add(listener);
    }

    /** Most recent sample of each cell, ordered by cell id. */
    public synchronized List<WeightSample> latestPerCell() {
        List<WeightSample> latest = new ArrayList<>();
        for (List<WeightSample> history : historyByCell.values()) {
            latest.add(history.get(history.size() - 1));
        }
        return latest;
    }

    public synchronized List<WeightSample> history(String entityId) {
        return new ArrayList<>(historyByCell.getOrDefault(entityId, List.of()));
    }

    private synchronized void insert(WeightSample sample) {
        List<WeightSample> history = historyByCell.computeIfAbsent(sample.entityId(), id -> new ArrayList<>());
        history.add(sample);
        // QoS 1 redelivery after an outage can bring events out of order
        if (history.size() > 1 && history.get(history.size() - 2).at().isAfter(sample.at())) {
            history.sort(Comparator.comparing(WeightSample::at));
        }
    }
}
