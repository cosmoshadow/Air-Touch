package com.boss.airtouch

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.*
import android.util.Size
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
import kotlin.math.hypot

class GestureService : Service(), LifecycleOwner {
    private val registry = LifecycleRegistry(this)
    override val lifecycle: Lifecycle get() = registry
    private var recognizer: GestureRecognizer? = null
    private var provider: ProcessCameraProvider? = null
    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var bound = false
    private var userPaused = false

    private var paused = false
    private var lastHand = 0L
    private var lastFrame = 0L
    private var lastAction = 0L
    private var palmSince = 0L
    private var palmUsed = false
    private var pinchEnd = 0L

    private var fx = -1f
    private var fy = -1f
    private var pinching = false
    private var dragging = false
    private var pinchStart = 0L
    private var startX = 0f
    private var startY = 0f
    private var midX = 0f
    private var midY = 0f

    private val watch = object : Runnable {
        override fun run() {
            updateCamera()
            main.postDelayed(this, 500)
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
            .setResultListener { result, _ -> handle(result) }
            .build()
        recognizer = GestureRecognizer.createFromOptions(this, options)
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            provider = future.get()
            main.post(watch)
        }, ContextCompat.getMainExecutor(this))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "toggle") {
            userPaused = !userPaused
            getSystemService(NotificationManager::class.java).notify(1, notice())
            updateCamera()
        }
        return START_STICKY
    }

    private fun updateCamera() {
        val p = provider ?: return
        val want = !userPaused && !AirTouchAccessibility.lockScreenShowing &&
            getSystemService(PowerManager::class.java).isInteractive &&
            !getSystemService(KeyguardManager::class.java).isKeyguardLocked
        if (want == bound) return
        bound = want
        p.unbindAll()
        if (!want) {
            release()
            return
        }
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
        val gap = if (paused || now - lastHand > 2000) 250L else 33L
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
        recognizer?.recognizeAsync(BitmapImageBuilder(bitmap).build(), now)
    }

    private fun release() {
        if (dragging) AirTouchAccessibility.instance?.dragEnd()
        dragging = false
        pinching = false
        AirTouchAccessibility.instance?.hideCursor()
    }

    private fun handle(result: GestureRecognizerResult) {
        val service = AirTouchAccessibility.instance ?: return
        if (result.gestures().isEmpty() || result.landmarks().isEmpty()) {
            palmSince = 0L
            release()
            return
        }
        val now = SystemClock.uptimeMillis()
        lastHand = now
        val name = result.gestures()[0][0].categoryName()
        val hand = result.landmarks()[0]
        val w = service.screenW
        val h = service.screenH
        val index = hand[8]
        val thumb = hand[4]
        val size = maxOf(hypot(hand[0].x() - hand[9].x(), hand[0].y() - hand[9].y()), 0.01f)
        val ratio = hypot(index.x() - thumb.x(), index.y() - thumb.y()) / size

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

        val mx = (index.x() + thumb.x()) / 2
        val my = (index.y() + thumb.y()) / 2
        if (!pinching && ratio < 0.3f) {
            pinching = true
            pinchStart = now
            startX = fx
            startY = fy
            midX = mx
            midY = my
        }
        if (pinching) {
            val x = (startX + (mx - midX) / 0.5f * w).coerceIn(0f, w - 1)
            val y = (startY + (my - midY) / 0.45f * h).coerceIn(0f, h - 1)
            val moved = hypot(x - startX, y - startY)
            if (!dragging && (now - pinchStart > 450 || moved > w * 0.12f)) {
                dragging = true
                service.dragStart(startX, startY)
            }
            if (dragging) {
                fx = x
                fy = y
                service.dragMove(x, y)
            }
            service.setTarget(fx, fy, 1)
            if (ratio > 0.5f) {
                if (dragging) service.dragEnd() else service.tap(startX, startY)
                pinching = false
                dragging = false
                pinchEnd = now
            }
            return
        }

        if (name == "Pointing_Up" && ratio > 0.55f) {
            val x = ((index.x() - 0.25f) / 0.5f).coerceIn(0f, 1f) * (w - 1)
            val y = ((index.y() - 0.25f) / 0.45f).coerceIn(0f, 1f) * (h - 1)
            val a = (0.15f + hypot(x - fx, y - fy) / 200f).coerceAtMost(0.9f)
            fx += (x - fx) * a
            fy += (y - fy) * a
        }
        service.setTarget(fx, fy, 0)

        if (now - lastAction < 900) return
        when (name) {
            "Closed_Fist" -> service.goBack()
            "Victory" -> service.goHome()
            "Thumb_Up" -> service.swipe(w / 2, h * 0.3f, h * 0.7f)
            "Thumb_Down" -> service.swipe(w / 2, h * 0.7f, h * 0.3f)
            else -> return
        }
        lastAction = now
    }

    override fun onDestroy() {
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
