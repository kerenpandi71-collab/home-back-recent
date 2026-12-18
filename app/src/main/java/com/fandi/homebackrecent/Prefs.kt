package com.fandi.homebackrecent

import android.content.Context
import android.content.SharedPreferences

enum class Mode(val label: String) {
    AUTO("Otomatis"),
    ACCESSIBILITY("Aksesibilitas"),
    SHIZUKU("Shizuku"),
    ROOT("Root")
}

enum class PillColor(val label: String) { AUTO("Otomatis (ikut layar)"), WHITE("Putih"), BLACK("Hitam") }

object Prefs {
    private var cached: SharedPreferences? = null
    private fun sp(c: Context): SharedPreferences =
        cached ?: c.applicationContext.getSharedPreferences("hbr", Context.MODE_PRIVATE).also { cached = it }

    fun mode(c: Context): Mode =
        runCatching { Mode.valueOf(sp(c).getString("mode", Mode.AUTO.name)!!) }.getOrDefault(Mode.AUTO)

    fun setMode(c: Context, m: Mode) = sp(c).edit().putString("mode", m.name).apply()

    fun action(c: Context, g: Gesture): GestureAction =
        runCatching { GestureAction.valueOf(sp(c).getString("g_" + g.name, g.default.name)!!) }
            .getOrDefault(g.default)

    fun setAction(c: Context, g: Gesture, a: GestureAction) =
        sp(c).edit().putString("g_" + g.name, a.name).apply()

    fun iosRecents(c: Context) = sp(c).getBoolean("ios_recents", true)
    fun setIosRecents(c: Context, v: Boolean) = sp(c).edit().putBoolean("ios_recents", v).apply()

    fun haptics(c: Context) = sp(c).getBoolean("haptics", true)
    fun setHaptics(c: Context, v: Boolean) = sp(c).edit().putBoolean("haptics", v).apply()

    fun showRam(c: Context) = sp(c).getBoolean("show_ram", true)
    fun setShowRam(c: Context, v: Boolean) = sp(c).edit().putBoolean("show_ram", v).apply()

    fun autostart(c: Context) = sp(c).getBoolean("autostart", false)
    fun setAutostart(c: Context, v: Boolean) = sp(c).edit().putBoolean("autostart", v).apply()

    /** Lebar bar dalam persen lebar layar (20..70). */
    fun pillWidthPercent(c: Context) = sp(c).getInt("pill_width", 34)
    fun setPillWidthPercent(c: Context, v: Int) = sp(c).edit().putInt("pill_width", v).apply()

    /** Ketebalan bar dalam dp (3..8). */
    fun pillThickness(c: Context) = sp(c).getInt("pill_thick", 5)
    fun setPillThickness(c: Context, v: Int) = sp(c).edit().putInt("pill_thick", v).apply()

    /** Jarak bar dari bawah dalam dp (2..24). */
    fun pillOffset(c: Context) = sp(c).getInt("pill_offset", 8)
    fun setPillOffset(c: Context, v: Int) = sp(c).edit().putInt("pill_offset", v).apply()

    /** Opasitas bar dalam persen (30..100). */
    fun pillOpacity(c: Context) = sp(c).getInt("pill_opacity", 92)
    fun setPillOpacity(c: Context, v: Int) = sp(c).edit().putInt("pill_opacity", v).apply()

    fun pillColor(c: Context): PillColor =
        runCatching { PillColor.valueOf(sp(c).getString("pill_color", PillColor.AUTO.name)!!) }
            .getOrDefault(PillColor.AUTO)

    fun setPillColor(c: Context, v: PillColor) = sp(c).edit().putString("pill_color", v.name).apply()

    fun locked(c: Context): Set<String> = sp(c).getStringSet("locked", emptySet())!!.toSet()
    fun isLocked(c: Context, pkg: String) = pkg in locked(c)
    fun toggleLock(c: Context, pkg: String): Boolean {
        val s = locked(c).toMutableSet()
        val now = if (pkg in s) { s.remove(pkg); false } else { s.add(pkg); true }
        sp(c).edit().putStringSet("locked", s).apply()
        return now
    }

    fun savedRecents(c: Context): List<String> =
        sp(c).getString("recents", "")!!.split(',').filter { it.isNotBlank() }

    fun saveRecents(c: Context, list: List<String>) =
        sp(c).edit().putString("recents", list.joinToString(",")).apply()

    fun savedDismissed(c: Context): Map<String, Long> =
        sp(c).getString("dismissed", "")!!.split(',').mapNotNull {
            val i = it.lastIndexOf(':')
            if (i <= 0) null else it.substring(0, i) to (it.substring(i + 1).toLongOrNull() ?: 0L)
        }.toMap()

    fun saveDismissed(c: Context, m: Map<String, Long>) =
        sp(c).edit().putString("dismissed", m.entries.joinToString(",") { "${it.key}:${it.value}" }).apply()

    /** null = belum dicek, true/false = hasil cek root terakhir. */
    fun rootOk(c: Context): Boolean? = when (sp(c).getInt("root", -1)) {
        1 -> true
        0 -> false
        else -> null
    }

    fun setRootOk(c: Context, v: Boolean) = sp(c).edit().putInt("root", if (v) 1 else 0).apply()
}
