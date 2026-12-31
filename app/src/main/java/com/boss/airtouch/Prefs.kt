package com.boss.airtouch

import android.content.Context

object Prefs {
    private fun sp(c: Context) = c.getSharedPreferences("airtouch", Context.MODE_PRIVATE)
    fun style(c: Context) = sp(c).getInt("style", 0)
    fun setStyle(c: Context, v: Int) = sp(c).edit().putInt("style", v).apply()
    fun size(c: Context) = sp(c).getInt("size", 100)
    fun setSize(c: Context, v: Int) = sp(c).edit().putInt("size", v).apply()
    fun color(c: Context) = sp(c).getInt("color", 0xFF000000.toInt())
    fun setColor(c: Context, v: Int) = sp(c).edit().putInt("color", v).apply()
}
