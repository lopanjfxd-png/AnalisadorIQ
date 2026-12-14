package com.analisadoriq

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * Local online learner. One model is persisted for each market/timeframe pair.
 * It must receive one OHLC candle exactly once, after that candle has closed.
 */
data class PriceCandle(val open: Double, val high: Double, val low: Double, val close: Double, val timestamp: Long)

data class LearningSignal(
    val direction: String,
    val probabilityPercent: Int?,
    val samples: Int,
    val fibLevel: String,
    val note: String,
    val patterns: String = "Nenhum padrão confirmado",
    val visualSetup: String = "AGUARDAR"
)

class LocalLearningEngine(context: Context, private val market: String, private val timeframe: String) {
    private val prefs = context.getSharedPreferences("iq_learning_models", Context.MODE_PRIVATE)
    private val key = "model_${market}_${timeframe}"
    private val featureCount = 7
    private val weights = DoubleArray(featureCount + 1)
    private var lastTimestamp = 0L
    private var samples = 0
    private var correct = 0
    private var pendingFeatures: DoubleArray? = null
    private var pendingProbability = 0.5
    private var pendingPatternNames = mutableListOf<String>()
    private val patternStats = linkedMapOf<String, Pair<Int, Int>>() // name -> (correct,total)
    private val history = mutableListOf<PriceCandle>()

    init { load() }

    @Synchronized fun hasHistory(): Boolean = history.isNotEmpty()
    @Synchronized fun lastProcessedTimestamp(): Long = lastTimestamp

    @Synchronized
    fun onClosedCandle(candle: PriceCandle): LearningSignal {
        if (candle.timestamp <= lastTimestamp) {
            return LearningSignal("AGUARDAR", null, samples, "—", "Candle já processado; aguardando novo fechamento")
        }
        require(
            candle.open.isFinite() && candle.high.isFinite() &&
            candle.low.isFinite() && candle.close.isFinite() &&
            candle.high >= max(candle.open, candle.close) &&
            candle.low <= min(candle.open, candle.close) &&
            candle.high >= candle.low
        ) { "OHLC inválido" }

        // Screen timestamps are estimated from the phone clock. If the chart is
        // static, that clock can advance while the visible candle does not.
        // Reject an identical last OHLC to avoid training the same visual candle
        // again under a newly estimated timestamp. Favor AGUARDAR over bad data.
        val previous = history.lastOrNull()
        if (previous != null &&
            kotlin.math.abs(previous.open - candle.open) < 0.01 &&
            kotlin.math.abs(previous.high - candle.high) < 0.01 &&
            kotlin.math.abs(previous.low - candle.low) < 0.01 &&
            kotlin.math.abs(previous.close - candle.close) < 0.01
        ) {
            return LearningSignal("AGUARDAR", null, samples, "—", "Mesmo candle visual; aguardando mudança real no gráfico")
        }

        // The current reader reconstructs OHLC from screen pixels, not broker quote prices.
        // Keep visual pattern inspection available, but do not train or issue CALL/PUT from
        // pixel coordinates. Re-enable learning only after a verified quote-price source exists.
        if (!PRICE_SOURCE_VALIDATED) {
            history.add(candle)
            lastTimestamp = candle.timestamp
            if (history.size > 250) history.removeAt(0)
            save()
            val visualPatterns = CandlestickPatternAnalyzer.detect(history)
            val visualSetup = evaluateVisualConfluence(history, visualPatterns)
            return LearningSignal(
                "AGUARDAR", null, samples, nearestFib(history),
                "Cenário visual experimental; sinais operacionais bloqueados até validar cotações reais.",
                patternSummary(visualPatterns),
                visualSetup
            )
        }

        // The newly closed candle resolves the previous candle's forecast.
        pendingFeatures?.let { features ->
            val actualUp = if (candle.close > candle.open) 1.0 else 0.0
            val predictedUp = sigmoid(dot(weights, features))
            if ((predictedUp >= 0.5) == (actualUp >= 0.5)) correct++
            train(features, actualUp)
            pendingPatternNames.forEach { name ->
                val old = patternStats[name] ?: (0 to 0)
                patternStats[name] = ((old.first + if ((predictedUp >= 0.5) == (actualUp >= 0.5)) 1 else 0) to (old.second + 1))
            }
            samples++
            pendingFeatures = null
            pendingPatternNames.clear()
        }

        history.add(candle)
        lastTimestamp = candle.timestamp
        if (history.size > 250) history.removeAt(0)
        save()
        if (history.size < 35) {
            return LearningSignal("AGUARDAR", null, samples, "—", "Coletando candles fechados: ${history.size}/35")
        }

        val detectedPatterns = CandlestickPatternAnalyzer.detect(history)
        val featureSet = features(history)
        val pUp = sigmoid(dot(weights, featureSet))
        pendingFeatures = featureSet
        pendingProbability = pUp
        pendingPatternNames = detectedPatterns.map { it.name }.toMutableList()
        save()

        // Do not present an unvalidated model as an 80% probability.
        if (samples < MIN_TRAINING_SAMPLES) {
            return LearningSignal("AGUARDAR", null, samples, nearestFib(history), "Aprendizado inicial: ${samples}/$MIN_TRAINING_SAMPLES resultados", patternSummary(detectedPatterns))
        }

        val reliability = if (samples > 0) correct.toDouble() / samples else 0.0
        val confidence = max(pUp, 1.0 - pUp)
        if (confidence < 0.80 || reliability < 0.55) {
            return LearningSignal("AGUARDAR", (confidence * 100).toInt(), samples, nearestFib(history), "Confiança ou desempenho histórico insuficiente", patternSummary(detectedPatterns))
        }
        val direction = if (pUp >= 0.5) "CALL" else "PUT"
        val estimated = (confidence * 100).toInt()
        return LearningSignal(direction, estimated, samples, nearestFib(history), "Estimativa do modelo; desempenho histórico ${(reliability * 100).toInt()}%", patternSummary(detectedPatterns))
    }

