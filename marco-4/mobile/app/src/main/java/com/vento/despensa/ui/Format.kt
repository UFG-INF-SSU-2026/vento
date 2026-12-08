package com.vento.despensa.ui

import com.vento.despensa.data.DeviceConfig
import com.vento.despensa.data.Forecast
import com.vento.despensa.data.ShoppingItem

fun contextLabel(context: String): String = when (context) {
    "EM_CASA" -> "Em casa"
    "NO_MERCADO" -> "No mercado"
    "EM_TRANSITO" -> "Em trânsito"
    else -> "Desconhecido"
}

fun stateLabel(state: String): String = when (state) {
    "NORMAL" -> "Normal"
    "ATENCAO" -> "Atenção"
    "CRITICO" -> "Crítico"
    "INVALIDO" -> "Leitura inválida"
    else -> state
}

/** "pote-cafe-01" -> "Pote cafe 01" */
fun cellName(entityId: String): String = entityId.replace('-', ' ').replaceFirstChar { it.uppercase() }

fun forecastText(forecast: Forecast?): String {
    if (forecast == null) return "Previsão ainda indisponível"
    if (forecast.stale) return "Dados desatualizados: o sensor pode estar offline"
    val days = forecast.daysRemaining ?: return "Sem previsão: ainda não há consumo suficiente"
    val whole = days.toInt()
    return when {
        days < 1 -> "Acaba em menos de 1 dia"
        whole == 1 -> "Acaba em ~1 dia (${forecast.predictedEndDate})"
        else -> "Acaba em ~$whole dias (${forecast.predictedEndDate})"
    }
}

fun shoppingItemText(item: ShoppingItem): String {
    val grams = item.currentGrams?.let { "$it g" } ?: "sem leitura"
    return "${cellName(item.entityId)} · $grams · ${stateLabel(item.state)}" + if (item.stale) " · desatualizado" else ""
}

/** The result of sending the location, as a short message for the user. */
fun contextMessage(context: String, ignoredReason: String?): String = when (ignoredReason) {
    null -> "Contexto: ${contextLabel(context)}"
    "STALE_SAMPLE" -> "Localização antiga ignorada pelo servidor"
    "LOW_ACCURACY" -> "Localização imprecisa, contexto mantido"
    "OUT_OF_ORDER" -> "Localização atrasada ignorada, contexto mantido"
    else -> "Amostra ignorada ($ignoredReason)"
}

// Ranges accepted by the device (docs/contract.md); the backend and the firmware validate them again.
const val MIN_CRITICAL = 20
const val MAX_WARNING = 460
const val HYSTERESIS_MARGIN = 20

/** @return what is wrong with the thresholds, or null when they can be sent */
fun validateThresholds(warning: Int?, critical: Int?): String? = when {
    warning == null || critical == null -> "Informe os dois limites, em gramas"
    critical < MIN_CRITICAL -> "O limite crítico deve ser de pelo menos $MIN_CRITICAL g"
    warning > MAX_WARNING -> "O limite de atenção deve ser de no máximo $MAX_WARNING g"
    warning - HYSTERESIS_MARGIN < critical -> "O limite de atenção deve ser pelo menos $HYSTERESIS_MARGIN g maior que o crítico"
    else -> null
}

/** Where the configuration is: sent and waiting, confirmed by the ESP32, or refused by it. */
fun configStatusLabel(config: DeviceConfig?): String {
    if (config == null) return "Configuração ainda não carregada"
    return when (config.status) {
        "PADRAO" -> "Valores padrão do dispositivo"
        "PENDENTE" -> "Versão ${config.configVersion} enviada. Aguardando o dispositivo confirmar…"
        "APLICADA" -> "Versão ${config.configVersion} aplicada pelo dispositivo"
        "REJEITADA" -> "Versão ${config.configVersion} recusada pelo dispositivo: " + when (config.reason) {
            "FORA_DA_FAIXA" -> "valores fora da faixa"
            "VERSAO_ANTIGA" -> "o dispositivo já tem uma versão mais nova"
            else -> "motivo desconhecido"
        }
        else -> config.status
    }
}
