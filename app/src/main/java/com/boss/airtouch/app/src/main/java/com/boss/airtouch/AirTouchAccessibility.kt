package com.boss.airtouch

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.*
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.Choreographer
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlin.math.abs
import kotlin.math.exp

class AirTouchAccessibility : AccessibilityService() {
    companion object {
        const val FACE_GAP_MS = 2500L   // camera rest when you open an app, 0 turns it off
        var instance: AirTouchAccessibility? = null
        @Volatile var lockScreenShowing = false
        @Volatile var yieldUntil = 0L
        var cameraCheck: (() -> Unit)? = null
    }

    private var overlay: CursorOverlay? = null
    private val main = Handler(Looper.getMainLooper())
    private val probeThread = HandlerThread("probe").apply { start() }
    private val background = Handler(probeThread.looper)
    private var lastPackage = ""
    private var homePackage: String? = null
    var screenW = 1080f
    var screenH = 2400f
    @Volatile private var tx = 0f
    @Volatile private var ty = 0f
    @Volatile private var state = 0
    @Volatile private var active = false
    private var running = false
    private var curX = 0f
    private var curY = 0f
    private var lastProbe = 0L
    private var lastFrameNs = 0L
    private var drawn = ""

    private var stroke: GestureDescription.StrokeDescription? = null
    private var lastX = 0f
    private var lastY = 0f
    private var wantX = 0f
    private var wantY = 0f
    private var up = false
    private var lastMove = 0L

