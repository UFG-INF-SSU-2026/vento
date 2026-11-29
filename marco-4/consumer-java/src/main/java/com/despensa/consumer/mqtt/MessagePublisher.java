package com.despensa.consumer.mqtt;

/** Sends a message to the broker. Separated from the MQTT client so the configuration logic is tested without one. */
public interface MessagePublisher {

    /** @return true when the broker accepted the message, false when the connection is down (nothing is queued) */
    boolean publish(String topic, byte[] payload, int qos, boolean retained);
}
