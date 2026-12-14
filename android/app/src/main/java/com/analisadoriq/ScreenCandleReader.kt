package com.analisadoriq

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.max
import kotlin.math.min

/**
 * First-pass chart reader. It reads colored candle pixels from the central chart
 * viewport, groups adjacent columns into candles and converts screen Y into a
 * consistent relative price axis. It deliberately returns no data when the
 * image does not contain a sufficiently clear candle sequence.
 */
object ScreenCandleReader {
    data class Detection(val candles: List<PriceCandle>, val confidence: Int, val message: String)

    private data class PixelPoint(val x: Int, val y: Int, val bullish: Boolean)

    fun read(bitmap: Bitmap, timeframe: String, crop: FloatArray = floatArrayOf(0.06f, 0.16f, 0.94f, 0.86f), now: Long = System.currentTimeMillis()): Detection {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 200 || h < 200) return Detection(emptyList(), 0, "Imagem muito pequena")

        // Exclude top/bottom app controls and the outer price scale where possible.
        val left = (w * crop[0].coerceIn(0f, 0.95f)).toInt()
        val right = (w * crop[2].coerceIn(0.05f, 1f)).toInt().coerceAtLeast(left + 1)
        val top = (h * crop[1].coerceIn(0f, 0.95f)).toInt()
        val bottom = (h * crop[3].coerceIn(0.05f, 1f)).toInt().coerceAtLeast(top + 1)
        val points = ArrayList<PixelPoint>()
        val columnCounts = IntArray(right - left)

        for (y in top until bottom step 1) {
            for (x in left until right) {
                val color = bitmap.getPixel(x, y)
                val r = Color.red(color)
                val g = Color.green(color)
                val b = Color.blue(color)
                val bullish = isBullish(r, g, b)
                val bearish = isBearish(r, g, b)
                if (bullish || bearish) {
                    points.add(PixelPoint(x, y, bullish))
                    columnCounts[x - left]++
                }
            }
        }
        if (points.size < 100) return Detection(emptyList(), 0, "Não encontrei corpos de candles no gráfico")

        val active = columnCounts.indices.filter { columnCounts[it] >= 3 }
        if (active.isEmpty()) return Detection(emptyList(), 0, "Candles não identificados")
        val groups = ArrayList<MutableList<Int>>()
        var group = mutableListOf(active.first())
        for (idx in active.drop(1)) {
            if (idx - group.last() <= 3) group.add(idx)
            else { groups.add(group); group = mutableListOf(idx) }
        }
        groups.add(group)

        val parsed = ArrayList<PriceCandle>()
        for (columns in groups) {
            val x1 = left + columns.first()
            val x2 = left + columns.last()
            if (x2 - x1 + 1 > 18) continue
            val candlePixels = points.filter { it.x in x1..x2 }
            if (candlePixels.size < 5) continue
            val bullCount = candlePixels.count { it.bullish }
            val bearCount = candlePixels.size - bullCount
            if (max(bullCount, bearCount) < candlePixels.size * 0.65) continue

            val rowCounts = HashMap<Int, Int>()
            candlePixels.forEach { rowCounts[it.y] = (rowCounts[it.y] ?: 0) + 1 }
            val bodyThreshold = max(2, ((x2 - x1 + 1) * 0.35).toInt())
            val bodyRows = rowCounts.filterValues { it >= bodyThreshold }.keys.sorted()
            if (bodyRows.isEmpty()) continue

            val highY = candlePixels.minOf { it.y }
            val lowY = candlePixels.maxOf { it.y }
            val bodyTop = bodyRows.first()
            val bodyBottom = bodyRows.last()
            if (lowY <= highY || bodyBottom <= bodyTop) continue

            // Screen coordinates are inverted: smaller Y means a higher price.
            val openY: Double
            val closeY: Double
            if (bullCount > bearCount) {
                openY = bodyBottom.toDouble()
                closeY = bodyTop.toDouble()
            } else {
                openY = bodyTop.toDouble()
                closeY = bodyBottom.toDouble()
            }
            val scale = 1.0
            parsed.add(
                PriceCandle(
                    open = (bottom - openY) * scale,
                    high = (bottom - highY) * scale,
                    low = (bottom - lowY) * scale,
                    close = (bottom - closeY) * scale,
                    timestamp = 0L
                )
            )
        }

        if (parsed.size < 35) {
            return Detection(emptyList(), (parsed.size * 100 / 35).coerceIn(0, 99),
                "Leitura parcial: ${parsed.size}/35 candles. Ajuste o zoom/área do gráfico.")
        }

        val interval = when (timeframe) {
            "M1" -> 60_000L
            "M5" -> 300_000L
            "M10" -> 600_000L
            "M15" -> 900_000L
            else -> 60_000L
        }
        // Stable candle timestamps aligned to the selected timeframe.
        val currentBucket = now / interval * interval
        val withTimes = parsed.takeLast(120).mapIndexed { index, candle ->
            candle.copy(timestamp = currentBucket - (parsed.takeLast(120).size - 1 - index) * interval)
        }
        val quality = (withTimes.size * 100 / 80).coerceIn(35, 95)
        return Detection(withTimes, quality, "Leitura visual: ${withTimes.size} candles • qualidade estimada $quality%")
    }

    private fun isBullish(r: Int, g: Int, b: Int): Boolean =
        g > 105 && g > r * 1.22 && g > b * 1.08 && (g - min(r, b)) > 35

    private fun isBearish(r: Int, g: Int, b: Int): Boolean =
        r > 135 && r > g * 1.28 && r > b * 1.18 && (r - min(g, b)) > 45
}
