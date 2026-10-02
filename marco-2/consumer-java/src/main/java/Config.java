final class Config {

    private Config() {
    }

    // broker
    static final String BROKER_HOST   = "localhost";
    static final int    BROKER_PORT   = 1883;
    static final String BROKER_URL    = "tcp://" + BROKER_HOST + ":" + BROKER_PORT;
    static final String TOPIC         = "despensa/pote-cafe-01/telemetria";
    static final String CLIENT_ID     = "despensa-consumer-java";
    static final int    RETRY_DELAY_S = 5;

    // weight validation and state machine thresholds (grams, milliseconds)
    static final int  WEIGHT_VALID_MIN   = 10;
    static final int  WEIGHT_VALID_MAX   = 480;
    static final int  THRESHOLD_WARNING  = 150;
    static final int  THRESHOLD_NORMAL   = 170;
    static final int  THRESHOLD_CRITICAL = 50;
    static final int  THRESHOLD_RECOVER  = 70;
    static final long PERSIST_MS         = 10_000L;
}