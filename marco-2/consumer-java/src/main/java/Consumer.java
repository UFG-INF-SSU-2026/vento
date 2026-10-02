import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.FileWriter;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;


public class Consumer {

    // configuration
    private static final String BROKER_HOST = "localhost";
    private static final int    BROKER_PORT = 1883;
    private static final String BROKER_URL  = "tcp://" + BROKER_HOST + ":" + BROKER_PORT;
    private static final String TOPIC       = "despensa/pote-cafe-01/telemetria";
    private static final String CLIENT_ID   = "despensa-consumer-java";
    private static final int    RETRY_DELAY_S = 5;

    private static final Path LOG_DIR  = resolveLogDir();
    private static final Path LOG_FILE = LOG_DIR.resolve("events.jsonl");

    // terminal colors
    private static final Map<String, String> COLOR_MAP = new HashMap<>();
    static {
        COLOR_MAP.put("NORMAL",   "\u001B[92m");
        COLOR_MAP.put("ATENCAO",  "\u001B[93m");
        COLOR_MAP.put("CRITICO",  "\u001B[91m");
        COLOR_MAP.put("INVALIDO", "\u001B[90m");
    }
    private static final String RESET = "\u001B[0m";
    private static final String BOLD  = "\u001B[1m";

    public static void main(String[] args) {
        try {
            Files.createDirectories(LOG_DIR);
        } catch (IOException e) {
            System.err.println("[ERROR] Could not create log directory: " + e.getMessage());
            return;
        }

        MqttClient client = connectWithRetry();

        try {
            client.subscribe(TOPIC);
            System.out.println("[INFO] Subscribed to '" + TOPIC + "'");
            System.out.println("[INFO] Logging to " + LOG_FILE.toAbsolutePath());
            System.out.println("[INFO] Waiting for events... (Ctrl+C to stop)\n");

            client.setCallback(new org.eclipse.paho.client.mqttv3.MqttCallback() {
                @Override
                public void connectionLost(Throwable cause) {
                    System.err.println("\n[WARN] Lost connection to broker: " + cause.getMessage());
                }

                @Override
                public void messageArrived(String topic, MqttMessage message) {
                    String raw = new String(message.getPayload());
                    try {
                        JSONObject payload = new JSONObject(raw);
                        System.out.println(formatLine(payload));
                        persistEvent(raw);
                    } catch (JSONException e) {
                        System.err.println("[WARN] Non-JSON on " + topic + ": " + raw);
                    }
                }

                @Override
                public void deliveryComplete(org.eclipse.paho.client.mqttv3.IMqttDeliveryToken token) {
                }
            });

        } catch (MqttException e) {
            System.err.println("[ERROR] Subscribe failed: " + e.getMessage());
        }
    }

    private static Path resolveLogDir() {
        try {
            Path codeLocation = Paths.get(
                    Consumer.class.getProtectionDomain().getCodeSource().getLocation().toURI()
            );
            Path baseDir = Files.isDirectory(codeLocation) ? codeLocation : codeLocation.getParent();
            return baseDir.resolve("../../..").normalize().resolve("logs");
        } catch (URISyntaxException e) {
            System.err.println("[WARN] Could not resolve code location, falling back to working directory.");
            return Paths.get("logs");
        }
    }

    private static MqttClient connectWithRetry() {
        int attempt = 0;
        while (true) {
            attempt++;
            try {
                MqttClient client = new MqttClient(BROKER_URL, CLIENT_ID, new MemoryPersistence());
                MqttConnectOptions options = new MqttConnectOptions();
                options.setAutomaticReconnect(true);
                options.setCleanSession(true);
                options.setConnectionTimeout(10);

                System.out.println("[INFO] Connecting to " + BROKER_HOST + ":" + BROKER_PORT + " (attempt " + attempt + ")...");
                client.connect(options);
                System.out.println("[INFO] Connected to broker " + BROKER_HOST + ":" + BROKER_PORT);
                return client;

            } catch (MqttException e) {
                System.err.println("[WARN] Broker not reachable. Retrying in " + RETRY_DELAY_S + "s...");
                sleep(RETRY_DELAY_S);
            }
        }
    }

    private static void sleep(int seconds) {
        try {
            Thread.sleep(seconds * 1000L);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }

    private static String formatLine(JSONObject payload) {
        String state   = payload.optString("state", "UNKNOWN");
        String color   = COLOR_MAP.getOrDefault(state, "");
        String device  = payload.optString("deviceId", "?");
        int    seq     = payload.optInt("sequence", 0);
        int    value   = payload.optInt("value", 0);
        String unit    = payload.optString("unit", "g");
        String eventTs = payload.optString("eventTimestamp", "?");
        long   pMs      = payload.optLong("persisted_ms", 0);
        String eventId = payload.optString("eventId", "");

        String timestamp = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"));

        StringBuilder line = new StringBuilder();
        line.append(BOLD).append('[').append(timestamp).append(']').append(RESET).append(' ')
                .append(device).append(" | ")
                .append("seq=").append(seq).append(" | ")
                .append(color).append(BOLD).append(state).append(RESET).append(" | ")
                .append(value).append(unit).append(" | ")
                .append("persisted=").append(pMs).append("ms | ")
                .append("event_time=").append(eventTs);

        if (!eventId.isEmpty()) {
            line.append(" | id=").append(eventId);
        }
        return line.toString();
    }

    private static void persistEvent(String raw) {
        try (FileWriter writer = new FileWriter(LOG_FILE.toFile(), true)) {
            writer.write(raw + System.lineSeparator());
        } catch (IOException e) {
            System.err.println("[ERROR] Could not write to log file: " + e.getMessage());
        }
    }
}