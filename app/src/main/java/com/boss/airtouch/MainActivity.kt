package com.boss.airtouch

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.widget.Button
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private lateinit var status: TextView

    private fun say(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = Ui.page(this)
        page.addView(Ui.text(this, "AirTouch", 40f))
        status = Ui.text(this, "", 16f)
        page.addView(status)
        page.addView(Ui.button(this, "Allow camera") {
            requestPermissions(arrayOf(Manifest.permission.CAMERA, Manifest.permission.POST_NOTIFICATIONS), 1)
        })
        page.addView(Ui.button(this, "Accessibility") { keepRunningDialog() })
        page.addView(Ui.button(this, "Start") {
            if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                startForegroundService(Intent(this, GestureService::class.java))
            } else {
                say("Allow the camera first")
            }
        })
        page.addView(Ui.button(this, "Stop") { stopService(Intent(this, GestureService::class.java)) })
        page.addView(Ui.button(this, "Cursor") { startActivity(Intent(this, CursorActivity::class.java)) })
        page.addView(Ui.button(this, "Sync gestures") { Gestures.sync(this) })
        page.addView(Ui.button(this, "Pinch setup") {
            Extras.setupUntil = SystemClock.uptimeMillis() + 8000
            say("With AirTouch started, pinch and open 5 times now")
        })
        lateinit var sound: Button
        fun soundLabel() = if (Extras.sound(this)) "Tap sound: On" else "Tap sound: Off"
        sound = Ui.button(this, soundLabel()) {
            Extras.toggleSound(this)
            sound.text = soundLabel()
        }
        page.addView(sound)
        page.addView(Ui.text(this, "Point: move\nPinch: tap\nHold pinch: drag\nFist: back\nV sign: home\nTwo fingers up or down: scroll\nTwo fingers left or right: swipe\nThumb up or down: volume\nILoveYou sign: play or pause\nOpen palm: pause", 16f))
    }

    private fun keepRunningDialog() {
        AlertDialog.Builder(this)
            .setTitle("Keep AirTouch running")
            .setMessage("1. Turn on Autostart (if your phone has it).\n2. Set battery to No restrictions.")
            .setNegativeButton("Open app settings") { _, _ ->
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + packageName)))
            }
            .setPositiveButton("Continue to Accessibility") { _, _ ->
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
            .show()
    }

    override fun onResume() {
        super.onResume()
        val on = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?.contains(packageName) == true
        status.text = if (on) "● Accessibility is on" else "○ Accessibility is off"
    }
}
