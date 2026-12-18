package com.fandi.homebackrecent

import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce

/** Pembungkus kecil SpringAnimation (fisika pegas, mirip animasi iOS). Pakai di main thread. */
class Spring(
    initial: Float,
    stiffness: Float = 500f,
    damping: Float = 0.86f,
    minChange: Float = 0.001f,
    private val onUpdate: (Float) -> Unit
) {
    private val holder = FloatValueHolder(initial)
    private var endAction: (() -> Unit)? = null
    private val anim = SpringAnimation(holder).apply {
        spring = SpringForce(initial).setStiffness(stiffness).setDampingRatio(damping)
        setMinimumVisibleChange(minChange)
        addUpdateListener { _, _, _ -> onUpdate(holder.value) }
        addEndListener { _, canceled, _, _ ->
            val a = endAction
            endAction = null
            if (!canceled) a?.invoke()
        }
    }

    val value: Float get() = holder.value
    val running: Boolean get() = anim.isRunning

    fun set(v: Float) {
        stop()
        holder.value = v
        onUpdate(v)
    }

    fun to(target: Float, velocity: Float? = null, end: (() -> Unit)? = null) {
        endAction = end
        if (velocity != null && !anim.isRunning) anim.setStartVelocity(velocity)
        anim.animateToFinalPosition(target)
    }

    fun stop() {
        endAction = null
        if (anim.isRunning) anim.cancel()
    }
}
