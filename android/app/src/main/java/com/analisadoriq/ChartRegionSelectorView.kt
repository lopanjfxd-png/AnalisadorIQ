package com.analisadoriq

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Color
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Full-screen touch layer used once to mark the chart viewport. */
class ChartRegionSelectorView(
    context: Context,
    private val onSelected: (FloatArray) -> Unit,
    private val onCancelled: () -> Unit
) : View(context) {
    private val shade = Paint().apply { color = 0x99000000.toInt() }
    private val border = Paint().apply { color = Color.rgb(54, 201, 143); style = Paint.Style.STROKE; strokeWidth = 5f }
    private val fill = Paint().apply { color = 0x2236C98F }
    private val text = Paint().apply { color = Color.WHITE; textSize = 42f; isFakeBoldText = true }
    private var startX = 0f
    private var startY = 0f
    private var endX = 0f
    private var endY = 0f
    private var selecting = false

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), shade)
        if (selecting) {
            val l = min(startX, endX); val r = max(startX, endX)
            val t = min(startY, endY); val b = max(startY, endY)
            canvas.drawRect(l, t, r, b, fill)
            canvas.drawRect(l, t, r, b, border)
        }
        canvas.drawText("Marque a área do gráfico", 32f, 72f, text)
        canvas.drawText("Arraste sobre o gráfico para selecionar", 32f, 122f, text.apply { textSize = 25f })
        canvas.drawText("X", width - 70f, 75f, text.apply { textSize = 48f })
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                if (event.x > width - 110f && event.y < 130f) { onCancelled(); return true }
                startX = event.x; startY = event.y; endX = event.x; endY = event.y
                selecting = true; invalidate(); return true
            }
            MotionEvent.ACTION_MOVE -> {
                endX = event.x; endY = event.y; invalidate(); return true
            }
            MotionEvent.ACTION_UP -> {
                endX = event.x; endY = event.y
                val l = min(startX, endX) / width.toFloat()
                val r = max(startX, endX) / width.toFloat()
                val t = min(startY, endY) / height.toFloat()
                val b = max(startY, endY) / height.toFloat()
                if (abs(r - l) > 0.15f && abs(b - t) > 0.15f) onSelected(floatArrayOf(l, t, r, b))
                else { selecting = false; invalidate() }
                return true
            }
        }
        return true
    }
}
