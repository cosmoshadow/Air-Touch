package com.boss.airtouch

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.CornerPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.View

class CursorOverlay(context: Context) : View(context) {

    var cx = 0f
    var cy = 0f
    var state = 0
    var cursorStyle = 0
    var sizePercent = 100
    var typing = false
    var box: RectF? = null
    var shown = false

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val loc = IntArray(2)
    private val path = Path()
    private val path2 = Path()

    override fun onDraw(canvas: Canvas) {
        if (!shown) return
        getLocationOnScreen(loc)
        val ox = cx - loc[0]
        val oy = cy - loc[1]

        box?.let {
            val r = RectF(it.left - loc[0], it.top - loc[1], it.right - loc[0], it.bottom - loc[1])
            fill.shader = null
            fill.color = Color.argb(40, 255, 255, 255)
            canvas.drawRoundRect(r, 20f, 20f, fill)
            line.shader = null
            line.color = Color.argb(230, 232, 213, 163)
            line.strokeWidth = 4f
            canvas.drawRoundRect(r, 20f, 20f, line)
        }

        var scale = resources.displayMetrics.density * 0.4f * sizePercent / 100f
        if (typing) scale *= 0.55f
        if (state == 1) scale *= 0.88f
        val alpha = if (state == 2) 100 else 255

        canvas.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), alpha)
        canvas.translate(ox, oy)
        canvas.scale(scale, scale)
        drawCursor(canvas)
        canvas.restore()
    }

    private fun drawCursor(canvas: Canvas) {
        when (cursorStyle) {
            0 -> {
                path.reset()
                path.moveTo(0f, 0f)
                path.lineTo(100f, 28f)
                path.lineTo(32f, 100f)
                path.close()
                fill.pathEffect = CornerPathEffect(16f)
                line.pathEffect = CornerPathEffect(16f)
                fill.setShadowLayer(8f, 2f, 4f, 0x66000000)
                fill.shader = LinearGradient(0f, 0f, 60f, 100f, 0xFF4A4A4A.toInt(), 0xFF0A0A0A.toInt(), Shader.TileMode.CLAMP)
                canvas.drawPath(path, fill)
                fill.clearShadowLayer()
                line.shader = null
                line.color = Color.argb(140, 255, 255, 255)
                line.strokeWidth = 2f
                canvas.drawPath(path, line)
                fill.pathEffect = null
                line.pathEffect = null
            }
            1 -> {
                path.reset()
                path.moveTo(0f, 0f)
                path.lineTo(36f, 100f)
                path.lineTo(52f, 58f)
                path.lineTo(100f, 36f)
                path.close()
                fill.setShadowLayer(8f, 2f, 4f, 0x66000000)
                fill.shader = LinearGradient(0f, 0f, 100f, 100f, 0xFFF5F5F5.toInt(), 0xFF6E6E73.toInt(), Shader.TileMode.CLAMP)
                canvas.drawPath(path, fill)
                fill.clearShadowLayer()
                path2.reset()
                path2.moveTo(12f, 12f)
                path2.lineTo(38f, 78f)
                path2.lineTo(50f, 50f)
                path2.lineTo(80f, 38f)
                path2.close()
                fill.shader = LinearGradient(0f, 0f, 60f, 80f, 0xFFFF3B30.toInt(), 0xFF5A0000.toInt(), Shader.TileMode.CLAMP)
                canvas.drawPath(path2, fill)
            }
            2 -> {
                path.reset()
                path.moveTo(0f, 0f)
                path.lineTo(70f, 34f)
                path.lineTo(48f, 42f)
                path.lineTo(42f, 72f)
                path.close()
                fill.shader = LinearGradient(0f, 0f, 60f, 50f, 0xFFFFFFFF.toInt(), 0xFFE020C8.toInt(), Shader.TileMode.CLAMP)
                canvas.drawPath(path, fill)
                line.shader = null
                line.color = 0xFF1A0A1F.toInt()
                line.strokeWidth = 3f
                canvas.drawPath(path, line)
                line.color = 0xFFE020C8.toInt()
                line.strokeWidth = 5f
                canvas.drawArc(RectF(52f, 44f, 100f, 92f), 10f, 120f, false, line)
                canvas.drawArc(RectF(62f, 54f, 106f, 98f), 20f, 100f, false, line)
                path.reset()
                path.moveTo(44f, 26f)
                path.lineTo(56f, 20f)
                path.lineTo(54f, 30f)
                path.lineTo(68f, 24f)
                line.strokeWidth = 3f
                canvas.drawPath(path, line)
            }
            else -> {
                canvas.rotate(-20f)
                fill.shader = null
                fill.color = Color.WHITE
                line.shader = null
                line.color = Color.BLACK
                line.strokeWidth = 3.5f
                val thumb = RectF(-44f, 64f, -20f, 92f)
                val palm = RectF(-30f, 56f, 34f, 106f)
                val finger = RectF(-13f, 0f, 13f, 72f)
                canvas.drawRoundRect(thumb, 12f, 12f, fill)
                canvas.drawRoundRect(thumb, 12f, 12f, line)
                canvas.drawRoundRect(palm, 22f, 22f, fill)
                canvas.drawRoundRect(palm, 22f, 22f, line)
                canvas.drawRoundRect(finger, 13f, 13f, fill)
                canvas.drawRoundRect(finger, 13f, 13f, line)
            }
        }
    }
}
