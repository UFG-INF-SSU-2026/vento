import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttException;

import java.io.IOException;

public class Consumer {

    public static void main(String[] args) {
        EventLogger eventLogger = new EventLogger();
        try {
            eventLogger.init();
        } catch (IOException e) {
            System.err.println("[ERROR] Could not create log directory: " + e.getMessage());
            return;
        }

        MqttClient client = MqttConnector.connectWithRetry(new DuplicateFilter(), eventLogger);

        try {
            client.subscribe(Config.TOPIC, Config.QOS);
            System.out.println("[INFO] Subscribed to '" + Config.TOPIC + "' (QoS " + Config.QOS + ")");
            System.out.println("[INFO] Logging to " + eventLogger.getLogFile().toAbsolutePath());
            System.out.println("[INFO] Waiting for events... (Ctrl+C to stop)\n");
        } catch (MqttException e) {
            System.err.println("[ERROR] Subscribe failed: " + e.getMessage());
        }
    }
}