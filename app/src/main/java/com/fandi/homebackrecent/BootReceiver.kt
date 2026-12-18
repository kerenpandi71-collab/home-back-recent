package com.fandi.homebackrecent

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.content.ContextCompat

/** Menyalakan bar mode Root/Shizuku otomatis setelah HP menyala (jika diaktifkan). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!Prefs.autostart(context)) return
        if (HbrAccessibilityService.instance != null) return
        if (!Settings.canDrawOverlays(context)) return
        runCatching {
            ContextCompat.startForegroundService(context, Intent(context, OverlayService::class.java))
        }
    }
}
