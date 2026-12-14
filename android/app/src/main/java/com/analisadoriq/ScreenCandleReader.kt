package com.analisadoriq

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Conservative screen-space candle reader.
 * Values are relative vertical chart coordinates, NOT broker quote prices.
 * A caller must only learn from validated, closed candles.
 */
object ScreenCandleReader {
    data class Detection(val candles: List<PriceCandle>, val confidence: Int, val message: String)
    private data class PixelPoint(val x: Int, val y: Int, val bullish: Boolean)
    private data class Parsed(val candle: PriceCandle, val centerX: Double, val dominance: Double)

    fun read(
        bitmap: Bitmap,
        timeframe: String,
        crop: FloatArray = floatArrayOf(0.06f, 0.16f, 0.94f, 0.86f),
        now: Long = System.currentTimeMillis()
    ): Detection {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 200 || h < 200) return Detection(emptyList(), 0, "Imagem muito pequena")
        if (crop.size < 4) return Detection(emptyList(), 0, "Área do gráfico inválida")

        val left = (w * crop[0].coerceIn(0f, 0.95f)).toInt()
        val right = (w * crop[2].coerceIn(0.05f, 1f)).toInt().coerceAtMost(w).coerceAtLeast(left + 1)
        val top = (h * crop[1].coerceIn(0f, 0.95f)).toInt()
        val bottom = (h * crop[3].coerceIn(0.05f, 1f)).toInt().coerceAtMost(h).coerceAtLeast(top + 1)

        val points = ArrayList<PixelPoint>()
        val columnCounts = IntArray(right - left)
        for (x in left until right) {
            for (y in top until bottom) {
                val color = bitmap.getPixel(x, y)
                val r = Color.red(color)
                val g = Color.green(color)
                val b = Color.blue(color)
                val bull = isBullish(r, g, b)
                val bear = isBearish(r, g, b)
                if (bull || bear) {
                    points.add(PixelPoint(x, y, bull))
                    columnCounts[x - left]++
                }
            }
        }
        if (points.size < 100) return Detection(emptyList(), 0, "Não encontrei candles coloridos suficientes na área selecionada")

        // A candle is a compact horizontal cluster; small gaps are tolerated for anti-aliasing.
        val active = columnCounts.indices.filter { columnCounts[it] >= 2 }
        if (active.isEmpty()) return Detection(emptyList(), 0, "Candles não identificados")
        val groups = ArrayList<MutableList<Int>>()
        var group = mutableListOf(active.first())
        for (idx in active.drop(1)) {
            if (idx - group.last() <= 2) group.add(idx)
            else {
                groups.add(group)
                group = mutableListOf(idx)
            }
        }
        groups.add(group)

        val parsed = ArrayList<Parsed>()
        for (columns in groups) {
            val x1 = left + columns.first()
            val x2 = left + columns.last()
            val width = x2 - x1 + 1
            if (width !in 2..16) continue
            val candlePixels = points.filter { it.x in x1..x2 }
            if (candlePixels.size < 6) continue
            val bullCount = candlePixels.count { it.bullish }
            val bearCount = candlePixels.size - bullCount
            val dominant = max(bullCount, bearCount).toDouble() / candlePixels.size
            if (dominant < 0.78) continue

            val rowCounts = HashMap<Int, Int>()
            candlePixels.forEach { rowCounts[it.y] = (rowCounts[it.y] ?: 0) + 1 }
            val bodyThreshold = max(2, (width * 0.50).toInt())
            val bodyRows = rowCounts.filterValues { it >= bodyThreshold }.keys.sorted()
            if (bodyRows.size < 2) continue

            val highY = candlePixels.minOf { it.y }
            val lowY = candlePixels.maxOf { it.y }
            val bodyTop = bodyRows.first()
            val bodyBottom = bodyRows.last()
            if (bodyBottom <= bodyTop || highY > bodyTop || lowY < bodyBottom) continue

            val bullish = bullCount > bearCount
            val openY = if (bullish) bodyBottom.toDouble() else bodyTop.toDouble()
            val closeY = if (bullish) bodyTop.toDouble() else bodyBottom.toDouble()
            val candle = PriceCandle(
                open = bottom.toDouble() - openY,
                high = bottom.toDouble() - highY,
                low = bottom.toDouble() - lowY,
                close = bottom.toDouble() - closeY,
                timestamp = 0L
            )
            if (candle.high < max(candle.open, candle.close) ||
                candle.low > min(candle.open, candle.close) ||
                candle.high <= candle.low
            ) continue

            parsed.add(Parsed(candle, (x1 + x2) / 2.0, dominant))
        }

