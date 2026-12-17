package com.fandi.homebackrecent

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Bar gestur gaya iOS.
 *  - Swipe ke atas            -> Home
 *  - Swipe ke atas lalu tahan -> Recent
 *  - Swipe ke kiri            -> Back
 *  - Swipe ke kanan           -> Aplikasi sebelumnya
 */
@SuppressLint("ViewConstructor")
class GestureBarView(ctx: Context, private val listener: Listener) : View(ctx) {

    interface Listener {
        fun onHome()
        fun onBack()
        fun onPrevious()
        fun onRecents()
    }

    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        alpha = 235
        setShadowLayer(3 * d, 0f, 0f, 0x99000000.toInt())
    }
    private val rect = RectF()
    private var offsetX = 0f
    private var offsetY = 0f
    private var downX = 0f
    private var downY = 0f
    private var anchorX = 0f
    private var anchorY = 0f
    private var triggered = false
    private var holdPosted = false

    private val hold = Runnable {
        holdPosted = false
        if (!triggered) {
            triggered = true
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            resetOffset()
            listener.onRecents()
        }
    }

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    override fun onDraw(c: Canvas) {
        val barH = 5 * d
        val padX = 24 * d
        val bottom = height - 9 * d + offsetY
        rect.set(padX + offsetX, bottom - barH, width - padX + offsetX, bottom)
        c.drawRoundRect(rect, barH / 2, barH / 2, paint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.rawX; downY = e.rawY
                anchorX = downX; anchorY = downY
                triggered = false
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = e.rawX - downX
                val dy = e.rawY - downY
                if (!triggered) {
                    offsetY = (dy * 0.25f).coerceIn(-14 * d, 0f)
                    offsetX = (dx * 0.15f).coerceIn(-20 * d, 20 * d)
                    invalidate()
                }
                if (!triggered && -dy > 70 * d && abs(dy) > abs(dx)) {
                    val moved = hypot(e.rawX - anchorX, e.rawY - anchorY)
                    if (!holdPosted || moved > 12 * d) {
                        anchorX = e.rawX; anchorY = e.rawY
                        removeCallbacks(hold)
                        postDelayed(hold, 180)
                        holdPosted = true
                    }
                } else if (holdPosted) {
                    removeCallbacks(hold)
                    holdPosted = false
                }
            }

            MotionEvent.ACTION_UP -> {
                removeCallbacks(hold)
                holdPosted = false
                resetOffset()
                if (triggered) return true
                val dx = e.rawX - downX
                val dy = e.rawY - downY
                when {
                    -dy > 28 * d && -dy >= abs(dx) -> listener.onHome()
                    abs(dx) > 40 * d && abs(dx) > abs(dy) ->
                        if (dx < 0) listener.onBack() else listener.onPrevious()
                }
            }

            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(hold)
                holdPosted = false
                resetOffset()
            }
        }
        return true
    }

    private fun resetOffset() {
        offsetX = 0f
        offsetY = 0f
        invalidate()
    }
}
