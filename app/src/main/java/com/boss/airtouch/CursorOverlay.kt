package com.boss.airtouch

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

class CursorOverlay(context: Context) : View(context) {

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 8f
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
        color = Color.YELLOW
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(50, 255, 235, 0)
    }

    var cx = 0f
    var cy = 0f
    var state = 0
    var box: RectF? = null
    var shown = false

    override fun onDraw(canvas: Canvas) {
        if (!shown) return
        box?.let {
            canvas.drawRoundRect(it, 16f, 16f, fillPaint)
            canvas.drawRoundRect(it, 16f, 16f, boxPaint)
        }
        val color = when (state) {
            1 -> Color.GREEN
            2 -> Color.GRAY
            else -> Color.CYAN
        }
        ringPaint.color = color
        dotPaint.color = color
        val radius = if (state == 1) 26f else 40f
        canvas.drawCircle(cx, cy, radius, ringPaint)
        canvas.drawCircle(cx, cy, 8f, dotPaint)
    }
}