    private fun features(c: List<PriceCandle>): DoubleArray {
        val closes = c.map { it.close }
        val ema12 = ema(closes, 12)
        val ema26 = ema(closes, 26)
        val macd = ema12.last() - ema26.last()
        val ema12Series = ema(closes, 12)
        val ema26Series = ema(closes, 26)
        val macdSignal = ema(ema12Series.indices.map { ema12Series[it] - ema26Series[it] }, 9).last()
        val rsi = rsi(closes, 14)
        val atr = atr(c, 14).coerceAtLeast(1e-9)
        val last = c.last()
        val swing = c.takeLast(50)
        val high = swing.maxOf { it.high }
        val low = swing.minOf { it.low }
        val range = (high - low).coerceAtLeast(1e-9)
        val fibs = doubleArrayOf(0.236, 0.382, 0.5, 0.618, 0.786)
        val nearestDistance = fibs.minOf { ratio ->
            val level = high - range * ratio
            kotlin.math.abs(last.close - level) / atr
        }
        val body = (last.close - last.open) / atr
        val trend = (ema12.last() - ema26.last()) / atr
        val volatility = atr / last.close.coerceAtLeast(1e-9)
        return doubleArrayOf(
            1.0,
            ((rsi - 50.0) / 50.0).coerceIn(-1.0, 1.0),
            trend.coerceIn(-3.0, 3.0) / 3.0,
            (macd / atr).coerceIn(-3.0, 3.0) / 3.0,
            ((macd - macdSignal) / atr).coerceIn(-3.0, 3.0) / 3.0,
            body.coerceIn(-3.0, 3.0) / 3.0,
            (nearestDistance / 3.0).coerceIn(0.0, 1.0),
            (volatility * 1000.0).coerceIn(0.0, 1.0)
        )
    }

