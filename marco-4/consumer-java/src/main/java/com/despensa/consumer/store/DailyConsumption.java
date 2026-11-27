package com.despensa.consumer.store;

import java.time.LocalDate;

/** Grams consumed and refilled on one day, and how many valid readings were used. */
public record DailyConsumption(LocalDate date, int consumedGrams, int refilledGrams, int readings) {
}
