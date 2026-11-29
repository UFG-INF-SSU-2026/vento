package com.despensa.consumer.config;

import com.despensa.consumer.mqtt.MessagePublisher;
import com.despensa.consumer.mqtt.PayloadDecryptor;
import org.json.JSONObject;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.security.GeneralSecurityException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/**
 * The backend's response to the device: turns a request from the app into a new configuration version, sends it
 * (encrypted, QoS 1, retained) to {@code despensa/{deviceId}/config} and follows its state:
 * PENDENTE until the device answers on {@code .../config/ack}, then APLICADA or REJEITADA.
 * <ul>
 *   <li>Without an acknowledgement in {@value #ACK_TIMEOUT_SECONDS} s the same version is sent again, at most
 *       {@value #MAX_SENDS} times; after that it stays PENDENTE.</li>
 *   <li>The message is retained, so a device that was offline receives the last configuration when it reconnects.</li>
 *   <li>If the broker is down the request is still stored as PENDENTE and sent when the connection returns.</li>
 * </ul>
 */
@Service
public class ConfigService {

    static final int ACK_TIMEOUT_SECONDS = 60;
    static final int MAX_SENDS = 3;
    static final int HISTORY_LIMIT = 20;

    private record Sent(int sends, Instant lastAt) {
    }

    private final ConfigRepository repository;
    private final MessagePublisher publisher;
    private final PayloadDecryptor cipher;
    private final Clock clock;
    /** How many times each device/version was sent. In memory: a restart starts counting again. */
    private final Map<String, Sent> sent = new HashMap<>();

    public ConfigService(ConfigRepository repository, MessagePublisher publisher, PayloadDecryptor cipher,
                         Clock clock) {
        this.repository = repository;
        this.publisher = publisher;
        this.cipher = cipher;
        this.clock = clock;
    }

    /** Current state of the device, or its defaults when nothing was ever sent. */
    public synchronized DeviceConfig current(String deviceId) {
        ConfigValidator.checkDeviceId(deviceId);
        return repository.latest(deviceId).orElse(DeviceConfig.defaults(deviceId));
    }

    public synchronized java.util.List<DeviceConfig> history(String deviceId) {
        ConfigValidator.checkDeviceId(deviceId);
        return repository.history(deviceId, HISTORY_LIMIT);
    }

    /** USER operation: only the two thresholds change; the window stays as it is. */
    public synchronized DeviceConfig changeThresholds(String deviceId, int warning, int critical) {
        DeviceConfig base = current(deviceId);
        ConfigValidator.check(warning, critical, base.windowMs());
        return issue(deviceId, warning, critical, base.windowMs());
    }

    /** ADMIN operation: the window length. */
    public synchronized DeviceConfig changeWindow(String deviceId, int windowMs) {
        DeviceConfig base = current(deviceId);
        ConfigValidator.check(base.thresholdWarning(), base.thresholdCritical(), windowMs);
        return issue(deviceId, base.thresholdWarning(), base.thresholdCritical(), windowMs);
    }

    /** ADMIN operation: the default values again, as a new version (the device rejects versions it already has). */
    public synchronized DeviceConfig reset(String deviceId) {
        current(deviceId);
        return issue(deviceId, DeviceConfig.DEFAULT_WARNING, DeviceConfig.DEFAULT_CRITICAL,
                DeviceConfig.DEFAULT_WINDOW_MS);
    }

    private DeviceConfig issue(String deviceId, int warning, int critical, int windowMs) {
        DeviceConfig config = new DeviceConfig(deviceId, repository.maxVersion(deviceId) + 1, warning, critical,
                windowMs, DeviceConfig.PENDENTE, null, clock.instant());
        repository.save(config);
        transmit(config);
        return config;
    }

