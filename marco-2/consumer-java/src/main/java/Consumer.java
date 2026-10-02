import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;

public class Consumer {

    private static final EventProcessor PROCESSOR =
            new EventProcessor(new SequenceTracker(), new StateMachine());
    private static final JsonlEventStore STORE =
            new JsonlEventStore(JsonlEventStore.defaultLogDir());

    public static void main(String[] args) {
        try {
            STORE.init();
        } catch (IOException e) {
            System.err.println("[ERROR] Could not create log directory: " + e.getMessage());
            return;
        }

        new MqttSubscriber().start(Consumer::handleMessage);

        System.out.println("[INFO] Logging to " + STORE.file().toAbsolutePath());
        System.out.println("[INFO] Waiting for events... (Ctrl+C to stop)\n");
    }

    private static void handleMessage(String topic, String raw) {
        try {
            JSONObject payload = new JSONObject(raw);
            if (PROCESSOR.process(payload)) {
                System.out.println(ConsoleFormatter.formatLine(payload));
                STORE.append(payload.toString());
            }
        } catch (JSONException e) {
            System.err.println("[WARN] Invalid JSON on " + topic + ": " + raw);
        }
    }
}