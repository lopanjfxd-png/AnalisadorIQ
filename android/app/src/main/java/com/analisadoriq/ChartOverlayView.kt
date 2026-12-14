package com.analisadoriq

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import kotlin.math.max
import kotlin.math.min

class ChartOverlayView(context: Context) : View(context) {
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 3f; style = Paint.Style.STROKE }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; alpha = 48 }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 13f; typeface = android.graphics.Typeface.DEFAULT_BOLD }
    private val labelBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(190, 10, 18, 30); style = Paint.Style.FILL }
    private var zones: List<StructureZone> = emptyList()
    private var minValue = 0.0
    private var maxValue = 1.0
    private var crop = floatArrayOf(.06f,.13f,.84f,.94f)
    private var trend = "INDEFINIDA"
    private var note = "Aguardando candles"
    private var event: StructureBreak? = null

    fun update(structure: MarketStructure, candles: List<PriceCandle>, cropArea: FloatArray) {
        zones = structure.zones
        trend = structure.trend
        note = structure.note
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
        if (w <= 0f || h <= 0f) return
        val left = w * crop[0].coerceIn(0f,1f)
        val right = w * crop[2].coerceIn(0f,1f)
        val top = h * crop[1].coerceIn(0f,1f)
        val bottom = h * crop[3].coerceIn(0f,1f)
        if (right <= left || bottom <= top) return
        fun y(value: Double): Float {
            val fraction = ((value - minValue) / (maxValue - minValue)).toFloat().coerceIn(-0.15f, 1.15f)
            return bottom - fraction * (bottom - top)
        }
        zones.forEach { zone ->
            val color = if (zone.kind == StructureZone.Kind.SUPPORT) Color.rgb(35,235,135) else Color.rgb(255,85,85)
            val y1 = y(zone.high); val y2 = y(zone.low)
            if (max(y1,y2) < top || min(y1,y2) > bottom) return@forEach
            fill.color = color
            canvas.drawRect(left, max(top,min(y1,y2)), right, min(bottom,max(y1,y2)), fill)
            line.color = color
            line.pathEffect = android.graphics.DashPathEffect(floatArrayOf(12f,7f),0f)
            canvas.drawLine(left, y(zone.center), right, y(zone.center), line)
            text.color = color
            val label = "${zone.label} • ${zone.touches} toques"
            val labelY = (y(zone.center)-7f).coerceIn(top+22f,bottom-4f)
            val labelWidth = text.measureText(label)
            canvas.drawRoundRect(RectF(left+5f,labelY-17f,left+labelWidth+17f,labelY+4f),5f,5f,labelBg)
            canvas.drawText(label,left+10f,labelY,text)
        }
        line.pathEffect = null
        event?.let {
            line.color = Color.rgb(255,195,35)
            line.strokeWidth = 4f
            val yy = y(it.level)
            if (yy in top..bottom) {
                canvas.drawLine(left, yy, right, yy, line)
                text.color = Color.rgb(255,210,65)
                canvas.drawText(if (it.direction < 0) "ROMPIMENTO ↓" else "ROMPIMENTO ↑", left+10f, (yy-10f).coerceAtLeast(top+38f), text)
            }
        }
        text.color = Color.WHITE
        text.textSize = 14f
        val header = "ESTRUTURA: $trend • S: ${zones.count { it.kind == StructureZone.Kind.SUPPORT }} • R: ${zones.count { it.kind == StructureZone.Kind.RESISTANCE }}"
        canvas.drawRoundRect(RectF(left+4f,top+3f,left+text.measureText(header)+20f,top+27f),5f,5f,labelBg)
        canvas.drawText(header,left+10f,top+20f,text)
        if (zones.isEmpty()) {
            text.color = Color.YELLOW
            text.textSize = 12f
            canvas.drawText("SUPORTE/RESISTÊNCIA: não identificados",left+8f,top+43f,text)
        }
    }
}