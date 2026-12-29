package com.boss.airtouch

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.IBinder
import android.os.SystemClock
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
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

    private val executor = Executors.newSingleThreadExecutor()
    private var recognizer: GestureRecognizer? = null

    private var paused = false
    private var cursorX = 0.5f
    private var cursorY = 0.5f
    private var lastAction = 0L

    override fun onCreate() {
        super.onCreate()
        registry.currentState = Lifecycle.State.STARTED
        startAsForeground()
        setupRecognizer()
        startCamera()
    }

    private fun startAsForeground() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel("airtouch", "AirTouch", NotificationManager.IMPORTANCE_LOW)
        )
        val notification = Notification.Builder(this, "airtouch")
            .setContentTitle("AirTouch is running")
            .setContentText("Watching for hand gestures")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .build()
        startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA)
    }

    private fun setupRecognizer() {
        val options = GestureRecognizer.GestureRecognizerOptions.builder()
            .setBaseOptions(
                BaseOptions.builder().setModelAssetPath("gesture_recognizer.task").build()
            )
            .setRunningMode(RunningMode.LIVE_STREAM)
            .setNumHands(1)
            .setResultListener { result, _ -> handle(result) }
            .build()
        recognizer = GestureRecognizer.createFromOptions(this, options)
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val provider = future.get()
            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .build()
            analysis.setAnalyzer(executor) { proxy -> analyze(proxy) }
            provider.unbindAll()
            provider.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, analysis)
        }, ContextCompat.getMainExecutor(this))
    }

    private fun analyze(proxy: ImageProxy) {
        val raw = proxy.toBitmap()
        val matrix = Matrix().apply {
            postRotate(proxy.imageInfo.rotationDegrees.toFloat())
            postScale(-1f, 1f)
        }
        val bitmap = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
        proxy.close()
        recognizer?.recognizeAsync(BitmapImageBuilder(bitmap).build(), SystemClock.uptimeMillis())
    }

    private fun ready(gapMs: Long): Boolean {
        val now = SystemClock.uptimeMillis()
        if (now - lastAction < gapMs) return false
        lastAction = now
        return true
    }

    private fun handle(result: GestureRecognizerResult) {
        val service = AirTouchAccessibility.instance ?: return
        val gestures = result.gestures()
        val hands = result.landmarks()
        if (gestures.isEmpty() || hands.isEmpty()) return

        val name = gestures[0][0].categoryName()
        val hand = hands[0]
        val metrics = resources.displayMetrics
        val w = metrics.widthPixels.toFloat()
        val h = metrics.heightPixels.toFloat()

        if (name == "Open_Palm") {
            if (ready(1500)) paused = !paused
            return
        }
        if (paused) return

        val thumb = hand[4]
        val index = hand[8]
        val pinch = hypot(thumb.x() - index.x(), thumb.y() - index.y()) < 0.05f

        cursorX = ((index.x() - 0.2f) / 0.6f).coerceIn(0f, 1f)
        cursorY = ((index.y() - 0.2f) / 0.6f).coerceIn(0f, 1f)

        if (pinch) {
            if (ready(800)) service.tap(cursorX * w, cursorY * h)
            return
        }

        when (name) {
            "Closed_Fist" -> if (ready(1000)) service.goBack()
            "Victory" -> if (ready(1000)) service.goHome()
            "Thumb_Up" -> if (ready(700)) service.swipe(w / 2, h * 0.3f, w / 2, h * 0.7f)
            "Thumb_Down" -> if (ready(700)) service.swipe(w / 2, h * 0.7f, w / 2, h * 0.3f)
        }
    }

    override fun onDestroy() {
        registry.currentState = Lifecycle.State.DESTROYED
        recognizer?.close()
        executor.shutdown()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
