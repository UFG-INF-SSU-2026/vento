import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken;
import org.eclipse.paho.client.mqttv3.MqttCallbackExtended;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.json.JSONException;
import org.json.JSONObject;

import java.security.GeneralSecurityException;

/**
 * Handles broker events: re-subscribes after reconnect and processes incoming telemetry.
 */
public class TelemetryCallback implements MqttCallbackExtended {

    private final MqttClient client;
    private final DuplicateFilter duplicateFilter;
    private final EventLogger eventLogger;
    private final PayloadDecryptor decryptor = PayloadDecryptor.loadOrExit();

    public TelemetryCallback(MqttClient client, DuplicateFilter duplicateFilter, EventLogger eventLogger) {
        this.client = client;
        this.duplicateFilter = duplicateFilter;
        this.eventLogger = eventLogger;
    }

    @Override
    public void connectComplete(boolean reconnect, String serverUri) {
        if (!reconnect) return;
        System.out.println("[INFO] Reconnected to broker, subscribing again...");
        try {
            client.subscribe(Config.TOPIC, Config.QOS);
        } catch (MqttException e) {
            System.err.println("[ERROR] Re-subscribe failed: " + e.getMessage());
        }
    }

    @Override
    public void connectionLost(Throwable cause) {
        System.err.println("\n[WARN] Lost connection to broker: " + cause.getMessage());
    }

    @Override
    public void messageArrived(String topic, MqttMessage message) {
        String raw;
        try {
            raw = decryptor.decrypt(message.getPayload());
        } catch (GeneralSecurityException e) {
            System.err.println("[WARN] Message discarded on " + topic + ": could not decrypt or authenticate (" + e.getMessage() + ")");
            return;
        }
        try {
            JSONObject payload = new JSONObject(raw);
            String eventId = payload.optString("eventId", "");

            if (eventId.isEmpty()) {
                System.err.println("[WARN] Event without eventId discarded on " + topic);
                return;
            }
            if (duplicateFilter.isDuplicate(eventId)) {
                System.out.println("[DUP] Duplicate discarded: " + eventId);
                return;
            }

            System.out.println(EventFormatter.format(payload));
            eventLogger.persist(raw);
        } catch (JSONException e) {
            System.err.println("[WARN] Non-JSON on " + topic + ": " + raw);
        }
    }

    @Override
    public void deliveryComplete(IMqttDeliveryToken token) {
    }
}