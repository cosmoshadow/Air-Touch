package com.boss.airtouch

import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Path
import android.graphics.Rect
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.HandlerThread
import android.view.accessibility.AccessibilityNodeInfo
import kotlin.math.hypot

object Extras {
    @Volatile var setupUntil = 0L   // pinch setup is running until this time
    private val thread = HandlerThread("snap").apply { start() }
    private val worker = Handler(thread.looper)
    private var tone: ToneGenerator? = null

    private fun sp(c: Context) = c.getSharedPreferences("airtouch", Context.MODE_PRIVATE)
    fun sound(c: Context) = sp(c).getBoolean("sound", true)
    fun toggleSound(c: Context) = sp(c).edit().putBoolean("sound", !sound(c)).apply()
    fun pinchOn(c: Context) = sp(c).getFloat("pinch", 0.30f)
    fun setPinch(c: Context, v: Float) = sp(c).edit().putFloat("pinch", v).apply()

    private fun beep(c: Context) {
        if (!sound(c)) return
        try {
            val t = tone ?: ToneGenerator(AudioManager.STREAM_MUSIC, 50).also { tone = it }
            t.startTone(ToneGenerator.TONE_PROP_BEEP, 40)
        } catch (e: Exception) {
        }
    }

    // Taps the nearest button if you are slightly off
    fun tap(s: AirTouchAccessibility, x: Float, y: Float) {
        worker.post {
            var tx = x
            var ty = y
            var best = 24f * s.resources.displayMetrics.density
            fun walk(n: AccessibilityNodeInfo?) {
                if (n == null) return
                if (n.isClickable && n.isVisibleToUser) {
                    val r = Rect()
                    n.getBoundsInScreen(r)
                    val nx = maxOf(r.left.toFloat(), minOf(x, r.right.toFloat()))
                    val ny = maxOf(r.top.toFloat(), minOf(y, r.bottom.toFloat()))
                    val d = hypot(x - nx, y - ny)
                    if (d < best) {
                        best = d
                        tx = if (d == 0f) x else r.exactCenterX()
                        ty = if (d == 0f) y else r.exactCenterY()
                    }
                }
                for (i in 0 until n.childCount) walk(n.getChild(i))
            }
            walk(s.rootInActiveWindow)
            s.tap(tx, ty)
            beep(s)
        }
    }

    fun swipeSide(s: AirTouchAccessibility, left: Boolean) {
        val path = Path().apply {
            moveTo(s.screenW * if (left) 0.8f else 0.2f, s.screenH / 2)
            lineTo(s.screenW * if (left) 0.2f else 0.8f, s.screenH / 2)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0, 250)
        s.dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }
}
