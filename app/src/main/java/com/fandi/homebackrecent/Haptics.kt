package com.fandi.homebackrecent

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

object Haptics {
    private var vib: Vibrator? = null

    private fun vibrator(c: Context): Vibrator? {
        vib?.let { return it }
        val v = if (Build.VERSION.SDK_INT >= 31) {
            c.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            c.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        vib = v
        return v
    }

    fun tick(c: Context) = play(c, 2 /* EFFECT_TICK */, 8)
    fun click(c: Context) = play(c, 0 /* EFFECT_CLICK */, 14)
    fun heavy(c: Context) = play(c, 5 /* EFFECT_HEAVY_CLICK */, 22)

    private fun play(c: Context, effect: Int, fallbackMs: Long) {
        if (!Prefs.haptics(c)) return
        val v = vibrator(c) ?: return
        try {
            if (!v.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= 29) {
                v.vibrate(VibrationEffect.createPredefined(effect))
            } else {
                v.vibrate(VibrationEffect.createOneShot(fallbackMs, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        } catch (_: Throwable) {
        }
    }
}
