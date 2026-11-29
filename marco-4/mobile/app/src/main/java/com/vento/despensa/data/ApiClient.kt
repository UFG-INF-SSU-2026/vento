package com.vento.despensa.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener
import okhttp3.sse.EventSources
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

sealed interface ApiResult<out T> {
    data class Success<T>(val value: T) : ApiResult<T>
    data class Failure(val kind: Kind, val message: String) : ApiResult<Nothing>

    enum class Kind { NETWORK, UNAUTHORIZED, FORBIDDEN, INVALID, LOCKED, SERVER }
}

/** Keeps the session cookie in memory only (nothing is written to disk). */
class MemoryCookieJar : CookieJar {
    private val cookies = ConcurrentHashMap<String, Cookie>()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        cookies.forEach { if (it.expiresAt < System.currentTimeMillis()) this.cookies.remove(it.name) else this.cookies[it.name] = it }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> =
        cookies.values.filter { it.expiresAt >= System.currentTimeMillis() && it.matches(url) }

    fun clear() = cookies.clear()
}

/**
 * Client of the backend API. The session is a cookie; every POST also carries the CSRF token, which is
 * renewed when the user logs in. Every call returns an [ApiResult]: network failures and HTTP errors
 * are values, never exceptions, so the screens can show them.
 */
class ApiClient(private val baseUrl: String, private val http: OkHttpClient) {

    private var csrfHeader: String? = null
    private var csrfToken: String? = null

    suspend fun login(username: String, password: String): ApiResult<Unit> {
        val csrf = refreshCsrf()
        if (csrf is ApiResult.Failure) return csrf
        val body = FormBody.Builder().add("username", username).add("password", password).build()
        val result = execute(post("/api/login", body)) { }
        return when {
            result is ApiResult.Failure && result.kind == ApiResult.Kind.UNAUTHORIZED ->
                ApiResult.Failure(ApiResult.Kind.UNAUTHORIZED, "Usuário ou senha inválidos")
            result is ApiResult.Success -> refreshCsrf() // the token changes with the new session
            else -> result
        }
    }

    suspend fun logout(): ApiResult<Unit> = execute(post("/api/logout", FormBody.Builder().build())) { }

    suspend fun cells() = execute(get("/api/cells")) { parseArray(it, ::parseCell) }

    suspend fun forecasts() = execute(get("/api/forecasts")) { parseArray(it, ::parseForecast) }

    suspend fun shoppingList() = execute(get("/api/shopping-list")) { parseShoppingList(JSONObject(it)) }

    suspend fun sendContext(sample: LocationSample): ApiResult<ContextResult> {
        val body = sample.toJson().toRequestBody("application/json".toMediaType())
        return execute(post("/api/context", body)) { parseContextResult(JSONObject(it)) }
    }

    suspend fun deviceConfig(deviceId: String = DEVICE_ID) =
        execute(get("/api/devices/$deviceId/config")) { parseDeviceConfig(JSONObject(it)) }

    /** Asks the backend to send new thresholds to the device. The answer is 202: accepted, not yet applied. */
    suspend fun sendThresholds(warning: Int, critical: Int, deviceId: String = DEVICE_ID): ApiResult<DeviceConfig> {
        val json = JSONObject().put("thresholdWarning", warning).put("thresholdCritical", critical)
        val body = json.toString().toRequestBody("application/json".toMediaType())
        return execute(post("/api/devices/$deviceId/config", body)) { parseDeviceConfig(JSONObject(it)) }
    }

    /** Live events ("weight" and "forecast"). The flow ends with an error when the connection drops. */
    fun events(): Flow<StreamEvent> = callbackFlow {
        val streamClient = http.newBuilder().readTimeout(0, TimeUnit.MILLISECONDS).build()
        val request = Request.Builder().url("$baseUrl/api/stream").header("Accept", "text/event-stream").build()
        val source = EventSources.createFactory(streamClient).newEventSource(request, object : EventSourceListener() {
            override fun onOpen(eventSource: EventSource, response: Response) {
                trySend(StreamEvent.Opened)
            }

            override fun onEvent(eventSource: EventSource, id: String?, type: String?, data: String) {
                try {
                    when (type) {
                        "weight" -> trySend(StreamEvent.Weight(parseCell(JSONObject(data))))
                        "forecast" -> trySend(StreamEvent.ForecastEvent(parseForecast(JSONObject(data))))
                    }
                } catch (_: JSONException) {
                    // an event outside the contract is skipped, the stream stays open
                }
            }

            override fun onFailure(eventSource: EventSource, t: Throwable?, response: Response?) {
                close(t ?: IOException("stream closed (HTTP ${response?.code})"))
            }

            override fun onClosed(eventSource: EventSource) {
                close(IOException("stream closed by the server"))
            }
        })
        awaitClose { source.cancel() }
    }

    private fun get(path: String) = Request.Builder().url("$baseUrl$path").get().build()

    private fun post(path: String, body: okhttp3.RequestBody): Request {
        val builder = Request.Builder().url("$baseUrl$path").post(body)
        val header = csrfHeader
        val token = csrfToken
        if (header != null && token != null) builder.header(header, token)
        return builder.build()
    }

    private suspend fun refreshCsrf(): ApiResult<Unit> = execute(get("/api/csrf")) {
        val json = JSONObject(it)
        csrfHeader = json.getString("headerName")
        csrfToken = json.getString("token")
    }

    private suspend fun <T> execute(request: Request, parse: (String) -> T): ApiResult<T> =
        withContext(Dispatchers.IO) {
            try {
                http.newCall(request).execute().use { response ->
                    val text = response.body?.string().orEmpty()
                    when {
                        response.isSuccessful -> try {
                            ApiResult.Success(parse(text))
                        } catch (e: JSONException) {
                            ApiResult.Failure(ApiResult.Kind.SERVER, "Resposta inválida do servidor")
                        }
                        response.code == 401 -> ApiResult.Failure(ApiResult.Kind.UNAUTHORIZED, "Sessão inválida ou expirada")
                        response.code == 403 -> ApiResult.Failure(ApiResult.Kind.FORBIDDEN, "Operação não permitida para este usuário")
                        response.code == 400 -> ApiResult.Failure(ApiResult.Kind.INVALID, "Dados rejeitados pelo servidor")
                        response.code == 429 -> ApiResult.Failure(ApiResult.Kind.LOCKED, "Muitas tentativas. Tente novamente mais tarde")
                        else -> ApiResult.Failure(ApiResult.Kind.SERVER, "Erro do servidor (${response.code})")
                    }
                }
            } catch (e: IOException) {
                // includes TLS failures: a certificate the CA did not sign is refused here
                ApiResult.Failure(ApiResult.Kind.NETWORK, "Sem conexão com o servidor")
            }
        }

    companion object {
        fun create(baseUrl: String): ApiClient {
            val client = OkHttpClient.Builder()
                .cookieJar(MemoryCookieJar())
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .build()
            return ApiClient(baseUrl, client)
        }
    }
}