    /** @return true when the broker took the message */
    private boolean transmit(DeviceConfig config) {
        JSONObject json = new JSONObject()
                .put("schemaVersion", 1)
                .put("eventType", "dispositivo.config")
                .put("deviceId", config.deviceId())
                .put("configVersion", config.configVersion())
                .put("thresholdWarning", config.thresholdWarning())
                .put("thresholdCritical", config.thresholdCritical())
                .put("windowMs", config.windowMs());
        try {
            byte[] message = cipher.encrypt(json.toString());
            boolean accepted = publisher.publish("despensa/" + config.deviceId() + "/config", message, 1, true);
            if (accepted) {
                String key = key(config.deviceId(), config.configVersion());
                Sent previous = sent.get(key);
                sent.put(key, new Sent(previous == null ? 1 : previous.sends() + 1, clock.instant()));
                System.out.println("[CONFIG] " + config.deviceId() + " v" + config.configVersion() + " sent ("
                        + config.thresholdWarning() + "/" + config.thresholdCritical() + "/" + config.windowMs() + ")");
            } else {
                System.err.println("[WARN] Broker not connected: config v" + config.configVersion()
                        + " of " + config.deviceId() + " stays PENDENTE and is sent when it returns");
            }
            return accepted;
        } catch (GeneralSecurityException e) {
            System.err.println("[ERROR] Could not encrypt the configuration: " + e.getMessage());
            return false;
        }
    }

    /**
     * Handles an acknowledgement already decrypted. Anything that does not match is ignored: another device's id,
     * an unknown version, an answer to a version that is not pending any more (the device repeats the ack when it
     * receives the retained message again).
     */
    public synchronized void onAck(String topicDeviceId, JSONObject ack) {
        try {
            if (!"dispositivo.config.ack".equals(ack.optString("eventType"))
                    || !topicDeviceId.equals(ack.optString("deviceId")) || !ack.has("configVersion")) {
                System.err.println("[WARN] Acknowledgement ignored: unexpected content on " + topicDeviceId);
                return;
            }
            String status = ack.optString("status");
            if (!DeviceConfig.APLICADA.equals(status) && !DeviceConfig.REJEITADA.equals(status)) {
                System.err.println("[WARN] Acknowledgement ignored: unknown status '" + status + "'");
                return;
            }
            int version = ack.getInt("configVersion");
            DeviceConfig known = repository.latestOfVersion(topicDeviceId, version).orElse(null);
            if (known == null || !DeviceConfig.PENDENTE.equals(known.status())) return;

            String reason = ack.isNull("reason") ? null : ack.optString("reason", null);
            if (DeviceConfig.REJEITADA.equals(status) && !"FORA_DA_FAIXA".equals(reason)
                    && !"VERSAO_ANTIGA".equals(reason)) {
                reason = "DESCONHECIDO";
            }
            repository.save(known.withStatus(status, DeviceConfig.APLICADA.equals(status) ? null : reason,
                    clock.instant()));
            sent.remove(key(topicDeviceId, version));
            System.out.println("[CONFIG] " + topicDeviceId + " v" + version + " " + status
                    + (reason == null ? "" : " (" + reason + ")"));
        } catch (org.json.JSONException e) {
            System.err.println("[WARN] Acknowledgement ignored: " + e.getMessage());
        } catch (DataAccessException e) {
            System.err.println("[ERROR] Could not store the acknowledgement: " + e.getMessage());
        }
    }

    /** Sends the pending versions again: unanswered for 60 s (at most 3 sends) or never sent (broker was down). */
    @Scheduled(fixedDelay = 10_000, initialDelay = 15_000)
    public synchronized void resendPending() {
        try {
            for (String deviceId : repository.devices()) {
                DeviceConfig latest = repository.latest(deviceId).orElse(null);
                if (latest == null || !DeviceConfig.PENDENTE.equals(latest.status())) continue;
                Sent previous = sent.get(key(deviceId, latest.configVersion()));
                if (previous == null) {
                    transmit(latest);
                } else if (previous.sends() < MAX_SENDS && Duration.between(previous.lastAt(), clock.instant())
                        .compareTo(Duration.ofSeconds(ACK_TIMEOUT_SECONDS)) >= 0) {
                    transmit(latest);
                }
            }
        } catch (DataAccessException e) {
            System.err.println("[WARN] Could not check pending configurations: " + e.getMessage());
        }
    }

    private static String key(String deviceId, int version) {
        return deviceId + "#" + version;
    }
}
