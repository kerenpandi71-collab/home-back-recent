package com.fandi.homebackrecent

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.RoundedCorner
import android.view.WindowManager
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Otak gestur: menerima sentuhan dari bar, mengambil cuplikan layar saat jari menyentuh,
 * lalu menggerakkan SwitcherView (transisi interaktif, Recent, pindah aplikasi).
 */
class OverlayController(
    private val ctx: Context,
    private val windowType: Int,
    private val capturer: Capturer
) : GestureBarView.Listener, SwitcherView.Host {

    interface Capturer {
        /** true kalau cuplikan cukup cepat untuk transisi interaktif (Aksesibilitas). */
        val fast: Boolean
        fun capture(done: (Bitmap?) -> Unit)
    }

    companion object {
        @Volatile
        var active: OverlayController? = null
    }

    private val main = Handler(Looper.getMainLooper())
    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val d = ctx.resources.displayMetrics.density
    private var pill: GestureBarView? = null
    private var switcher: SwitcherView? = null
    private var switcherLp: WindowManager.LayoutParams? = null

    // Cuplikan terakhir
    private var shot: Bitmap? = null
    private var shotPkg: String? = null
    private var shotAt = 0L
    private var capturing = false
    private var captureWaiters = ArrayList<(Bitmap?) -> Unit>()

    // State gestur
    private enum class Axis { NONE, UP, DOWN, LEFT, RIGHT }
    private var axis = Axis.NONE
    private var lastDx = 0f
    private var lastDy = 0f
    private var armed = false
    private var anchorX = 0f
    private var anchorY = 0f
    private var waitingVisual = false
    private var gestureActive = false

    // Pindah aplikasi cepat
    private var quickSession: List<String>? = null
    private var quickIndex = 0
    private var quickAt = 0L
    private var quickTargetIndex = -1

    private var pendingLaunch: String? = null

    private val fgListener: (String?) -> Unit = { pkg -> onForegroundChanged(pkg) }

    init {
        active = this
        RecentTracker.listeners.add(fgListener)
    }

    // ------------------------------------------------------------ geometry

    private fun bounds(): Pair<Int, Int> = if (Build.VERSION.SDK_INT >= 30) {
        val b = wm.currentWindowMetrics.bounds
        b.width() to b.height()
    } else {
        val m = android.util.DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(m)
        m.widthPixels to m.heightPixels
    }

    private fun screenRadius(): Float {
        if (Build.VERSION.SDK_INT >= 31) {
            @Suppress("DEPRECATION")
            val r = wm.defaultDisplay.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)?.radius
            if (r != null && r > 0) return r.toFloat()
        }
        return 18 * d
    }

    private fun WindowManager.LayoutParams.edgeToEdge() {
        if (Build.VERSION.SDK_INT >= 28) {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        if (Build.VERSION.SDK_INT >= 30) fitInsetsTypes = 0
    }

    // ---------------------------------------------------------------- pill

    private fun pillParams(): WindowManager.LayoutParams {
        val sw = bounds().first
        val w = (sw * Prefs.pillWidthPercent(ctx) / 100f + 48 * d).toInt().coerceAtMost(sw)
        val h = (22 * d + Prefs.pillThickness(ctx) * d).toInt()
        return WindowManager.LayoutParams(
            w, h, windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = (Prefs.pillOffset(ctx) * d).toInt()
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
            updatePillColor(null)
        } catch (t: Throwable) {
            Log.e("HBR", "Gagal menampilkan bar", t)
        }
    }

    fun refreshPill() {
        val v = pill ?: return
        runCatching { wm.updateViewLayout(v, pillParams()) }
        updatePillColor(null)
        v.invalidate()
    }

    private fun updatePillColor(lum: Float?) {
        val v = pill ?: return
        v.dark = when (Prefs.pillColor(ctx)) {
            PillColor.WHITE -> false
            PillColor.BLACK -> true
            PillColor.AUTO -> if (lum != null) lum > 0.62f else v.dark
        }
    }

    // ------------------------------------------------------------ capture

    private fun freshShot(maxAge: Long): Boolean =
        shot != null && SystemClock.uptimeMillis() - shotAt < maxAge && shotPkg == RecentTracker.current

    private fun requestShot(done: ((Bitmap?) -> Unit)? = null) {
        if (done != null) captureWaiters.add(done)
        if (capturing) return
        capturing = true
        val pkg = RecentTracker.current
        capturer.capture { bmp ->
            capturing = false
            if (bmp != null) {
                shot = bmp
                shotPkg = pkg
                shotAt = SystemClock.uptimeMillis()
                if (pkg != null && pkg == RecentTracker.current) RecentTracker.putSnapshot(pkg, bmp)
                if (Prefs.pillColor(ctx) == PillColor.AUTO) {
                    Shell.async {
                        val lum = RecentTracker.bottomLuminance(bmp)
                        main.post { updatePillColor(lum) }
                    }
                }
            }
            val w = captureWaiters
            captureWaiters = ArrayList()
            w.forEach { it(bmp) }
        }
    }

    private val idleCapture = Runnable {
        if (!gestureActive && switcher == null && capturer.fast) requestShot()
    }

    private fun onForegroundChanged(pkg: String?) {
        if (pkg != null && pkg == pendingLaunch) {
            pendingLaunch = null
            main.removeCallbacks(launchTimeout)
            main.postDelayed({ switcher?.fadeOutAndFinish() }, 90)
        }
        // Perbarui thumbnail & warna bar setelah aplikasi selesai digambar
        main.removeCallbacks(idleCapture)
        main.postDelayed(idleCapture, 900)
    }

    // ------------------------------------------------------------- gestures

    private fun visualUp(): Boolean =
        Prefs.iosRecents(ctx) &&
            Prefs.action(ctx, Gesture.SWIPE_UP) == GestureAction.HOME &&
            Prefs.action(ctx, Gesture.SWIPE_UP_HOLD) == GestureAction.RECENTS

    override fun onDown() {
        gestureActive = true
        axis = Axis.NONE
        armed = false
        waitingVisual = false
        main.removeCallbacks(idleCapture)
        if (switcher != null) return
        if (!freshShot(250)) requestShot()
    }

    override fun onMove(dx: Float, dy: Float) {
        lastDx = dx
        lastDy = dy
        if (axis == Axis.NONE) {
            axis = if (abs(dy) > abs(dx)) {
                if (dy < 0) Axis.UP else Axis.DOWN
            } else {
                if (dx > 0) Axis.RIGHT else Axis.LEFT
            }
            anchorX = dx
            anchorY = dy
            when (axis) {
                Axis.UP -> if (visualUp()) startTrack()
                Axis.LEFT, Axis.RIGHT -> {
                    val g = if (axis == Axis.RIGHT) Gesture.SWIPE_RIGHT else Gesture.SWIPE_LEFT
                    if (Prefs.action(ctx, g) == GestureAction.PREVIOUS_APP) startQuick(if (axis == Axis.RIGHT) 1 else -1)
                }
                else -> {}
            }
        }
        when (axis) {
            Axis.UP -> {
                switcher?.trackUpdate(dx, dy)
                holdCheck(dx, dy)
            }
            Axis.LEFT, Axis.RIGHT -> switcher?.quickUpdate(dx)
            else -> {}
        }
    }

    private val armRun = Runnable { armPosted = false; arm() }
    private var armPosted = false

    private fun cancelArm() {
        main.removeCallbacks(armRun)
        armPosted = false
    }

    private fun holdCheck(dx: Float, dy: Float) {
        val sh = bounds().second
        val far = -dy > sh * 0.055f
        if (!far) {
            cancelArm()
            if (armed && -dy < sh * 0.035f) {
                armed = false
                switcher?.setArmed(false)
            }
            return
        }
        if (hypot(dx - anchorX, dy - anchorY) > 5 * d) {
            anchorX = dx
            anchorY = dy
            cancelArm()
        }
        if (!armed && !armPosted) {
            armPosted = true
            main.postDelayed(armRun, 110)
        }
    }

    private fun arm() {
        if (armed || axis != Axis.UP) return
        armed = true
        Haptics.tick(ctx)
        if (visualUp()) {
            if (switcher == null) startTrack(force = true)
            switcher?.setArmed(true)
        }
    }

    override fun onUp(dx: Float, dy: Float, vx: Float, vy: Float) {
        cancelArm()
        gestureActive = false
        waitingVisual = false
        val sw = bounds().first
        when (axis) {
            Axis.UP -> {
                if (visualUp()) {
                    val s = switcher
                    when {
                        armed && vy > -1800f -> if (s != null) s.commitDeck() else openRecents()
                        -dy > 26 * d || vy < -900f -> {
                            Actions.home(ctx)
                            s?.commitHome()
                        }
                        else -> s?.commitCancel()
                    }
                } else if (armed) {
                    perform(Gesture.SWIPE_UP_HOLD)
                } else if (-dy > 26 * d) {
                    perform(Gesture.SWIPE_UP)
                }
            }
            Axis.DOWN -> if (dy > 14 * d) perform(Gesture.SWIPE_DOWN)
            Axis.LEFT, Axis.RIGHT -> {
                val s = switcher
                if (s != null && s.mode == SwitcherView.Mode.QUICK) {
                    val dir = if (axis == Axis.RIGHT) 1 else -1
                    val go = (dx * dir > sw * 0.2f || vx * dir > 700f) && vx * dir > -300f
                    if (go && quickTargetIndex >= 0) {
                        quickIndex = quickTargetIndex
                        quickAt = SystemClock.uptimeMillis()
                        s.quickCommit(vx)
                    } else {
                        s.quickCancel(vx)
                    }
                } else if (abs(dx) > 36 * d) {
                    val g = if (axis == Axis.RIGHT) Gesture.SWIPE_RIGHT else Gesture.SWIPE_LEFT
                    perform(g)
                }
            }
            Axis.NONE -> {}
        }
        axis = Axis.NONE
        armed = false
    }

    override fun onCancel() {
        cancelArm()
        gestureActive = false
        if (axis != Axis.NONE) {
            val s = switcher
            if (s != null && s.mode == SwitcherView.Mode.TRACK) s.commitCancel()
            if (s != null && s.mode == SwitcherView.Mode.QUICK) s.quickCancel(0f)
        }
        axis = Axis.NONE
        armed = false
    }

    override fun onLongPress() {
        if (Prefs.action(ctx, Gesture.LONG_PRESS) != GestureAction.NONE) {
            Haptics.heavy(ctx)
            perform(Gesture.LONG_PRESS)
        }
    }

    override fun onDoubleTap() {
        if (Prefs.action(ctx, Gesture.DOUBLE_TAP) != GestureAction.NONE) {
            Haptics.click(ctx)
            perform(Gesture.DOUBLE_TAP)
        }
    }

    private fun perform(g: Gesture) {
        when (val a = Prefs.action(ctx, g)) {
            GestureAction.RECENTS -> if (Prefs.iosRecents(ctx)) openRecents() else Actions.systemRecents(ctx)
            GestureAction.PREVIOUS_APP -> quickSwitchNoVisual(if (g == Gesture.SWIPE_LEFT) -1 else 1)
            GestureAction.HOME -> {
                Actions.home(ctx)
            }
            else -> Actions.perform(ctx, a)
        }
    }

    // ------------------------------------------------------- switcher window

    private fun startTrack(force: Boolean = false) {
        if (switcher != null) return
        val cur = RecentTracker.current
        val haveShot = shot != null && shotPkg == cur && cur != null &&
            SystemClock.uptimeMillis() - shotAt < 1500
        if (cur != null && !haveShot && capturer.fast && !force) {
            // Tunggu cuplikan (biasanya <100 ms), lalu mulai transisi
            waitingVisual = true
            requestShot { bmp ->
                if (waitingVisual && axis == Axis.UP && gestureActive && switcher == null) {
                    waitingVisual = false
                    createSwitcher(if (bmp != null) bmp else null, quick = false, dir = 0, list = null)
                    switcher?.trackUpdate(lastDx, lastDy)
                    if (armed) switcher?.setArmed(true)
                }
            }
            return
        }
        createSwitcher(if (haveShot) shot else null, quick = false, dir = 0, list = null)
        switcher?.trackUpdate(lastDx, lastDy)
    }

    private fun openRecents() {
        if (switcher != null) return
        val go = {
            if (switcher == null) {
                createSwitcher(if (freshShot(2000)) shot else null, false, 0, null)
                switcher?.openDirect()
            }
        }
        if (capturer.fast && !freshShot(400)) {
            var done = false
            requestShot { if (!done) { done = true; go() } }
            main.postDelayed({ if (!done) { done = true; go() } }, 260)
        } else go()
    }

    private fun startQuick(dir: Int) {
        if (switcher != null) return
        val cur = RecentTracker.current ?: return
        val now = SystemClock.uptimeMillis()
        val session = quickSession?.takeIf { now - quickAt < 2600 && it.getOrNull(quickIndex) == cur }
            ?: RecentTracker.list().also { quickIndex = it.indexOf(cur).coerceAtLeast(0) }
        quickSession = session
        val t = quickIndex + dir
        quickTargetIndex = if (t in session.indices && session[t] != cur) t else -1
        val haveShot = shot != null && shotPkg == cur && now - shotAt < 1500
        val build = { bmp: Bitmap? ->
            if (bmp != null && switcher == null && gestureActive) {
                val list = if (quickTargetIndex >= 0) listOf(cur, session[quickTargetIndex]) else listOf(cur)
                createSwitcher(bmp, quick = true, dir = dir, list = list)
                switcher?.quickUpdate(lastDx)
            }
        }
        if (haveShot) build(shot) else if (capturer.fast) requestShot { build(it) }
    }

    private fun quickSwitchNoVisual(dir: Int) {
        val cur = RecentTracker.current
        val list = RecentTracker.list()
        val target = if (cur == null) list.firstOrNull() else {
            val i = list.indexOf(cur)
            list.getOrNull(i + dir)
        } ?: return
        Actions.launch(ctx, target)
    }

    private fun createSwitcher(curShot: Bitmap?, quick: Boolean, dir: Int, list: List<String>?) {
        if (switcher != null) return
        val (sw, sh) = bounds()
        val cur = RecentTracker.current
        val items = list ?: run {
            RecentTracker.mergeUsage(ctx)
            RecentTracker.list().filter { AppInfoCache.exists(ctx, it) }
        }
        val bgShot = if (curShot != null) curShot else if (freshShot(2500) || (shotPkg == null && shot != null &&
                SystemClock.uptimeMillis() - shotAt < 2500)) shot else null
        val v = SwitcherView(
            ctx, sw, sh, items, cur, if (shotPkg == cur) curShot else null, bgShot,
            screenRadius(), quick, dir, this
        )
        val lp = WindowManager.LayoutParams(
            sw, sh, windowType,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 0
            title = "HomeBackRecent switcher"
            edgeToEdge()
        }
        try {
            wm.addView(v, lp)
            switcher = v
            switcherLp = lp
            pill?.suspended = true
        } catch (t: Throwable) {
            Log.e("HBR", "Gagal menampilkan Recent", t)
            if (!quick) Actions.systemRecents(ctx)
        }
    }

    // ---------------------------------------------------------- Host impl

    private val launchTimeout = Runnable {
        pendingLaunch = null
        switcher?.fadeOutAndFinish()
    }

    override fun launch(pkg: String) {
        pendingLaunch = pkg
        main.removeCallbacks(launchTimeout)
        main.postDelayed(launchTimeout, 850)
        Actions.launch(ctx, pkg)
    }

    override fun home() = Actions.home(ctx)

    override fun kill(pkg: String) = Actions.kill(ctx, pkg)

    override fun killAll(pkgs: List<String>) = Actions.killAll(ctx, pkgs)

    override fun appInfo(pkg: String) = Actions.appInfo(ctx, pkg)

    override fun setInteractive(on: Boolean) {
        val v = switcher ?: return
        val lp = switcherLp ?: return
        lp.flags = if (on) {
            lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv() and
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        } else {
            lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        runCatching { wm.updateViewLayout(v, lp) }
        if (on) v.requestFocus()
    }

    override fun finished() {
        val v = switcher ?: return
        switcher = null
        switcherLp = null
        v.stopAll()
        runCatching { wm.removeViewImmediate(v) }
        pill?.suspended = false
        main.removeCallbacks(idleCapture)
        main.postDelayed(idleCapture, 900)
    }

    fun destroy() {
        RecentTracker.listeners.remove(fgListener)
        main.removeCallbacksAndMessages(null)
        switcher?.let { it.stopAll(); runCatching { wm.removeViewImmediate(it) } }
        pill?.let { runCatching { wm.removeViewImmediate(it) } }
        switcher = null
        pill = null
        if (active === this) active = null
    }
}
