package com.despensa.consumer.store;

import com.despensa.consumer.config.ConfigRepository;
import com.despensa.consumer.config.DeviceConfig;
import com.despensa.consumer.context.ContextRepository;
import com.despensa.consumer.context.LocationSample;
import com.despensa.consumer.context.UserContext;
import com.despensa.consumer.forecast.Forecast;
import com.despensa.consumer.forecast.ForecastRepository;
import com.despensa.consumer.forecast.Priority;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.jdbc.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.MountableFile;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Integration of the repositories with a real PostgreSQL started by Testcontainers, created from the same
 * schema and role scripts used in production ({@code db/init}). Needs Docker; skipped without it.
 */
@Testcontainers(disabledWithoutDocker = true)
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({EventRepository.class, ForecastRepository.class, ContextRepository.class, ConfigRepository.class})
class PostgresIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withEnv("APP_DB_USER", "vento_app")
            .withEnv("APP_DB_PASSWORD", "app-pw")
            .withCopyFileToContainer(MountableFile.forHostPath("../db/init/001-schema.sql"),
                    "/docker-entrypoint-initdb.d/001-schema.sql")
            .withCopyFileToContainer(MountableFile.forHostPath("../db/init/002-app-role.sh", 0755),
                    "/docker-entrypoint-initdb.d/002-app-role.sh")
            .withCopyFileToContainer(MountableFile.forHostPath("../db/init/003-configuracao.sql"),
                    "/docker-entrypoint-initdb.d/003-configuracao.sql");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    EventRepository events;

    @Autowired
    ForecastRepository forecasts;

    @Autowired
    ContextRepository contexts;

    @Autowired
    ConfigRepository configs;

    private static JSONObject event(String id, int lastValue) {
        return new JSONObject()
                .put("eventId", id).put("deviceId", "esp32-kelvin-01").put("entityId", "pote-cafe-01")
                .put("bootId", "abcd1234").put("sequence", 1).put("reason", "WINDOW_SUMMARY")
                .put("windowStart", "2026-11-26T15:00:00Z").put("windowEnd", "2026-11-26T15:00:30Z")
                .put("unit", "g").put("lastValue", lastValue).put("avgValue", lastValue + 0.5)
                .put("minValue", lastValue).put("maxValue", lastValue).put("readingsCount", 30)
                .put("invalidCount", 0).put("state", "NORMAL");
    }

    @Test
    void telemetryEventIsStoredReadBackAndDuplicatesAreIgnored() {
        assertTrue(events.save(event("it-ev-1", 300)));
        assertFalse(events.save(event("it-ev-1", 300))); // redelivered by QoS 1

        List<WeightSample> all = events.loadAll();
        assertEquals(1, all.stream().filter(s -> s.eventId().equals("it-ev-1")).count());
        WeightSample stored = all.stream().filter(s -> s.eventId().equals("it-ev-1")).findFirst().orElseThrow();
        assertEquals(300, stored.lastValue());
        assertEquals(Instant.parse("2026-11-26T15:00:30Z"), stored.at());
    }

    @Test
    void forecastIsStoredOnceAndKeepsItsFields() {
        Forecast f = new Forecast(1, "it-fc-1", "previsao.estoque", "backend-java", "pote-cafe-01", Instant.now(),
                Instant.now().plusSeconds(600), "it-ev-1", "g", 120, 40.0, 3.0, LocalDate.of(2026, 11, 29),
                "ATENCAO", Priority.ALTA, false);
        long before = forecasts.count();
        forecasts.save(f);
        forecasts.save(f);
        assertEquals(before + 1, forecasts.count());
        // without consumption there is no priority: the column accepts null
        forecasts.save(new Forecast(1, "it-fc-2", "previsao.estoque", "backend-java", "pote-cafe-01", Instant.now(),
                Instant.now().plusSeconds(3600), "it-ev-1", "g", 120, null, null, null, "NORMAL", null, false));
        assertEquals(before + 2, forecasts.count());
    }

    @Test
    void contextEventKeepsTheDecisionAndRoundsTheCoordinates() {
        LocationSample sample = new LocationSample(-16.686912, -49.264812, 12.34, Instant.parse("2026-11-26T15:00:00Z"));
        contexts.save("it-user", sample, UserContext.NO_MERCADO, true, null);

        ContextRepository.Stored stored = contexts.history(10).stream()
                .filter(s -> s.username().equals("it-user")).findFirst().orElseThrow();
        assertEquals(-16.687, stored.latRounded(), 1e-9); // about 110 m: the exact position is not kept
        assertEquals(-49.265, stored.lonRounded(), 1e-9);
        assertEquals(12.3, stored.accuracyMeters(), 1e-9);
        assertEquals("NO_MERCADO", stored.context());
        assertTrue(stored.changed());
    }

    @Test
    void configurationStateIsAppendedAndTheLatestVersionIsTheCurrentOne() {
        Instant t = Instant.parse("2026-11-28T12:00:00Z");
        DeviceConfig v1 = new DeviceConfig("it-device", 1, 150, 50, 30000, "PENDENTE", null, t);
        configs.save(v1);
        configs.save(v1.withStatus("APLICADA", null, t.plusSeconds(2)));
        DeviceConfig v2 = new DeviceConfig("it-device", 2, 200, 60, 30000, "PENDENTE", null, t.plusSeconds(60));
        configs.save(v2);
        // a late answer for version 1 is stored after version 2, but does not become the current state
        configs.save(v1.withStatus("APLICADA", null, t.plusSeconds(61)));

        assertEquals(2, configs.maxVersion("it-device"));
        assertEquals(2, configs.latest("it-device").orElseThrow().configVersion());
        assertEquals("PENDENTE", configs.latest("it-device").orElseThrow().status());
        assertEquals("APLICADA", configs.latestOfVersion("it-device", 1).orElseThrow().status());
        assertTrue(configs.devices().contains("it-device"));
        assertTrue(configs.latest("unknown-device").isEmpty());
        assertEquals(0, configs.maxVersion("unknown-device"));
    }

    @Test
    void applicationRoleCanInsertAndReadButNotChangeOrDelete() throws SQLException {
        try (Connection connection = DriverManager.getConnection(POSTGRES.getJdbcUrl(), "vento_app", "app-pw");
             Statement statement = connection.createStatement()) {
            statement.execute("SELECT count(*) FROM telemetry_events");
            statement.execute("SELECT count(*) FROM context_events");
            statement.execute("SELECT count(*) FROM device_config");
            assertThrows(SQLException.class, () -> statement.execute("UPDATE device_config SET situacao = 'APLICADA'"));
            assertThrows(SQLException.class, () -> statement.execute("DELETE FROM device_config"));
            assertThrows(SQLException.class, () -> statement.execute("DELETE FROM telemetry_events"));
            assertThrows(SQLException.class, () -> statement.execute("UPDATE context_events SET context = 'X'"));
            assertThrows(SQLException.class, () -> statement.execute("DROP TABLE forecasts"));
        }
    }
}
