package com.despensa.consumer.web;

import com.despensa.consumer.Config;
import com.despensa.consumer.store.ConsumptionCalculator;
import com.despensa.consumer.store.WeightSample;
import com.despensa.consumer.store.WeightStore;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
public class CellsController {

    private static final int DEFAULT_DAYS = 7;
    private static final int MAX_DAYS = 90;

    private final WeightStore store;

    public CellsController(WeightStore store) {
        this.store = store;
    }

    /** Latest reading of each cell. */
    @GetMapping("/api/cells")
    public List<CellReading> cells() {
        return store.latestPerCell().stream().map(CellReading::from).toList();
    }

    /** Daily consumption of one cell, oldest day first, ending today. */
    @GetMapping("/api/cells/{entityId:[\\w-]+}/consumption/daily")
    public DailyConsumptionResponse dailyConsumption(@PathVariable String entityId,
                                                     @RequestParam(defaultValue = "" + DEFAULT_DAYS) int days) {
        List<WeightSample> history = store.history(entityId);
        if (history.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "unknown cell");
        int clamped = Math.max(1, Math.min(days, MAX_DAYS));
        return new DailyConsumptionResponse(entityId, "g", Config.TIME_ZONE.getId(),
                ConsumptionCalculator.daily(history, Config.TIME_ZONE, clamped));
    }
}
