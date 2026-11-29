import org.eclipse.paho.client.mqttv3.*;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import javax.crypto.Cipher;
import javax.crypto.spec.*;
import javax.net.ssl.*;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.security.cert.*;
import java.time.*;
import java.util.*;

/**
 * Simulates the marco-3 ESP32 without Wokwi: mTLS with the esp32 certificate + AES-256-GCM payloads, 3 cells.
 * Run (from marco-4): java -cp <paho-jar> tools/Sim.java <esp32.p12> [now-only | device]
 *   now-only: publishes only the current readings;
 *   device:   stays connected and behaves like the firmware for the remote configuration: receives the retained
 *             message on despensa/esp32-kelvin-01/config, applies the rules of producer/src/validacao_config.h
 *             and answers on .../config/ack. Do not run it together with the Wokwi simulation (same client id).
 * See README.md, "Simulador do ESP32".
 */
public class Sim {
    static byte[] key; static MqttClient c; static String boot = Long.toHexString(System.currentTimeMillis() / 1000);
    static Map<String,Integer> seq = new HashMap<>();

    public static void main(String[] a) throws Exception {
        // payload.key and ca.crt are read from the folder of the .p12 (marco-3/certs)
        String certs = Path.of(a[0]).toAbsolutePath().getParent().toString();
        key = HexFormat.of().parseHex(Files.readString(Path.of(certs, "payload.key")).trim());
        KeyStore ks = KeyStore.getInstance("PKCS12"); ks.load(new FileInputStream(a[0]), "changeit".toCharArray());
        KeyManagerFactory kmf = KeyManagerFactory.getInstance("SunX509"); kmf.init(ks, "changeit".toCharArray());
        KeyStore ts = KeyStore.getInstance("PKCS12"); ts.load(null);
        ts.setCertificateEntry("ca", CertificateFactory.getInstance("X.509").generateCertificate(new FileInputStream(certs + "/ca.crt")));
        TrustManagerFactory tmf = TrustManagerFactory.getInstance("SunX509"); tmf.init(ts);
        SSLContext ssl = SSLContext.getInstance("TLSv1.2"); ssl.init(kmf.getKeyManagers(), tmf.getTrustManagers(), null);
        c = new MqttClient("ssl://localhost:8883", "esp32-kelvin-01", new MemoryPersistence());
        MqttConnectOptions o = new MqttConnectOptions(); o.setSocketFactory(ssl.getSocketFactory()); c.connect(o);

        if (a.length > 1 && a[1].equals("device")) { runDevice(); return; }

        Instant now = Instant.now();
        boolean nowOnly = a.length > 1 && a[1].equals("now-only");
        if (!nowOnly) {
            Object[][] cells = {{"pote-cafe-01", 700, 100}, {"pote-cafe-02", 300, 60}, {"pote-cafe-03", 150, 40}};
            for (Object[] cell : cells) {
                int start = (int) cell[1], perDay = (int) cell[2];
                for (int d = 3; d >= 1; d--) {
                    int used = perDay * (3 - d);
                    Instant day = now.minus(Duration.ofDays(d));
                    publish((String) cell[0], day, start - used, "NORMAL", "WINDOW_SUMMARY");
                    publish((String) cell[0], day.plus(Duration.ofHours(12)), start - used - perDay / 2, "NORMAL", "WINDOW_SUMMARY");
                }
            }
        }
        publish("pote-cafe-01", Instant.now(), 400, "NORMAL", "WINDOW_SUMMARY");
        publish("pote-cafe-02", Instant.now(), 120, "ATENCAO", "STATE_CHANGE");
        publish("pote-cafe-03", Instant.now(), 30, "CRITICO", "STATE_CHANGE");
        c.disconnect(); System.out.println("published");
    }

    // ---- remote configuration: same rules as the firmware (validacao_config.h) ----
    static long savedVersion = 0;
    static int warning = 150, critical = 50, windowMs = 30000;

    static void runDevice() throws Exception {
        c.setCallback(new MqttCallback() {
            public void connectionLost(Throwable t) { System.out.println("connection lost: " + t.getMessage()); }
            public void deliveryComplete(IMqttDeliveryToken token) { }
            public void messageArrived(String topic, MqttMessage m) { try { onConfig(m.getPayload()); } catch (Exception e) { System.out.println("config ignored: " + e); } }
        });
        c.subscribe("despensa/esp32-kelvin-01/config", 1);
        System.out.println("device simulator waiting for configuration (Ctrl+C to stop)");
        Thread.currentThread().join();
    }

