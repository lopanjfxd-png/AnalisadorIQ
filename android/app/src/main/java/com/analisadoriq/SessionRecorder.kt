package com.analisadoriq

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Local-only CSV session log. The user explicitly starts and shares each session. */
class SessionRecorder(context: Context) {
    private val file = File(context.filesDir, "analisador_iq_sessoes.csv")
    private var active = false
    private var lastCandleKey = ""
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    @Synchronized fun startSession(market: String, timeframe: String) {
        active = true
        if (!file.exists() || file.length() == 0L) {
            file.writeText("tipo;data_hora;mercado;periodo;timestamp;open;high;low;close;quantidade;confianca;direcao;probabilidade;padroes;observacao\n")
        }
        append(listOf("SESSAO_INICIO", dateFormat.format(Date()), market, timeframe, "", "", "", "", "", "", "", "", "", "", "Gravacao iniciada"))
    }

    @Synchronized fun stopSession() {
        if (active) append(listOf("SESSAO_FIM", dateFormat.format(Date()), "", "", "", "", "", "", "", "", "", "", "", "", "Gravacao encerrada"))
        active = false
    }

    @Synchronized fun logDetection(market: String, timeframe: String, detection: ScreenCandleReader.Detection) {
        if (!active) return
        detection.candles.forEach { candle ->
            val key = market + "_" + timeframe + "_" + candle.timestamp
            if (key != lastCandleKey) {
                append(listOf("CANDLE", dateFormat.format(Date()), market, timeframe, candle.timestamp.toString(),
                    candle.open.toString(), candle.high.toString(), candle.low.toString(), candle.close.toString(),
                    detection.candles.size.toString(), detection.confidence.toString(), "", "", "", detection.message))
                lastCandleKey = key
            }
        }
    }

    @Synchronized fun logSignal(market: String, timeframe: String, signal: LearningSignal) {
        if (!active) return
        append(listOf("PREVISAO", dateFormat.format(Date()), market, timeframe, "", "", "", "", "",
            signal.samples.toString(), "", signal.direction, signal.probabilityPercent?.toString() ?: "",
            signal.patterns, signal.note))
    }

    @Synchronized fun exportFile(): File? = if (file.exists() && file.length() > 0L) file else null

    @Synchronized fun exportText(): String = if (file.exists()) file.readText() else ""

    private fun append(values: List<String>) {
        file.appendText(values.joinToString(";") { csv(it) } + "\n")
    }

    private fun csv(value: String): String = "\"" + value.replace("\"", "\"\"").replace("\n", " ").replace("\r", " ") + "\""
}
