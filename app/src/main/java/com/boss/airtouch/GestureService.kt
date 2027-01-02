package com.boss.airtouch

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.media.AudioManager
import android.os.*
import android.util.Size
import android.view.KeyEvent
import android.widget.Toast
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.gesturerecognizer.GestureRecognizer
import com.google.mediapipe.tasks.vision.gesturerecognizer.GestureRecognizerResult
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

class GestureService : Service(), LifecycleOwner {
    companion object {
        const val AIM_FREEZE = 0.7f
        const val HOLD_MS = 350L
        const val DRAG_MOVE = 0.05f
        const val ACTIVE_GAP = 30L
        const val IDLE_GAP = 500L
        const val SLEEP_AFTER = 60000L
        const val TOGETHER = 0.4f
    }

    private val registry = LifecycleRegistry(this)
    override val lifecycle: Lifecycle get() = registry
    private var recognizer: GestureRecognizer? = null
    private var provider: ProcessCameraProvider? = null
    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var bound = false
    private var boundAt = 0L
    private var userPaused = false
    private var autoSlept = false

    private var paused = false
    private var lastHand = 0L
    private var lastFrame = 0L
    private var lastAction = 0L
    private var palmSince = 0L
    private var palmUsed = false
    private var pinchEnd = 0L
    private var prevRatio = 1f
    private var scrollDir = 0
    private var scrollSince = 0L
    private var lightCheck = 0L
    private var darkWarned = 0L
    private var setupLow = 10f

    private var fx = -1f
    private var fy = -1f
    private var pinching = false
    private var dragging = false
    private var openFrames = 0
    private var pinchStart = 0L
    private var startX = 0f
    private var startY = 0f
    private var knuckleX = 0f
    private var knuckleY = 0f
    private val history = ArrayDeque<Triple<Long, Float, Float>>()

    private var aimTime = 0L
    private var rawX = 0f
    private var rawY = 0f
    private var speedX = 0f
    private var speedY = 0f

    private val watch = object : Runnable {
        override fun run() {
            val now = SystemClock.uptimeMillis()
            if (bound && now - maxOf(lastHand, boundAt) > SLEEP_AFTER) {
                userPaused = true
                autoSlept = true
                refreshNotice()
            }
            if (autoSlept && !getSystemService(PowerManager::class.java).isInteractive) {
                userPaused = false
                autoSlept = false
                refreshNotice()
            }
            updateCamera()
            main.removeCallbacks(this)
            main.postDelayed(this, 300)
        }
    }

    private fun notice(): Notification {
        val toggle = PendingIntent.getService(
            this, 0, Intent(this, GestureService::class.java).setAction("toggle"),
            PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, "airtouch")
            .setContentTitle(if (userPaused) "AirTouch paused" else "AirTouch is running")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .addAction(Notification.Action.Builder(null, if (userPaused) "Resume" else "Pause", toggle).build())
            .build()
    }

    private fun refreshNotice() =
        getSystemService(NotificationManager::class.java).notify(1, notice())

    private fun say(text: String) {
        main.post { Toast.makeText(this, text, Toast.LENGTH_LONG).show() }
    }

