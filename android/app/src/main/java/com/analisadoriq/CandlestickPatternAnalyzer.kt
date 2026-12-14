package com.analisadoriq

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class CandlePattern(val name: String, val direction: Int, val strength: Int, val description: String)

object CandlestickPatternAnalyzer {
    private fun body(c: PriceCandle) = abs(c.close - c.open)
    private fun range(c: PriceCandle) = (c.high - c.low).coerceAtLeast(1e-9)
    private fun upper(c: PriceCandle) = c.high - max(c.open, c.close)
    private fun lower(c: PriceCandle) = min(c.open, c.close) - c.low
    private fun bull(c: PriceCandle) = c.close > c.open
    private fun bear(c: PriceCandle) = c.close < c.open
    private fun small(c: PriceCandle) = body(c) / range(c) <= 0.12
    private fun longBody(c: PriceCandle) = body(c) / range(c) >= 0.65
    private fun near(a: Double, b: Double, tolerance: Double) = abs(a - b) <= tolerance

    fun detect(candles: List<PriceCandle>): List<CandlePattern> {
        if (candles.isEmpty()) return emptyList()
        val out = linkedMapOf<String, CandlePattern>()
        fun add(name: String, dir: Int, strength: Int, description: String) {
            out[name] = CandlePattern(name, dir, strength, description)
        }
        val a = candles.last()
        val b = candles.getOrNull(candles.lastIndex - 1)
        val c = candles.getOrNull(candles.lastIndex - 2)
        val r = range(a)
        val bodySize = body(a)
        val up = upper(a)
        val down = lower(a)
        // Evaluate preceding candles, excluding the candle being classified.
        val prior = candles.dropLast(1).takeLast(5)
        val upTrend = prior.size >= 4 && prior.last().close > prior.first().close
        val downTrend = prior.size >= 4 && prior.last().close < prior.first().close

        if (small(a)) add("Doji", 0, 55, "Indecisão entre compradores e vendedores")
        if (small(a) && down / r > 0.60 && up / r < 0.10) add("Dragonfly Doji", 1, 62, "Doji com longa sombra inferior")
        if (small(a) && up / r > 0.60 && down / r < 0.10) add("Gravestone Doji", -1, 62, "Doji com longa sombra superior")
        if (small(a) && up / r > 0.25 && down / r > 0.25) add("Long-Legged Doji", 0, 58, "Grande indecisão e volatilidade")

        if (bodySize / r <= 0.30 && down >= bodySize * 2.0 && up <= bodySize * 0.8 && downTrend)
            add("Martelo", 1, 75, "Rejeição de preços baixos após queda")
        if (bodySize / r <= 0.30 && up >= bodySize * 2.0 && down <= bodySize * 0.8 && upTrend)
            add("Enforcado", -1, 65, "Possível reversão após alta; exige confirmação")
        if (bodySize / r <= 0.30 && up >= bodySize * 2.0 && down <= bodySize * 0.8 && downTrend)
            add("Martelo invertido", 1, 65, "Possível reversão de alta; exige confirmação")
        if (bodySize / r <= 0.30 && down >= bodySize * 2.0 && up <= bodySize * 0.8 && upTrend)
            add("Estrela cadente", -1, 75, "Rejeição de preços altos após alta")
        if (longBody(a) && up / r < 0.08 && down / r < 0.08)
            add("Marubozu " + (if (bull(a)) "de alta" else "de baixa"), if (bull(a)) 1 else -1, 80, "Domínio forte de um lado no candle")
        if (bodySize / r < 0.35 && up / r > 0.25 && down / r > 0.25)
            add("Spinning Top", 0, 45, "Indecisão; direção depende do contexto")

        // Single-bar price-action structures. These are observations, not entry signals.
        if (b != null && a.high < b.high && a.low > b.low)
            add("Inside Bar", 0, 58, "Consolidação dentro da máxima e mínima anteriores; aguardar rompimento confirmado")
        if (b != null && a.high > b.high && a.low < b.low)
            add("Outside Bar", if (bull(a)) 1 else -1, 58, "Expansão que supera a máxima e a mínima anteriores; direção depende do fechamento")
        if (bodySize / r <= 0.35 && down / r >= 0.55 && up / r <= 0.15)
            add("Pin Bar comprador", 1, 64, "Rejeição da região inferior; precisa ocorrer em suporte e ter confirmação")
        if (bodySize / r <= 0.35 && up / r >= 0.55 && down / r <= 0.15)
            add("Pin Bar vendedor", -1, 64, "Rejeição da região superior; precisa ocorrer em resistência e ter confirmação")

        if (b != null) {
            if (bear(b) && bull(a) && a.open <= b.close && a.close >= b.open)
                add("Engolfo de alta", 1, 85, "Corpo comprador envolve o corpo anterior")
            if (bull(b) && bear(a) && a.open >= b.close && a.close <= b.open)
                add("Engolfo de baixa", -1, 85, "Corpo vendedor envolve o corpo anterior")
            if (bear(b) && bull(a) && a.open < b.close && a.close > (b.open + b.close) / 2.0 && a.close < b.open)
                add("Piercing Line", 1, 70, "Fechamento comprador recupera mais da metade do candle anterior")
            if (bull(b) && bear(a) && a.open > b.close && a.close < (b.open + b.close) / 2.0 && a.close > b.open)
                add("Dark Cloud Cover", -1, 70, "Fechamento vendedor perde mais da metade do candle anterior")
            val currentBodyInsidePrevious = max(a.open, a.close) <= max(b.open, b.close) &&
                min(a.open, a.close) >= min(b.open, b.close)
            if (small(a) && longBody(b) && body(b) > body(a) * 2 &&
                currentBodyInsidePrevious && (upTrend || downTrend))
                add("Harami", if (downTrend) 1 else -1, 55,
                    "Corpo atual contido no anterior após tendência; possível perda de força, exige confirmação")
            val tweezerTolerance = max(r, range(b)) * 0.025
            if (bear(b) && bull(a) && downTrend && near(a.low, b.low, tweezerTolerance))
                add("Tweezer Bottom", 1, 65, "Fundos muito próximos após queda; possível suporte")
            if (bull(b) && bear(a) && upTrend && near(a.high, b.high, tweezerTolerance))
                add("Tweezer Top", -1, 65, "Topos muito próximos após alta; possível resistência")
            if (longBody(a) && longBody(b) && bull(a) == bull(b))
                add("Dois candles de força", if (bull(a)) 1 else -1, 60, "Continuação de pressão na mesma direção")
            if (small(b) && longBody(a))
                add("Expansão após candle pequeno", if (bull(a)) 1 else -1, 50, "Movimento amplo após candle de corpo pequeno; não é um padrão clássico confirmado")
        }
        if (b != null && c != null) {
            val midB = (b.open + b.close) / 2.0
            if (bear(c) && longBody(c) && small(b) && bull(a) && a.close > midB)
                add("Estrela da manhã", 1, 88, "Padrão de três candles com possível reversão de alta")
            if (bull(c) && longBody(c) && small(b) && bear(a) && a.close < midB)
                add("Estrela da noite", -1, 88, "Padrão de três candles com possível reversão de baixa")
            val soldierOpens = min(b.open, b.close) in min(c.open, c.close)..max(c.open, c.close) &&
                min(a.open, a.close) in min(b.open, b.close)..max(b.open, b.close)
            val crowOpens = max(b.open, b.close) in min(c.open, c.close)..max(c.open, c.close) &&
                max(a.open, a.close) in min(b.open, b.close)..max(b.open, b.close)
            if (bull(c) && bull(b) && bull(a) && longBody(c) && longBody(b) && longBody(a) &&
                b.close > c.close && a.close > b.close && soldierOpens)
                add("Três soldados brancos", 1, 82, "Três candles compradores fortes com aberturas sobrepostas")
            if (bear(c) && bear(b) && bear(a) && longBody(c) && longBody(b) && longBody(a) &&
                b.close < c.close && a.close < b.close && crowOpens)
                add("Três corvos negros", -1, 82, "Três candles vendedores fortes com aberturas sobrepostas")
        }
        if (candles.size >= 5) {
            val last5 = candles.takeLast(5)
            if (last5.all { bull(it) } && last5.zipWithNext().all { (x,y) -> y.close > x.close })
                add("Sequência de alta", 1, 68, "Cinco candles ascendentes")
            if (last5.all { bear(it) } && last5.zipWithNext().all { (x,y) -> y.close < x.close })
                add("Sequência de baixa", -1, 68, "Cinco candles descendentes")
        }

        // Early continuation-structure scan: impulse followed by a shallow,
        // countertrend consolidation. This is only a developing setup, not a breakout.
        if (candles.size >= 12) {
            val window = candles.takeLast(12)
            val impulse = window.take(5)
            val consolidation = window.takeLast(7)
            val impulseMove = impulse.last().close - impulse.first().open
            val impulseRange = (impulse.maxOf { it.high } - impulse.minOf { it.low }).coerceAtLeast(1e-9)
            val consolidationRange = (consolidation.maxOf { it.high } - consolidation.minOf { it.low }).coerceAtLeast(1e-9)
            val consolidationAverageRange = consolidation.map { range(it) }.average().coerceAtLeast(1e-9)
            val retracement = if (impulseMove > 0) {
                (impulse.last().close - consolidation.minOf { it.low }) / impulseMove
            } else if (impulseMove < 0) {
                (consolidation.maxOf { it.high } - impulse.last().close) / -impulseMove
            } else 1.0
            val contracting = consolidationRange < impulseRange * 0.80 &&
                consolidationAverageRange < impulse.map { range(it) }.average()
            val pennant = consolidation.zipWithNext().all { (x, y) -> y.high <= x.high + consolidationAverageRange * 0.15 } &&
                consolidation.zipWithNext().all { (x, y) -> y.low >= x.low - consolidationAverageRange * 0.15 }

            if (impulseMove > consolidationAverageRange * 3.0 && retracement in 0.0..0.50 && contracting &&
                consolidation.last().close <= consolidation.first().close) {
                add(
                    if (pennant) "Flâmula de alta em formação" else "Bandeira de alta em formação",
                    1, 58, "Impulso comprador seguido de consolidação rasa; aguardar rompimento confirmado"
                )
            } else if (impulseMove < -consolidationAverageRange * 3.0 && retracement in 0.0..0.50 && contracting &&
                consolidation.last().close >= consolidation.first().close) {
                add(
                    if (pennant) "Flâmula de baixa em formação" else "Bandeira de baixa em formação",
                    -1, 58, "Impulso vendedor seguido de consolidação rasa; aguardar rompimento confirmado"
                )
            }
        }
        return out.values.sortedByDescending { it.strength }
    }
}
