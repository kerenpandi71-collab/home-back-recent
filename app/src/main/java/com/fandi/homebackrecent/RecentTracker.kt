package com.fandi.homebackrecent

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Process
import android.util.LruCache
import android.view.inputmethod.InputMethodManager

/** Menyimpan urutan aplikasi terbaru + cuplikan layar tiap aplikasi. */
object RecentTracker {
    private const val MAX = 30

    private val order = ArrayList<String>() // terbaru di index 0
    private val launchable = HashMap<String, Boolean>()
    private var launchers: Set<String> = emptySet()
    private var imes: Set<String> = emptySet()
    private val ignored = setOf("com.android.systemui", "android", BuildConfig.APPLICATION_ID)
    private var lastEventTs = 0L

    @Volatile
    var current: String? = null
        private set

    private val snapshots = object : LruCache<String, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 1024 / 6).toInt()
    ) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    fun init(ctx: Context) {
        val pm = ctx.packageManager
        launchers = runCatching {
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
                .map { it.activityInfo.packageName }.toSet()
        }.getOrDefault(emptySet())
        imes = runCatching {
            val imm = ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.inputMethodList.map { it.packageName }.toSet()
        }.getOrDefault(emptySet())
    }

    private fun isLaunchable(ctx: Context, pkg: String): Boolean =
        launchable.getOrPut(pkg) { ctx.packageManager.getLaunchIntentForPackage(pkg) != null }

    @Synchronized
    fun onForeground(ctx: Context, pkg: String) {
        if (pkg in ignored || pkg in imes) return
        if (pkg in launchers) {
            current = null
            return
        }
        if (!isLaunchable(ctx, pkg)) return
        current = pkg
        order.remove(pkg)
        order.add(0, pkg)
        while (order.size > MAX) order.removeAt(order.size - 1)
    }

    @Synchronized
    fun remove(pkg: String) {
        order.remove(pkg)
        snapshots.remove(pkg)
        if (current == pkg) current = null
    }

    @Synchronized
    fun list(): List<String> = ArrayList(order)

    fun putSnapshot(pkg: String, bmp: Bitmap) {
        snapshots.put(pkg, bmp)
    }

    fun snapshot(pkg: String): Bitmap? = snapshots.get(pkg)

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

    /** Lengkapi daftar dengan riwayat pemakaian 24 jam terakhir (butuh izin Akses penggunaan). */
    fun mergeUsage(ctx: Context) {
        if (!hasUsageAccess(ctx)) return
        val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        val stats = runCatching {
            usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 24 * 3600_000L, now)
        }.getOrNull() ?: return
        val sorted = stats.filter { it.lastTimeUsed > 0 }
            .sortedByDescending { it.lastTimeUsed }
            .map { it.packageName }
            .distinct()
        synchronized(this) {
            for (pkg in sorted) {
                if (order.size >= MAX) break
                if (pkg in order || pkg in ignored || pkg in launchers || pkg in imes) continue
                if (!isLaunchable(ctx, pkg)) continue
                order.add(pkg)
            }
        }
    }

    /** Dipakai saat berjalan tanpa Aksesibilitas: lacak aplikasi di depan lewat UsageEvents. */
    fun pollForeground(ctx: Context) {
        if (!hasUsageAccess(ctx)) return
        val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        val from = maxOf(lastEventTs, now - 60_000L)
        val events = runCatching { usm.queryEvents(from, now) }.getOrNull() ?: return
        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            @Suppress("DEPRECATION")
            if (e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                lastEventTs = e.timeStamp + 1
                onForeground(ctx, e.packageName)
            }
        }
    }

    /** Perkecil cuplikan supaya hemat memori. */
    fun downscale(src: Bitmap, factor: Int = 3): Bitmap {
        val soft = if (src.config == Bitmap.Config.HARDWARE) src.copy(Bitmap.Config.ARGB_8888, false) else src
        val w = (soft.width / factor).coerceAtLeast(1)
        val h = (soft.height / factor).coerceAtLeast(1)
        val out = Bitmap.createScaledBitmap(soft, w, h, true)
        if (soft !== src && soft !== out) soft.recycle()
        return out
    }
}
