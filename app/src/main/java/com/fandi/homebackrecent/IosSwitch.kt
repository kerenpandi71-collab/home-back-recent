package com.fandi.homebackrecent

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.view.animation.PathInterpolator

/** Saklar bergaya iOS. */
class IosSwitch(ctx: Context, private val dark: Boolean) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val track = Paint(Paint.ANTI_ALIAS_FLAG)
    private val knob = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        setShadowLayer(2.5f * d, 0f, 1.5f * d, 0x33000000)
    }
    private val rect = RectF()
    private var t = 0f
    private var anim: ValueAnimator? = null
    var onChange: ((Boolean) -> Unit)? = null

    var checked = false
        private set

    fun setChecked(v: Boolean, animate: Boolean) {
        checked = v
        anim?.cancel()
        if (!animate) {
            t = if (v) 1f else 0f
            invalidate()
            return
        }
        anim = ValueAnimator.ofFloat(t, if (v) 1f else 0f).apply {
            duration = 220
            interpolator = PathInterpolator(0.3f, 0.7f, 0.2f, 1f)
            addUpdateListener { t = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null)
        setOnClickListener {
            setChecked(!checked, true)
            Haptics.tick(context)
            onChange?.invoke(checked)
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension((51 * d).toInt(), (31 * d).toInt())
    }

    private fun mix(a: Int, b: Int, f: Float): Int {
        val ia = 1 - f
        return Color.argb(
            (Color.alpha(a) * ia + Color.alpha(b) * f).toInt(),
            (Color.red(a) * ia + Color.red(b) * f).toInt(),
            (Color.green(a) * ia + Color.green(b) * f).toInt(),
            (Color.blue(a) * ia + Color.blue(b) * f).toInt()
        )
    }

    override fun onDraw(c: Canvas) {
        val off = if (dark) 0xFF39393D.toInt() else 0xFFE9E9EA.toInt()
        track.color = mix(off, 0xFF34C759.toInt(), t)
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        c.drawRoundRect(rect, height / 2f, height / 2f, track)
        val r = height / 2f - 2 * d
        val cx = (2 * d + r) + (width - 2 * (2 * d + r)) * t
        c.drawCircle(cx, height / 2f, r, knob)
    }
}
