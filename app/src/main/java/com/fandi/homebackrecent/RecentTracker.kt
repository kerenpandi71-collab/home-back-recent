package com.fandi.homebackrecent

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.LruCache
import android.view.inputmethod.InputMethodManager
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Urutan aplikasi terbaru + cuplikan layar.
 * Aplikasi yang ditutup dari Recent dicatat, jadi tidak muncul lagi
 * sampai benar-benar dibuka ulang oleh pengguna.
 */
object RecentTracker {
    private const val MAX = 40
    private const val SUPPRESS_MS = 2500L

    private val main = Handler(Looper.getMainLooper())
    private val order = ArrayList<String>() // terbaru di index 0
    private val dismissed = HashMap<String, Long>() // pkg -> waktu ditutup (epoch ms)
    private val suppressUntil = HashMap<String, Long>() // pkg -> uptime
    private val launchable = HashMap<String, Boolean>()
    private var launchers: Set<String> = emptySet()
    private var imes: Set<String> = emptySet()
    private val ignored = setOf(
        "com.android.systemui", "android", BuildConfig.APPLICATION_ID,
        "com.google.android.permissioncontroller", "com.android.permissioncontroller"
    )
    private var lastEventTs = 0L
    private var app: Context? = null
    private var loaded = false

    /** Dipanggil (di main thread) setiap ada aplikasi baru di depan; null = launcher. */
    val listeners = CopyOnWriteArrayList<(String?) -> Unit>()

    @Volatile
    var current: String? = null
        private set

    // Bitmap HARDWARE (memori GPU), dibatasi jumlahnya.
    private val snapshots = LruCache<String, Bitmap>(14)

    fun init(ctx: Context) {
        app = ctx.applicationContext
        val pm = ctx.packageManager
        launchers = runCatching {
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
                .map { it.activityInfo.packageName }.toSet()
        }.getOrDefault(emptySet())
        imes = runCatching {
            val imm = ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.inputMethodList.map { it.packageName }.toSet()
        }.getOrDefault(emptySet())
        synchronized(this) {
            if (!loaded) {
                loaded = true
                Prefs.savedRecents(ctx).forEach { if (it !in order) order.add(it) }
                dismissed.putAll(Prefs.savedDismissed(ctx))
            }
        }
    }

    fun isLauncher(pkg: String?) = pkg != null && pkg in launchers

    private fun isLaunchable(ctx: Context, pkg: String): Boolean =
        launchable.getOrPut(pkg) { ctx.packageManager.getLaunchIntentForPackage(pkg) != null }

    fun onForeground(ctx: Context, pkg: String) {
        var changed: String? = null
        var notify = false
        synchronized(this) {
            if (pkg in ignored || pkg in imes) return
            if (pkg in launchers) {
                if (current != null) notify = true
                current = null
            } else {
                if (!isLaunchable(ctx, pkg)) return
                val until = suppressUntil[pkg]
                if (until != null) {
                    if (SystemClock.uptimeMillis() < until) return
                    suppressUntil.remove(pkg)
                }
                if (dismissed.remove(pkg) != null) saveLater()
                if (current != pkg || order.firstOrNull() != pkg) {
                    current = pkg
                    order.remove(pkg)
                    order.add(0, pkg)
                    while (order.size > MAX) order.removeAt(order.size - 1)
                    saveLater()
                    notify = true
                }
                changed = pkg
            }
        }
        if (notify) {
            val p = changed
            main.post { listeners.forEach { it(p) } }
        }
    }

    /** Hapus dari Recent; abaikan event "aplikasi di depan" untuk paket ini sebentar. */
    @Synchronized
    fun dismiss(pkg: String) {
        order.remove(pkg)
        snapshots.remove(pkg)
        dismissed[pkg] = System.currentTimeMillis()
        suppressUntil[pkg] = SystemClock.uptimeMillis() + SUPPRESS_MS
        if (current == pkg) current = null
        saveLater()
    }

    @Synchronized
    fun list(): List<String> = ArrayList(order)

