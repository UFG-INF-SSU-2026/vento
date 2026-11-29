package com.vento.despensa.ui

import com.vento.despensa.data.CellReading
import com.vento.despensa.data.DeviceConfig
import com.vento.despensa.data.Forecast
import com.vento.despensa.data.ShoppingList

enum class Connection { CONNECTED, RECONNECTING, OFFLINE }

data class UiState(
    val loggedIn: Boolean = false,
    val loginLoading: Boolean = false,
    val loginError: String? = null,
    val loading: Boolean = false,
    val cells: List<CellReading> = emptyList(),
    val forecasts: List<Forecast> = emptyList(),
    val shopping: ShoppingList? = null,
    val config: DeviceConfig? = null,
    val configSending: Boolean = false,
    val context: String = "DESCONHECIDO",
    val connection: Connection = Connection.OFFLINE,
    val locationEnabled: Boolean = false,
    val message: String? = null,
)

fun UiState.withReading(reading: CellReading): UiState =
    copy(cells = (cells.filter { it.entityId != reading.entityId } + reading).sortedBy { it.entityId })

fun UiState.withForecast(forecast: Forecast): UiState =
    copy(forecasts = (forecasts.filter { it.entityId != forecast.entityId } + forecast).sortedBy { it.entityId })
