package com.fandi.homebackrecent

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import kotlin.math.hypot

/**
 * Home indicator gaya iOS. Hanya menggambar bar dan melaporkan sentuhan;
 * keputusan gestur dibuat oleh OverlayController.
 */
@SuppressLint("ViewConstructor")
class GestureBarView(ctx: Context, private val l: Listener) : View(ctx) {

    interface Listener {
        fun onDown()
        fun onMove(dx: Float, dy: Float)
        fun onUp(dx: Float, dy: Float, vx: Float, vy: Float)
        fun onCancel()
        fun onLongPress()
        fun onDoubleTap()
    }

    private val d = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    var dark = false
        set(v) {
            if (field != v) {
                field = v
                invalidate()
            }
        }

    /** Disembunyikan saat layar Recent tampil (bar digambar oleh layar Recent). */
    var suspended = false
        set(v) {
            field = v
            animate().alpha(if (v) 0f else 1f).setDuration(if (v) 60 else 180).start()
        }

    private var ox = 0f
    private var oy = 0f
    private var squash = 0f
    private val oxS = Spring(0f, 700f, 0.55f, 0.2f) { ox = it; invalidate() }
    private val oyS = Spring(0f, 700f, 0.55f, 0.2f) { oy = it; invalidate() }
    private val sqS = Spring(0f, 700f, 0.6f, 0.2f) { squash = it; invalidate() }

    private var downX = 0f
    private var downY = 0f
    private var moved = false
    private var longFired = false
    private var lastTapUp = 0L
    private var vt: VelocityTracker? = null
    private val slop = 8 * d

    private val longRun = Runnable {
        if (!moved) {
            longFired = true
            sqS.to(6 * d)
            l.onLongPress()
        }
    }

    override fun onDraw(c: Canvas) {
        val thick = Prefs.pillThickness(context) * d
        val alpha = (Prefs.pillOpacity(context) * 255 / 100).coerceIn(40, 255)
        val main = if (dark) Color.BLACK else Color.WHITE
        val contrast = if (dark) Color.WHITE else Color.BLACK
        fill.color = main
        fill.alpha = alpha
        edge.color = contrast
        edge.alpha = (alpha * 0.16f).toInt()

        val padX = 24 * d - squash
        val bottom = height - 8 * d + oy
        rect.set(padX + ox, bottom - thick, width - padX + ox, bottom)
        val r = thick / 2
        // Garis tipis kontras supaya bar tetap terlihat di latar apa pun.
        rect.inset(-0.8f * d, -0.8f * d)
        c.drawRoundRect(rect, r + 0.8f * d, r + 0.8f * d, edge)
        rect.inset(0.8f * d, 0.8f * d)
        c.drawRoundRect(rect, r, r, fill)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (suspended && e.actionMasked == MotionEvent.ACTION_DOWN) return false
        if (vt == null) vt = VelocityTracker.obtain()
        vt?.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.rawX
                downY = e.rawY
                moved = false
                longFired = false
                oxS.stop(); oyS.stop()
                sqS.to(-3 * d)
                postDelayed(longRun, 420)
                l.onDown()
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = e.rawX - downX
                val dy = e.rawY - downY
                if (!moved && hypot(dx, dy) > slop) {
                    moved = true
                    removeCallbacks(longRun)
                }
                if (longFired) return true
                oxS.set((dx * 0.1f).coerceIn(-16 * d, 16 * d))
                oyS.set((dy * 0.08f).coerceIn(-8 * d, 3 * d))
                if (moved) l.onMove(dx, dy)
            }

            MotionEvent.ACTION_UP -> {
                removeCallbacks(longRun)
                vt?.computeCurrentVelocity(1000)
                val vx = vt?.xVelocity ?: 0f
                val vy = vt?.yVelocity ?: 0f
                release()
                val dx = e.rawX - downX
                val dy = e.rawY - downY
                when {
                    longFired -> l.onCancel()
                    !moved -> {
                        val now = SystemClock.uptimeMillis()
                        l.onCancel()
                        if (now - lastTapUp < 300) {
                            lastTapUp = 0
                            l.onDoubleTap()
                        } else {
                            lastTapUp = now
                        }
                    }
                    else -> l.onUp(dx, dy, vx, vy)
                }
            }

            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longRun)
                release()
                l.onCancel()
            }
        }
        return true
    }

    private fun release() {
        vt?.recycle()
        vt = null
        oxS.to(0f)
        oyS.to(0f)
        sqS.to(0f)
    }
}