    override fun onCreate() {
        super.onCreate()
        registry.currentState = Lifecycle.State.STARTED
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("airtouch", "AirTouch", NotificationManager.IMPORTANCE_LOW)
        )
        startForeground(1, notice(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA)
        val options = GestureRecognizer.GestureRecognizerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath("gesture_recognizer.task").build())
            .setRunningMode(RunningMode.LIVE_STREAM)
            .setNumHands(1)
            .setResultListener { result, input -> handle(result); if (!paused) Gestures.check(this, result, input.width, input.height) }
            .build()
        recognizer = GestureRecognizer.createFromOptions(this, options)
        AirTouchAccessibility.cameraCheck = { main.post { updateCamera() } }
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            provider = future.get()
            main.post(watch)
        }, ContextCompat.getMainExecutor(this))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        userPaused = if (intent?.action == "toggle") !userPaused else false
        autoSlept = false
        refreshNotice()
        updateCamera()
        return START_STICKY
    }

    private fun updateCamera() {
        val p = provider ?: return
        val want = !userPaused && !AirTouchAccessibility.lockScreenShowing &&
            SystemClock.uptimeMillis() > AirTouchAccessibility.yieldUntil &&
            getSystemService(PowerManager::class.java).isInteractive &&
            !getSystemService(KeyguardManager::class.java).isKeyguardLocked
        if (want == bound) return
        bound = want
        p.unbindAll()
        if (!want) {
            release()
            return
        }
        boundAt = SystemClock.uptimeMillis()
        val analysis = ImageAnalysis.Builder()
            .setTargetResolution(Size(480, 360))
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .build()
        analysis.setAnalyzer(executor) { analyze(it) }
        p.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, analysis)
    }

    private fun analyze(proxy: ImageProxy) {
        val now = SystemClock.uptimeMillis()
        val gap = if (paused || now - lastHand > 2000) IDLE_GAP else ACTIVE_GAP
        if (now - lastFrame < gap) {
            proxy.close()
            return
        }
        lastFrame = now
        val raw = proxy.toBitmap()
        val m = Matrix().apply {
            postRotate(proxy.imageInfo.rotationDegrees.toFloat())
            postScale(-1f, 1f)
        }
        val bitmap = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
        proxy.close()
        if (now - lightCheck > 3000) {
            lightCheck = now
            checkLight(bitmap, now)
        }
        recognizer?.recognizeAsync(BitmapImageBuilder(bitmap).build(), now)
    }

    private fun checkLight(b: Bitmap, now: Long) {
        var total = 0
        for (i in 0 until 10) for (j in 0 until 10) {
            val c = b.getPixel(b.width * i / 10, b.height * j / 10)
            total += (Color.red(c) + Color.green(c) + Color.blue(c)) / 3
        }
        if (total / 100 < 45 && now - darkWarned > 60000) {
            darkWarned = now
            say("Low light: tracking may be less accurate")
        }
    }

    private fun release() {
        if (dragging) AirTouchAccessibility.instance?.dragEnd()
        dragging = false
        pinching = false
        scrollDir = 0
        history.clear()
        AirTouchAccessibility.instance?.hideCursor()
    }

    private fun aim(x: Float, y: Float, now: Long) {
        if (now - aimTime > 200) {
            rawX = x
            rawY = y
            speedX = 0f
            speedY = 0f
        }
        val dt = ((now - aimTime).coerceIn(10L, 100L)) / 1000f
        aimTime = now
        fun alpha(cutoff: Float) = 1f / (1f + 1f / (6.283f * cutoff * dt))
        speedX += alpha(1f) * ((x - rawX) / dt - speedX)
        speedY += alpha(1f) * ((y - rawY) / dt - speedY)
        rawX = x
        rawY = y
        fx += alpha(1.2f + 0.004f * abs(speedX)) * (x - fx)
        fy += alpha(1.2f + 0.004f * abs(speedY)) * (y - fy)
    }

    private fun media(key: Int) {
        val audio = getSystemService(AudioManager::class.java)
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
    }

    private fun volume(direction: Int) = getSystemService(AudioManager::class.java)
        .adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)

    private fun handle(result: GestureRecognizerResult) {
        val service = AirTouchAccessibility.instance ?: return
        val now = SystemClock.uptimeMillis()
        if (setupLow < 10f && now > Extras.setupUntil) {
            val value = (setupLow + 0.1f).coerceIn(0.22f, 0.42f)
            Extras.setPinch(this, value)
            setupLow = 10f
            say("Pinch saved")
        }
        if (result.gestures().isEmpty() || result.landmarks().isEmpty() || result.worldLandmarks().isEmpty()) {
            if (pinching && now - lastHand < 300) return
            palmSince = 0L
            release()
            return
        }
        lastHand = now
        val name = result.gestures()[0][0].categoryName()
        val hand = result.landmarks()[0]
        val w = service.screenW
        val h = service.screenH
        val index = hand[8]
        val knuckle = hand[5]

        val p = result.worldLandmarks()[0]
        fun gapOf(a: Int, b: Int): Float {
            val x = p[a].x() - p[b].x()
            val y = p[a].y() - p[b].y()
            val z = p[a].z() - p[b].z()
            return sqrt(x * x + y * y + z * z)
        }
        val palm = maxOf(gapOf(0, 9), 0.01f)
        val ratio = gapOf(4, 8) / palm
        val reach = gapOf(0, 8) / palm
        val closing = ratio < prevRatio - 0.08f
        prevRatio = ratio

        // During pinch setup only measure, do not act
        if (now < Extras.setupUntil) {
            if (reach > 1.1f) setupLow = minOf(setupLow, ratio)
            return
        }
        val pinchOn = Extras.pinchOn(this)
        val pinchOff = pinchOn + 0.15f

        val twoFingers = reach > 1.5f && gapOf(0, 12) / palm > 1.5f &&
            gapOf(0, 16) / palm < 1.4f && gapOf(0, 20) / palm < 1.4f &&
            gapOf(8, 12) / palm < TOGETHER

        if (name == "Open_Palm" && !pinching && now - pinchEnd > 1000) {
            if (palmSince == 0L) palmSince = now
            if (!palmUsed && now - palmSince > 700) {
                paused = !paused
                palmUsed = true
            }
        } else {
            palmSince = 0L
            palmUsed = false
        }
        if (fx < 0f) {
            fx = w / 2
            fy = h / 2
        }
        if (paused) {
            service.hideCursor()
            return
        }

        if (twoFingers && !pinching) {
            val dx = (index.x() - knuckle.x()) * 0.75f
            val dy = index.y() - knuckle.y()
            val dir = when {
                maxOf(abs(dx), abs(dy)) < 0.08f -> 0
                abs(dy) > abs(dx) -> if (dy < 0) 1 else 2
                else -> if (dx < 0) 3 else 4
            }
            if (dir != scrollDir) {
                scrollDir = dir
                scrollSince = now
            }
            service.setTarget(fx, fy, 0)
            if (dir != 0 && now - scrollSince > 200 && now - lastAction > 900) {
                when (dir) {
                    1 -> service.swipe(w / 2, h * 0.3f, h * 0.7f)
                    2 -> service.swipe(w / 2, h * 0.7f, h * 0.3f)
                    else -> Extras.swipeSide(service, dir == 3)
                }
                lastAction = now
            }
            return
        }
        scrollDir = 0

        if (!pinching && ratio < pinchOn && reach > 1.1f) {
            pinching = true
            openFrames = 0
            pinchStart = now
            val before = history.firstOrNull()
            if (before != null) {
                fx = before.second
                fy = before.third
            }
            startX = fx
            startY = fy
            knuckleX = knuckle.x()
            knuckleY = knuckle.y()
        }
        if (pinching) {
            openFrames = if (ratio > pinchOff) openFrames + 1 else 0
            if (openFrames >= 2) {
                if (dragging) service.dragEnd() else Extras.tap(service, startX, startY)
                pinching = false
                dragging = false
                pinchEnd = now
                history.clear()
                service.setTarget(fx, fy, 0)
                return
            }
            val dx = knuckle.x() - knuckleX
            val dy = knuckle.y() - knuckleY
            val moved = hypot(dx, dy) > DRAG_MOVE
            val held = now - pinchStart > HOLD_MS
            if (!dragging && openFrames == 0 && (moved || held)) {
                dragging = true
                service.dragStart(startX, startY, !moved)
            }
            if (dragging) {
                val x = (startX + dx / 0.5f * w).coerceIn(0f, w - 1)
                val y = (startY + dy / 0.45f * h).coerceIn(0f, h - 1)
                aim(x, y, now)
                service.dragMove(fx, fy)
            }
            service.setTarget(fx, fy, 1)
            return
        }

        val settled = now - pinchEnd > 300
        if (name == "Pointing_Up" && ratio > AIM_FREEZE && !closing && settled) {
            val x = ((index.x() - 0.25f) / 0.5f).coerceIn(0f, 1f) * (w - 1)
            val y = ((index.y() - 0.25f) / 0.45f).coerceIn(0f, 1f) * (h - 1)
            aim(x, y, now)
            history.addLast(Triple(now, fx, fy))
        }
        while (history.size > 1 && now - history.first().first > 300) history.removeFirst()
        service.setTarget(fx, fy, 0)

        if (now - lastAction < 900 || now - pinchEnd < 600) return
        when (name) {
            "Closed_Fist" -> service.goBack()
            "Victory" -> service.goHome()
            "Thumb_Up" -> volume(AudioManager.ADJUST_RAISE)
            "Thumb_Down" -> volume(AudioManager.ADJUST_LOWER)
            "ILoveYou" -> media(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            else -> return
        }
        lastAction = now
    }

    override fun onDestroy() {
        AirTouchAccessibility.cameraCheck = null
        main.removeCallbacks(watch)
        registry.currentState = Lifecycle.State.DESTROYED
        provider?.unbindAll()
        recognizer?.close()
        executor.shutdown()
        release()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
