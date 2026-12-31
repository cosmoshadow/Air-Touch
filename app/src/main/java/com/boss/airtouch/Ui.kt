package com.boss.airtouch

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.widget.*

object Ui {
    private fun font(a: Activity): Typeface =
        try { Typeface.createFromAsset(a.assets, "tinos.ttf") } catch (e: Exception) { Typeface.SERIF }

    private fun shape(fill: Int) = GradientDrawable().apply {
        setColor(fill)
        setStroke(3, Color.BLACK)
        cornerRadius = 50f
    }

    fun page(a: Activity): LinearLayout {
        val l = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(64, 140, 64, 100)
        }
        a.setContentView(ScrollView(a).apply {
            setBackgroundColor(Color.WHITE)
            addView(l)
        })
        return l
    }

    fun text(a: Activity, value: String, size: Float) = TextView(a).apply {
        text = value
        textSize = size
        typeface = font(a)
        setTextColor(Color.BLACK)
        gravity = Gravity.CENTER
        setPadding(0, 20, 0, 20)
    }

    fun button(a: Activity, value: String, action: () -> Unit) = Button(a).apply {
        text = value
        isAllCaps = false
        textSize = 18f
        typeface = font(a)
        setTextColor(Color.BLACK)
        background = shape(Color.WHITE)
        stateListAnimator = null
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = 28 }
        setOnTouchListener { _, e ->
            val down = e.action == MotionEvent.ACTION_DOWN
            if (down || e.action == MotionEvent.ACTION_UP || e.action == MotionEvent.ACTION_CANCEL) {
                background = shape(if (down) Color.BLACK else Color.WHITE)
                setTextColor(if (down) Color.WHITE else Color.BLACK)
                animate().scaleX(if (down) 0.96f else 1f).scaleY(if (down) 0.96f else 1f).setDuration(120).start()
            }
            false
        }
        setOnClickListener { action() }
    }
}
