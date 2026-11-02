import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import javax.net.ssl.SSLSocketFactory;

/**
 * Creates the MQTT client and connects to the broker, retrying until it succeeds.
 */
public final class MqttConnector {

    private MqttConnector() {
    }

    public static MqttClient connectWithRetry(DuplicateFilter duplicateFilter, EventLogger eventLogger,
                                             WeightStore weightStore, EventRepository repository) {
        SSLSocketFactory socketFactory = loadSocketFactory();
        int attempt = 0;
        while (true) {
            attempt++;
            try {
                MqttClient client = new MqttClient(Config.BROKER_URL, Config.CLIENT_ID, new MemoryPersistence());

                // the callback is set before connecting, so messages queued by the broker
                // for this persistent session are not lost when the connection is established
                client.setCallback(new TelemetryCallback(client, duplicateFilter, eventLogger, weightStore, repository));

                System.out.println("[INFO] Connecting to " + Config.BROKER_HOST + ":" + Config.BROKER_PORT
                        + " (attempt " + attempt + ")...");
                client.connect(buildOptions(socketFactory));
                System.out.println("[INFO] Connected to broker " + Config.BROKER_HOST + ":" + Config.BROKER_PORT);
                return client;

            } catch (MqttException e) {
                System.err.println("[WARN] Broker not reachable. Retrying in " + Config.RETRY_DELAY_SECONDS + "s...");
                sleep(Config.RETRY_DELAY_SECONDS);
            }
        }
    }

    private static MqttConnectOptions buildOptions(SSLSocketFactory socketFactory) {
        MqttConnectOptions options = new MqttConnectOptions();
        options.setAutomaticReconnect(true);
        options.setCleanSession(false);
        options.setSocketFactory(socketFactory);
        options.setConnectionTimeout(Config.CONNECTION_TIMEOUT_SECONDS);
        return options;
    }

    private static SSLSocketFactory loadSocketFactory() {
    try {
        return TlsSocketFactoryProvider.create();
    } catch (IllegalStateException e) {
        System.err.println("[ERROR] TLS setup failed: " + e.getMessage());
        System.exit(1);
        return null;
    }
}

    private static void sleep(int seconds) {
        try {
            Thread.sleep(seconds * 1000L);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }
}