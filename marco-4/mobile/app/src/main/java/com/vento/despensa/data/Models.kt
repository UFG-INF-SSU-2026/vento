package com.vento.despensa.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

/** Latest reading of a load cell (event "weight" of the stream and GET /api/cells). */
data class CellReading(
    val entityId: String,
    val at: String,
    val lastValue: Int?,
    val avgValue: Double?,
    val state: String,
)

/** Forecast produced by the backend (event "forecast" of the stream and GET /api/forecasts). */
data class Forecast(
    val entityId: String,
    val currentGrams: Int?,
    val avgDailyConsumptionGrams: Double?,
    val daysRemaining: Double?,
    val predictedEndDate: String?,
    val state: String,
    val priority: String?,
    val stale: Boolean,
)

/** Item of the shopping list: only items in ATENCAO or CRITICO are listed, and only at the market. */
data class ShoppingItem(
    val entityId: String,
    val state: String,
    val currentGrams: Int?,
    val daysRemaining: Double?,
    val stale: Boolean,
)

data class ShoppingList(val context: String, val atMarket: Boolean, val shouldNotify: Boolean, val items: List<ShoppingItem>)

/** Answer of POST /api/context. [ignoredReason] is not null when the backend did not count the sample. */
data class ContextResult(
    val context: String,
    val changed: Boolean,
    val ignoredReason: String?,
    val shoppingList: ShoppingList,
)

/** One location reading of the phone. */
data class LocationSample(val lat: Double, val lon: Double, val accuracyMeters: Double, val sampledAt: Instant) {
    fun toJson(): String = JSONObject()
        .put("lat", lat).put("lon", lon).put("accuracy", accuracyMeters)
        .put("timestamp", sampledAt.toString())
        .toString()
}

sealed interface StreamEvent {
    /** The stream is open (the server may have nothing to send yet). */
    data object Opened : StreamEvent
    data class Weight(val reading: CellReading) : StreamEvent
    data class ForecastEvent(val forecast: Forecast) : StreamEvent
}

/** The device's configuration and whether it already confirmed it (GET/POST /api/devices/{id}/config). */
data class DeviceConfig(
    val deviceId: String,
    val configVersion: Int,
    val thresholdWarning: Int,
    val thresholdCritical: Int,
    val windowMs: Int,
    /** PADRAO (never configured), PENDENTE, APLICADA or REJEITADA */
    val status: String,
    val reason: String?,
)

/** The only device of the project; the API takes its id in the path. */
const val DEVICE_ID = "esp32-kelvin-01"

// ---- JSON parsing (org.json) ----

private fun JSONObject.intOrNull(key: String): Int? = if (isNull(key)) null else getInt(key)
private fun JSONObject.doubleOrNull(key: String): Double? = if (isNull(key)) null else getDouble(key)
private fun JSONObject.stringOrNull(key: String): String? = if (isNull(key)) null else getString(key)

fun parseCell(o: JSONObject) = CellReading(
    entityId = o.getString("entityId"), at = o.getString("at"), lastValue = o.intOrNull("lastValue"),
    avgValue = o.doubleOrNull("avgValue"), state = o.getString("state"),
)

fun parseForecast(o: JSONObject) = Forecast(
    entityId = o.getString("entityId"), currentGrams = o.intOrNull("currentGrams"),
    avgDailyConsumptionGrams = o.doubleOrNull("avgDailyConsumptionGrams"),
    daysRemaining = o.doubleOrNull("daysRemaining"), predictedEndDate = o.stringOrNull("predictedEndDate"),
    state = o.getString("state"), priority = o.stringOrNull("priority"), stale = o.getBoolean("stale"),
)

/** Reads the fields shared by GET /api/shopping-list and POST /api/context: context, atMarket, shouldNotify, shoppingList. */
fun parseShoppingList(o: JSONObject): ShoppingList {
    val items = o.getJSONArray("shoppingList")
    return ShoppingList(
        context = o.getString("context"), atMarket = o.getBoolean("atMarket"),
        shouldNotify = o.getBoolean("shouldNotify"),
        items = (0 until items.length()).map {
            val i = items.getJSONObject(it)
            ShoppingItem(i.getString("entityId"), i.getString("state"), i.intOrNull("currentGrams"),
                i.doubleOrNull("daysRemaining"), i.getBoolean("stale"))
        },
    )
}

fun parseContextResult(o: JSONObject) = ContextResult(
    context = o.getString("context"), changed = o.getBoolean("changed"),
    ignoredReason = o.stringOrNull("ignoredReason"), shoppingList = parseShoppingList(o),
)

fun parseDeviceConfig(o: JSONObject) = DeviceConfig(
    deviceId = o.getString("deviceId"), configVersion = o.getInt("configVersion"),
    thresholdWarning = o.getInt("thresholdWarning"), thresholdCritical = o.getInt("thresholdCritical"),
    windowMs = o.getInt("windowMs"), status = o.getString("status"), reason = o.stringOrNull("reason"),
)

fun <T> parseArray(text: String, item: (JSONObject) -> T): List<T> {
    val array = JSONArray(text)
    return (0 until array.length()).map { item(array.getJSONObject(it)) }
}
