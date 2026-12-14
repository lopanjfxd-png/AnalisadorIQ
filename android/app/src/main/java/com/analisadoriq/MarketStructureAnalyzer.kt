package com.analisadoriq

import kotlin.math.abs
import kotlin.math.max

data class StructureZone(val low: Double, val high: Double, val kind: Kind, val touches: Int, val label: String) {
    enum class Kind { SUPPORT, RESISTANCE }
    val center: Double get() = (low + high) / 2.0
}
data class StructureBreak(val direction: Int, val level: Double, val confirmed: Boolean, val retest: Boolean, val label: String)
data class MarketStructure(val zones: List<StructureZone>, val trend: String, val breakout: StructureBreak?, val note: String)

object MarketStructureAnalyzer {
    private data class Pivot(val value: Double, val index: Int)

    fun analyze(input: List<PriceCandle>): MarketStructure {
        val candles = input.filter { it.high > it.low }.takeLast(120)
        if (candles.size < 20) return MarketStructure(emptyList(), "INDEFINIDA", null, "Histórico insuficiente: ${candles.size}/20 candles")
        val avgRange = candles.takeLast(40).map { it.high - it.low }.average().coerceAtLeast(0.0001)
        val totalRange = (candles.maxOf { it.high } - candles.minOf { it.low }).coerceAtLeast(avgRange)
        val tolerance = max(avgRange * 0.65, totalRange * 0.012).coerceAtLeast(0.0001)
        val highs = mutableListOf<Pivot>()
        val lows = mutableListOf<Pivot>()
        for (i in 2 until candles.size - 2) {
            val c = candles[i]
            if (c.high >= candles[i-1].high && c.high >= candles[i-2].high &&
                c.high > candles[i+1].high && c.high > candles[i+2].high) highs += Pivot(c.high, i)
            if (c.low <= candles[i-1].low && c.low <= candles[i-2].low &&
                c.low < candles[i+1].low && c.low < candles[i+2].low) lows += Pivot(c.low, i)
        }
        val last = candles.last()
        val support = cluster(lows, tolerance).filter { it.first < last.close + tolerance * 1.5 }
            .sortedByDescending { it.first }.take(4)
        val resistance = cluster(highs, tolerance).filter { it.first > last.close - tolerance * 1.5 }
            .sortedBy { it.first }.take(4)
        val zones = (support.map { (level, count) -> StructureZone(level-tolerance/2, level+tolerance/2, StructureZone.Kind.SUPPORT, count, "SUPORTE") } +
            resistance.map { (level, count) -> StructureZone(level-tolerance/2, level+tolerance/2, StructureZone.Kind.RESISTANCE, count, "RESISTÊNCIA") })
            .sortedBy { abs(it.center - last.close) }.take(6)
        val recent = candles.takeLast(20)
        val first = recent.take(8); val second = recent.takeLast(8)
        val rising = second.map { it.high }.average() > first.map { it.high }.average() &&
            second.map { it.low }.average() > first.map { it.low }.average()
        val falling = second.map { it.high }.average() < first.map { it.high }.average() &&
            second.map { it.low }.average() < first.map { it.low }.average()
        val trend = when { rising -> "ALTISTA"; falling -> "BAIXISTA"; else -> "LATERAL" }
        val nearSupport = zones.filter { it.kind == StructureZone.Kind.SUPPORT }.minByOrNull { abs(it.center-last.close) }
        val nearResistance = zones.filter { it.kind == StructureZone.Kind.RESISTANCE }.minByOrNull { abs(it.center-last.close) }
        val breakout = when {
            nearResistance != null && last.close > nearResistance.high && last.close > last.open ->
                StructureBreak(1, nearResistance.center, true, false, "Rompimento de resistência — observar reteste")
            nearSupport != null && last.close < nearSupport.low && last.close < last.open ->
                StructureBreak(-1, nearSupport.center, true, false, "Rompimento de suporte — observar reteste")
            else -> null
        }
        val note = if (zones.isEmpty()) "Sem zonas com toques suficientes; ajuste zoom/área do gráfico"
            else "Zonas estimadas por pivôs separados de máximas e mínimas; ${support.size} suportes e ${resistance.size} resistências"
        return MarketStructure(zones, trend, breakout, note)
    }

    private fun cluster(points: List<Pivot>, tolerance: Double): List<Pair<Double, Int>> {
        val groups = mutableListOf<MutableList<Pivot>>()
        points.sortedBy { it.value }.forEach { p ->
            val group = groups.minByOrNull { g -> abs(g.map { it.value }.average() - p.value) }
            if (group != null && abs(group.map { it.value }.average() - p.value) <= tolerance) group.add(p)
            else groups.add(mutableListOf(p))
        }
        return groups.filter { it.size >= 2 }.map { g -> g.map { it.value }.average() to g.size }
    }
}