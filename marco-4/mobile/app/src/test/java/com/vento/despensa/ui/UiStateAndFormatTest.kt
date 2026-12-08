package com.vento.despensa.ui

import com.vento.despensa.data.CellReading
import com.vento.despensa.data.Forecast
import com.vento.despensa.data.ShoppingItem
import org.junit.Assert.assertEquals
import org.junit.Test

class UiStateAndFormatTest {

    private fun reading(id: String, grams: Int?) = CellReading(id, "2026-11-26T15:00:00Z", grams, grams?.toDouble(), "NORMAL")

    private fun forecast(days: Double?, stale: Boolean = false, date: String? = "2026-11-29") =
        Forecast("pote-cafe-01", 100, 10.0, days, date, "NORMAL", if (days == null) null else "NORMAL", stale)

    @Test
    fun newReadingReplacesTheOldOneOfTheSameCellAndKeepsOrder() {
        val state = UiState()
            .withReading(reading("pote-cafe-02", 200))
            .withReading(reading("pote-cafe-01", 300))
            .withReading(reading("pote-cafe-02", 150))

        assertEquals(listOf("pote-cafe-01", "pote-cafe-02"), state.cells.map { it.entityId })
        assertEquals(150, state.cells[1].lastValue)
    }

    @Test
    fun forecastTextCoversEveryCase() {
        assertEquals("Previsão ainda indisponível", forecastText(null))
        assertEquals("Dados desatualizados: o sensor pode estar offline", forecastText(forecast(3.0, stale = true)))
        assertEquals("Sem previsão: ainda não há consumo suficiente", forecastText(forecast(null)))
        assertEquals("Acaba em menos de 1 dia", forecastText(forecast(0.6)))
        assertEquals("Acaba em ~1 dia (2026-11-29)", forecastText(forecast(1.4)))
        assertEquals("Acaba em ~5 dias (2026-11-29)", forecastText(forecast(5.2)))
    }

    @Test
    fun labelsAreInPortuguese() {
        assertEquals("No mercado", contextLabel("NO_MERCADO"))
        assertEquals("Desconhecido", contextLabel("QUALQUER"))
        assertEquals("Crítico", stateLabel("CRITICO"))
        assertEquals("Pote cafe 01", cellName("pote-cafe-01"))
    }

    @Test
    fun shoppingItemShowsWeightPriorityAndStaleness() {
        val item = ShoppingItem("pote-cafe-01", "CRITICO", 30, null, false)
        assertEquals("Pote cafe 01 · 30 g · Crítico", shoppingItemText(item))
        assertEquals("Pote cafe 01 · sem leitura · Atenção · desatualizado",
            shoppingItemText(ShoppingItem("pote-cafe-01", "ATENCAO", null, null, true)))
    }

    @Test
    fun contextMessageExplainsWhySampleWasIgnored() {
        assertEquals("Contexto: Em casa", contextMessage("EM_CASA", null))
        assertEquals("Localização antiga ignorada pelo servidor", contextMessage("EM_CASA", "STALE_SAMPLE"))
        assertEquals("Localização imprecisa, contexto mantido", contextMessage("EM_CASA", "LOW_ACCURACY"))
        assertEquals("Localização atrasada ignorada, contexto mantido", contextMessage("NO_MERCADO", "OUT_OF_ORDER"))
    }
}

class ConfigFormatTest {

    private fun config(status: String, reason: String? = null) =
        com.vento.despensa.data.DeviceConfig("esp32-kelvin-01", 3, 200, 60, 30000, status, reason)

    @Test
    fun thresholdsAreValidatedLikeTheDevice() {
        assertEquals(null, validateThresholds(150, 50))
        assertEquals(null, validateThresholds(40, 20))
        assertEquals(null, validateThresholds(460, 50))
        assertEquals("Informe os dois limites, em gramas", validateThresholds(null, 50))
        assertEquals("Informe os dois limites, em gramas", validateThresholds(150, null))
        assertEquals("O limite crítico deve ser de pelo menos 20 g", validateThresholds(150, 19))
        assertEquals("O limite de atenção deve ser de no máximo 460 g", validateThresholds(461, 50))
        assertEquals("O limite de atenção deve ser pelo menos 20 g maior que o crítico", validateThresholds(69, 50))
    }

    @Test
    fun statusLabelsTellWhereTheConfigurationIs() {
        assertEquals("Configuração ainda não carregada", configStatusLabel(null))
        assertEquals("Valores padrão do dispositivo", configStatusLabel(config("PADRAO")))
        assertEquals("Versão 3 enviada. Aguardando o dispositivo confirmar…", configStatusLabel(config("PENDENTE")))
        assertEquals("Versão 3 aplicada pelo dispositivo", configStatusLabel(config("APLICADA")))
        assertEquals("Versão 3 recusada pelo dispositivo: valores fora da faixa", configStatusLabel(config("REJEITADA", "FORA_DA_FAIXA")))
        assertEquals("Versão 3 recusada pelo dispositivo: o dispositivo já tem uma versão mais nova",
            configStatusLabel(config("REJEITADA", "VERSAO_ANTIGA")))
    }
}