    override fun onServiceConnected() {
        instance = this
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        homePackage = packageManager.resolveActivity(home, 0)?.activityInfo?.packageName
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val m = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(m)
        screenW = m.widthPixels.toFloat()
        screenH = m.heightPixels.toFloat()
        val params = WindowManager.LayoutParams(
            -1, -1,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        if (android.os.Build.VERSION.SDK_INT >= 28) params.layoutInDisplayCutoutMode = 1
        overlay = CursorOverlay(this).also { wm.addView(it, params) }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        active = false
        probeThread.quitSafely()
        overlay?.let { (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(it) }
        overlay = null
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val name = event?.className?.toString()?.lowercase() ?: return
        if (name.startsWith("android.")) return
        lockScreenShowing = listOf("applock", "accesscontrol", "confirmlock", "biometric", "lockpattern", "lockpassword")
            .any { name.contains(it) }
        val pkg = event.packageName?.toString() ?: return
        if (pkg == "com.android.systemui" || name.contains("inputmethod")) return
        if (pkg != lastPackage) {
            lastPackage = pkg
            if (pkg != packageName && pkg != homePackage) {
                yieldUntil = SystemClock.uptimeMillis() + FACE_GAP_MS
            }
        }
        cameraCheck?.invoke()
    }

    override fun onInterrupt() {}

    fun setTarget(x: Float, y: Float, newState: Int) {
        if (!active) {
            curX = x
            curY = y
        }
        tx = x
        ty = y
        state = newState
        active = true
        main.post {
            if (!running) {
                running = true
                lastFrameNs = 0L
                drawn = ""
                Choreographer.getInstance().postFrameCallback(frame)
            }
        }
    }

    fun hideCursor() {
        active = false
    }

    private val frame = object : Choreographer.FrameCallback {
        override fun doFrame(time: Long) {
            val view = overlay
            if (view == null || !active) {
                view?.shown = false
                view?.invalidate()
                running = false
                return
            }
            val dt = if (lastFrameNs == 0L) 16f else (time - lastFrameNs) / 1_000_000f
            lastFrameNs = time
            val a = 1f - exp(-dt / 45f)
            curX += (tx - curX) * a
            curY += (ty - curY) * a
            if (abs(tx - curX) < 0.5f) curX = tx
            if (abs(ty - curY) < 0.5f) curY = ty

            val now = SystemClock.uptimeMillis()
            if (now - lastProbe > 350) {
                lastProbe = now
                val x = curX.toInt()
                val y = curY.toInt()
                background.post { probe(view, x, y) }
            }
            view.cx = curX
            view.cy = curY
            view.state = state
            view.shown = true
            // Redraw only when something changed, to save battery
            val key = "$curX $curY $state ${view.box} ${view.typing} ${view.color} ${view.cursorStyle} ${view.sizePercent}"
            if (key != drawn) {
                drawn = key
                view.invalidate()
            }
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    // Runs off the main thread so the cursor never stops for it
    private fun probe(view: CursorOverlay, x: Int, y: Int) {
        view.cursorStyle = Prefs.style(this)
        view.color = Prefs.color(this)
        view.sizePercent = Prefs.size(this)
        if (state == 1) {
            view.box = null
            return
        }
        val root = rootInActiveWindow ?: return
        val best = arrayOfNulls<Rect>(1)
        find(root, x, y, best)
        view.box = best[0]?.let { RectF(it) }
        view.typing = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.isEditable == true
    }

    private fun find(node: AccessibilityNodeInfo?, x: Int, y: Int, best: Array<Rect?>) {
        if (node == null) return
        val r = Rect()
        node.getBoundsInScreen(r)
        if (!r.contains(x, y)) return
        if (node.isClickable && node.isVisibleToUser) {
            val b = best[0]
            if (b == null || r.width() * r.height() < b.width() * b.height()) best[0] = r
        }
        for (i in 0 until node.childCount) find(node.getChild(i), x, y, best)
    }

    private fun inX(x: Float) = x.coerceIn(1f, screenW - 2f)
    private fun inY(y: Float) = y.coerceIn(1f, screenH - 2f)

    private fun send(s: GestureDescription.StrokeDescription) {
        val ok = dispatchGesture(
            GestureDescription.Builder().addStroke(s).build(),
            object : GestureResultCallback() {
                override fun onCompleted(g: GestureDescription?) = next(s)
                override fun onCancelled(g: GestureDescription?) {
                    if (stroke === s) stroke = null
                }
            }, null
        )
        if (!ok) {
            stroke = null
            // A short new gesture cancels any finger left down
            tap(1f, screenH / 2)
        }
    }

    private fun next(done: GestureDescription.StrokeDescription) {
        if (stroke !== done) return
        // Safety: lift the finger if the hand stops reporting
        if (SystemClock.uptimeMillis() - lastMove > 600) up = true
        val x = if (wantX == lastX && wantY == lastY) wantX + 0.5f else wantX
        val path = Path()
        path.moveTo(lastX, lastY)
        path.lineTo(x, wantY)
        lastX = x
        lastY = wantY
        val n = done.continueStroke(path, 0, 50, !up)
        stroke = if (up) null else n
        if (up) {
            dispatchGesture(GestureDescription.Builder().addStroke(n).build(), null, null)
        } else {
            send(n)
        }
    }

    fun dragStart(x: Float, y: Float, hold: Boolean) {
        main.post {
            lastX = inX(x)
            lastY = inY(y)
            wantX = lastX
            wantY = lastY
            up = false
            lastMove = SystemClock.uptimeMillis()
            val path = Path().apply { moveTo(lastX, lastY) }
            val s = GestureDescription.StrokeDescription(path, 0, if (hold) 500L else 40L, true)
            stroke = s
            send(s)
        }
    }

    fun dragMove(x: Float, y: Float) {
        main.post {
            wantX = inX(x)
            wantY = inY(y)
            lastMove = SystemClock.uptimeMillis()
        }
    }

    fun dragEnd() {
        main.post { up = true }
    }

    fun tap(x: Float, y: Float) {
        val path = Path().apply { moveTo(inX(x), inY(y)) }
        val s = GestureDescription.StrokeDescription(path, 0, 60)
        dispatchGesture(GestureDescription.Builder().addStroke(s).build(), null, null)
    }

    fun swipe(x: Float, y1: Float, y2: Float) {
        val path = Path().apply {
            moveTo(x, y1)
            lineTo(x, y2)
        }
        val s = GestureDescription.StrokeDescription(path, 0, 300)
        dispatchGesture(GestureDescription.Builder().addStroke(s).build(), null, null)
    }

    fun goBack() { performGlobalAction(GLOBAL_ACTION_BACK) }
    fun goHome() { performGlobalAction(GLOBAL_ACTION_HOME) }
}
