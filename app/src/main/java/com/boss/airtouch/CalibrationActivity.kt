package com.boss.airtouch

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.Toast

class CalibrationActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private val xs = FloatArray(4)
    private val ys = FloatArray(4)
    private var corner = 0
    private var seconds = 4
    private lateinit var view: TargetView

    class TargetView(context: Context) : View(context) {
        var corner = 0
        var seconds = 4
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun onDraw(canvas: Canvas) {
            canvas.drawColor(0xFF101014.toInt())
            val x = if (corner == 0 || corner == 3) 90f else width - 90f
            val y = if (corner < 2) 180f else height - 180f
            paint.color = 0xFFE8D5A3.toInt()
            canvas.drawCircle(x, y, 36f, paint)
            paint.color = Color.WHITE
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = 48f
            canvas.drawText("Point at the gold dot and hold", width / 2f, height / 2f, paint)
            canvas.drawText(seconds.toString(), width / 2f, height / 2f + 90f, paint)
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            seconds--
            if (seconds <= 0) capture()
            if (isFinishing) return
            view.corner = corner
            view.seconds = seconds
            view.invalidate()
            handler.postDelayed(this, 1000)
        }
    }

    private fun capture() {
        seconds = 4
        if (SystemClock.uptimeMillis() - GestureService.rawTime > 700) return
        xs[corner] = GestureService.rawX
        ys[corner] = GestureService.rawY
        corner++
        if (corner < 4) return

        corner = 0
        val left = (xs[0] + xs[3]) / 2
        val right = (xs[1] + xs[2]) / 2
        val top = (ys[0] + ys[1]) / 2
        val bottom = (ys[2] + ys[3]) / 2
        if (right - left > 0.1f && bottom - top > 0.1f) {
            Prefs.setRange(this, left, right, top, bottom)
            Toast.makeText(this, "Calibration saved", Toast.LENGTH_SHORT).show()
            finish()
        } else {
            Toast.makeText(this, "Move your hand more. Try again.", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        view = TargetView(this)
        setContentView(view)
    }

    override fun onResume() {
        super.onResume()
        GestureService.calibrating = true
        seconds = 4
        handler.postDelayed(tick, 1000)
    }

    override fun onPause() {
        GestureService.calibrating = false
        handler.removeCallbacks(tick)
        super.onPause()
    }
}
