package com.despensa.consumer;

import com.despensa.consumer.mqtt.DuplicateFilter;
import com.despensa.consumer.mqtt.MqttIngest;
import com.despensa.consumer.mqtt.PayloadDecryptor;
import com.despensa.consumer.mqtt.TelemetryCallback;
import com.despensa.consumer.mqtt.TlsSocketFactoryProvider;
import com.despensa.consumer.config.ConfigService;
import com.despensa.consumer.store.EventLogger;
import com.despensa.consumer.store.EventRepository;
import com.despensa.consumer.store.HistoryLoader;
import com.despensa.consumer.store.WeightSample;
import com.despensa.consumer.store.WeightStore;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.json.JSONObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.MountableFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Integration tests of the backend API: the real Spring context (security filters, controllers, services,
 * repositories) on a real PostgreSQL started by Testcontainers from the production scripts ({@code db/init}),
 * with the database role the application uses in production (INSERT and SELECT only). Only the MQTT
 * connection is replaced, because there is no broker here. Needs Docker; skipped without it.
 *
 * <ul>
 *   <li>rejection of an invalid identity (401) and of an operation without permission (403);</li>
 *   <li>the history survives a restart of the backend;</li>
 *   <li>recovery after a communication failure (database unreachable, telemetry arriving meanwhile);</li>
 *   <li>a delayed (older) location never replaces the current one.</li>
 * </ul>
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
@AutoConfigureMockMvc
class ApiIntegrationTest {

    private static final String APP_PASSWORD = "app-password-123";
    private static final String ADMIN_PASSWORD = "test-password-123";

    // the coordinates of src/test/resources/application.properties
    private static final double HOME_LAT = -16.0, HOME_LON = -49.0;
    private static final double MARKET_LAT = -16.02, MARKET_LON = -49.02;

    private static final Path WORK_DIR = createWorkDir();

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
    static void properties(DynamicPropertyRegistry registry) throws IOException {
        // the application connects as in production: the least-privilege role
        // socketTimeout: a connection already in the pool does not hang forever when the database goes silent
        registry.add("spring.datasource.url", () -> POSTGRES.getJdbcUrl()
                + (POSTGRES.getJdbcUrl().contains("?") ? "&" : "?") + "socketTimeout=2&connectTimeout=2");
        registry.add("spring.datasource.username", () -> "vento_app");
        registry.add("spring.datasource.password", () -> "app-pw");
        // fail fast when the database is unreachable, so the failure test does not wait for the defaults
        registry.add("spring.datasource.hikari.connection-timeout", () -> "1500");
        registry.add("spring.datasource.hikari.validation-timeout", () -> "1000");
        registry.add("logs.dir", () -> WORK_DIR.resolve("logs").toString());
        Path key = WORK_DIR.resolve("payload.key");
        Files.writeString(key, "00112233445566778899aabbccddeeff00112233445566778899aabbccddeeff");
        registry.add("crypto.key.path", key::toString);
        registry.add("tls.keystore.path", () -> "unused");
        registry.add("tls.keystore.password", () -> "unused");
        registry.add("tls.ca.path", () -> "unused");
    }

