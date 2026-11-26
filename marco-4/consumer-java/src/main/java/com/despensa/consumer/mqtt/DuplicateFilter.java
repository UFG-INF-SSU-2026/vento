package com.despensa.consumer.mqtt;

import com.despensa.consumer.Config;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * In-memory duplicate detection that keeps only the most recent event ids.
 */
@Component
public class DuplicateFilter {

    private final Set<String> seenEventIds = Collections.synchronizedSet(
            Collections.newSetFromMap(new LinkedHashMap<String, Boolean>() {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
                    return size() > Config.MAX_SEEN_EVENT_IDS;
                }
            })
    );

    /** Returns true if the id was already seen. */
    public boolean isDuplicate(String eventId) {
        return !seenEventIds.add(eventId);
    }
}
