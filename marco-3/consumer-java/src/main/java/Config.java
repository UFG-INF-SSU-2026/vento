import java.time.ZoneId;

public final class Config {

    public static final String BROKER_HOST = "localhost";
    public static final int BROKER_PORT = 8883;
    public static final String BROKER_URL = "ssl://" + BROKER_HOST + ":" + BROKER_PORT;
    public static final String TOPIC = "despensa/+/telemetria";
    public static final String CLIENT_ID = "despensa-consumer-java";
    public static final int QOS = 1;
    public static final int RETRY_DELAY_SECONDS = 5;
    public static final int CONNECTION_TIMEOUT_SECONDS = 10;
    public static final int MAX_SEEN_EVENT_IDS = 10000;
    public static final int API_PORT = 8080;
    public static final ZoneId TIME_ZONE = ZoneId.systemDefault();

    private Config() {
    }
}