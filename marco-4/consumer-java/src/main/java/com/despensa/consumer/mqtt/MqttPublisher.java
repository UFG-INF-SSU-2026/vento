package com.despensa.consumer.mqtt;

import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.springframework.stereotype.Component;

/** Publishes through the connection that {@link MqttIngest} opens (it calls {@link #attach} after connecting). */
@Component
public class MqttPublisher implements MessagePublisher {

    private volatile MqttClient client;

    void attach(MqttClient connected) {
        this.client = connected;
    }

    @Override
    public boolean publish(String topic, byte[] payload, int qos, boolean retained) {
        MqttClient current = client;
        if (current == null || !current.isConnected()) return false;
        try {
            current.publish(topic, payload, qos, retained);
            return true;
        } catch (MqttException e) {
            System.err.println("[WARN] Could not publish on " + topic + ": " + e.getMessage());
            return false;
        }
    }
}
