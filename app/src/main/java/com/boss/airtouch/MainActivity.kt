package com.boss.airtouch

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
        }

        val title = TextView(this).apply {
            text = "AirTouch"
            textSize = 32f
            gravity = Gravity.CENTER
        }

        val help = TextView(this).apply {
            text = "1. Allow the camera.\n2. Turn on AirTouch in Accessibility.\n3. Start.\n\n" +
                "Point up: move cursor\nPinch: tap\nFist: back\nVictory: home\n" +
                "Thumb up: scroll up\nThumb down: scroll down\nOpen palm: pause or resume"
            textSize = 16f
            setPadding(0, 32, 0, 32)
        }

        val permButton = Button(this).apply {
            text = "1. Allow camera"
            setOnClickListener {
                requestPermissions(
                    arrayOf(Manifest.permission.CAMERA, Manifest.permission.POST_NOTIFICATIONS),
                    1
                )
            }
        }

        val accButton = Button(this).apply {
            text = "2. Open Accessibility settings"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }

        val startButton = Button(this).apply {
            text = "3. Start AirTouch"
            setOnClickListener {
                if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                    startForegroundService(Intent(this@MainActivity, GestureService::class.java))
                }
            }
        }

        val stopButton = Button(this).apply {
            text = "Stop AirTouch"
            setOnClickListener {
                stopService(Intent(this@MainActivity, GestureService::class.java))
            }
        }

        layout.addView(title)
        layout.addView(help)
        layout.addView(permButton)
        layout.addView(accButton)
        layout.addView(startButton)
        layout.addView(stopButton)
        setContentView(layout)
    }
}