    private static Path createWorkDir() {
        try {
            Path dir = Files.createTempDirectory("vento-it");
            dir.toFile().deleteOnExit();
            return dir;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    EventRepository events;

    @Autowired
    EventLogger eventLogger;

    @Autowired
    PayloadDecryptor decryptor;

    @Autowired
    ConfigService configService;

    // no broker in the test: the connection and the TLS material are replaced
    @MockBean
    MqttIngest mqttIngest;

    @MockBean
    TlsSocketFactoryProvider tls;

    @AfterEach
    void databaseBackOn() {
        unpause();
    }

    // ---------------------------------------------------------------- helpers

    private MockHttpSession login(String username, String password) throws Exception {
        MvcResult result = mvc.perform(formLogin("/api/login").user(username).password(password)).andReturn();
        assertEquals(200, result.getResponse().getStatus(), "login of " + username);
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    private MockHttpSession loginApp() throws Exception {
        return login("app", APP_PASSWORD);
    }

    private static String location(double lat, double lon, Instant timestamp) {
        return "{\"lat\":" + lat + ",\"lon\":" + lon + ",\"accuracy\":10,\"timestamp\":\"" + timestamp + "\"}";
    }

    /** Each test uses its own user: the context of a user lives in memory and is shared by the whole Spring context. */
    private static RequestPostProcessor asUser(String username) {
        return user(username).roles("USER");
    }

    private String sendLocation(String username, double lat, double lon, Instant timestamp) throws Exception {
        return mvc.perform(post("/api/context").with(asUser(username)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(location(lat, lon, timestamp)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private static JSONObject telemetry(String eventId, String entityId, int grams, Instant windowEnd) {
        return new JSONObject()
                .put("eventId", eventId).put("deviceId", "esp32-kelvin-01").put("entityId", entityId)
                .put("bootId", "abcd1234").put("sequence", 1).put("reason", "WINDOW_SUMMARY")
                .put("windowStart", windowEnd.minusSeconds(30).toString()).put("windowEnd", windowEnd.toString())
                .put("unit", "g").put("lastValue", grams).put("avgValue", grams + 0.5)
                .put("minValue", grams).put("maxValue", grams).put("readingsCount", 30)
                .put("invalidCount", 0).put("state", "NORMAL");
    }

    /** The path an event takes in production, from the broker callback on (the message is encrypted). */
    private void receiveFromBroker(WeightStore store, DuplicateFilter filter, JSONObject event) throws Exception {
        TelemetryCallback callback = new TelemetryCallback(null, decryptor, filter, eventLogger, store, events,
                configService);
        callback.messageArrived("despensa/esp32-kelvin-01/telemetria",
                new MqttMessage(decryptor.encrypt(event.toString())));
    }

    /** Restart of the backend: new in-memory state, rebuilt from the log file and the database. */
    private WeightStore restart() {
        WeightStore store = new WeightStore();
        new HistoryLoader(events, eventLogger, store, new DuplicateFilter()).afterSingletonsInstantiated();
        return store;
    }

    private int stored(String eventId) {
        return jdbc.queryForObject("SELECT count(*) FROM telemetry_events WHERE event_id = ?", Integer.class, eventId);
    }

    private void pause() {
        POSTGRES.getDockerClient().pauseContainerCmd(POSTGRES.getContainerId()).exec();
    }

    private void unpause() {
        try {
            POSTGRES.getDockerClient().unpauseContainerCmd(POSTGRES.getContainerId()).exec();
        } catch (RuntimeException ignored) {
            // it was not paused
        }
    }

    // ---------------------------------------------------------------- identity and permission

    @Test
    @DisplayName("identidade inválida: sem sessão, senha errada e usuário desconhecido são rejeitados com 401")
    void invalidIdentityIsRejected() throws Exception {
        mvc.perform(get("/api/cells")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/forecasts")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/shopping-list")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/context").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(location(HOME_LAT, HOME_LON, Instant.now()))).andExpect(status().isUnauthorized());

        mvc.perform(formLogin("/api/login").user("app").password("wrong-password")).andExpect(status().isUnauthorized());
        mvc.perform(formLogin("/api/login").user("nobody").password(APP_PASSWORD)).andExpect(status().isUnauthorized());
        // the admin password does not work for the app account either
        mvc.perform(formLogin("/api/login").user("app").password(ADMIN_PASSWORD)).andExpect(status().isUnauthorized());

        // a rejected login leaves no session behind
        MvcResult failed = mvc.perform(formLogin("/api/login").user("app").password("wrong-password")).andReturn();
        mvc.perform(get("/api/cells").session((MockHttpSession) failed.getRequest().getSession(true)))
                .andExpect(status().isUnauthorized());

        // after the failures, the right credentials still work
        mvc.perform(get("/api/cells").session(loginApp())).andExpect(status().isOk());
    }

    @Test
    @DisplayName("identidade inválida: POST sem token CSRF é recusado (403) mesmo com sessão válida")
    void postWithoutCsrfTokenIsRejected() throws Exception {
        mvc.perform(post("/api/context").session(loginApp()).contentType(MediaType.APPLICATION_JSON)
                .content(location(HOME_LAT, HOME_LON, Instant.now()))).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("sem permissão: a conta do app (USER) recebe 403 nas rotas de ADMIN e o ADMIN passa")
    void operationWithoutPermissionIsForbidden() throws Exception {
        MockHttpSession app = loginApp();
        mvc.perform(get("/api/admin/context/history").session(app)).andExpect(status().isForbidden());
        mvc.perform(post("/api/devices/esp32-kelvin-01/config/admin").session(app).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"windowMs\":30000}"))
                .andExpect(status().isForbidden());
        // what the app account may do keeps working
        mvc.perform(get("/api/forecasts").session(app)).andExpect(status().isOk());

        MockHttpSession admin = login("admin", ADMIN_PASSWORD);
        mvc.perform(get("/api/admin/context/history").session(admin)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("sem permissão: o USER não grava nada de administração e a recusa não apaga dados")
    void forbiddenOperationChangesNothing() throws Exception {
        int before = jdbc.queryForObject("SELECT count(*) FROM device_config", Integer.class);
        mvc.perform(post("/api/devices/esp32-kelvin-01/config/admin").session(loginApp()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"windowMs\":45000}"))
                .andExpect(status().isForbidden());
        assertEquals(before, jdbc.queryForObject("SELECT count(*) FROM device_config", Integer.class));
    }

    // ---------------------------------------------------------------- history after restart

    @Test
    @DisplayName("histórico preservado após reinício: leituras e trilha de contexto continuam disponíveis")
    void historyIsKeptAfterRestart() throws Exception {
        String cell = "pote-" + UUID.randomUUID().toString().substring(0, 8);
        Instant t0 = Instant.now().truncatedTo(ChronoUnit.SECONDS).minusSeconds(600);

        WeightStore running = new WeightStore();
        DuplicateFilter filter = new DuplicateFilter();
        receiveFromBroker(running, filter, telemetry("it-r-1-" + cell, cell, 500, t0));
        receiveFromBroker(running, filter, telemetry("it-r-2-" + cell, cell, 480, t0.plusSeconds(30)));
        receiveFromBroker(running, filter, telemetry("it-r-3-" + cell, cell, 450, t0.plusSeconds(60)));

        sendLocation("restart-user", HOME_LAT, HOME_LON, Instant.now().minusSeconds(5));

        // the backend restarts: the memory is empty and is rebuilt from the database
        WeightStore afterRestart = restart();
        List<WeightSample> history = afterRestart.history(cell);
        assertEquals(List.of(500, 480, 450), history.stream().map(WeightSample::lastValue).toList());
        WeightSample latest = afterRestart.latestPerCell().stream()
                .filter(s -> s.entityId().equals(cell)).findFirst().orElseThrow();
        assertEquals(450, latest.lastValue());
        assertEquals(t0.plusSeconds(60), latest.at());

        // the location trail is in the database and the administrator reads it
        mvc.perform(get("/api/admin/context/history").session(login("admin", ADMIN_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.username=='restart-user')]").isNotEmpty());
    }

    @Test
    @DisplayName("histórico preservado após reinício: reentrega do mesmo evento não duplica o histórico")
    void redeliveredEventAfterRestartIsNotDuplicated() throws Exception {
        String cell = "pote-" + UUID.randomUUID().toString().substring(0, 8);
        Instant t0 = Instant.now().truncatedTo(ChronoUnit.SECONDS).minusSeconds(300);
        JSONObject event = telemetry("it-d-1-" + cell, cell, 700, t0);

        receiveFromBroker(new WeightStore(), new DuplicateFilter(), event);
        WeightStore afterRestart = new WeightStore();
        DuplicateFilter filterAfterRestart = new DuplicateFilter();
        new HistoryLoader(events, eventLogger, afterRestart, filterAfterRestart).afterSingletonsInstantiated();
        // QoS 1: the broker delivers it again after the backend comes back
        receiveFromBroker(afterRestart, filterAfterRestart, event);

        assertEquals(1, afterRestart.history(cell).size());
        assertEquals(1, stored("it-d-1-" + cell));
    }

    // ---------------------------------------------------------------- recovery from a communication failure

    @Test
    @DisplayName("recuperação de falha: banco fora do ar não derruba a API e o evento perdido é recuperado depois")
    void recoversFromDatabaseOutage() throws Exception {
        String cell = "pote-" + UUID.randomUUID().toString().substring(0, 8);
        Instant t0 = Instant.now().truncatedTo(ChronoUnit.SECONDS).minusSeconds(120);
        WeightStore store = new WeightStore();
        DuplicateFilter filter = new DuplicateFilter();
        receiveFromBroker(store, filter, telemetry("it-f-1-" + cell, cell, 900, t0));
        assertEquals(1, stored("it-f-1-" + cell));

        // --- failure: the database stops answering
        pause();
        try {
            // an event arrives meanwhile: it is kept in the log file and in memory, even if the database write fails
            receiveFromBroker(store, filter, telemetry("it-f-2-" + cell, cell, 880, t0.plusSeconds(30)));
            assertEquals(2, store.history(cell).size());

            // the API still answers: the location is decided in memory, only the audit trail is lost
            String body = sendLocation("outage-user", HOME_LAT, HOME_LON, Instant.now().minusSeconds(2));
            assertTrue(body.contains("EM_CASA"), body);
        } finally {
            unpause();
        }

        // --- recovery: the database is back
        // (the insert may or may not have reached the server before the timeout: either way the log file has it)
        sendLocation("outage-user", MARKET_LAT, MARKET_LON, Instant.now().minusSeconds(1)); // new writes work again
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM context_events WHERE username = 'outage-user' "
                + "AND context = 'NO_MERCADO'", Integer.class));
        receiveFromBroker(store, filter, telemetry("it-f-3-" + cell, cell, 860, t0.plusSeconds(60)));
        assertEquals(1, stored("it-f-3-" + cell));

        // the next start imports the log file: the event lost during the failure comes back, in order
        WeightStore afterRestart = restart();
        assertEquals(1, stored("it-f-2-" + cell));
        assertEquals(List.of(900, 880, 860), afterRestart.history(cell).stream().map(WeightSample::lastValue).toList());
    }

    // ---------------------------------------------------------------- location order

    @Test
    @DisplayName("localização atrasada na rede não substitui a atual: o horário da leitura decide")
    void delayedOlderLocationDoesNotReplaceTheCurrentOne() throws Exception {
        String name = "order-user";
        Instant now = Instant.now();
        Instant leftHome = now.minusSeconds(120);
        Instant atMarket = now.minusSeconds(30);
        Instant stillAtHome = now.minusSeconds(90); // read at home, but stuck in the network

        sendLocation(name, HOME_LAT, HOME_LON, leftHome);
        String arrivedAtMarket = sendLocation(name, MARKET_LAT, MARKET_LON, atMarket);
        assertTrue(arrivedAtMarket.contains("\"context\":\"NO_MERCADO\""), arrivedAtMarket);

        // the delayed home reading arrives last
        mvc.perform(post("/api/context").with(asUser(name)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(location(HOME_LAT, HOME_LON, stillAtHome)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.context").value("NO_MERCADO"))
                .andExpect(jsonPath("$.changed").value(false))
                .andExpect(jsonPath("$.ignoredReason").value("OUT_OF_ORDER"));

        mvc.perform(get("/api/context").with(asUser(name)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.context").value("NO_MERCADO"));

        // the audit trail keeps the delayed reading, marked as ignored
        mvc.perform(get("/api/admin/context/history?limit=5").session(login("admin", ADMIN_PASSWORD)))
                .andExpect(jsonPath("$[0].ignoredReason").value("OUT_OF_ORDER"))
                .andExpect(jsonPath("$[0].context").value("NO_MERCADO"));
    }
}
