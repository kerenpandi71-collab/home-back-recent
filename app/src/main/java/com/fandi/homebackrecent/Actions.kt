package com.fandi.homebackrecent

import android.accessibilityservice.AccessibilityService
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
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

    /** Jalankan aksi global: Aksesibilitas dulu (paling cepat), lalu Shizuku/Root. */
    private fun global(ctx: Context, action: Int, shellCmd: String?, fallback: (() -> Unit)? = null) {
        val svc = HbrAccessibilityService.instance
        val mode = Prefs.mode(ctx)
        if (svc != null && action != 0 && (mode == Mode.AUTO || mode == Mode.ACCESSIBILITY)) {
            if (svc.performGlobalAction(action)) return
        }
        val b = privileged(ctx)
        if (b != null && shellCmd != null) {
            Shell.async { Shell.exec(b, shellCmd) }
            return
        }
        if (svc != null && action != 0 && svc.performGlobalAction(action)) return
        if (fallback != null) fallback() else toast(ctx, ctx.getString(R.string.need_permission))
    }

    fun home(ctx: Context) = global(
        ctx, AccessibilityService.GLOBAL_ACTION_HOME, "input keyevent ${KeyEvent.KEYCODE_HOME}"
    ) {
        val i = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_HOME)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { ctx.startActivity(i) }
    }

    fun back(ctx: Context) =
        global(ctx, AccessibilityService.GLOBAL_ACTION_BACK, "input keyevent ${KeyEvent.KEYCODE_BACK}")

    fun systemRecents(ctx: Context) =
        global(ctx, AccessibilityService.GLOBAL_ACTION_RECENTS, "input keyevent ${KeyEvent.KEYCODE_APP_SWITCH}")

    /** Aksi umum yang tidak butuh UI Recent. */
    fun perform(ctx: Context, a: GestureAction) {
        when (a) {
            GestureAction.NONE -> {}
            GestureAction.HOME -> home(ctx)
            GestureAction.BACK -> back(ctx)
            GestureAction.SYSTEM_RECENTS, GestureAction.RECENTS -> systemRecents(ctx)
            GestureAction.PREVIOUS_APP -> previous(ctx)
            GestureAction.NOTIFICATIONS -> global(
                ctx, AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS, "cmd statusbar expand-notifications"
            )
            GestureAction.QUICK_SETTINGS -> global(
                ctx, AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS, "cmd statusbar expand-settings"
            )
            GestureAction.LOCK_SCREEN -> global(
                ctx, if (Build.VERSION.SDK_INT >= 28) AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN else 0,
                "input keyevent ${KeyEvent.KEYCODE_SLEEP}"
            )
            GestureAction.SCREENSHOT -> global(
                ctx, if (Build.VERSION.SDK_INT >= 28) AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT else 0,
                "input keyevent ${KeyEvent.KEYCODE_SYSRQ}"
            )
            GestureAction.POWER_DIALOG -> global(
                ctx, AccessibilityService.GLOBAL_ACTION_POWER_DIALOG, "input keyevent --longpress 26"
            )
            GestureAction.SPLIT_SCREEN -> global(
                ctx, AccessibilityService.GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN, null
            )
            GestureAction.KILL_CURRENT -> {
                val cur = RecentTracker.current
                if (cur == null) return
                if (Prefs.isLocked(ctx, cur)) {
                    toast(ctx, "Aplikasi ini dikunci")
                    return
                }
                home(ctx)
                kill(ctx, cur)
            }
        }
    }

    fun launch(ctx: Context, pkg: String) {
        val i = ctx.packageManager.getLaunchIntentForPackage(pkg)
        if (i == null) {
            toast(ctx, "Tidak bisa membuka $pkg")
            return
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        i.setPackage(null)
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

    fun previous(ctx: Context) {
        val cur = RecentTracker.current
        val target = RecentTracker.list().firstOrNull { it != cur } ?: return
        launch(ctx, target)
    }

    fun appInfo(ctx: Context, pkg: String) {
        runCatching {
            ctx.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    /** Tutup aplikasi dari Recent: force-stop jika ada root/Shizuku. */
    fun kill(ctx: Context, pkg: String) {
        RecentTracker.dismiss(pkg)
        val b = privileged(ctx) ?: anyPrivileged()
        if (b != null) {
            Shell.async { Shell.exec(b, "am force-stop $pkg") }
        } else {
            val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            runCatching { am.killBackgroundProcesses(pkg) }
        }
    }

    fun killAll(ctx: Context, pkgs: List<String>) {
        pkgs.forEach { RecentTracker.dismiss(it) }
        val b = privileged(ctx) ?: anyPrivileged()
        if (b != null) {
            val cmd = pkgs.joinToString("; ") { "am force-stop $it" }
            Shell.async { Shell.exec(b, cmd) }
        } else {
            val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            pkgs.forEach { runCatching { am.killBackgroundProcesses(it) } }
        }
    }

    fun toast(ctx: Context, msg: String) {
        Toast.makeText(ctx.applicationContext, msg, Toast.LENGTH_SHORT).show()
    }
}
