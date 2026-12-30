package com.boss.airtouch

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class AirTouchAccessibility : AccessibilityService() {

    companion object {
        var instance: AirTouchAccessibility? = null
    }

    private var overlay: CursorOverlay? = null
    private val main = Handler(Looper.getMainLooper())
    private var lastBoxTime = 0L

    override fun onServiceConnected() {
        instance = this
        val view = CursorOverlay(this)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        (getSystemService(WINDOW_SERVICE) as WindowManager).addView(view, params)
        overlay = view
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        instance = null
        overlay?.let {
            (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(it)
        }
        overlay = null
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    fun showCursor(x: Float, y: Float, state: Int) {
        main.post {
            val view = overlay ?: return@post
            view.cx = x
            view.cy = y
            view.state = state
            view.shown = true
            val now = SystemClock.uptimeMillis()
            if (now - lastBoxTime > 150) {
                lastBoxTime = now
                val best = arrayOfNulls<Rect>(1)
                findClickable(rootInActiveWindow, x.toInt(), y.toInt(), best)
                view.box = best[0]?.let { RectF(it) }
            }
            view.invalidate()
        }
    }

    fun hideCursor() {
        main.post {
            overlay?.let {
                if (it.shown) {
                    it.shown = false
                    it.invalidate()
                }
            }
        }
    }

    private fun findClickable(node: AccessibilityNodeInfo?, x: Int, y: Int, best: Array<Rect?>) {
        if (node == null) return
        val r = Rect()
        node.getBoundsInScreen(r)
        if (!r.contains(x, y)) return
        if (node.isClickable && node.isVisibleToUser) {
            val b = best[0]
            if (b == null || r.width() * r.height() < b.width() * b.height()) {
                best[0] = r
            }
        }
        for (i in 0 until node.childCount) {
            findClickable(node.getChild(i), x, y, best)
        }
    }

    fun tap(x: Float, y: Float) {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0, 60)
        dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    fun swipe(x1: Float, y1: Float, x2: Float, y2: Float) {
        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0, 300)
        dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    fun goBack() {
        performGlobalAction(GLOBAL_ACTION_BACK)
    }

    fun goHome() {
        performGlobalAction(GLOBAL_ACTION_HOME)
    }
}
