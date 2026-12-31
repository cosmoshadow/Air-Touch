package com.boss.airtouch

import android.content.Context
import android.graphics.*
import android.view.View

class CursorOverlay(context: Context) : View(context) {
    var cx = 0f
    var cy = 0f
    var state = 0
    var cursorStyle = 0
    var color = Color.BLACK
    var sizePercent = 100
    var typing = false
    var box: RectF? = null
    var shown = false
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val loc = IntArray(2)

    override fun onDraw(canvas: Canvas) {
        if (!shown) return
        getLocationOnScreen(loc)
        val edge = if (color == Color.WHITE) Color.BLACK else Color.WHITE
        box?.let {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 5f
            paint.color = color
            val r = RectF(it)
            r.offset(-loc[0].toFloat(), -loc[1].toFloat())
            canvas.drawRoundRect(r, 20f, 20f, paint)
        }
        var s = resources.displayMetrics.density * sizePercent / 100f
        if (typing) s *= 0.6f
        if (state == 1) s *= 0.85f
        canvas.save()
        canvas.translate(cx - loc[0], cy - loc[1])
        canvas.scale(s, s)
        if (cursorStyle == 0) {
            val p = Path()
            p.moveTo(0f, 0f)
            p.lineTo(34f, 14f)
            p.lineTo(19f, 19f)
            p.lineTo(14f, 34f)
            p.close()
            paint.style = Paint.Style.FILL
            paint.color = color
            canvas.drawPath(p, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2f
            paint.color = edge
            canvas.drawPath(p, paint)
        } else {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 6f
            paint.color = edge
            canvas.drawCircle(0f, 0f, 17f, paint)
            paint.strokeWidth = 3f
            paint.color = color
            canvas.drawCircle(0f, 0f, 17f, paint)
            paint.style = Paint.Style.FILL
            canvas.drawCircle(0f, 0f, if (state == 1) 9f else 3f, paint)
        }
        canvas.restore()
    }
}
