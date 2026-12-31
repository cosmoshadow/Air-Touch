package com.boss.airtouch

import android.app.Activity
import android.os.Bundle
import android.widget.SeekBar

class CursorActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = Ui.page(this)
        val styles = arrayOf("Arrow", "Ring")
        val colors = listOf(
            "Black" to 0xFF000000, "White" to 0xFFFFFFFF, "Red" to 0xFFD32F2F, "Blue" to 0xFF1565C0,
            "Green" to 0xFF2E7D32, "Purple" to 0xFF6A1B9A, "Gold" to 0xFFB8860B
        )
        val chosen = Ui.text(this, "", 18f)
        fun show() {
            val c = colors.firstOrNull { it.second.toInt() == Prefs.color(this) }?.first ?: "Black"
            chosen.text = "Selected: " + c + " " + styles[Prefs.style(this).coerceIn(0, 1)]
        }
        page.addView(Ui.text(this, "Cursor", 34f))
        page.addView(chosen)
        styles.forEachIndexed { i, n ->
            page.addView(Ui.button(this, n) { Prefs.setStyle(this, i); show() })
        }
        page.addView(Ui.text(this, "Color", 22f))
        colors.forEach { (n, v) ->
            page.addView(Ui.button(this, n) { Prefs.setColor(this, v.toInt()); show() })
        }
        page.addView(Ui.text(this, "Size", 22f))
        page.addView(SeekBar(this).apply {
            max = 120
            progress = Prefs.size(this@CursorActivity) - 60
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(b: SeekBar?, v: Int, user: Boolean) =
                    Prefs.setSize(this@CursorActivity, v + 60)
                override fun onStartTrackingTouch(b: SeekBar?) {}
                override fun onStopTrackingTouch(b: SeekBar?) {}
            })
        })
        show()
    }
}
