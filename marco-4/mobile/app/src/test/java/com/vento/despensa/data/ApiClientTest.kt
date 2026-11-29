package com.vento.despensa.data

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.util.concurrent.TimeUnit

/** The API client against a fake backend: login with CSRF, parsing, and every kind of failure. */
class ApiClientTest {

    private lateinit var server: MockWebServer
    private lateinit var api: ApiClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val http = OkHttpClient.Builder().cookieJar(MemoryCookieJar()).readTimeout(2, TimeUnit.SECONDS).build()
        api = ApiClient(server.url("/").toString().trimEnd('/'), http)
    }

    @After
    fun tearDown() = server.shutdown()

    private fun json(body: String, code: Int = 200) =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    private val csrf = """{"headerName":"X-CSRF-TOKEN","token":"abc"}"""

    @Test
    fun loginFetchesTheCsrfTokenSendsItAndFetchesAnotherOne() = runBlocking {
        server.enqueue(json(csrf))
        server.enqueue(MockResponse().setResponseCode(200))
        server.enqueue(json("""{"headerName":"X-CSRF-TOKEN","token":"new-token"}"""))

        val result = api.login("app", "secret")

        assertTrue(result is ApiResult.Success)
        server.takeRequest()
        val loginRequest = server.takeRequest()
        assertEquals("/api/login", loginRequest.path)
        assertEquals("abc", loginRequest.getHeader("X-CSRF-TOKEN"))
        assertEquals("username=app&password=secret", loginRequest.body.readUtf8())
        assertEquals("/api/csrf", server.takeRequest().path)
    }

    @Test
    fun wrongPasswordIsReportedAsInvalidCredentials() = runBlocking {
        server.enqueue(json(csrf))
        server.enqueue(MockResponse().setResponseCode(401))

        val result = api.login("app", "wrong") as ApiResult.Failure

        assertEquals(ApiResult.Kind.UNAUTHORIZED, result.kind)
        assertEquals("Usuário ou senha inválidos", result.message)
    }

    @Test
    fun tooManyLoginAttemptsAreReported() = runBlocking {
        server.enqueue(json(csrf))
        server.enqueue(MockResponse().setResponseCode(429))
        assertEquals(ApiResult.Kind.LOCKED, (api.login("app", "x") as ApiResult.Failure).kind)
    }

    @Test
    fun parsesCellsIncludingAnInvalidWindow() = runBlocking {
        server.enqueue(json("""[
            {"entityId":"pote-cafe-01","at":"2026-11-26T15:00:30Z","lastValue":300,"avgValue":299.5,"state":"NORMAL","reason":"WINDOW_SUMMARY","unit":"g"},
            {"entityId":"pote-cafe-02","at":"2026-11-26T15:00:30Z","lastValue":null,"avgValue":null,"state":"INVALIDO","reason":"STATE_CHANGE","unit":"g"}]"""))

        val cells = (api.cells() as ApiResult.Success).value

        assertEquals(2, cells.size)
        assertEquals(300, cells[0].lastValue)
        assertNull(cells[1].lastValue)
        assertEquals("INVALIDO", cells[1].state)
    }

    @Test
    fun parsesForecastsAndShoppingList() = runBlocking {
        server.enqueue(json("""[{"schemaVersion":1,"eventId":"e","eventType":"previsao.estoque","producer":"backend-java",
            "entityId":"pote-cafe-01","currentGrams":100,"avgDailyConsumptionGrams":50.0,"daysRemaining":2.0,
            "predictedEndDate":"2026-11-28","state":"ATENCAO","priority":"ALTA","stale":false}]"""))
        server.enqueue(json("""{"context":"NO_MERCADO","atMarket":true,"shouldNotify":true,"generatedAt":"2026-11-26T15:00:00Z",
            "shoppingList":[{"entityId":"pote-cafe-01","state":"CRITICO","currentGrams":30,"daysRemaining":null,"predictedEndDate":null,"stale":false}]}"""))

        val forecast = (api.forecasts() as ApiResult.Success).value.single()
        val list = (api.shoppingList() as ApiResult.Success).value

        assertEquals(2.0, forecast.daysRemaining!!, 0.0)
        assertEquals("ALTA", forecast.priority)
        assertTrue(list.shouldNotify)
        assertTrue(list.atMarket)
        assertNull(list.items.single().daysRemaining)
    }

    @Test
    fun sendContextPostsTheSampleAsJsonWithTheCsrfHeader() = runBlocking {
        // log in first so the client holds a token
        server.enqueue(json(csrf)); server.enqueue(MockResponse()); server.enqueue(json(csrf))
        api.login("app", "secret")
        repeat(3) { server.takeRequest() }
        server.enqueue(json("""{"atMarket":true,"shoppingList":[],"context":"NO_MERCADO","changed":true,"ignoredReason":null,
            "validUntil":"2026-11-26T15:05:00Z","shouldNotify":true}"""))

        val result = api.sendContext(LocationSample(-16.5, -49.25, 12.0, Instant.parse("2026-11-26T15:00:00Z")))

        val context = (result as ApiResult.Success).value
        assertEquals("NO_MERCADO", context.context)
        assertTrue(context.changed)
        assertNull(context.ignoredReason)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("abc", request.getHeader("X-CSRF-TOKEN"))
        val body = request.body.readUtf8()
        assertTrue(body, body.contains("\"timestamp\":\"2026-11-26T15:00:00Z\""))
        assertTrue(body, body.contains("\"accuracy\":12"))
    }

    @Test
    fun httpErrorsBecomeFailuresWithAKind() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401))
        server.enqueue(MockResponse().setResponseCode(403))
        server.enqueue(MockResponse().setResponseCode(400))
        server.enqueue(MockResponse().setResponseCode(500))

        assertEquals(ApiResult.Kind.UNAUTHORIZED, (api.cells() as ApiResult.Failure).kind)
        assertEquals(ApiResult.Kind.FORBIDDEN, (api.cells() as ApiResult.Failure).kind)
        assertEquals(ApiResult.Kind.INVALID, (api.cells() as ApiResult.Failure).kind)
        assertEquals(ApiResult.Kind.SERVER, (api.cells() as ApiResult.Failure).kind)
    }

    @Test
    fun malformedJsonIsAServerFailureNotACrash() = runBlocking {
        server.enqueue(json("this is not json"))
        assertEquals(ApiResult.Kind.SERVER, (api.cells() as ApiResult.Failure).kind)
    }

    @Test
    fun unreachableServerIsANetworkFailureAndRecoversWhenItReturns() = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        val down = api.cells() as ApiResult.Failure
        assertEquals(ApiResult.Kind.NETWORK, down.kind)

        server.enqueue(json("[]"))
        assertTrue(api.cells() is ApiResult.Success)
    }

    @Test
    fun streamDeliversWeightAndForecastEventsAndSkipsGarbage() = runBlocking {
        server.enqueue(MockResponse().setHeader("Content-Type", "text/event-stream").setBody(
            "event: weight\ndata: {\"entityId\":\"pote-cafe-01\",\"at\":\"2026-11-26T15:00:30Z\",\"lastValue\":300,\"avgValue\":300.0,\"state\":\"NORMAL\"}\n\n" +
                ": keep-alive\n\n" +
                "event: weight\ndata: not-json\n\n" +
                "event: forecast\ndata: {\"entityId\":\"pote-cafe-01\",\"currentGrams\":300,\"avgDailyConsumptionGrams\":null,\"daysRemaining\":null,\"predictedEndDate\":null,\"state\":\"NORMAL\",\"priority\":null,\"stale\":false}\n\n"))

        val events = mutableListOf<StreamEvent>()
        try {
            api.events().collect { events += it }
        } catch (_: Exception) {
            // the fake server closes the stream at the end, which the client reports as an error
        }

        assertTrue(events.first() is StreamEvent.Opened)
        assertEquals(1, events.filterIsInstance<StreamEvent.Weight>().size)
        assertNull(events.filterIsInstance<StreamEvent.ForecastEvent>().single().forecast.priority)
        assertFalse(events.any { it is StreamEvent.Weight && it.reading.entityId.isEmpty() })
    }

    private val configJson = """{"deviceId":"esp32-kelvin-01","configVersion":4,"thresholdWarning":200,
        "thresholdCritical":60,"windowMs":30000,"status":"PENDENTE","reason":null,"registeredAt":"2026-11-28T12:00:00Z"}"""

    @Test
    fun thresholdsArePostedAsJsonWithTheCsrfTokenAndTheAnswerIsParsed() = runBlocking {
        server.enqueue(json(csrf))
        server.enqueue(MockResponse().setResponseCode(200))
        server.enqueue(json(csrf))
        api.login("app", "secret")
        repeat(3) { server.takeRequest() }
        server.enqueue(json(configJson, 202))

        val result = api.sendThresholds(200, 60) as ApiResult.Success

        assertEquals(4, result.value.configVersion)
        assertEquals("PENDENTE", result.value.status)
        assertNull(result.value.reason)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/devices/esp32-kelvin-01/config", request.path)
        assertEquals("abc", request.getHeader("X-CSRF-TOKEN"))
        val body = org.json.JSONObject(request.body.readUtf8())
        assertEquals(200, body.getInt("thresholdWarning"))
        assertEquals(60, body.getInt("thresholdCritical"))
    }

    @Test
    fun configurationRefusedByTheServerIsAValueNotACrash() = runBlocking {
        server.enqueue(json("{}", 400))
        server.enqueue(json("{}", 403))

        assertEquals(ApiResult.Kind.INVALID, (api.sendThresholds(900, 60) as ApiResult.Failure).kind)
        assertEquals(ApiResult.Kind.FORBIDDEN, (api.sendThresholds(200, 60) as ApiResult.Failure).kind)
    }

    @Test
    fun deviceConfigurationIsRead() = runBlocking {
        server.enqueue(json(configJson))
        val result = api.deviceConfig() as ApiResult.Success
        assertEquals(200, result.value.thresholdWarning)
        assertEquals("/api/devices/esp32-kelvin-01/config", server.takeRequest().path)
    }
}
