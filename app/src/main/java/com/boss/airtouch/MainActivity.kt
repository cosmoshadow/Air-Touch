package com.boss.airtouch

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private lateinit var status: TextView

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
                Toast.makeText(this, "Allow the camera first", Toast.LENGTH_SHORT).show()
            }
        })
        page.addView(Ui.button(this, "Stop") { stopService(Intent(this, GestureService::class.java)) })
        page.addView(Ui.button(this, "Cursor") { startActivity(Intent(this, CursorActivity::class.java)) })
        page.addView(Ui.button(this, "Sync gestures") { Gestures.sync(this) })
        page.addView(Ui.text(this, "Point: move\nPinch: tap\nHold pinch: drag\nFist: back\nV sign: home\nTwo fingers together: scroll\nOpen palm: pause", 16f))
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
