package com.despensa.consumer.store;

import com.despensa.consumer.mqtt.DuplicateFilter;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.stereotype.Component;

/**
 * Runs once at startup, before the web server accepts requests: imports the JSONL log into the
 * database (without repeating what is already there) and loads the history into memory.
 */
@Component
public class HistoryLoader implements SmartInitializingSingleton {

    private final EventRepository repository;
    private final EventLogger eventLogger;
    private final WeightStore weightStore;
    private final DuplicateFilter duplicateFilter;

    public HistoryLoader(EventRepository repository, EventLogger eventLogger, WeightStore weightStore,
                         DuplicateFilter duplicateFilter) {
        this.repository = repository;
        this.eventLogger = eventLogger;
        this.weightStore = weightStore;
        this.duplicateFilter = duplicateFilter;
    }

    @Override
    public void afterSingletonsInstantiated() {
        int imported = repository.importJsonl(eventLogger.getLogFile());
        if (imported > 0) {
            System.out.println("[INFO] Imported " + imported + " events from the JSONL log into the database");
        }
        weightStore.load(repository.loadAll(), duplicateFilter);
    }
}
