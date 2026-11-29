package com.despensa.consumer.config;

import com.despensa.consumer.mqtt.MessagePublisher;
import com.despensa.consumer.mqtt.PayloadDecryptor;
import org.json.JSONObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The configuration flow without Spring, broker or database: an in-memory store, a fake broker, a movable clock. */
class ConfigServiceTest {

    private static final String DEVICE = "esp32-kelvin-01";
    private static final String KEY = "00112233445566778899aabbccddeeff00112233445566778899aabbccddeeff";

    /** Insert-only store like the real table. */
    static final class MemoryRepository extends ConfigRepository {
        final List<DeviceConfig> rows = new ArrayList<>();
        MemoryRepository() { super(null); }
        @Override public void save(DeviceConfig c) { rows.add(c); }
        @Override public Optional<DeviceConfig> latest(String id) {
            return rows.stream().filter(r -> r.deviceId().equals(id))
                    .max(Comparator.comparingInt(DeviceConfig::configVersion)
                            .thenComparingInt(rows::lastIndexOf));
        }
        @Override public Optional<DeviceConfig> latestOfVersion(String id, int v) {
            DeviceConfig found = null;
            for (DeviceConfig r : rows) if (r.deviceId().equals(id) && r.configVersion() == v) found = r;
            return Optional.ofNullable(found);
        }
        @Override public int maxVersion(String id) {
            return rows.stream().filter(r -> r.deviceId().equals(id)).mapToInt(DeviceConfig::configVersion).max().orElse(0);
        }
        @Override public List<String> devices() { return rows.stream().map(DeviceConfig::deviceId).distinct().toList(); }
    }

    record Published(String topic, String json, int qos, boolean retained) {
    }

    static final class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-11-28T12:00:00Z");
        void advanceSeconds(long s) { now = now.plusSeconds(s); }
        @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    private final MemoryRepository repository = new MemoryRepository();
    private final MutableClock clock = new MutableClock();
    private final List<Published> published = new ArrayList<>();
    private boolean brokerUp = true;
    private PayloadDecryptor cipher;
    private ConfigService service;

    @BeforeEach
    void setUp(@TempDir Path dir) throws Exception {
        Path keyFile = dir.resolve("payload.key");
        Files.writeString(keyFile, KEY);
        cipher = new PayloadDecryptor(keyFile.toString());
        MessagePublisher broker = (topic, payload, qos, retained) -> {
            if (!brokerUp) return false;
            try {
                published.add(new Published(topic, cipher.decrypt(payload), qos, retained));
            } catch (Exception e) {
                throw new AssertionError(e);
            }
            return true;
        };
        service = new ConfigService(repository, broker, cipher, clock);
    }

    private static JSONObject ack(int version, String status, String reason) {
        return new JSONObject().put("schemaVersion", 1).put("eventType", "dispositivo.config.ack")
                .put("deviceId", DEVICE).put("configVersion", version).put("status", status)
                .put("reason", reason == null ? JSONObject.NULL : reason).put("bootId", "a3f9c21e");
    }

    @Test
    void newConfigurationIsStoredPendingAndSentEncryptedQos1Retained() {
        DeviceConfig c = service.changeThresholds(DEVICE, 200, 60);

        assertEquals(1, c.configVersion());
        assertEquals(DeviceConfig.PENDENTE, c.status());
        assertEquals(1, published.size());
        Published p = published.get(0);
        assertEquals("despensa/" + DEVICE + "/config", p.topic());
        assertEquals(1, p.qos());
        assertTrue(p.retained());
        JSONObject json = new JSONObject(p.json());
        assertEquals("dispositivo.config", json.getString("eventType"));
        assertEquals(DEVICE, json.getString("deviceId"));
        assertEquals(1, json.getInt("configVersion"));
        assertEquals(200, json.getInt("thresholdWarning"));
        assertEquals(60, json.getInt("thresholdCritical"));
        assertEquals(30000, json.getInt("windowMs")); // the user does not change the window
    }

    @Test
    void encryptionUsesTheTelemetryLayoutAndDetectsTampering() throws Exception {
        byte[] wire = cipher.encrypt("{\"x\":1}");
        assertEquals(12 + 7 + 16, wire.length);                  // iv + ciphertext + tag
        assertEquals("{\"x\":1}", cipher.decrypt(wire));
        assertFalse(java.util.Arrays.equals(wire, cipher.encrypt("{\"x\":1}"))); // random IV for each message
        wire[15] ^= 1;
        byte[] tampered = wire;
        assertThrows(java.security.GeneralSecurityException.class, () -> cipher.decrypt(tampered));
    }

    @Test
    void versionsGrowAndTheCurrentStateIsTheHighestVersion() {
        service.changeThresholds(DEVICE, 200, 60);
        service.changeThresholds(DEVICE, 180, 40);
        assertEquals(2, service.current(DEVICE).configVersion());
        // a late acknowledgement of version 1 does not hide version 2
        service.onAck(DEVICE, ack(1, "APLICADA", null));
        DeviceConfig current = service.current(DEVICE);
        assertEquals(2, current.configVersion());
        assertEquals(DeviceConfig.PENDENTE, current.status());
    }

