package com.despensa.consumer.web;

import com.despensa.consumer.store.DailyConsumption;

import java.util.List;

public record DailyConsumptionResponse(String entityId, String unit, String timeZone, List<DailyConsumption> days) {
}
