package com.boss.airtouch

import android.content.Context

object Prefs {
    private fun sp(c: Context) = c.getSharedPreferences("airtouch", Context.MODE_PRIVATE)

    fun style(c: Context) = sp(c).getInt("style", 0)
    fun setStyle(c: Context, v: Int) = sp(c).edit().putInt("style", v).apply()

    fun size(c: Context) = sp(c).getInt("size", 100)
    fun setSize(c: Context, v: Int) = sp(c).edit().putInt("size", v).apply()

    fun minX(c: Context) = sp(c).getFloat("minX", 0.15f)
    fun maxX(c: Context) = sp(c).getFloat("maxX", 0.85f)
    fun minY(c: Context) = sp(c).getFloat("minY", 0.15f)
    fun maxY(c: Context) = sp(c).getFloat("maxY", 0.85f)
    fun isCalibrated(c: Context) = sp(c).getBoolean("calibrated", false)

    fun setRange(c: Context, x1: Float, x2: Float, y1: Float, y2: Float) {
        sp(c).edit()
            .putFloat("minX", x1).putFloat("maxX", x2)
            .putFloat("minY", y1).putFloat("maxY", y2)
            .putBoolean("calibrated", true)
            .apply()
    }
}
