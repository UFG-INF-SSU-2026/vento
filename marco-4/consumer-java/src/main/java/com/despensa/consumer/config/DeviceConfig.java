package com.despensa.consumer.config;

import java.time.Instant;

/**
 * One state of a device configuration. A new row is stored for every change of state, so the latest row of a
 * device is its current state.
 *
 * @param status one of {@link #PENDENTE}, {@link #APLICADA}, {@link #REJEITADA} (or {@link #PADRAO} when the
 *               device never received a configuration and runs on its defaults)
 * @param reason why the device rejected it ({@code FORA_DA_FAIXA}, {@code VERSAO_ANTIGA}), otherwise null
 */
public record DeviceConfig(String deviceId, int configVersion, int thresholdWarning, int thresholdCritical,
                           int windowMs, String status, String reason, Instant registeredAt) {

    public static final String PADRAO = "PADRAO";
    public static final String PENDENTE = "PENDENTE";
    public static final String APLICADA = "APLICADA";
    public static final String REJEITADA = "REJEITADA";

    public static final int DEFAULT_WARNING = 150;
    public static final int DEFAULT_CRITICAL = 50;
    public static final int DEFAULT_WINDOW_MS = 30000;

    /** What the firmware runs on before it receives any configuration (version 0). */
    public static DeviceConfig defaults(String deviceId) {
        return new DeviceConfig(deviceId, 0, DEFAULT_WARNING, DEFAULT_CRITICAL, DEFAULT_WINDOW_MS, PADRAO, null, null);
    }

    public DeviceConfig withStatus(String newStatus, String newReason, Instant at) {
        return new DeviceConfig(deviceId, configVersion, thresholdWarning, thresholdCritical, windowMs,
                newStatus, newReason, at);
    }
}
