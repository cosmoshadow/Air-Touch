package com.boss.airtouch

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import com.google.mediapipe.tasks.vision.gesturerecognizer.GestureRecognizerResult
import org.json.JSONObject
import java.io.File
import java.net.URL
import kotlin.math.sqrt

object Gestures {
    private const val LINK = "https://raw.githubusercontent.com/cosmoshadow/Air-Touch/main/gestures.json"
    private const val MATCH = 0.15f   // raise if gestures are missed, lower if wrong ones fire

    private class Item(val name: String, val action: String, val points: FloatArray)
    private var items: List<Item>? = null
    private var current = ""
    private var since = 0L
    private var fired = false

    private fun parse(text: String): List<Item> {
        val list = JSONObject(text).getJSONArray("gestures")
        return (0 until list.length()).map { i ->
            val o = list.getJSONObject(i)
            val p = o.getJSONArray("points")
            require(p.length() == 63)
            Item(o.getString("name"), o.getString("action"), FloatArray(63) { p.getDouble(it).toFloat() })
        }
    }

    fun sync(c: Context) {
        val app = c.applicationContext
        Thread {
            val message = try {
                val text = URL(LINK).readText()
                val loaded = parse(text)
                File(app.filesDir, "gestures.json").writeText(text)
                items = loaded
                "Synced " + loaded.size + " samples"
            } catch (e: Exception) {
                "Sync failed. Check gestures.json and your internet."
            }
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(app, message, Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    private fun load(c: Context): List<Item> = items ?: try {
        parse(File(c.filesDir, "gestures.json").readText())
    } catch (e: Exception) {
        emptyList<Item>()
    }.also { items = it }

    fun check(c: Context, result: GestureRecognizerResult, width: Int, height: Int) {
        val list = load(c)
        if (list.isEmpty() || result.landmarks().isEmpty()) {
            current = ""
            return
        }
        val hand = result.landmarks()[0]
        val w = hand[0]
        val live = FloatArray(63)
        var scale = 0f
        for (i in 0 until 21) {
            // Un-mirror x so it matches the website
            val x = -(hand[i].x() - w.x()) * width
            val y = (hand[i].y() - w.y()) * height
            val z = (hand[i].z() - w.z()) * width
            live[i * 3] = x
            live[i * 3 + 1] = y
            live[i * 3 + 2] = z
            scale = maxOf(scale, sqrt(x * x + y * y + z * z))
        }
        if (scale == 0f) return

        var best: Item? = null
        var bestDistance = MATCH
        for (item in list) {
            var total = 0f
            for (i in 0 until 63) {
                val d = live[i] / scale - item.points[i]
                total += d * d
            }
            val distance = sqrt(total / 63)
            if (distance < bestDistance) {
                bestDistance = distance
                best = item
            }
        }

        val now = SystemClock.uptimeMillis()
        val name = best?.name ?: ""
        if (name != current) {
            current = name
            since = now
            fired = false
        }
        if (best == null || fired || now - since < 600) return
        fired = true
        val action = when (best.action) {
            "back" -> AccessibilityService.GLOBAL_ACTION_BACK
            "home" -> AccessibilityService.GLOBAL_ACTION_HOME
            "recents" -> AccessibilityService.GLOBAL_ACTION_RECENTS
            "notifications" -> AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
            "screenshot" -> 9
            "lock" -> 8
            else -> return
        }
        AirTouchAccessibility.instance?.performGlobalAction(action)
    }
}
