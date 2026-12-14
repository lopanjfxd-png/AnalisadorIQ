package com.analisadoriq

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Local CSV log. Only unique, closed candles are recorded. */
class SessionRecorder(context: Context) {
    private val appContext = context.applicationContext
    private val file = File(appContext.filesDir, "analisador_iq_sessoes.csv")
    private val exportSnapshot = File(appContext.cacheDir, "analisador_iq_sessoes_export.csv")
    private var active = false
    private val recordedCandleKeys = mutableSetOf<String>()
    private val lastRecordedTimestamp = mutableMapOf<String, Long>()
    private val lastLoggedSignalTimestamp = mutableMapOf<String, Long>()
    private val pendingVisualSignals = mutableMapOf<String, Pair<Long, String>>()
    private val recordedCandleFingerprints = linkedSetOf<String>()
    private val statePrefs by lazy { appContext.getSharedPreferences("iq_session_recorder_state", Context.MODE_PRIVATE) }
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    @Synchronized fun startSession(market: String, timeframe: String) {
        recordedCandleKeys.clear()
        lastRecordedTimestamp.clear()
        lastLoggedSignalTimestamp.clear()
        recordedCandleFingerprints.clear()
        statePrefs.getStringSet("candle_fingerprints", emptySet())?.let { recordedCandleFingerprints.addAll(it) }
        // Rehydrate deduplication keys from previous app sessions. The CSV is append-only,
        // so an app restart must not record the same market/timeframe candle again.
        if (file.exists() && file.length() > 0L) {
            file.forEachLine { line ->
                val match = Regex("""^"CANDLE";"[^"]*";"([^"]*)";"([^"]*)";"([^"]*)"""").find(line)
                if (match != null) {
                    val marketKey = match.groupValues[1]
                    val timeframeKey = match.groupValues[2]
                    val timestampKey = match.groupValues[3]
                    if (timestampKey.toLongOrNull()?.let { it > 0L } == true) {
                        recordedCandleKeys.add("${marketKey}_${timeframeKey}_${timestampKey}")
                        val contextKey = "${marketKey}_${timeframeKey}"
                        val timestamp = timestampKey.toLong()
                        lastRecordedTimestamp[contextKey] = maxOf(lastRecordedTimestamp[contextKey] ?: 0L, timestamp)
                    }
                }
            }
        }
        active = true
        if (!file.exists() || file.length() == 0L) {
            file.writeText("tipo;data_hora;mercado;periodo;timestamp;open;high;low;close;quantidade;confianca;direcao;probabilidade;padroes;observacao\n")
        }
        append(listOf("SESSAO_INICIO", dateFormat.format(Date()), market, timeframe, "", "", "", "", "", "", "", "", "", "", "Gravacao iniciada"))
    }

    @Synchronized fun logContextChange(oldMarket: String, oldTimeframe: String, newMarket: String, newTimeframe: String) {
        if (!active) return
        append(listOf("CONTEXTO_ALTERADO", dateFormat.format(Date()), newMarket, newTimeframe, "", "", "", "", "", "", "", "", "", "",
            "Contexto anterior: $oldMarket/$oldTimeframe; novo contexto: $newMarket/$newTimeframe"))
    }

    @Synchronized fun stopSession() {
        if (active) append(listOf("SESSAO_FIM", dateFormat.format(Date()), "", "", "", "", "", "", "", "", "", "", "", "", "Gravacao encerrada"))
        active = false
    }

    @Synchronized fun logDetection(market: String, timeframe: String, detection: ScreenCandleReader.Detection) {
        if (!active || detection.confidence < 75 || detection.candles.size < 2) return
        // The rightmost candle is still forming. Persist only closed candles.
        val contextKey = "${market}_${timeframe}"
        val closed = detection.candles.dropLast(1)
        closed.forEachIndexed { index, candle ->
            if (candle.timestamp <= 0L) return@forEachIndexed
            val previous = closed.getOrNull(index - 1)
            // Fingerprint independent of estimated timestamp: the screen reader anchors
            // the right edge to the phone clock, so a static chart can shift timestamps.
            val fingerprint = buildString {
                append(contextKey).append('|')
                previous?.let { append(ohlcKey(it)).append('|') }
                append(ohlcKey(candle))
            }
            val key = "${contextKey}_${candle.timestamp}"
            val lastTimestamp = lastRecordedTimestamp[contextKey] ?: 0L
            if (candle.timestamp > lastTimestamp && key !in recordedCandleKeys &&
                recordedCandleFingerprints.add(fingerprint)) {
                recordedCandleKeys.add(key)
                lastRecordedTimestamp[contextKey] = candle.timestamp
                append(listOf("CANDLE", dateFormat.format(Date()), market, timeframe, candle.timestamp.toString(),
                    candle.open.toString(), candle.high.toString(), candle.low.toString(), candle.close.toString(),
                    detection.candles.size.toString(), detection.confidence.toString(), "", "", "",
                    "Candle fechado; coordenadas relativas da tela; deduplicado por sequência OHLC"))
                val pending = pendingVisualSignals[contextKey]
                if (pending != null && candle.timestamp > pending.first) {
                    val predicted = pending.second
                    val actualUp = candle.close > candle.open
                    val result = when (predicted) {
                        "POSSÍVEL COMPRA • VISUAL" -> if (actualUp) "ACERTO_VISUAL" else "ERRO_VISUAL"
                        "POSSÍVEL VENDA • VISUAL" -> if (!actualUp) "ACERTO_VISUAL" else "ERRO_VISUAL"
                        else -> "SEM_SINAL"
                    }
                    append(listOf("RESULTADO", dateFormat.format(Date()), market, timeframe, pending.first.toString(),
                        "", "", "", "", "", "", predicted, "", result,
                        "Resultado observado no candle seguinte; comparação visual de direção, não cotação validada"))
                    pendingVisualSignals.remove(contextKey)
                }
                val pending = pendingVisualSignals[contextKey]
                if (pending != null && candle.timestamp > pending.first) {
                    val predicted = pending.second
                    val actualUp = candle.close > candle.open
                    val result = when (predicted) {
                        "POSSÍVEL COMPRA • VISUAL" -> if (actualUp) "ACERTO_VISUAL" else "ERRO_VISUAL"
                        "POSSÍVEL VENDA • VISUAL" -> if (!actualUp) "ACERTO_VISUAL" else "ERRO_VISUAL"
                        else -> "SEM_SINAL"
                    }
                    append(listOf("RESULTADO", dateFormat.format(Date()), market, timeframe, pending.first.toString(),
                        "", "", "", "", "", "", predicted, "", result,
                        "Resultado observado no candle seguinte; comparação visual de direção, não cotação validada"))
                    pendingVisualSignals.remove(contextKey)
                }
            }
        }
        statePrefs.edit().putStringSet("candle_fingerprints", recordedCandleFingerprints.toSet()).apply()
    }

    @Synchronized fun logSignal(market: String, timeframe: String, signal: LearningSignal) {
        if (!active) return
        val contextKey = "${market}_${timeframe}"
        val candleTimestamp = lastRecordedTimestamp[contextKey] ?: return
        // One forecast record per closed candle; repeated screen frames are not new samples.
        if (candleTimestamp <= (lastLoggedSignalTimestamp[contextKey] ?: 0L)) return
        lastLoggedSignalTimestamp[contextKey] = candleTimestamp
        append(listOf("PREVISAO", dateFormat.format(Date()), market, timeframe, candleTimestamp.toString(), "", "", "", "",
            signal.samples.toString(), "", signal.visualSetup, signal.probabilityPercent?.toString() ?: "",
            signal.patterns, if (signal.visualSetup == "AGUARDAR") signal.note else "${signal.note} • indicação visual não validada; associado ao candle fechado"))
        if (signal.visualSetup == "POSSÍVEL COMPRA • VISUAL" || signal.visualSetup == "POSSÍVEL VENDA • VISUAL") {
            pendingVisualSignals[contextKey] = candleTimestamp to signal.visualSetup
        }
    }
    /** Creates an immutable export copy so capture can continue during sharing. */
    @Synchronized fun exportFile(): File? {
        if (!file.exists() || file.length() == 0L) return null
        return runCatching {
            file.copyTo(exportSnapshot, overwrite = true)
            exportSnapshot
        }.getOrNull()
    }

    @Synchronized fun exportText(): String = if (file.exists()) file.readText() else ""

    private fun ohlcKey(candle: PriceCandle): String = listOf(candle.open, candle.high, candle.low, candle.close).joinToString(",") { String.format(Locale.US, "%.2f", it) }

    private fun append(values: List<String>) {
        file.appendText(values.joinToString(";") { csv(it) } + "\n")
    }

    private fun csv(value: String): String = "\"" + value.replace("\"", "\"\"").replace("\n", " ").replace("\r", " ") + "\""
}