    /**
     * Experimental confluence on screen-relative candle geometry only.
     * It is deliberately NOT a probability and never unlocks CALL/PUT.
     */
    private fun evaluateVisualConfluence(candles: List<PriceCandle>, patterns: List<CandlePattern>): String {
        if (candles.size < 35) return "AGUARDAR"
        val closes = candles.map { it.close }
        val ema9 = ema(closes, 9).last()
        val ema21 = ema(closes, 21).last()
        val ema50 = ema(closes, 50).last()
        val rsiValue = rsi(closes, 14)
        val atrValue = atr(candles, 14).coerceAtLeast(1e-9)
        val last = candles.last()
        val recent = candles.takeLast(8)
        val prior = candles.dropLast(8).takeLast(8)
        if (prior.size < 8) return "AGUARDAR"

        var bullish = 0
        var bearish = 0
        // Trend alignment.
        if (ema9 > ema21 && ema21 > ema50) bullish += 2
        if (ema9 < ema21 && ema21 < ema50) bearish += 2
        // Momentum: avoid extreme overbought/oversold readings as standalone entries.
        if (rsiValue in 52.0..68.0) bullish++
        if (rsiValue in 32.0..48.0) bearish++
        // Recent swing structure, using relative screen-space highs/lows.
        val recentHigh = recent.maxOf { it.high }
        val recentLow = recent.minOf { it.low }
        val priorHigh = prior.maxOf { it.high }
        val priorLow = prior.minOf { it.low }
        if (recentHigh > priorHigh && recentLow > priorLow) bullish += 2
        if (recentHigh < priorHigh && recentLow < priorLow) bearish += 2
        // Pattern confirmation is weighted below trend and structure.
        val bullPatterns = patterns.filter { it.direction > 0 && it.name !in setOf("Flâmula de alta em formação", "Bandeira de alta em formação") }
        val bearPatterns = patterns.filter { it.direction < 0 && it.name !in setOf("Flâmula de baixa em formação", "Bandeira de baixa em formação") }
        if (bullPatterns.any { it.strength >= 65 }) bullish++
        if (bearPatterns.any { it.strength >= 65 }) bearish++
        // Volatility sanity: suppress dead-flat and extreme expansion conditions.
        val normalizedRange = (last.high - last.low) / atrValue
        if (normalizedRange in 0.5..2.2) {
            // Apply the volatility bonus from the original score snapshot so
            // the result cannot depend on which direction is evaluated first.
            when {
                bullish > bearish -> bullish++
                bearish > bullish -> bearish++
            }
        }
        return when {
            bullish >= 5 && bullish - bearish >= 3 -> "POSSÍVEL COMPRA • VISUAL"
            bearish >= 5 && bearish - bullish >= 3 -> "POSSÍVEL VENDA • VISUAL"
            else -> "AGUARDAR"
        }
    }

    private fun patternSummary(patterns: List<CandlePattern>): String {
        if (patterns.isEmpty()) return "Nenhum padrão reconhecido"
        return patterns.take(3).joinToString(" • ") { p ->
            val stats = patternStats[p.name]
            val rate = if (stats != null && stats.second > 0) " (${stats.first}/${stats.second})" else ""
            p.name + rate
        }
    }

    private fun train(x: DoubleArray, y: Double) {
        val prediction = sigmoid(dot(weights, x))
        val error = y - prediction
        for (i in weights.indices) weights[i] += LEARNING_RATE * error * x[i] - L2 * weights[i]
        save()
    }

    private fun nearestFib(c: List<PriceCandle>): String {
        val swing = c.takeLast(50)
        val high = swing.maxOf { it.high }
        val low = swing.minOf { it.low }
        val range = high - low
        if (range <= 0.0) return "—"
        val close = c.last().close
        val levels = listOf(0.236, 0.382, 0.5, 0.618, 0.786)
        val nearest = levels.minBy { kotlin.math.abs(close - (high - range * it)) }
        return "Fibo ${(nearest * 100).toInt()}%"
    }

    private fun ema(values: List<Double>, period: Int): List<Double> {
        val alpha = 2.0 / (period + 1)
        val out = ArrayList<Double>(values.size)
        values.forEachIndexed { index, value ->
            out.add(if (index == 0) value else alpha * value + (1 - alpha) * out[index - 1])
        }
        return out
    }

