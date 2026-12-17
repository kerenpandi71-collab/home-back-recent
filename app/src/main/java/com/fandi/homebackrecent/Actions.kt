package com.fandi.homebackrecent

import android.accessibilityservice.AccessibilityService
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.view.KeyEvent
import android.widget.Toast

object Actions {

    /** Backend istimewa sesuai mode yang dipilih pengguna. */
    fun privileged(ctx: Context): Backend? = when (Prefs.mode(ctx)) {
        Mode.ACCESSIBILITY -> null
        Mode.SHIZUKU -> if (Shell.shizukuReady()) Backend.SHIZUKU else null
        Mode.ROOT -> if (Shell.rootAvailable != false) Backend.ROOT else null
        Mode.AUTO -> anyPrivileged()
    }

    fun anyPrivileged(): Backend? = when {
        Shell.shizukuReady() -> Backend.SHIZUKU
        Shell.rootAvailable == true -> Backend.ROOT
        else -> null
    }

    private fun global(ctx: Context, action: Int, keycode: Int, fallback: (() -> Unit)?) {
        val svc = HbrAccessibilityService.instance
        val mode = Prefs.mode(ctx)
        if (svc != null && (mode == Mode.AUTO || mode == Mode.ACCESSIBILITY)) {
            svc.performGlobalAction(action)
            return
        }
        val b = privileged(ctx)
        if (b != null) {
            Shell.async { Shell.exec(b, "input keyevent $keycode") }
            return
        }
        if (svc != null) {
            svc.performGlobalAction(action)
            return
        }
        if (fallback != null) fallback() else toast(ctx, ctx.getString(R.string.need_permission))
    }

    fun home(ctx: Context) = global(ctx, AccessibilityService.GLOBAL_ACTION_HOME, KeyEvent.KEYCODE_HOME) {
        val i = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_HOME)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { ctx.startActivity(i) }
    }

    fun back(ctx: Context) =
        global(ctx, AccessibilityService.GLOBAL_ACTION_BACK, KeyEvent.KEYCODE_BACK, null)

    fun systemRecents(ctx: Context) =
        global(ctx, AccessibilityService.GLOBAL_ACTION_RECENTS, KeyEvent.KEYCODE_APP_SWITCH, null)

    fun launch(ctx: Context, pkg: String) {
        val i = ctx.packageManager.getLaunchIntentForPackage(pkg)
        if (i == null) {
            toast(ctx, "Tidak bisa membuka $pkg")
            return
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        try {
            ctx.startActivity(i)
        } catch (t: Throwable) {
            val b = privileged(ctx) ?: anyPrivileged()
            val comp = i.component?.flattenToShortString()
            if (b != null && comp != null) {
                Shell.async { Shell.exec(b, "am start -n $comp") }
            } else {
                toast(ctx, "Gagal membuka aplikasi")
            }
        }
    }

    /** Pindah ke aplikasi sebelumnya (seperti swipe ke samping di iOS). */
    fun previous(ctx: Context) {
        val cur = RecentTracker.current
        val target = RecentTracker.list().firstOrNull { it != cur } ?: return
        launch(ctx, target)
    }

    /** Tutup aplikasi dari Recent: force-stop jika ada root/Shizuku. */
    fun kill(ctx: Context, pkg: String) {
        RecentTracker.remove(pkg)
        val b = privileged(ctx) ?: anyPrivileged()
        if (b != null) {
            Shell.async { Shell.exec(b, "am force-stop $pkg") }
        } else {
            val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            runCatching { am.killBackgroundProcesses(pkg) }
        }
    }

    fun toast(ctx: Context, msg: String) {
        Toast.makeText(ctx.applicationContext, msg, Toast.LENGTH_SHORT).show()
    }
}
