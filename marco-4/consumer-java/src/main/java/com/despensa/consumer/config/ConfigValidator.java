package com.despensa.consumer.config;

import java.util.regex.Pattern;

/**
 * Ranges of the remote configuration. They mirror {@code producer/src/validacao_config.h}: the backend refuses
 * early what the device would reject anyway, and the device still validates by itself.
 */
public final class ConfigValidator {

    public static final int HYSTERESIS_MARGIN = 20;
    public static final int MIN_CRITICAL = 20;
    public static final int MAX_WARNING = 460;
    public static final int MIN_WINDOW_MS = 10000;
    public static final int MAX_WINDOW_MS = 120000;

    /** The id becomes part of an MQTT topic, so wildcards and separators are not accepted. */
    private static final Pattern DEVICE_ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    private ConfigValidator() {
    }

    public static void checkDeviceId(String deviceId) {
        if (deviceId == null || !DEVICE_ID.matcher(deviceId).matches()) {
            throw new IllegalArgumentException("invalid device id");
        }
    }

    /** @throws IllegalArgumentException with the reason, when a value is outside its range */
    public static void check(int warning, int critical, int windowMs) {
        if (critical < MIN_CRITICAL) {
            throw new IllegalArgumentException("thresholdCritical must be at least " + MIN_CRITICAL);
        }
        if (warning > MAX_WARNING) {
            throw new IllegalArgumentException("thresholdWarning must be at most " + MAX_WARNING);
        }
        if (warning - HYSTERESIS_MARGIN < critical) {
            throw new IllegalArgumentException("thresholdWarning must be at least thresholdCritical + "
                    + HYSTERESIS_MARGIN);
        }
        if (windowMs < MIN_WINDOW_MS || windowMs > MAX_WINDOW_MS) {
            throw new IllegalArgumentException("windowMs must be between " + MIN_WINDOW_MS + " and " + MAX_WINDOW_MS);
        }
    }
}