    private fun rsi(values: List<Double>, period: Int): Double {
        val changes = values.zipWithNext { a, b -> b - a }
        val tail = changes.takeLast(period)
        val gains = tail.sumOf { max(it, 0.0) } / period
        val losses = tail.sumOf { max(-it, 0.0) } / period
        // A completely flat series is neutral, not maximally overbought.
        if (gains == 0.0 && losses == 0.0) return 50.0
        if (losses == 0.0) return 100.0
        if (gains == 0.0) return 0.0
        return 100.0 - 100.0 / (1.0 + gains / losses)
    }

    private fun atr(c: List<PriceCandle>, period: Int): Double {
        val ranges = c.takeLast(period + 1).zipWithNext { prev, cur ->
            max(cur.high - cur.low, max(kotlin.math.abs(cur.high - prev.close), kotlin.math.abs(cur.low - prev.close)))
        }
        return ranges.average().takeIf { it.isFinite() } ?: 0.0
    }

    private fun dot(a: DoubleArray, b: DoubleArray): Double = a.indices.sumOf { a[it] * b[it] }
    private fun sigmoid(x: Double): Double = 1.0 / (1.0 + exp(-x.coerceIn(-20.0, 20.0)))

    private fun load() {
        val raw = prefs.getString(key, null) ?: return
        runCatching {
            val json = JSONObject(raw)
            samples = json.optInt("samples")
            lastTimestamp = json.optLong("lastTimestamp", 0L)
            val savedHistory = json.optJSONArray("history")
            if (savedHistory != null) for (i in 0 until savedHistory.length()) {
                val item = savedHistory.optJSONObject(i) ?: continue
                history.add(PriceCandle(item.optDouble("o"), item.optDouble("h"), item.optDouble("l"), item.optDouble("c"), item.optLong("t")))
            }
            correct = json.optInt("correct")
            val pending = json.optJSONArray("pendingFeatures")
            if (pending != null && pending.length() == weights.size) {
                pendingFeatures = DoubleArray(pending.length()) { pending.optDouble(it) }
            }
            pendingProbability = json.optDouble("pendingProbability", 0.5)
            val pendingNames = json.optJSONArray("pendingPatterns")
            if (pendingNames != null) for (i in 0 until pendingNames.length()) pendingPatternNames.add(pendingNames.optString(i))
            val stats = json.optJSONObject("patternStats")
            if (stats != null) {
                val keys = stats.keys()
                while (keys.hasNext()) {
                    val name = keys.next()
                    val item = stats.optJSONObject(name) ?: continue
                    patternStats[name] = item.optInt("correct") to item.optInt("total")
                }
            }
            val array = json.optJSONArray("weights") ?: JSONArray()
            for (i in weights.indices) weights[i] = array.optDouble(i, 0.0)
        }
    }

    private fun save() {
        val array = JSONArray()
        weights.forEach { array.put(it) }
        val savedHistory = JSONArray()
        history.forEach { savedHistory.put(JSONObject().put("o", it.open).put("h", it.high).put("l", it.low).put("c", it.close).put("t", it.timestamp)) }
        val pending = JSONArray()
        pendingFeatures?.forEach { pending.put(it) }
        val pendingNames = JSONArray()
        pendingPatternNames.forEach { pendingNames.put(it) }
        val stats = JSONObject()
        patternStats.forEach { (name, value) -> stats.put(name, JSONObject().put("correct", value.first).put("total", value.second)) }
        prefs.edit().putString(key, JSONObject()
            .put("lastTimestamp", lastTimestamp)
            .put("history", savedHistory)
            .put("samples", samples)
            .put("correct", correct)
            .put("weights", array)
            .put("pendingFeatures", pending)
            .put("pendingProbability", pendingProbability)
            .put("pendingPatterns", pendingNames)
            .put("patternStats", stats).toString()).apply()
    }

    companion object {
        private const val PRICE_SOURCE_VALIDATED = false
        private const val MIN_TRAINING_SAMPLES = 150
        private const val LEARNING_RATE = 0.08
        private const val L2 = 0.001
    }
}