    @Test
    void valuesOutOfRangeAreRefusedBeforeStoringOrSending() {
        assertThrows(IllegalArgumentException.class, () -> service.changeThresholds(DEVICE, 100, 90));
        assertThrows(IllegalArgumentException.class, () -> service.changeThresholds(DEVICE, 500, 50));
        assertThrows(IllegalArgumentException.class, () -> service.changeWindow(DEVICE, 500));
        assertThrows(IllegalArgumentException.class, () -> service.changeThresholds("a/b", 150, 50));
        assertTrue(repository.rows.isEmpty());
        assertTrue(published.isEmpty());
    }

    @Test
    void adminWindowKeepsTheThresholdsAndResetRestoresTheDefaultsWithANewVersion() {
        service.changeThresholds(DEVICE, 200, 60);
        DeviceConfig window = service.changeWindow(DEVICE, 60000);
        assertEquals(200, window.thresholdWarning());
        assertEquals(60, window.thresholdCritical());
        assertEquals(60000, window.windowMs());

        DeviceConfig reset = service.reset(DEVICE);
        assertEquals(3, reset.configVersion());
        assertEquals(150, reset.thresholdWarning());
        assertEquals(50, reset.thresholdCritical());
        assertEquals(30000, reset.windowMs());
    }

    @Test
    void deviceWithoutAnyConfigurationReportsTheDefaults() {
        DeviceConfig c = service.current(DEVICE);
        assertEquals(0, c.configVersion());
        assertEquals(DeviceConfig.PADRAO, c.status());
        assertEquals(150, c.thresholdWarning());
    }

    @Test
    void acknowledgementMovesPendingToApplied_andARepeatedOneIsIgnored() {
        service.changeThresholds(DEVICE, 200, 60);
        service.onAck(DEVICE, ack(1, "APLICADA", null));
        assertEquals(DeviceConfig.APLICADA, service.current(DEVICE).status());
        assertNull(service.current(DEVICE).reason());
        // the device repeats the ack when it gets the retained message again
        service.onAck(DEVICE, ack(1, "APLICADA", null));
        assertEquals(2, repository.rows.size());
    }

    @Test
    void rejectionKeepsTheReason_andUnknownReasonsAreNormalised() {
        service.changeThresholds(DEVICE, 200, 60);
        service.onAck(DEVICE, ack(1, "REJEITADA", "FORA_DA_FAIXA"));
        assertEquals(DeviceConfig.REJEITADA, service.current(DEVICE).status());
        assertEquals("FORA_DA_FAIXA", service.current(DEVICE).reason());

        service.changeThresholds(DEVICE, 210, 60);
        service.onAck(DEVICE, ack(2, "REJEITADA", "<script>"));
        assertEquals("DESCONHECIDO", service.current(DEVICE).reason());
    }

    @Test
    void acknowledgementsThatDoNotMatchAreIgnored() {
        service.changeThresholds(DEVICE, 200, 60);
        service.onAck(DEVICE, ack(7, "APLICADA", null));                                    // unknown version
        service.onAck("other-device", ack(1, "APLICADA", null));                            // topic of another device
        service.onAck(DEVICE, ack(1, "APLICADA", null).put("eventType", "dispositivo.config")); // wrong type
        service.onAck(DEVICE, ack(1, "TALVEZ", null));                                      // unknown status
        service.onAck(DEVICE, new JSONObject().put("eventType", "dispositivo.config.ack")); // incomplete
        assertEquals(1, repository.rows.size());
        assertEquals(DeviceConfig.PENDENTE, service.current(DEVICE).status());
    }

    @Test
    void withoutAcknowledgementTheSameVersionIsSentAgainAfter60sUpToThreeTimes() {
        service.changeThresholds(DEVICE, 200, 60);
        assertEquals(1, published.size());

        clock.advanceSeconds(59);
        service.resendPending();
        assertEquals(1, published.size());      // not yet

        clock.advanceSeconds(1);
        service.resendPending();
        assertEquals(2, published.size());
        assertEquals(1, new JSONObject(published.get(1).json()).getInt("configVersion")); // same version

        clock.advanceSeconds(60);
        service.resendPending();
        assertEquals(3, published.size());

        clock.advanceSeconds(600);
        service.resendPending();
        assertEquals(3, published.size());      // gave up: stays PENDENTE
        assertEquals(DeviceConfig.PENDENTE, service.current(DEVICE).status());
    }

    @Test
    void resendStopsOnceTheDeviceAnswers() {
        service.changeThresholds(DEVICE, 200, 60);
        service.onAck(DEVICE, ack(1, "APLICADA", null));
        clock.advanceSeconds(300);
        service.resendPending();
        assertEquals(1, published.size());
    }

    @Test
    void requestMadeWhileTheBrokerIsDownStaysPendingAndGoesOutWhenItReturns() {
        brokerUp = false;
        DeviceConfig c = service.changeThresholds(DEVICE, 200, 60);
        assertEquals(DeviceConfig.PENDENTE, c.status());
        assertTrue(published.isEmpty());

        service.resendPending();                // still down
        assertTrue(published.isEmpty());

        brokerUp = true;
        service.resendPending();                // recovery: sent without waiting 60 s
        assertEquals(1, published.size());
        assertEquals(1, new JSONObject(published.get(0).json()).getInt("configVersion"));
    }
}
