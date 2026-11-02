import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttException;

import java.io.IOException;
import java.sql.SQLException;

public class Consumer {

    public static void main(String[] args) {
        EventLogger eventLogger = new EventLogger();
        try {
            eventLogger.init();
        } catch (IOException e) {
            System.err.println("[ERROR] Could not create log directory: " + e.getMessage());
            return;
        }

        DuplicateFilter duplicateFilter = new DuplicateFilter();
        WeightStore weightStore = new WeightStore();

        EventRepository repository;
        try {
            repository = EventRepository.fromProperties();
            int imported = repository.importJsonl(eventLogger.getLogFile());
            if (imported > 0) System.out.println("[INFO] Imported " + imported + " events from the JSONL log into the database");
            weightStore.load(repository.loadAll(), duplicateFilter);
        } catch (IllegalStateException | SQLException e) {
            System.err.println("[ERROR] Database setup failed: " + e.getMessage());
            return;
        }

        try {
            new ApiServer(weightStore).start();
        } catch (IOException e) {
            System.err.println("[ERROR] Could not start the API on port " + Config.API_PORT + ": " + e.getMessage());
            return;
        }

        MqttClient client = MqttConnector.connectWithRetry(duplicateFilter, eventLogger, weightStore, repository);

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