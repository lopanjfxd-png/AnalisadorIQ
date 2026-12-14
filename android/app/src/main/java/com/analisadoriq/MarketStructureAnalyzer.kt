package com.analisadoriq

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class StructureZone(val low: Double, val high: Double, val kind: Kind, val touches: Int, val label: String) {
    enum class Kind { SUPPORT, RESISTANCE }
    val center: Double get() = (low + high) / 2.0
}
data class StructureBreak(val direction: Int, val level: Double, val confirmed: Boolean, val retest: Boolean, val label: String)
data class MarketStructure(val zones: List<StructureZone>, val trend: String, val breakout: StructureBreak?, val note: String)

object MarketStructureAnalyzer {
    fun analyze(input: List<PriceCandle>): MarketStructure {
        val candles = input.takeLast(80)
        if (candles.size < 12) return MarketStructure(emptyList(), "INDEFINIDA", null, "Histórico insuficiente para estrutura")
        val ranges = candles.map { (it.high - it.low).coerceAtLeast(0.000001) }
        val tolerance = (ranges.takeLast(30).average() * 0.30).coerceAtLeast(0.0001)
        val pivots = mutableListOf<Pair<Double, Int>>()
        for (i in 2 until candles.lastIndex - 1) {
            val c = candles[i]
            if (c.high >= candles[i-1].high && c.high >= candles[i-2].high &&
                c.high > candles[i+1].high && c.high > candles[i+2].high) pivots += c.high to i
            if (c.low <= candles[i-1].low && c.low <= candles[i-2].low &&
                c.low < candles[i+1].low && c.low < candles[i+2].low) pivots += c.low to i
        }
        val clusters = mutableListOf<MutableList<Pair<Double, Int>>>()
        for (p in pivots.sortedBy { it.first }) {
            val group = clusters.firstOrNull { group -> abs(group.map { it.first }.average() - p.first) <= tolerance }
            if (group == null) clusters += mutableListOf(p) else group += p
        }
        val last = candles.last()
        val zones = clusters.mapNotNull { group ->
            if (group.size < 2) return@mapNotNull null
            val level = group.map { it.first }.average()
            val kind = if (level >= last.close) StructureZone.Kind.RESISTANCE else StructureZone.Kind.SUPPORT
            StructureZone(level - tolerance * 0.5, level + tolerance * 0.5, kind, group.size,
                if (kind == StructureZone.Kind.SUPPORT) "SUPORTE" else "RESISTÊNCIA")
        }.sortedByDescending { it.touches }.take(6)
        val swings = candles.takeLast(20)
        val highs = swings.map { it.high }
        val lows = swings.map { it.low }
        val rising = highs.takeLast(5).average() > highs.take(5).average() &&
            lows.takeLast(5).average() > lows.take(5).average()
        val falling = highs.takeLast(5).average() < highs.take(5).average() &&
            lows.takeLast(5).average() < lows.take(5).average()
        val trend = when { rising -> "ALTISTA"; falling -> "BAIXISTA"; else -> "LATERAL" }
        val prior = candles.dropLast(1).takeLast(12)
        val priorSupport = zones.filter { it.kind == StructureZone.Kind.SUPPORT && it.center < last.close + tolerance }
            .maxByOrNull { it.center }
        val priorResistance = zones.filter { it.kind == StructureZone.Kind.RESISTANCE && it.center > last.close - tolerance }
            .minByOrNull { it.center }
        val brokenDown = priorSupport != null && prior.minOf { it.low } >= priorSupport.low - tolerance &&
            last.close < priorSupport.low && last.close < last.open
        val brokenUp = priorResistance != null && prior.maxOf { it.high } <= priorResistance.high + tolerance &&
            last.close > priorResistance.high && last.close > last.open
        val breakout = when {
            brokenDown -> StructureBreak(-1, priorSupport!!.center, true,
                candles.takeLast(3).dropLast(1).any { it.high in priorSupport.low..(priorSupport.high + tolerance) },
                "Possível rompimento de suporte")
            brokenUp -> StructureBreak(1, priorResistance!!.center, true,
                candles.takeLast(3).dropLast(1).any { it.low in (priorResistance.low - tolerance)..priorResistance.high },
                "Possível rompimento de resistência")
            else -> null
        }
        val note = when {
            breakout?.retest == true -> "Rompimento detectado com possível reteste; confirmar em candles seguintes"
            breakout != null -> "Fechamento além da zona; observar continuidade e possível falso rompimento"
            else -> "Estrutura estimada por pivôs visuais; zonas são aproximadas"
        }
        return MarketStructure(zones, trend, breakout, note)
    }
}