    fun putSnapshot(pkg: String, bmp: Bitmap) {
        snapshots.put(pkg, bmp)
    }

    fun snapshot(pkg: String): Bitmap? = snapshots.get(pkg)?.takeIf { !it.isRecycled }

    private val saver = Runnable {
        val c = app ?: return@Runnable
        val l: List<String>
        val dm: Map<String, Long>
        synchronized(this) {
            l = ArrayList(order)
            val cutoff = System.currentTimeMillis() - 3 * 24 * 3600_000L
            dismissed.entries.removeAll { it.value < cutoff }
            dm = HashMap(dismissed)
        }
        Prefs.saveRecents(c, l)
        Prefs.saveDismissed(c, dm)
    }

    private fun saveLater() {
        main.removeCallbacks(saver)
        main.postDelayed(saver, 800)
    }

    fun hasUsageAccess(ctx: Context): Boolean {
        val ops = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= 29) {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /** Lengkapi daftar dari riwayat pemakaian 24 jam, kecuali aplikasi yang sudah ditutup. */
    fun mergeUsage(ctx: Context) {
        if (!hasUsageAccess(ctx)) return
        val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        val stats = runCatching {
            usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 24 * 3600_000L, now)
        }.getOrNull() ?: return
        val sorted = stats.filter { it.lastTimeUsed > 0 }.sortedByDescending { it.lastTimeUsed }
        synchronized(this) {
            var added = false
            val seen = HashSet<String>()
            for (s in sorted) {
                val pkg = s.packageName
                if (!seen.add(pkg)) continue
                if (order.size >= MAX) break
                if (pkg in order || pkg in ignored || pkg in launchers || pkg in imes) continue
                val d = dismissed[pkg]
                if (d != null && s.lastTimeUsed <= d + SUPPRESS_MS) continue
                if (!isLaunchable(ctx, pkg)) continue
                order.add(pkg)
                added = true
            }
            if (added) saveLater()
        }
    }

    /** Mode tanpa Aksesibilitas: lacak aplikasi di depan lewat UsageEvents. */
    fun pollForeground(ctx: Context) {
        if (!hasUsageAccess(ctx)) return
        val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        val from = maxOf(lastEventTs, now - 60_000L)
        val events = runCatching { usm.queryEvents(from, now) }.getOrNull() ?: return
        val e = UsageEvents.Event()
        var last: String? = null
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            @Suppress("DEPRECATION")
            if (e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                lastEventTs = e.timeStamp + 1
                last = e.packageName
            }
        }
        last?.let { onForeground(ctx, it) }
    }

    /** Rata-rata kecerahan area bawah-tengah layar (0..1), untuk warna bar otomatis. Jalankan di background. */
    fun bottomLuminance(src: Bitmap): Float? {
        val soft = try {
            if (Build.VERSION.SDK_INT >= 26 && src.config == Bitmap.Config.HARDWARE)
                src.copy(Bitmap.Config.ARGB_8888, false) ?: return null
            else src
        } catch (t: Throwable) {
            return null
        }
        try {
            val w = soft.width
            val h = soft.height
            val y0 = (h * 0.955f).toInt()
            val y1 = (h * 0.995f).toInt()
            var sum = 0f
            var n = 0
            for (yi in 0 until 4) {
                val y = (y0 + (y1 - y0) * yi / 3).coerceIn(0, h - 1)
                for (xi in 0 until 12) {
                    val x = (w * (0.3f + 0.4f * xi / 11f)).toInt().coerceIn(0, w - 1)
                    val p = soft.getPixel(x, y)
                    val r = (p shr 16 and 0xff) / 255f
                    val g = (p shr 8 and 0xff) / 255f
                    val b = (p and 0xff) / 255f
                    sum += 0.2126f * r + 0.7152f * g + 0.0722f * b
                    n++
                }
            }
            return if (n == 0) null else sum / n
        } finally {
            if (soft !== src) soft.recycle()
        }
    }
}
