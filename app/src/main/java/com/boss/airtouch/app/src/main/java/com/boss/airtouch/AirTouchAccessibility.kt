package com.boss.airtouch

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.Choreographer
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlin.math.exp

class AirTouchAccessibility : AccessibilityService() {

    companion object {
        var instance: AirTouchAccessibility? = null
    }

    private var overlay: CursorOverlay? = null
    private val main = Handler(Looper.getMainLooper())

    @Volatile private var targetX = 0f
    @Volatile private var targetY = 0f
    @Volatile private var velX = 0f
    @Volatile private var velY = 0f
    @Volatile private var targetTime = 0L
    @Volatile private var state = 0
    @Volatile private var active = false
    private var running = false
    private var curX = 0f
    private var curY = 0f
    private var lastFrameNs = 0L
    private var lastProbe = 0L

    var screenW = 1080f
    var screenH = 2400f

    private fun realSize(wm: WindowManager): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= 30) {
            val b = wm.currentWindowMetrics.bounds
            Pair(b.width(), b.height())
        } else {
            val m = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(m)
            Pair(m.widthPixels, m.heightPixels)
        }
    }

    override fun onServiceConnected() {
        instance = this
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val size = realSize(wm)
        screenW = size.first.toFloat()
        screenH = size.second.toFloat()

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
        if (Build.VERSION.SDK_INT >= 28) {
            params.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        val view = CursorOverlay(this)
        wm.addView(view, params)
        overlay = view
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        instance = null
        active = false
        overlay?.let {
            (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(it)
        }
        overlay = null
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    // Called about 30 times a second from the camera thread.
    fun setTarget(x: Float, y: Float, newState: Int) {
        val now = SystemClock.uptimeMillis()
        val dt = now - targetTime
        if (active && dt in 1..100) {
            velX = (x - targetX) / dt * 0.6f
            velY = (y - targetY) / dt * 0.6f
        } else {
            velX = 0f
            velY = 0f
        }
        if (!active) {
            curX = x
            curY = y
        }
        targetX = x
        targetY = y
        targetTime = now
        state = newState
        active = true
        main.post {
            if (!running) {
                running = true
                lastFrameNs = 0L
                Choreographer.getInstance().postFrameCallback(frame)
            }
        }
    }

    fun hideCursor() {
        active = false
    }

    private val frame = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            val view = overlay
            if (view == null) {
                running = false
                return
            }
            if (!active) {
                view.shown = false
                view.invalidate()
                running = false
                return
            }
            val dtMs = if (lastFrameNs == 0L) 16f else (frameTimeNanos - lastFrameNs) / 1_000_000f
            lastFrameNs = frameTimeNanos

            val now = SystemClock.uptimeMillis()
            val ahead = minOf(now - targetTime, 40L).toFloat()
            val px = targetX + velX * ahead
            val py = targetY + velY * ahead
            val a = 1f - exp(-dtMs / 40f)
            curX += (px - curX) * a
            curY += (py - curY) * a

            if (now - lastProbe > 200) {
                lastProbe = now
                probe(view)
            }
            view.cx = curX
            view.cy = curY
            view.state = state
            view.shown = true
            view.invalidate()
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    private fun probe(view: CursorOverlay) {
        view.cursorStyle = Prefs.style(this)
        view.sizePercent = Prefs.size(this)
        val root = rootInActiveWindow ?: return
        if (state != 1) {
            val best = arrayOfNulls<Rect>(1)
            findClickable(root, curX.toInt(), curY.toInt(), best)
            view.box = best[0]?.let { RectF(it) }
        }
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        view.typing = focused != null && focused.isEditable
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
