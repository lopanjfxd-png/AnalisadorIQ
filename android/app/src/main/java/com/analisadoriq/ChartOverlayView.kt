package com.analisadoriq

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View

class ChartOverlayView(context: Context) : View(context) {
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 2f; style = Paint.Style.STROKE }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; alpha = 35 }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f; typeface = android.graphics.Typeface.DEFAULT_BOLD }
    private var zones: List<StructureZone> = emptyList()
    private var minValue = 0.0
    private var maxValue = 1.0
    private var crop = floatArrayOf(.06f,.13f,.84f,.94f)
    private var trend = "INDEFINIDA"
    private var event: StructureBreak? = null

    fun update(structure: MarketStructure, candles: List<PriceCandle>, cropArea: FloatArray) {
        zones = structure.zones
        trend = structure.trend
        event = structure.breakout
        crop = cropArea.copyOf()
        if (candles.isNotEmpty()) {
            minValue = candles.minOf { it.low }
            maxValue = candles.maxOf { it.high }
            if (maxValue <= minValue) maxValue = minValue + 1.0
        }
        postInvalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat(); val h = height.toFloat()
        val left = w * crop[0].coerceIn(0f,1f)
        val right = w * crop[2].coerceIn(0f,1f)
        val top = h * crop[1].coerceIn(0f,1f)
        val bottom = h * crop[3].coerceIn(0f,1f)
        if (right <= left || bottom <= top) return
        fun y(value: Double) = bottom - ((value - minValue) / (maxValue - minValue)).toFloat() * (bottom - top)
        zones.forEach { zone ->
            val color = if (zone.kind == StructureZone.Kind.SUPPORT) Color.rgb(35,220,125) else Color.rgb(245,80,80)
            val y1 = y(zone.high); val y2 = y(zone.low)
            fill.color = color
            canvas.drawRect(left, minOf(y1,y2), right, maxOf(y1,y2), fill)
            line.color = color
            line.pathEffect = android.graphics.DashPathEffect(floatArrayOf(10f,7f),0f)
            canvas.drawLine(left, y(zone.center), right, y(zone.center), line)
            text.color = color
            canvas.drawText("${zone.label} • ${zone.touches} toques", left + 8f, (y(zone.center)-5f).coerceAtLeast(top+12f), text)
        }
        line.pathEffect = null
        event?.let {
            line.color = Color.rgb(255,190,35)
            line.strokeWidth = 3f
            val yy = y(it.level)
            canvas.drawLine(left, yy, right, yy, line)
            text.color = Color.rgb(255,205,65)
            canvas.drawText(if (it.direction < 0) "ROMPIMENTO ↓" else "ROMPIMENTO ↑", left+8f, (yy-9f).coerceAtLeast(top+14f), text)
        }
        text.color = Color.WHITE
        text.textSize = 12f
        canvas.drawText("ESTRUTURA: $trend", left+8f, top+18f, text)
    }
}