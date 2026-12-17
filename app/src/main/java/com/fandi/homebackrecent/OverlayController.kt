package com.fandi.homebackrecent

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager

/**
 * Mengatur jendela overlay (bar + layar Recent).
 * Dipakai oleh layanan Aksesibilitas (TYPE_ACCESSIBILITY_OVERLAY)
 * atau OverlayService untuk mode root/Shizuku (TYPE_APPLICATION_OVERLAY).
 */
class OverlayController(
    private val ctx: Context,
    private val windowType: Int,
    /** Ambil cuplikan layar aplikasi saat ini, lalu panggil done() di main thread. */
    private val capture: (forRecents: Boolean, done: () -> Unit) -> Unit
) : GestureBarView.Listener {

    companion object {
        @Volatile
        var active: OverlayController? = null
    }

    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val d = ctx.resources.displayMetrics.density
    private var pill: GestureBarView? = null
    private var recents: RecentsView? = null

    init {
        active = this
    }

    private fun screenW(): Int = if (Build.VERSION.SDK_INT >= 30)
        wm.currentWindowMetrics.bounds.width() else ctx.resources.displayMetrics.widthPixels

    private fun screenH(): Int = if (Build.VERSION.SDK_INT >= 30)
        wm.currentWindowMetrics.bounds.height() else ctx.resources.displayMetrics.heightPixels

    private fun WindowManager.LayoutParams.edgeToEdge() {
        if (Build.VERSION.SDK_INT >= 28) {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        if (Build.VERSION.SDK_INT >= 30) {
            fitInsetsTypes = 0
        }
    }

    private fun pillParams(): WindowManager.LayoutParams {
        val sw = screenW()
        val w = (sw * Prefs.pillWidthPercent(ctx) / 100f + 48 * d).toInt().coerceAtMost(sw)
        return WindowManager.LayoutParams(
            w,
            (30 * d).toInt(),
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            title = "HomeBackRecent bar"
            edgeToEdge()
        }
    }

    fun showPill() {
        if (pill != null) return
        val v = GestureBarView(ctx, this)
        try {
            wm.addView(v, pillParams())
            pill = v
        } catch (t: Throwable) {
            Log.e("HBR", "Gagal menampilkan bar", t)
        }
    }

    fun refreshPill() {
        val v = pill ?: return
        runCatching { wm.updateViewLayout(v, pillParams()) }
        v.invalidate()
    }

    private fun setPillVisible(visible: Boolean) {
        pill?.visibility = if (visible) View.VISIBLE else View.GONE
    }

    override fun onHome() = capture(false) { Actions.home(ctx) }

    override fun onBack() = Actions.back(ctx)

    override fun onPrevious() = capture(false) { Actions.previous(ctx) }

    override fun onRecents() {
        if (!Prefs.iosRecents(ctx)) {
            Actions.systemRecents(ctx)
            return
        }
        capture(true) { openRecents() }
    }

    private fun openRecents() {
        if (recents != null) return
        RecentTracker.mergeUsage(ctx)
        val v = RecentsView(ctx, screenW(), screenH(), RecentTracker.list(), object : RecentsView.Callback {
            override fun onDismiss() = closeRecents()
            override fun onLaunch(pkg: String) {
                Actions.launch(ctx, pkg)
                closeRecents()
            }

            override fun onKill(pkg: String) = Actions.kill(ctx, pkg)
            override fun onKillAll(pkgs: List<String>) = pkgs.forEach { Actions.kill(ctx, it) }
            override fun onHome() = closeRecents { Actions.home(ctx) }
        })
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            windowType,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            title = "HomeBackRecent recents"
            edgeToEdge()
            if (Build.VERSION.SDK_INT >= 31 && wm.isCrossWindowBlurEnabled) {
                flags = flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
                blurBehindRadius = (28 * d).toInt()
            }
        }
        try {
            wm.addView(v, lp)
            recents = v
            setPillVisible(false)
            v.requestFocus()
            v.animateIn()
        } catch (t: Throwable) {
            Log.e("HBR", "Gagal menampilkan Recent", t)
            Actions.systemRecents(ctx)
        }
    }

    fun closeRecents(then: (() -> Unit)? = null) {
        val v = recents
        if (v == null) {
            then?.invoke()
            return
        }
        recents = null
        v.animateOut {
            runCatching { wm.removeView(v) }
            setPillVisible(true)
            then?.invoke()
        }
    }

    fun destroy() {
        recents?.let { runCatching { wm.removeViewImmediate(it) } }
        pill?.let { runCatching { wm.removeViewImmediate(it) } }
        recents = null
        pill = null
        if (active === this) active = null
    }
}
