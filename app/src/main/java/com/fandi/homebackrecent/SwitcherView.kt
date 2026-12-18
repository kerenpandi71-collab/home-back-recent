package com.fandi.homebackrecent

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Layar pengalih aplikasi gaya iOS.
 *  - TRACK : kartu aplikasi saat ini mengikuti jari dari bar (transisi interaktif)
 *  - DECK  : tumpukan kartu yang bisa digeser, tap untuk buka, lempar ke atas untuk tutup
 *  - QUICK : geser bar ke samping untuk pindah ke aplikasi sebelumnya
 */
@SuppressLint("ViewConstructor")
class SwitcherView(
    ctx: Context,
    private val sw: Int,
    private val sh: Int,
    pkgs: List<String>,
    private val currentPkg: String?,
    currentShot: Bitmap?,
    bgShot: Bitmap?,
    private val screenRadius: Float,
    private val quick: Boolean,
    private val quickDir: Int,
    private val host: Host
) : FrameLayout(ctx) {

    interface Host {
        fun launch(pkg: String)
        fun home()
        fun kill(pkg: String)
        fun killAll(pkgs: List<String>)
        fun setInteractive(on: Boolean)
        fun finished()
        fun appInfo(pkg: String)
    }

    enum class Mode { TRACK, DECK, QUICK, EXIT }

    private class Pose {
        var cx = 0f; var cy = 0f; var s = 1f; var a = 1f; var r = 0f
        fun set(o: Pose) { cx = o.cx; cy = o.cy; s = o.s; a = o.a; r = o.r }
    }

    private inner class Card(val pkg: String, val view: CardView, val header: LinearLayout, val lock: TextView) {
        val pose = Pose()
        var dragY = 0f
        var extraX = 0f
        var gone = false
        val dragS = Spring(0f, 380f, 0.9f, 0.5f) { dragY = it; relayout() }
        val extraS = Spring(0f, 420f, 0.86f, 0.5f) { extraX = it; relayout() }
    }

    private val d = resources.displayMetrics.density
    private val isDark = (resources.configuration.uiMode and
        android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES

    var mode = if (quick) Mode.QUICK else Mode.TRACK
        private set

    private val cards = ArrayList<Card>()
    private val bg = ImageView(ctx)
    private val scrim = View(ctx)
    private val chrome = LinearLayout(ctx)
    private val ramText = TextView(ctx)
    private val clearBtn = TextView(ctx)
    private val bottomPill = View(ctx)
    private val emptyText = TextView(ctx)
    private var menu: View? = null

    // Geometri tumpukan kartu
    private val deckScale = if (sw > sh) 0.5f else 0.64f
    private val focusX = sw * 0.6f
    private val stepX = sw * 0.27f
    private val q = 0.62f
    private val deckCy = sh * 0.47f
    private val deckRadius = 30 * d
    private val headerH = 40 * d

    // State animasi
    private var tracking = false
    private var trackDx = 0f
    private var trackDy = 0f
    private var scrollPos = 0f
    private val scroll = Spring(0f, 260f, 0.92f, 0.0008f) { scrollPos = it; relayout() }
    private var morph = 0f
    private val morphS = Spring(0f, 380f, 0.84f, 0.0008f) { morph = it; relayout() }
    private var peek = 0f
    private val peekS = Spring(0f, 420f, 1f, 0.001f) { peek = it; relayout() }
    private var enter = 1f
    private val enterS = Spring(1f, 520f, 0.95f, 0.001f) { enter = it; relayout() }
    private var quickDx = 0f
    private val quickS = Spring(0f, 420f, 0.92f, 0.5f) { quickDx = it; relayout() }
    private var finishing = false

    private val tmpA = Pose()
    private val tmpB = Pose()

    init {
        clipChildren = false
        isFocusable = true
        isFocusableInTouchMode = true

        // Latar: cuplikan layar diburamkan (Android 12+) + lapisan gelap
        if (!quick && bgShot != null && !bgShot.isRecycled) {
            bg.scaleType = ImageView.ScaleType.CENTER_CROP
            if (Build.VERSION.SDK_INT >= 31) {
                bg.setImageBitmap(bgShot)
                bg.setRenderEffect(RenderEffect.createBlurEffect(70 * d / 2, 70 * d / 2, Shader.TileMode.CLAMP))
            } else {
                tinyBlur(bgShot)?.let { bg.setImageBitmap(it) }
            }
        }
        addView(bg, LayoutParams(sw, sh))
        scrim.setBackgroundColor(
            if (quick) Color.BLACK else if (bgShot != null) 0x52000000 else 0xC8000000.toInt()
        )
        addView(scrim, LayoutParams(sw, sh))

        pkgs.forEachIndexed { i, pkg ->
            val shot = if (i == 0 && pkg == currentPkg && currentShot != null) currentShot
            else RecentTracker.snapshot(pkg)
            addCard(pkg, shot)
        }
        tracking = !quick && currentPkg != null && currentShot != null &&
            cards.firstOrNull()?.pkg == currentPkg
        // Kartu terbaru di atas
        cards.forEachIndexed { i, c -> c.view.translationZ = (cards.size - i).toFloat() }

        setupChrome()
        bg.alpha = if (quick) 1f else 0f
        scrim.alpha = if (quick) 1f else 0f
        relayout()
    }

    private fun tinyBlur(src: Bitmap): Bitmap? = try {
        val soft = if (Build.VERSION.SDK_INT >= 26 && src.config == Bitmap.Config.HARDWARE)
            src.copy(Bitmap.Config.ARGB_8888, false) else src
        val small = Bitmap.createScaledBitmap(soft, max(1, soft.width / 28), max(1, soft.height / 28), true)
        val mid = Bitmap.createScaledBitmap(small, small.width * 4, small.height * 4, true)
        if (soft !== src) soft.recycle()
        small.recycle()
        mid
    } catch (t: Throwable) {
        null
    }

    private fun addCard(pkg: String, shot: Bitmap?) {
        val ctx = context
        val v = CardView(ctx, pkg, sw, sh, shot, isDark)
        v.elevation = 14 * d
        addView(v)
        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val icon = ImageView(ctx).apply { setImageDrawable(AppInfoCache.icon(ctx, pkg)) }
        header.addView(icon, LinearLayout.LayoutParams((30 * d).toInt(), (30 * d).toInt()))
        val label = TextView(ctx).apply {
            text = AppInfoCache.label(ctx, pkg)
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setShadowLayer(6 * d, 0f, 1 * d, 0x66000000)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = (stepX - 48 * d).toInt().coerceAtLeast((60 * d).toInt())
        }
        header.addView(label, LinearLayout.LayoutParams(-2, -2).apply { marginStart = (8 * d).toInt() })
        val lock = TextView(ctx).apply {
            text = "🔒"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            visibility = if (Prefs.isLocked(ctx, pkg)) View.VISIBLE else View.GONE
        }
        header.addView(lock, LinearLayout.LayoutParams(-2, -2).apply { marginStart = (4 * d).toInt() })
        header.translationZ = 2000f
        addView(header, LayoutParams(-2, headerH.toInt()))
        cards.add(Card(pkg, v, header, lock))
    }

    private fun setupChrome() {
        val ctx = context
        chrome.orientation = LinearLayout.VERTICAL
        chrome.gravity = Gravity.CENTER_HORIZONTAL
        ramText.apply {
            setTextColor(0xCCFFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setShadowLayer(4 * d, 0f, 0f, 0x55000000)
            text = ramInfo()
            visibility = if (Prefs.showRam(ctx)) View.VISIBLE else View.GONE
        }
        chrome.addView(ramText, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = (10 * d).toInt() })
        clearBtn.apply {
            text = "Hapus semua"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            val p = (11 * d).toInt()
            setPadding(p * 2, p, p * 2, p)
            background = GradientDrawable().apply {
                setColor(0x33FFFFFF)
                setStroke((0.7f * d).toInt().coerceAtLeast(1), 0x40FFFFFF)
                cornerRadius = 24 * d
            }
            setOnClickListener { clearAll() }
        }
        chrome.addView(clearBtn)
        chrome.translationZ = 3000f
        addView(chrome, LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = (52 * d).toInt()
        })

        emptyText.apply {
            text = "Tidak ada aplikasi terbaru"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            visibility = View.GONE
        }
        emptyText.translationZ = 3000f
        addView(emptyText, LayoutParams(-2, -2, Gravity.CENTER))

        val thick = Prefs.pillThickness(ctx) * d
        bottomPill.background = GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = thick
        }
        bottomPill.translationZ = 3000f
        val pw = (sw * Prefs.pillWidthPercent(ctx) / 100f).toInt()
        addView(bottomPill, LayoutParams(pw, thick.toInt().coerceAtLeast(2), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = ((Prefs.pillOffset(ctx) + 8) * d).toInt()
        })
        bottomPill.alpha = 0f
        chrome.alpha = 0f
        if (quick || cards.isEmpty()) chrome.visibility = View.GONE
    }

    private fun ramInfo(): String {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        val gb = 1024.0 * 1024 * 1024
        return String.format(Locale("id"), "RAM tersedia %.1f GB dari %.1f GB", mi.availMem / gb, mi.totalMem / gb)
    }

    // ---------------------------------------------------------------- pose

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    private fun xFor(rel: Float): Float =
        if (rel >= 0f) focusX - stepX * (1f - q.pow(rel)) / (1f - q)
        else focusX - rel * sw * 0.5f

    private fun deckPose(i: Int, c: Card, out: Pose) {
        val rel = i - scrollPos
        out.cx = xFor(rel) + c.extraX
        out.s = deckScale * (1f - 0.035f * rel.coerceIn(0f, 4f))
        out.cy = deckCy + c.dragY
        out.a = when {
            rel > 3.6f -> (1f - (rel - 3.6f)).coerceIn(0f, 1f)
            else -> 1f
        }
        if (c.dragY < 0) out.a *= (1f + c.dragY / (sh * 0.9f)).coerceIn(0f, 1f)
        out.r = deckRadius
    }

    private fun trackProgress() = (-trackDy / (sh * 0.42f)).coerceIn(0f, 1.25f)

    private fun trackPose0(out: Pose) {
        val p = trackProgress()
        val s = (1f - 0.52f * min(p, 1f) - 0.08f * max(0f, p - 1f)).coerceAtLeast(0.4f)
        val fingerY = sh + trackDy
        out.s = s
        out.cy = fingerY - sh * s / 2f - 18 * d * min(p, 1f)
        out.cx = sw / 2f + trackDx * 0.9f
        out.a = 1f
        out.r = lerp(screenRadius, deckRadius, min(p * 2.2f, 1f))
    }

    fun relayout() {
        if (mode == Mode.EXIT) return
        if (mode == Mode.QUICK) {
            applyQuick()
            return
        }
        val p = trackProgress()
        for ((i, c) in cards.withIndex()) {
            deckPose(i, c, tmpB)
            if (morph < 0.9999f) {
                if (i == 0 && tracking) {
                    trackPose0(tmpA)
                } else {
                    tmpA.set(tmpB)
                    tmpA.cx -= (1f - peek) * sw * 0.22f
                    tmpA.a *= peek
                }
                val m = morph
                c.pose.cx = lerp(tmpA.cx, tmpB.cx, m)
                c.pose.cy = lerp(tmpA.cy, tmpB.cy, m)
                c.pose.s = lerp(tmpA.s, tmpB.s, m)
                c.pose.a = lerp(tmpA.a, tmpB.a, m)
                c.pose.r = lerp(tmpA.r, tmpB.r, m)
            } else {
                c.pose.set(tmpB)
            }
            c.pose.s *= 1f + 0.1f * (1f - enter)
            c.pose.a *= enter
            val headerA = if (i == 0 && tracking) morph else max(morph, peek)
            render(c, headerA)
        }
        val bgA = (if (tracking) max(min(p * 1.8f, 1f), morph) else max(morph, peek)) * enter
        bg.alpha = bgA
        scrim.alpha = bgA
        chrome.alpha = morph * enter
        bottomPill.alpha = morph * enter
        emptyText.visibility = if (cards.isEmpty() && mode == Mode.DECK) View.VISIBLE else View.GONE
    }

    private fun render(c: Card, headerA: Float) {
        val v = c.view
        val pose = c.pose
        val halfW = sw * pose.s / 2f
        val visible = pose.a > 0.01f && pose.cx + halfW > 0 && pose.cx - halfW < sw
        v.visibility = if (visible) View.VISIBLE else View.INVISIBLE
        c.header.visibility = v.visibility
        if (!visible) return
        v.translationX = pose.cx - sw / 2f
        v.translationY = pose.cy - sh / 2f
        v.scaleX = pose.s
        v.scaleY = pose.s
        v.alpha = pose.a
        v.radius = pose.r / pose.s
        c.header.translationX = pose.cx - halfW + 2 * d
        c.header.translationY = pose.cy - sh * pose.s / 2f - headerH - 4 * d
        c.header.alpha = (pose.a * headerA).coerceIn(0f, 1f)
    }

    private fun applyQuick() {
        if (cards.isEmpty()) return
        val full = sw + 16 * d
        val u = (abs(quickDx) / full).coerceIn(0f, 1f)
        val bump = sin(PI * u).toFloat()
        val s = 1f - 0.09f * bump
        val cur = cards[0]
        cur.pose.cx = sw / 2f + quickDx
        cur.pose.cy = sh / 2f
        cur.pose.s = s
        cur.pose.a = 1f
        cur.pose.r = lerp(screenRadius, 34 * d, bump)
        render(cur, 0f)
        if (cards.size > 1) {
            val t = cards[1]
            t.pose.cx = cur.pose.cx - quickDir * (sw * s + 16 * d)
            t.pose.cy = sh / 2f
            t.pose.s = s
            t.pose.a = 1f
            t.pose.r = cur.pose.r
            render(t, 0f)
        }
    }

    // ---------------------------------------------------------- TRACK API

    fun trackUpdate(dx: Float, dy: Float) {
        if (mode != Mode.TRACK) return
        trackDx = dx
        trackDy = dy
        relayout()
    }

    fun setArmed(on: Boolean) {
        if (mode != Mode.TRACK) return
        peekS.to(if (on) 1f else 0f)
    }

    /** Lepas jari saat "ditahan": masuk ke tumpukan kartu. */
    fun commitDeck() {
        if (mode == Mode.EXIT) return
        mode = Mode.DECK
        peekS.to(1f)
        morphS.to(1f)
        host.setInteractive(true)
        requestFocus()
        if (cards.isEmpty()) emptyText.visibility = View.VISIBLE
    }

    /** Buka tumpukan kartu langsung (tanpa transisi jari). */
    fun openDirect() {
        mode = Mode.DECK
        tracking = false
        peek = 1f
        morph = 1f
        enter = 0f
        relayout()
        enterS.set(0f)
        enterS.to(1f)
        host.setInteractive(true)
        requestFocus()
    }

    /** Lempar ke atas: kartu mengecil lalu hilang ke Home. */
    fun commitHome() {
        if (mode == Mode.EXIT) return
        mode = Mode.EXIT
        val ease = PathInterpolator(0.2f, 0.8f, 0.2f, 1f)
        cards.forEachIndexed { i, c ->
            if (i == 0 && tracking) {
                c.view.animate().translationX(0f).translationY(-sh * 0.06f)
                    .scaleX(0.14f).scaleY(0.14f).alpha(0f)
                    .setDuration(360).setInterpolator(ease).start()
            } else {
                c.view.animate().alpha(0f).setDuration(140).start()
            }
            c.header.animate().alpha(0f).setDuration(100).start()
        }
        chrome.animate().alpha(0f).setDuration(100).start()
        bottomPill.animate().alpha(0f).setDuration(100).start()
        scrim.animate().alpha(0f).setDuration(300).setStartDelay(40).start()
        bg.animate().alpha(0f).setDuration(300).setStartDelay(40).withEndAction { done() }.start()
    }

    /** Batal: kartu kembali penuh ke layar. */
    fun commitCancel() {
        if (mode == Mode.EXIT) return
        mode = Mode.EXIT
        val dur = 220L
        cards.forEachIndexed { i, c ->
            if (i == 0 && tracking) {
                c.view.animate().translationX(0f).translationY(0f).scaleX(1f).scaleY(1f)
                    .setDuration(dur).setInterpolator(DecelerateInterpolator(1.5f)).start()
                animateRadius(c.view, screenRadius, dur)
            } else {
                c.view.animate().alpha(0f).setDuration(120).start()
            }
            c.header.animate().alpha(0f).setDuration(100).start()
        }
        bg.animate().alpha(0f).setDuration(dur).start()
        scrim.animate().alpha(0f).setDuration(dur).withEndAction { done() }.start()
    }

    private fun animateRadius(v: CardView, toScreenR: Float, dur: Long) {
        val from = v.radius
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = dur
            addUpdateListener {
                val t = it.animatedValue as Float
                val s = v.scaleX.coerceAtLeast(0.05f)
                v.radius = lerp(from, toScreenR / s, t)
            }
            start()
        }
    }

    // ---------------------------------------------------------- QUICK API

    fun quickUpdate(dx: Float) {
        if (mode != Mode.QUICK) return
        val wanted = if (dx * quickDir >= 0) dx else dx * 0.3f
        val v = if (cards.size < 2 && dx * quickDir > 0) wanted * 0.25f else wanted
        quickS.set(v)
    }

    fun quickCommit(vx: Float) {
        if (mode != Mode.QUICK) return
        if (cards.size < 2) {
            quickCancel(vx)
            return
        }
        host.launch(cards[1].pkg)
        quickS.to(quickDir * (sw + 16 * d), vx)
        host.setInteractive(false)
    }

    fun quickCancel(vx: Float) {
        if (mode != Mode.QUICK) return
        quickS.to(0f, vx) { done() }
    }

    // -------------------------------------------------------------- finish

    /** Dipanggil saat aplikasi tujuan sudah tampil di belakang overlay. */
    fun fadeOutAndFinish() {
        if (finishing) return
        mode = Mode.EXIT
        animate().alpha(0f).setDuration(120).withEndAction { done() }.start()
    }

    private fun done() {
        if (finishing) return
        finishing = true
        host.finished()
    }

    // ---------------------------------------------------------- DECK actions

    private fun launchCard(c: Card) {
        if (mode != Mode.DECK) return
        closeMenu()
        mode = Mode.EXIT
        host.setInteractive(false)
        val isCurrent = c.pkg == currentPkg && cards.indexOf(c) == 0
        if (!isCurrent) host.launch(c.pkg)
        Haptics.tick(context)
        val v = c.view
        v.translationZ = 5000f
        v.elevation = 0f
        val sx = v.translationX
        val sy = v.translationY
        val ss = v.scaleX
        val sr = v.radius * ss
        val anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 330
            interpolator = PathInterpolator(0.25f, 0.9f, 0.2f, 1f)
            addUpdateListener {
                val t = it.animatedValue as Float
                v.translationX = lerp(sx, 0f, t)
                v.translationY = lerp(sy, 0f, t)
                val s = lerp(ss, 1f, t)
                v.scaleX = s
                v.scaleY = s
                v.radius = lerp(sr, screenRadius, t) / s
            }
        }
        anim.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) {
                if (isCurrent) fadeOutAndFinish()
            }
        })
        anim.start()
        val idx = cards.indexOf(c)
        cards.forEachIndexed { i, o ->
            o.header.animate().alpha(0f).setDuration(120).start()
            if (o !== c) {
                val dir = if (i > idx) -1 else 1
                o.view.animate().translationXBy(dir * sw * 0.25f).alpha(0f).setDuration(260).start()
            }
        }
        chrome.animate().alpha(0f).setDuration(120).start()
        bottomPill.animate().alpha(0f).setDuration(120).start()
    }

    fun exitHome() {
        if (mode == Mode.EXIT && finishing) return
        closeMenu()
        val wasDeck = mode == Mode.DECK
        mode = Mode.EXIT
        host.setInteractive(false)
        host.home()
        if (!wasDeck) {
            done()
            return
        }
        val ease = PathInterpolator(0.3f, 0f, 0.2f, 1f)
        cards.forEach { c ->
            c.view.animate().scaleX(c.view.scaleX * 0.86f).scaleY(c.view.scaleY * 0.86f)
                .translationYBy(-sh * 0.04f).alpha(0f).setDuration(260).setInterpolator(ease).start()
            c.header.animate().alpha(0f).setDuration(120).start()
        }
        chrome.animate().alpha(0f).setDuration(120).start()
        bottomPill.animate().alpha(0f).setDuration(120).start()
        emptyText.animate().alpha(0f).setDuration(120).start()
        scrim.animate().alpha(0f).setDuration(280).setStartDelay(60).start()
        bg.animate().alpha(0f).setDuration(280).setStartDelay(60).withEndAction { done() }.start()
    }

    private fun backToCurrent() {
        val first = cards.firstOrNull()
        if (first != null && first.pkg == currentPkg && abs(scrollPos) < 0.5f) launchCard(first) else exitHome()
    }

    private fun dismissCard(c: Card, vy: Float) {
        if (c.gone) return
        c.gone = true
        Haptics.tick(context)
        c.dragS.to(-sh * 1.05f, min(vy, -2500f)) { removeCard(c, true) }
        // Hapus lebih awal begitu kartu sudah keluar layar
        postDelayed({ if (cards.contains(c)) removeCard(c, true) }, 320)
    }

    private fun removeCard(c: Card, kill: Boolean) {
        val idx = cards.indexOf(c)
        if (idx < 0) return
        c.dragS.stop()
        c.extraS.stop()
        val oldX = HashMap<Card, Float>()
        cards.forEach { if (it !== c) oldX[it] = it.pose.cx }
        cards.removeAt(idx)
        removeView(c.view)
        removeView(c.header)
        if (kill) host.kill(c.pkg)
        if (cards.isEmpty()) {
            exitHome()
            return
        }
        if (idx < scrollPos - 0.5f) scroll.set(scrollPos - 1f)
        if (scrollPos > cards.size - 1) scroll.to((cards.size - 1).toFloat())
        cards.forEachIndexed { i, o ->
            o.view.translationZ = (cards.size - i).toFloat()
            val base = xFor(i - scrollPos)
            val from = (oldX[o] ?: base) - base
            o.extraS.set(from)
            o.extraS.to(0f)
        }
    }

    private fun clearAll() {
        if (mode != Mode.DECK) return
        closeMenu()
        val targets = cards.filter { !Prefs.isLocked(context, it.pkg) }
        if (targets.isEmpty()) {
            Actions.toast(context, "Semua aplikasi dikunci")
            return
        }
        Haptics.heavy(context)
        host.setInteractive(false)
        busy = true
        // Kartu terlihat dilempar satu per satu, dari kiri ke kanan
        val visible = targets.sortedBy { it.pose.cx }
        visible.forEachIndexed { k, c ->
            c.gone = true
            postDelayed({ c.dragS.to(-sh * 1.05f, -5200f) }, k * 28L)
        }
        chrome.animate().alpha(0f).setDuration(150).start()
        postDelayed({
            host.killAll(targets.map { it.pkg })
            targets.forEach { removeCard(it, false) }
            busy = false
            if (cards.isNotEmpty()) {
                // Masih ada kartu terkunci: tetap ke Home seperti Android
                exitHome()
            }
        }, min(visible.size, 10) * 28L + 240L)
    }

    // -------------------------------------------------------------- menu

    private fun showMenu(c: Card) {
        closeMenu()
        Haptics.click(context)
        val ctx = context
        val panel = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(if (isDark) 0xF22C2C2E.toInt() else 0xF2F9F9F9.toInt())
                cornerRadius = 14 * d
            }
            elevation = 24 * d
            translationZ = 4000f
            clipToOutline = true
        }
        val locked = Prefs.isLocked(ctx, c.pkg)
        fun item(t: String, red: Boolean = false, last: Boolean = false, a: () -> Unit) {
            panel.addView(TextView(ctx).apply {
                text = t
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setTextColor(if (red) 0xFFFF3B30.toInt() else if (isDark) Color.WHITE else Color.BLACK)
                val p = (13 * d).toInt()
                setPadding((16 * d).toInt(), p, (16 * d).toInt(), p)
                setOnClickListener { a() }
            }, LinearLayout.LayoutParams((220 * d).toInt(), -2))
            if (!last) panel.addView(View(ctx).apply {
                setBackgroundColor(if (isDark) 0x33FFFFFF else 0x22000000)
            }, LinearLayout.LayoutParams(-1, (0.6f * d).toInt().coerceAtLeast(1)))
        }
        item(if (locked) "Buka kunci aplikasi" else "Kunci aplikasi (tidak ikut dihapus)") {
            val now = Prefs.toggleLock(ctx, c.pkg)
            c.lock.visibility = if (now) View.VISIBLE else View.GONE
            closeMenu()
        }
        item("Info aplikasi") {
            closeMenu()
            host.appInfo(c.pkg)
            exitToApp()
        }
        item("Tutup aplikasi", red = true, last = true) {
            closeMenu()
            dismissCard(c, -3000f)
        }
        val lp = LayoutParams(-2, -2)
        addView(panel, lp)
        panel.measure(0, 0)
        val left = (c.pose.cx - panel.measuredWidth / 2f).coerceIn(12 * d, sw - panel.measuredWidth - 12 * d)
        val top = (c.pose.cy + sh * c.pose.s / 2f + 12 * d).coerceAtMost(sh - panel.measuredHeight - 90 * d)
        panel.translationX = left
        panel.translationY = top
        panel.alpha = 0f
        panel.scaleX = 0.9f
        panel.scaleY = 0.9f
        panel.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(160).start()
        menu = panel
    }

    private fun exitToApp() {
        mode = Mode.EXIT
        host.setInteractive(false)
        fadeOutAndFinish()
    }

    private fun closeMenu() {
        val m = menu ?: return
        menu = null
        m.animate().alpha(0f).setDuration(100).withEndAction { removeView(m) }.start()
    }

    // ------------------------------------------------------------- touch

    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop.toFloat()
    private var vt: VelocityTracker? = null
    private var downX = 0f
    private var downY = 0f
    private var axis = 0 // 0 belum, 1 horizontal, 2 kartu vertikal, 3 home dari bawah, 4 abaikan
    private var hit: Card? = null
    private var scrollStart = 0f
    private var busy = false

    private val longPress = Runnable {
        val h = hit
        if (axis == 0 && h != null && mode == Mode.DECK) {
            axis = 4
            showMenu(h)
        }
    }

    private fun hitTest(x: Float, y: Float): Card? {
        for (c in cards) { // index kecil = paling atas
            if (c.gone || c.view.visibility != View.VISIBLE) continue
            val p = c.pose
            val hw = sw * p.s / 2f
            val hh = sh * p.s / 2f
            if (x >= p.cx - hw && x <= p.cx + hw && y >= p.cy - hh - headerH && y <= p.cy + hh) return c
        }
        return null
    }

    private fun rubber(v: Float, max: Float): Float {
        return when {
            v < 0f -> -(1f - 1f / (1f + (-v) * 0.55f)) * 0.6f
            v > max -> max + (1f - 1f / (1f + (v - max) * 0.55f)) * 0.6f
            else -> v
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (mode != Mode.DECK || busy) return true
        if (vt == null) vt = VelocityTracker.obtain()
        vt?.addMovement(e)
        val x = e.x
        val y = e.y
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = x
                downY = y
                if (menu != null) {
                    closeMenu()
                    axis = 4
                    return true
                }
                hit = hitTest(x, y)
                axis = if (y > sh - 40 * d) 3 else 0
                scroll.stop()
                scrollStart = scrollPos
                if (hit != null && axis == 0) postDelayed(longPress, 430)
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = x - downX
                val dy = y - downY
                if (axis == 0 && hypot(dx, dy) > slop) {
                    removeCallbacks(longPress)
                    axis = when {
                        abs(dx) > abs(dy) -> 1
                        hit != null -> 2
                        else -> 4
                    }
                }
                when (axis) {
                    1 -> scroll.set(rubber(scrollStart + dx / (stepX * 1.15f), (cards.size - 1).toFloat()))
                    2 -> hit?.let { c -> c.dragS.set(if (dy < 0) dy else dy * 0.18f) }
                    3 -> {}
                }
            }

            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                vt?.computeCurrentVelocity(1000)
                val vx = vt?.xVelocity ?: 0f
                val vy = vt?.yVelocity ?: 0f
                vt?.recycle()
                vt = null
                val dy = y - downY
                when (axis) {
                    0 -> {
                        val h = hit
                        if (h != null) launchCard(h) else exitHome()
                    }
                    1 -> {
                        val v = vx / (stepX * 1.15f)
                        val target = (scrollPos + v * 0.2f).roundToInt()
                            .coerceIn(0, max(0, cards.size - 1)).toFloat()
                        scroll.to(target, v)
                    }
                    2 -> hit?.let { c ->
                        if (c.dragY < -sh * 0.16f || vy < -1300f) dismissCard(c, vy)
                        else c.dragS.to(0f, vy)
                    }
                    3 -> if (dy < -24 * d) exitHome()
                }
                axis = 0
                hit = null
            }

            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress)
                vt?.recycle()
                vt = null
                hit?.dragS?.to(0f)
                scroll.to(scrollPos.roundToInt().coerceIn(0, max(0, cards.size - 1)).toFloat())
                axis = 0
                hit = null
            }
        }
        return true
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (e.keyCode == KeyEvent.KEYCODE_BACK) {
            if (e.action == KeyEvent.ACTION_UP && mode == Mode.DECK) {
                if (menu != null) closeMenu() else backToCurrent()
            }
            return true
        }
        return super.dispatchKeyEvent(e)
    }

    fun stopAll() {
        scroll.stop(); morphS.stop(); peekS.stop(); enterS.stop(); quickS.stop()
        cards.forEach { it.dragS.stop(); it.extraS.stop() }
    }
}