    static void onConfig(byte[] payload) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, payload, 0, 12));
        String json = new String(cipher.doFinal(payload, 12, payload.length - 12), "UTF-8");
        System.out.println("config received: " + json);
        if (!json.contains("\"dispositivo.config\"") || !json.contains("\"esp32-kelvin-01\"")) { System.out.println("ignored: unexpected content"); return; }
        long version = number(json, "configVersion");
        int w = (int) number(json, "thresholdWarning"), cr = (int) number(json, "thresholdCritical"), win = (int) number(json, "windowMs");
        boolean inRange = cr >= 20 && w <= 460 && w - 20 >= cr && win >= 10000 && win <= 120000;
        if (version < savedVersion) { ack(version, "REJEITADA", "VERSAO_ANTIGA"); }
        else if (version == savedVersion) { ack(version, "APLICADA", null); }
        else if (!inRange) { ack(version, "REJEITADA", "FORA_DA_FAIXA"); }
        else { savedVersion = version; warning = w; critical = cr; windowMs = win;
               System.out.println("APPLIED v" + version + ": warning=" + w + " critical=" + cr + " windowMs=" + win);
               ack(version, "APLICADA", null); }
    }

    static long number(String json, String field) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"" + field + "\"\\s*:\\s*(-?\\d+)").matcher(json);
        return m.find() ? Long.parseLong(m.group(1)) : -1;
    }

    static void ack(long version, String status, String reason) throws Exception {
        String json = String.format("{\"schemaVersion\":1,\"eventType\":\"dispositivo.config.ack\",\"deviceId\":\"esp32-kelvin-01\","
            + "\"configVersion\":%d,\"status\":\"%s\",\"reason\":%s,\"bootId\":\"%s\"}", version, status, reason == null ? "null" : "\"" + reason + "\"", boot);
        c.publish("despensa/esp32-kelvin-01/config/ack", encrypt(json), 1, false);
        System.out.println("ack sent: " + status + (reason == null ? "" : " " + reason) + " v" + version);
    }

    static byte[] encrypt(String json) throws Exception {
        byte[] iv = new byte[12]; new SecureRandom().nextBytes(iv);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
        byte[] ct = cipher.doFinal(json.getBytes("UTF-8"));
        byte[] msg = new byte[12 + ct.length]; System.arraycopy(iv, 0, msg, 0, 12); System.arraycopy(ct, 0, msg, 12, ct.length);
        return msg;
    }

    static void publish(String cell, Instant t, int g, String state, String reason) throws Exception {
        int n = seq.merge(cell, 1, Integer::sum);
        String json = String.format(Locale.ROOT, "{\"schemaVersion\":2,\"eventId\":\"esp32-kelvin-01-%s-%s-%d\",\"eventType\":\"estoque.avaliacao\",\"reason\":\"%s\","
            + "\"deviceId\":\"esp32-kelvin-01\",\"entityId\":\"%s\",\"bootId\":\"%s\",\"sequence\":%d,\"windowStart\":\"%s\",\"windowEnd\":\"%s\",\"unit\":\"g\","
            + "\"lastValue\":%d,\"avgValue\":%d.0,\"minValue\":%d,\"maxValue\":%d,\"readingsCount\":30,\"invalidCount\":0,\"state\":\"%s\"}",
            cell, boot, n, reason, cell, boot, n, t.minusSeconds(30).truncatedTo(java.time.temporal.ChronoUnit.SECONDS), t.truncatedTo(java.time.temporal.ChronoUnit.SECONDS), g, g, g, g, state);
        byte[] iv = new byte[12]; new SecureRandom().nextBytes(iv);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
        byte[] ct = cipher.doFinal(json.getBytes("UTF-8"));
        byte[] msg = new byte[12 + ct.length]; System.arraycopy(iv, 0, msg, 0, 12); System.arraycopy(ct, 0, msg, 12, ct.length);
        c.publish("despensa/" + cell + "/telemetria", msg, 1, false);
    }
}
