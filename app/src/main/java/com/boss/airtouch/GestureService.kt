package com.boss.airtouch

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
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

    companion object {
        const val FREEZE_ON = 0.45f
        const val FREEZE_OFF = 0.60f
        const val TAP_AT = 0.28f
        @Volatile var rawX = -1f
        @Volatile var rawY = -1f
        @Volatile var rawTime = 0L
        @Volatile var calibrating = false
    }

    private val registry = LifecycleRegistry(this)
    override val lifecycle: Lifecycle get() = registry

    private var recognizer: GestureRecognizer? = null
    private var cameraProvider: ProcessCameraProvider? = null
    private val executor = Executors.newSingleThreadExecutor()

    @Volatile private var screenOn = true
    @Volatile private var paused = false
    @Volatile private var lastHandTime = 0L
    private var lastFrame = 0L
    private var lastToggle = 0L
    private var lastAction = 0L
    private var lastTap = 0L

    private var haveFilter = false
    private var fx = 0f
    private var fy = 0f
    private var frozen = false
    private var frozenX = 0f
    private var frozenY = 0f
    private var tapped = false

    private val hx = FloatArray(4)
    private val hy = FloatArray(4)
    private var hi = 0
    private var hn = 0

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            if (i?.action == Intent.ACTION_SCREEN_OFF) {
                screenOn = false
                cameraProvider?.unbindAll()
                AirTouchAccessibility.instance?.hideCursor()
            } else if (i?.action == Intent.ACTION_SCREEN_ON) {
                screenOn = true
                bindCamera()
            }
        }
    }

    private fun push(x: Float, y: Float) {
        hx[hi] = x
        hy[hi] = y
        hi = (hi + 1) % 4
        if (hn < 4) hn++
    }

    override fun onCreate() {
        super.onCreate()
        registry.currentState = Lifecycle.State.STARTED

        val channel = NotificationChannel("airtouch", "AirTouch", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        val notification = Notification.Builder(this, "airtouch")
            .setContentTitle("AirTouch is watching your hand")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .build()
        startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA)

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        ContextCompat.registerReceiver(this, screenReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)

        val options = GestureRecognizer.GestureRecognizerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath("gesture_recognizer.task").build())
            .setRunningMode(RunningMode.LIVE_STREAM)
            .setNumHands(1)
            .setResultListener { result, _ -> handle(result) }
            .build()
        recognizer = GestureRecognizer.createFromOptions(this, options)

        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            cameraProvider = providerFuture.get()
            bindCamera()
        }, ContextCompat.getMainExecutor(this))
    }

    private fun bindCamera() {
        val provider = cameraProvider ?: return
        val analysis = ImageAnalysis.Builder()
            .setTargetResolution(Size(480, 360))
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .build()
        analysis.setAnalyzer(executor) { proxy -> analyze(proxy) }
        provider.unbindAll()
        provider.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, analysis)
    }

    private fun analyze(proxy: ImageProxy) {
        val now = SystemClock.uptimeMillis()
        val idle = paused || now - lastHandTime > 2000
        val gap = if (idle) 250L else 33L
        if (!screenOn || now - lastFrame < gap) {
            proxy.close()
            return
        }
        lastFrame = now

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
            haveFilter = false
            frozen = false
            tapped = false
            hn = 0
            return
        }

        val now = SystemClock.uptimeMillis()
        lastHandTime = now
        val name = result.gestures()[0][0].categoryName()
        val hand = result.landmarks()[0]
        rawX = hand[8].x()
        rawY = hand[8].y()
        rawTime = now
        if (calibrating) {
            service.hideCursor()
            return
        }
        val w = service.screenW
        val h = service.screenH

        if (name == "Open_Palm" && now - lastToggle > 1500) {
            paused = !paused
            lastToggle = now
        }
        if (paused) {
            service.setTarget(if (haveFilter) fx else w / 2, if (haveFilter) fy else h / 2, 2)
            return
        }

        val index = hand[8]
        val thumb = hand[4]
        val wrist = hand[0]
        val knuckle = hand[9]
        val handSize = hypot(wrist.x() - knuckle.x(), wrist.y() - knuckle.y())
        val ratio = hypot(index.x() - thumb.x(), index.y() - thumb.y()) / maxOf(handSize, 0.01f)

        val minX = Prefs.minX(this)
        val maxX = Prefs.maxX(this)
        val minY = Prefs.minY(this)
        val maxY = Prefs.maxY(this)
        val rx = ((index.x() - minX) / (maxX - minX)).coerceIn(0f, 1f) * w
        val ry = ((index.y() - minY) / (maxY - minY)).coerceIn(0f, 1f) * h

        if (!frozen && ratio < FREEZE_ON) {
            frozen = true
            tapped = false
            if (hn > 0) {
                val i = if (hn < 4) 0 else hi
                frozenX = hx[i]
                frozenY = hy[i]
            } else {
                frozenX = fx
                frozenY = fy
            }
        } else if (frozen && ratio > FREEZE_OFF) {
            frozen = false
            tapped = false
            fx = frozenX
            fy = frozenY
            hn = 0
        }

        if (!frozen && name == "Pointing_Up") {
            if (!haveFilter) {
                fx = rx
                fy = ry
                haveFilter = true
            }
            val d = hypot(rx - fx, ry - fy)
            val alpha = (0.12f + d / 150f).coerceAtMost(0.9f)
            fx += (rx - fx) * alpha
            fy += (ry - fy) * alpha
            push(fx, fy)
        }
        if (!haveFilter) {
            fx = w / 2
            fy = h / 2
            haveFilter = true
        }

        val px = if (frozen) frozenX else fx
        val py = if (frozen) frozenY else fy
        service.setTarget(px, py, if (frozen) 1 else 0)

        if (frozen) {
            if (!tapped && ratio < TAP_AT && now - lastTap > 600) {
                tapped = true
                lastTap = now
                service.tap(frozenX, frozenY)
            }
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
        unregisterReceiver(screenReceiver)
        registry.currentState = Lifecycle.State.DESTROYED
        cameraProvider?.unbindAll()
        recognizer?.close()
        executor.shutdown()
        AirTouchAccessibility.instance?.hideCursor()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
