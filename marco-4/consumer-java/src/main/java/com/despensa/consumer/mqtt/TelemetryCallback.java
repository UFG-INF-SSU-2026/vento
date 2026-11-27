package com.despensa.consumer.mqtt;

import com.despensa.consumer.Config;
import com.despensa.consumer.store.EventLogger;
import com.despensa.consumer.store.EventRepository;
import com.despensa.consumer.store.WeightSample;
import com.despensa.consumer.store.WeightStore;
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken;
import org.eclipse.paho.client.mqttv3.MqttCallbackExtended;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.json.JSONException;
import org.json.JSONObject;
import org.springframework.dao.DataAccessException;

import java.security.GeneralSecurityException;

/**
 * Handles broker events: re-subscribes after reconnect and processes incoming telemetry.
 */
public class TelemetryCallback implements MqttCallbackExtended {

    private final MqttClient client;
    private final PayloadDecryptor decryptor;
    private final DuplicateFilter duplicateFilter;
    private final EventLogger eventLogger;
    private final WeightStore weightStore;
    private final EventRepository repository;

    public TelemetryCallback(MqttClient client, PayloadDecryptor decryptor, DuplicateFilter duplicateFilter,
                             EventLogger eventLogger, WeightStore weightStore, EventRepository repository) {
        this.client = client;
        this.decryptor = decryptor;
        this.duplicateFilter = duplicateFilter;
        this.eventLogger = eventLogger;
        this.weightStore = weightStore;
        this.repository = repository;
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
            try {
                repository.save(payload);
            } catch (DataAccessException | IllegalArgumentException e) {
                // the JSONL log keeps the event, and the next start imports it into the database
                System.err.println("[ERROR] Could not save " + eventId + " to the database: " + e.getMessage());
            }
            WeightSample.from(payload).ifPresent(weightStore::add);
        } catch (JSONException e) {
            System.err.println("[WARN] Non-JSON on " + topic + ": " + raw);
        }
    }

    @Override
    public void deliveryComplete(IMqttDeliveryToken token) {
    }
}
