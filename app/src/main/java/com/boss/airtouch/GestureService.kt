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
import android.util.Size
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

    private var recognizer: GestureRecognizer? = null
    private val executor = Executors.newSingleThreadExecutor()
    private var paused = false
    private var cursorX = 0f
    private var cursorY = 0f
    private var lastAction = 0L
    private var lastToggle = 0L
    private var lastTap = 0L

    override fun onCreate() {
        super.onCreate()
        registry.currentState = Lifecycle.State.STARTED

        cursorX = resources.displayMetrics.widthPixels / 2f
        cursorY = resources.displayMetrics.heightPixels / 2f

        val channel = NotificationChannel("airtouch", "AirTouch", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        val notification = Notification.Builder(this, "airtouch")
            .setContentTitle("AirTouch is watching your hand")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .build()
        startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA)

        val options = GestureRecognizer.GestureRecognizerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath("gesture_recognizer.task").build())
            .setRunningMode(RunningMode.LIVE_STREAM)
            .setNumHands(1)
            .setResultListener { result, _ -> handle(result) }
            .build()
        recognizer = GestureRecognizer.createFromOptions(this, options)

        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            val provider = providerFuture.get()
            val analysis = ImageAnalysis.Builder()
                .setTargetResolution(Size(480, 360))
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
        val image = BitmapImageBuilder(bitmap).build()
        recognizer?.recognizeAsync(image, SystemClock.uptimeMillis())
    }

    private fun handle(result: GestureRecognizerResult) {
        val service = AirTouchAccessibility.instance ?: return
        if (result.gestures().isEmpty() || result.landmarks().isEmpty()) {
            service.hideCursor()
            return
        }

        val name = result.gestures()[0][0].categoryName()
        val hand = result.landmarks()[0]
        val now = SystemClock.uptimeMillis()
        val metrics = resources.displayMetrics
        val w = metrics.widthPixels.toFloat()
        val h = metrics.heightPixels.toFloat()

        if (name == "Open_Palm" && now - lastToggle > 1500) {
            paused = !paused
            lastToggle = now
        }
        if (paused) {
            service.showCursor(cursorX, cursorY, 2)
            return
        }

        val index = hand[8]
        val thumb = hand[4]
        val pinch = hypot(index.x() - thumb.x(), index.y() - thumb.y()) < 0.05f

        if (name == "Pointing_Up") {
            val targetX = ((index.x() - 0.2f) / 0.6f).coerceIn(0f, 1f) * w
            val targetY = ((index.y() - 0.2f) / 0.6f).coerceIn(0f, 1f) * h
            cursorX += (targetX - cursorX) * 0.35f
            cursorY += (targetY - cursorY) * 0.35f
        }

        service.showCursor(cursorX, cursorY, if (pinch) 1 else 0)

        if (pinch && now - lastTap > 800) {
            lastTap = now
            service.tap(cursorX, cursorY)
            return
        }

        if (now - lastAction < 900) return
        when (name) {
            "Closed_Fist" -> service.goBack()
            "Victory" -> service.goHome()
            "Thumb_Up" -> service.swipe(w / 2, h * 0.3f, w / 2, h * 0.7f)
            "Thumb_Down" -> service.swipe(w / 2, h * 0.7f, w / 2, h * 0.3f)
            else -> return
        }
        lastAction = now
    }

    override fun onDestroy() {
        registry.currentState = Lifecycle.State.DESTROYED
        recognizer?.close()
        executor.shutdown()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
