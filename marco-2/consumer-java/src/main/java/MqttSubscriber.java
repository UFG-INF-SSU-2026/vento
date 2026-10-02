import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken;
import org.eclipse.paho.client.mqttv3.MqttCallbackExtended;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;

import java.nio.charset.StandardCharsets;

final class MqttSubscriber {

    MqttClient start(MessageListener listener) {
        int attempt = 0;
        while (true) {
            attempt++;
            try {
                MqttClient client = new MqttClient(Config.BROKER_URL, Config.CLIENT_ID, new MemoryPersistence());
                client.setCallback(buildCallback(client, listener));

                MqttConnectOptions options = new MqttConnectOptions();
                options.setAutomaticReconnect(true);
                options.setCleanSession(false);
                options.setConnectionTimeout(10);

                System.out.println("[INFO] Connecting to " + Config.BROKER_HOST + ":" + Config.BROKER_PORT
                        + " (attempt " + attempt + ")...");
                client.connect(options);
                return client;

            } catch (MqttException e) {
                System.err.println("[WARN] Broker not reachable. Retrying in " + Config.RETRY_DELAY_S + "s...");
                sleep(Config.RETRY_DELAY_S);
            }
        }
    }

    private MqttCallbackExtended buildCallback(MqttClient client, MessageListener listener) {
        return new MqttCallbackExtended() {
            @Override
            public void connectComplete(boolean reconnect, String serverURI) {
                System.out.println("[INFO] " + (reconnect ? "Reconnected" : "Connected") + " to broker " + serverURI);
                new Thread(() -> {
                    try {
                        client.subscribe(Config.TOPIC);
                        System.out.println("[INFO] Subscribed to '" + Config.TOPIC + "'");
                    } catch (MqttException e) {
                        System.err.println("[ERROR] Subscribe failed: " + e.getMessage());
                    }
                }, "mqtt-subscribe").start();
            }

            @Override
            public void connectionLost(Throwable cause) {
                System.err.println("\n[WARN] Lost connection to broker: " + cause.getMessage());
            }

            @Override
            public void messageArrived(String topic, MqttMessage message) {
                listener.onMessage(topic, new String(message.getPayload(), StandardCharsets.UTF_8));
            }

            @Override
            public void deliveryComplete(IMqttDeliveryToken token) {
            }
        };
    }

    private static void sleep(int seconds) {
        try {
            Thread.sleep(seconds * 1000L);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }
}