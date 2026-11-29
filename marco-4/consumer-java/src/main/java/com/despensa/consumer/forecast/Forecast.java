package com.despensa.consumer.forecast;

import java.time.Instant;
import java.time.LocalDate;

/**
 * Event {@code previsao.estoque} (schemaVersion 1), produced by the backend from the telemetry history.
 *
 * Fields {@code eventId} to {@code priority} follow docs/contract.md; the others are additions.
 * {@code daysRemaining}, {@code predictedEndDate} and {@code priority} are null when no consumption was measured.
 *
 * @param validUntil after this instant a consumer must not rely on the forecast (1 hour)
 * @param stale      true when the last reading is too old to trust (the device may be offline)
 */
public record Forecast(int schemaVersion, String eventId, String eventType, String producer, String entityId,
                       Instant generatedAt, Instant validUntil, String basedOnEventId, String unit,
                       Integer currentGrams, Double avgDailyConsumptionGrams, Double daysRemaining,
                       LocalDate predictedEndDate, String state, Priority priority, boolean stale) {
}