        val ordered = parsed.sortedBy { it.centerX }
        if (ordered.size < 35) {
            return Detection(emptyList(), 0, "Leitura insuficiente: ${ordered.size}/35 candles válidos. Ajuste a área ou o zoom.")
        }

        // Estimate one candle pitch from the lower quartile of horizontal gaps.
        // The median of ALL gaps is unsafe: missed candles create 2x/3x gaps.
        val gaps = ordered.zipWithNext { a, b -> b.centerX - a.centerX }.filter { it >= 4.0 }.sorted()
        if (gaps.size < 2) return Detection(emptyList(), 0, "Espaçamento insuficiente entre candles. Selecione somente a área do gráfico.")
        val spacing = gaps[((gaps.size - 1) * 0.25).toInt()]
        if (spacing < 4.0) return Detection(emptyList(), 0, "Espaçamento dos candles ambíguo. Afaste o zoom ou ajuste a área.")

        // Convert each adjacent gap into an integer number of candle intervals.
        // Cumulative offsets avoid duplicate timestamps from independent X rounding.
        val barOffsets = IntArray(ordered.size)
        val normalizedErrors = ArrayList<Double>()
        for (index in 1 until ordered.size) {
            val gap = ordered[index].centerX - ordered[index - 1].centerX
            val ratio = gap / spacing
            val barsBetween = ratio.roundToInt()
            val error = abs(ratio - barsBetween)
            if (ratio < 0.65 || barsBetween < 1 || error > 0.38) {
                return Detection(emptyList(), 0, "Leitura rejeitada: espaçamento irregular entre candles (trecho " + index + "/" + (ordered.size - 1) + "). Ajuste o zoom e selecione apenas o gráfico.")
            }
            barOffsets[index] = barOffsets[index - 1] + barsBetween
            normalizedErrors.add(error)
        }

        val interval = when (timeframe) {
            "M1" -> 60_000L
            "M5" -> 300_000L
            "M10" -> 600_000L
            "M15" -> 900_000L
            else -> 60_000L
        }
        val currentBucket = now / interval * interval
        val newestOffset = barOffsets.last()
        val firstIndex = (ordered.size - 120).coerceAtLeast(0)
        val timed = (firstIndex until ordered.size).map { index ->
            val barsBack = newestOffset - barOffsets[index]
            ordered[index].copy(candle = ordered[index].candle.copy(timestamp = currentBucket - barsBack.toLong() * interval))
        }

        val structuralQuality = timed.map { it.dominance }.average()
        val spacingConsistency = (1.0 - (normalizedErrors.averageOrZero() / 0.38)).coerceIn(0.0, 1.0)
        val quality = ((structuralQuality * 75.0) + (spacingConsistency * 25.0)).toInt().coerceIn(0, 99)
        if (quality < 75) return Detection(emptyList(), quality, "Leitura rejeitada: qualidade estrutural " + quality + "% (mínimo 75%).")
        val candles = timed.map { it.candle }
        if (candles.zipWithNext().any { (a, b) -> b.timestamp <= a.timestamp }) {
            return Detection(emptyList(), quality, "Leitura rejeitada: sequência cronológica inconsistente. Refaça a seleção da área do gráfico.")
        }
        return Detection(candles, quality, "Leitura estrutural validada: ${candles.size} candles • coordenadas relativas da tela • qualidade visual ${quality}% (não representa precisão de cotação)")
    }

    private fun isBullish(r: Int, g: Int, b: Int): Boolean =
        g > 105 && g > r * 1.22 && g > b * 1.08 && (g - min(r, b)) > 35

    private fun isBearish(r: Int, g: Int, b: Int): Boolean =
        r > 135 && r > g * 1.28 && r > b * 1.18 && (r - min(g, b)) > 45

    private fun List<Double>.averageOrZero(): Double = if (isEmpty()) 0.0 else average()

    private fun Double.roundToInt(): Int = kotlin.math.round(this).toInt()
}
