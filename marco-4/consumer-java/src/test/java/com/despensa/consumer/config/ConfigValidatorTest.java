package com.despensa.consumer.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Ranges of docs/contract.md (same as the firmware's validacao_config.h). */
class ConfigValidatorTest {

    @Test
    void defaultsAndTheEdgesOfTheRangesAreValid() {
        assertDoesNotThrow(() -> ConfigValidator.check(150, 50, 30000));
        assertDoesNotThrow(() -> ConfigValidator.check(40, 20, 10000));    // lowest critical, shortest window
        assertDoesNotThrow(() -> ConfigValidator.check(460, 50, 120000));  // highest warning, longest window
    }

    @Test
    void valuesOutsideTheRangesAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> ConfigValidator.check(150, 19, 30000));    // critical < 20
        assertThrows(IllegalArgumentException.class, () -> ConfigValidator.check(461, 50, 30000));    // warning > 460
        assertThrows(IllegalArgumentException.class, () -> ConfigValidator.check(69, 50, 30000));     // margin < 20
        assertThrows(IllegalArgumentException.class, () -> ConfigValidator.check(150, 50, 9999));
        assertThrows(IllegalArgumentException.class, () -> ConfigValidator.check(150, 50, 120001));
    }

    @Test
    void deviceIdCannotInjectTopicLevelsOrWildcards() {
        assertDoesNotThrow(() -> ConfigValidator.checkDeviceId("esp32-kelvin-01"));
        for (String bad : new String[]{"", "a/b", "a+b", "#", "a b", "..", "a".repeat(65)}) {
            assertThrows(IllegalArgumentException.class, () -> ConfigValidator.checkDeviceId(bad), bad);
        }
        assertThrows(IllegalArgumentException.class, () -> ConfigValidator.checkDeviceId(null));
    }
}
