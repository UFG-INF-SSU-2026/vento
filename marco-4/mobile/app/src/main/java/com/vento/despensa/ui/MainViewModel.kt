package com.vento.despensa.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.vento.despensa.BuildConfig
import com.vento.despensa.Notifier
import com.vento.despensa.data.ApiClient
import com.vento.despensa.data.ApiResult
import com.vento.despensa.data.LocationReporter
import com.vento.despensa.data.LocationSample
import com.vento.despensa.data.SendThrottle
import com.vento.despensa.data.StreamEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val api = ApiClient.create(BuildConfig.API_BASE_URL)
    private val notifier = Notifier(app)
    private val throttle = SendThrottle()
    private val reporter = LocationReporter(app) { onLocation(it) }
    private var lastSample: LocationSample? = null
    private var streamJob: Job? = null
    private var configJob: Job? = null

    private val _state = MutableStateFlow(UiState(locationEnabled = reporter.hasPermission()))
    val state: StateFlow<UiState> = _state.asStateFlow()

    // ---- session ----

    fun login(username: String, password: String) {
        if (username.isBlank() || password.isEmpty()) {
            _state.update { it.copy(loginError = "Informe usuário e senha") }
            return
        }
        _state.update { it.copy(loginLoading = true, loginError = null) }
        viewModelScope.launch {
            when (val result = api.login(username.trim(), password)) {
                is ApiResult.Success -> {
                    _state.update { it.copy(loggedIn = true, loginLoading = false) }
                    startLocation() // the sensor starts with the session, not only when the screen comes back
                    refresh()
                    startStream()
                }
                is ApiResult.Failure -> _state.update { it.copy(loginLoading = false, loginError = result.message) }
            }
        }
    }

    fun logout() {
        streamJob?.cancel()
        configJob?.cancel()
        reporter.stop()
        viewModelScope.launch { api.logout() }
        throttle.reset()
        _state.value = UiState(locationEnabled = reporter.hasPermission())
    }

    fun clearMessage() = _state.update { it.copy(message = null) }

    private fun sessionExpired() {
        streamJob?.cancel()
        configJob?.cancel()
        _state.value = UiState(loginError = "Sessão expirada. Entre novamente.", locationEnabled = reporter.hasPermission())
    }

    // ---- data ----

    fun refresh() {
        _state.update { it.copy(loading = true) }
        viewModelScope.launch {
            val cells = async { api.cells() }
            val forecasts = async { api.forecasts() }
            val shopping = async { api.shoppingList() }
            val config = async { api.deviceConfig() }
            val results = listOf(cells.await(), forecasts.await(), shopping.await(), config.await())

            if (results.any { it is ApiResult.Failure && it.kind == ApiResult.Kind.UNAUTHORIZED }) return@launch sessionExpired()
            val failure = results.filterIsInstance<ApiResult.Failure>().firstOrNull()
            _state.update { s ->
                var next = s.copy(loading = false)
                (cells.await() as? ApiResult.Success)?.let { next = next.copy(cells = it.value) }
                (forecasts.await() as? ApiResult.Success)?.let { next = next.copy(forecasts = it.value) }
                (shopping.await() as? ApiResult.Success)?.let { next = next.copy(shopping = it.value, context = it.value.context) }
                (config.await() as? ApiResult.Success)?.let { next = next.copy(config = it.value) }
                if (failure != null) next.copy(connection = Connection.OFFLINE, message = failure.message) else next
            }
        }
    }

    /** Keeps the live stream open; when it drops, retries with a growing delay and reloads what was missed. */
    private fun startStream() {
        streamJob?.cancel()
        streamJob = viewModelScope.launch {
            var backoff = INITIAL_BACKOFF_MS
            while (isActive) {
                try {
                    api.events().collect { event ->
                        backoff = INITIAL_BACKOFF_MS
                        _state.update { s ->
                            when (event) {
                                StreamEvent.Opened -> s.copy(connection = Connection.CONNECTED)
                                is StreamEvent.Weight -> s.withReading(event.reading).copy(connection = Connection.CONNECTED)
                                is StreamEvent.ForecastEvent -> s.withForecast(event.forecast)
                            }
                        }
                        if (event is StreamEvent.ForecastEvent) refreshShoppingList()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // falls through to the retry below
                }
                _state.update { it.copy(connection = Connection.RECONNECTING) }
                delay(backoff)
                backoff = minOf(backoff * 2, MAX_BACKOFF_MS)
                refresh() // recovers what was missed while disconnected
            }
        }
    }

    private suspend fun refreshShoppingList() {
        (api.shoppingList() as? ApiResult.Success)?.let { r -> _state.update { it.copy(shopping = r.value, context = r.value.context) } }
    }

    // ---- device configuration ----

    /** Sends new thresholds to the ESP32 (through the backend) and follows the state until the device answers. */
    fun sendThresholds(warning: Int?, critical: Int?) {
        val problem = validateThresholds(warning, critical)
        if (problem != null || warning == null || critical == null) {
            _state.update { it.copy(message = problem) }
            return
        }
        _state.update { it.copy(configSending = true) }
        viewModelScope.launch {
            when (val result = api.sendThresholds(warning, critical)) {
                is ApiResult.Success -> {
                    _state.update { it.copy(configSending = false, config = result.value, message = "Enviado ao dispositivo. Aguardando confirmação…") }
                    watchConfig()
                }
                is ApiResult.Failure -> {
                    _state.update { it.copy(configSending = false, message = "Não foi possível enviar: ${result.message}") }
                    if (result.kind == ApiResult.Kind.UNAUTHORIZED) sessionExpired()
                }
            }
        }
    }

    /** Asks for the state every few seconds until the device confirms or refuses (or about 2 minutes pass). */
    private fun watchConfig() {
        configJob?.cancel()
        configJob = viewModelScope.launch {
            repeat(CONFIG_POLLS) {
                delay(CONFIG_POLL_MS)
                when (val result = api.deviceConfig()) {
                    is ApiResult.Success -> {
                        _state.update { it.copy(config = result.value) }
                        if (result.value.status != "PENDENTE") {
                            _state.update { it.copy(message = configStatusLabel(result.value)) }
                            return@launch
                        }
                    }
                    is ApiResult.Failure -> if (result.kind == ApiResult.Kind.UNAUTHORIZED) return@launch sessionExpired()
                }
            }
        }
    }

    // ---- sensor and context ----

    fun startLocation() {
        _state.update { it.copy(locationEnabled = reporter.hasPermission()) }
        if (_state.value.loggedIn) reporter.start()
    }

    fun stopLocation() = reporter.stop()

    private fun onLocation(sample: LocationSample) {
        lastSample = sample
        if (!_state.value.loggedIn) return
        if (!throttle.tryAcquire(System.currentTimeMillis())) return
        send(sample)
    }

    /** Sends the last known position now, ignoring the interval (the "enviar agora" button). */
    fun sendNow() {
        val sample = lastSample
        if (sample == null) {
            _state.update { it.copy(message = "Ainda sem localização. Verifique a permissão e o GPS.") }
            return
        }
        // a fresh timestamp: the stored one may be older than the validity of a sample
        send(sample.copy(sampledAt = java.time.Instant.now()))
    }

    private fun send(sample: LocationSample) {
        viewModelScope.launch {
            when (val result = api.sendContext(sample)) {
                is ApiResult.Success -> {
                    val r = result.value
                    _state.update { it.copy(context = r.context, shopping = r.shoppingList, message = contextMessage(r.context, r.ignoredReason)) }
                    if (r.changed && r.shoppingList.shouldNotify) {
                        val first = r.shoppingList.items.firstOrNull()
                        notifier.showShoppingAlert(r.shoppingList.items.size, first?.let { cellName(it.entityId) })
                    }
                }
                is ApiResult.Failure -> {
                    throttle.reset() // the next sample is sent at once
                    if (result.kind == ApiResult.Kind.UNAUTHORIZED) sessionExpired()
                    else _state.update { it.copy(message = "Não foi possível enviar a localização: ${result.message}") }
                }
            }
        }
    }

    override fun onCleared() {
        reporter.stop()
    }

    private companion object {
        const val INITIAL_BACKOFF_MS = 2_000L
        const val MAX_BACKOFF_MS = 15_000L
        const val CONFIG_POLL_MS = 3_000L
        const val CONFIG_POLLS = 40
    }
}
