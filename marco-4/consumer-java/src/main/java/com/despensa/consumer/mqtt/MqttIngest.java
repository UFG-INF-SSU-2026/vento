package com.despensa.consumer.mqtt;

import com.despensa.consumer.Config;
import com.despensa.consumer.config.ConfigService;
import com.despensa.consumer.store.EventLogger;
import com.despensa.consumer.store.EventRepository;
import com.despensa.consumer.store.WeightStore;
import jakarta.annotation.PreDestroy;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import javax.net.ssl.SSLSocketFactory;

/**
 * Connects to the broker over mutual TLS and subscribes to the telemetry topic. The connection is
 * retried in a background thread, so the web server does not wait for the broker.
 */
@Component
public class MqttIngest implements ApplicationRunner {

    private final TlsSocketFactoryProvider tls;
    private final PayloadDecryptor decryptor;
    private final DuplicateFilter duplicateFilter;
    private final EventLogger eventLogger;
    private final WeightStore weightStore;
    private final EventRepository repository;
    private final ConfigService configService;
    private final MqttPublisher publisher;

    private volatile boolean running = true;
    private volatile MqttClient client;
    private Thread thread;

    public MqttIngest(TlsSocketFactoryProvider tls, PayloadDecryptor decryptor, DuplicateFilter duplicateFilter,
                      EventLogger eventLogger, WeightStore weightStore, EventRepository repository,
                      ConfigService configService, MqttPublisher publisher) {
        this.tls = tls;
        this.decryptor = decryptor;
        this.duplicateFilter = duplicateFilter;
        this.eventLogger = eventLogger;
        this.weightStore = weightStore;
        this.repository = repository;
        this.configService = configService;
        this.publisher = publisher;
    }

    @Override
    public void run(ApplicationArguments args) {
        // fails the startup with a readable message if the certificates are missing
        SSLSocketFactory socketFactory = tls.create();
        thread = new Thread(() -> connectAndSubscribe(socketFactory), "mqtt-ingest");
        thread.setDaemon(true);
        thread.start();
    }

    @PreDestroy
    void stop() {
        running = false;
        if (thread != null) thread.interrupt();
        MqttClient current = client;
        if (current != null) {
            try {
                current.disconnect(2000);
                current.close();
            } catch (MqttException ignored) {
            }
        }
    }

    private void connectAndSubscribe(SSLSocketFactory socketFactory) {
        int attempt = 0;
        while (running) {
            attempt++;
            try {
                MqttClient mqtt = new MqttClient(Config.BROKER_URL, Config.CLIENT_ID, new MemoryPersistence());

                // the callback is set before connecting, so messages queued by the broker
                // for this persistent session are not lost when the connection is established
                mqtt.setCallback(new TelemetryCallback(mqtt, decryptor, duplicateFilter, eventLogger,
                        weightStore, repository, configService));

                System.out.println("[INFO] Connecting to " + Config.BROKER_HOST + ":" + Config.BROKER_PORT
                        + " (attempt " + attempt + ")...");
                mqtt.connect(buildOptions(socketFactory));
                client = mqtt;
                publisher.attach(mqtt);
                System.out.println("[INFO] Connected to broker " + Config.BROKER_HOST + ":" + Config.BROKER_PORT);

                mqtt.subscribe(new String[]{Config.TOPIC, Config.ACK_TOPIC}, new int[]{Config.QOS, Config.QOS});
                System.out.println("[INFO] Subscribed to '" + Config.TOPIC + "' and '" + Config.ACK_TOPIC
                        + "' (QoS " + Config.QOS + ")");
                System.out.println("[INFO] Logging to " + eventLogger.getLogFile().toAbsolutePath());
                System.out.println("[INFO] Waiting for events... (Ctrl+C to stop)\n");
                return;

            } catch (MqttException e) {
                System.err.println("[WARN] Broker not reachable. Retrying in " + Config.RETRY_DELAY_SECONDS + "s...");
                try {
                    Thread.sleep(Config.RETRY_DELAY_SECONDS * 1000L);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return;
                }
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
}
