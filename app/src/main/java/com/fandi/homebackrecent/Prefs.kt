package com.fandi.homebackrecent

import android.content.Context

enum class Mode { AUTO, ACCESSIBILITY, SHIZUKU, ROOT }

object Prefs {
    private fun sp(c: Context) = c.getSharedPreferences("hbr", Context.MODE_PRIVATE)

    fun mode(c: Context): Mode =
        runCatching { Mode.valueOf(sp(c).getString("mode", Mode.AUTO.name)!!) }.getOrDefault(Mode.AUTO)

    fun setMode(c: Context, m: Mode) = sp(c).edit().putString("mode", m.name).apply()

    fun iosRecents(c: Context) = sp(c).getBoolean("ios_recents", true)
    fun setIosRecents(c: Context, v: Boolean) = sp(c).edit().putBoolean("ios_recents", v).apply()

    /** Lebar bar dalam persen lebar layar (20..70). */
    fun pillWidthPercent(c: Context) = sp(c).getInt("pill_width", 36)
    fun setPillWidthPercent(c: Context, v: Int) = sp(c).edit().putInt("pill_width", v).apply()

    /** null = belum dicek, true/false = hasil cek root terakhir. */
    fun rootOk(c: Context): Boolean? = when (sp(c).getInt("root", -1)) {
        1 -> true
        0 -> false
        else -> null
    }

    fun setRootOk(c: Context, v: Boolean) = sp(c).edit().putInt("root", if (v) 1 else 0).apply()
}
