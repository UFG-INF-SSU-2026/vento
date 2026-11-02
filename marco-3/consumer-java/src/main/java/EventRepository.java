import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/**
 * Stores events in PostgreSQL. The connection settings come from consumer.properties (not versioned).
 * Inserts are idempotent: the event id is the primary key, so a repeated event is ignored.
 */
public class EventRepository {

    private static final String PROPERTIES_FILE = "consumer.properties";

    private static final String INSERT = "INSERT INTO telemetry_events (event_id, device_id, entity_id, boot_id, "
            + "sequence, reason, window_start, window_end, unit, last_value, avg_value, min_value, max_value, "
            + "readings_count, invalid_count, state) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?) "
            + "ON CONFLICT (event_id) DO NOTHING";

    private static final String SELECT_ALL = "SELECT event_id, entity_id, window_end, last_value, avg_value, "
            + "state, reason FROM telemetry_events ORDER BY window_end";

    private final String url;
    private final String user;
    private final String password;

    private EventRepository(String url, String user, String password) {
        this.url = url;
        this.user = user;
        this.password = password;
    }

    /**
     * @throws IllegalStateException with a readable message when the configuration is missing
     *                               or the database cannot be reached
     */
    public static EventRepository fromProperties() {
        Properties properties = loadProperties();
        EventRepository repository = new EventRepository(
                requireValue(properties, "db.url"),
                requireValue(properties, "db.user"),
                requireValue(properties, "db.password"));
        try (Connection ignored = repository.connect()) {
            return repository;
        } catch (SQLException e) {
            throw new IllegalStateException("Could not connect to the database at " + repository.url
                    + " (is it up? run 'docker compose up -d'): " + e.getMessage(), e);
        }
    }

    /** Inserts the event. Returns false if it was already stored. */
    public boolean save(JSONObject event) throws SQLException {
        try (Connection connection = connect(); PreparedStatement statement = connection.prepareStatement(INSERT)) {
            statement.setString(1, event.getString("eventId"));
            statement.setString(2, event.getString("deviceId"));
            statement.setString(3, event.getString("entityId"));
            statement.setString(4, event.getString("bootId"));
            statement.setInt(5, event.getInt("sequence"));
            statement.setString(6, event.getString("reason"));
            statement.setTimestamp(7, Timestamp.from(Instant.parse(event.getString("windowStart"))));
            statement.setTimestamp(8, Timestamp.from(Instant.parse(event.getString("windowEnd"))));
            statement.setString(9, event.getString("unit"));
            setNullableInt(statement, 10, event, "lastValue");
            if (event.isNull("avgValue")) statement.setNull(11, Types.NUMERIC);
            else statement.setBigDecimal(11, event.getBigDecimal("avgValue"));
            setNullableInt(statement, 12, event, "minValue");
            setNullableInt(statement, 13, event, "maxValue");
            statement.setInt(14, event.getInt("readingsCount"));
            statement.setInt(15, event.getInt("invalidCount"));
            statement.setString(16, event.getString("state"));
            return statement.executeUpdate() > 0;
        } catch (JSONException | DateTimeParseException e) {
            throw new SQLException("Event does not follow the contract: " + e.getMessage(), e);
        }
    }

    /** Imports a JSONL log written before the database existed. Safe to repeat. Returns the new rows. */
    public int importJsonl(Path logFile) {
        if (!Files.exists(logFile)) return 0;
        int imported = 0;
        try {
            for (String line : Files.readAllLines(logFile)) {
                if (line.isBlank()) continue;
                try {
                    if (save(new JSONObject(line))) imported++;
                } catch (JSONException | SQLException e) {
                    System.err.println("[WARN] Skipped a log line during import: " + e.getMessage());
                }
            }
        } catch (IOException e) {
            System.err.println("[WARN] Could not read " + logFile + " for import: " + e.getMessage());
        }
        return imported;
    }

    /** Every stored reading, oldest first. */
    public List<WeightSample> loadAll() throws SQLException {
        List<WeightSample> samples = new ArrayList<>();
        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(SELECT_ALL);
             ResultSet rows = statement.executeQuery()) {
            while (rows.next()) {
                int last = rows.getInt("last_value");
                Integer lastValue = rows.wasNull() ? null : last;
                double avg = rows.getDouble("avg_value");
                Double avgValue = rows.wasNull() ? null : avg;
                samples.add(new WeightSample(rows.getString("entity_id"),
                        rows.getTimestamp("window_end").toInstant(), lastValue, avgValue,
                        rows.getString("state"), rows.getString("reason"), rows.getString("event_id")));
            }
        }
        return samples;
    }

    private Connection connect() throws SQLException {
        return DriverManager.getConnection(url, user, password);
    }

    private static void setNullableInt(PreparedStatement statement, int index, JSONObject event, String key)
            throws SQLException {
        if (event.isNull(key)) statement.setNull(index, Types.INTEGER);
        else statement.setInt(index, event.getInt(key));
    }

    private static Properties loadProperties() {
        Path file = Paths.get(PROPERTIES_FILE);
        if (!Files.isRegularFile(file)) {
            throw new IllegalStateException("Configuration file not found: " + file.toAbsolutePath()
                    + ". Copy consumer.example.properties to " + PROPERTIES_FILE + " and adjust it.");
        }
        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(file)) {
            properties.load(input);
        } catch (IOException e) {
            throw new IllegalStateException("Could not read " + file.toAbsolutePath() + ": " + e.getMessage(), e);
        }
        return properties;
    }

    private static String requireValue(Properties properties, String key) {
        String value = properties.getProperty(key);
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalStateException("Missing property '" + key + "' in " + PROPERTIES_FILE);
        }
        return value.trim();
    }
}
