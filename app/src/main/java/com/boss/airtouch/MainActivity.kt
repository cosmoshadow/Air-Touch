package com.boss.airtouch

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private val gold = 0xFFE8D5A3.toInt()
    private val names = arrayOf("Obsidian arrow", "Crimson chrome", "Violet slash", "Glove hand")

    private fun rounded(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = 36f
    }

    private fun label(value: String, size: Float, color: Int) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        gravity = Gravity.CENTER
        setPadding(0, 24, 0, 24)
    }

    private fun button(value: String, action: () -> Unit) = Button(this).apply {
        text = value
        isAllCaps = false
        textSize = 16f
        setTextColor(gold)
        background = rounded(0xFF1E1E24.toInt())
        stateListAnimator = null
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = 24 }
        setOnClickListener { action() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(64, 120, 64, 120)
        }

        layout.addView(label("AirTouch", 36f, gold))
        layout.addView(label("Control your phone with your hand", 15f, 0xFF9A9AA5.toInt()))

        layout.addView(button("Allow camera") {
            requestPermissions(
                arrayOf(Manifest.permission.CAMERA, Manifest.permission.POST_NOTIFICATIONS),
                1
            )
        })
        layout.addView(button("Accessibility settings") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        layout.addView(button("Start") {
            if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                startForegroundService(Intent(this, GestureService::class.java))
                if (!Prefs.isCalibrated(this)) {
                    startActivity(Intent(this, CalibrationActivity::class.java))
                }
            } else {
                Toast.makeText(this, "Allow the camera first", Toast.LENGTH_SHORT).show()
            }
        })
        layout.addView(button("Stop") {
            stopService(Intent(this, GestureService::class.java))
        })
        layout.addView(button("Calibrate (tap Start first)") {
            startActivity(Intent(this, CalibrationActivity::class.java))
        })

        val chosen = label("Cursor: " + names[Prefs.style(this)], 18f, gold)
        layout.addView(chosen)
        for (i in names.indices) {
            layout.addView(button(names[i]) {
                Prefs.setStyle(this, i)
                chosen.text = "Cursor: " + names[i]
            })
        }

        layout.addView(label("Cursor size", 18f, gold))
        layout.addView(SeekBar(this).apply {
            max = 120
            progress = Prefs.size(this@MainActivity) - 60
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
                    Prefs.setSize(this@MainActivity, value + 60)
                }
                override fun onStartTrackingTouch(bar: SeekBar?) {}
                override fun onStopTrackingTouch(bar: SeekBar?) {}
            })
        })

        layout.addView(label(
            "Point: move\nPinch: tap\nFist: back\nVictory: home\nThumbs: scroll\nOpen palm: pause",
            14f, 0xFF9A9AA5.toInt()
        ))

        setContentView(ScrollView(this).apply {
            setBackgroundColor(0xFF101014.toInt())
            addView(layout)
        })
    }
}
