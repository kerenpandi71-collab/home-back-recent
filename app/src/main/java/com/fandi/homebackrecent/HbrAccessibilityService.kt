package com.fandi.homebackrecent

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import androidx.annotation.RequiresApi

class HbrAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: HbrAccessibilityService? = null
            private set
    }

    private val handler = Handler(Looper.getMainLooper())
    private var controller: OverlayController? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        RecentTracker.init(this)
        // Bar dari mode tanpa Aksesibilitas tidak perlu lagi.
        stopService(Intent(this, OverlayService::class.java))
        OverlayController.active?.destroy()
        controller = OverlayController(
            this,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        ) { _, done -> captureCurrent(done) }.also { it.showPill() }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pkg = event.packageName?.toString() ?: return
            RecentTracker.onForeground(this, pkg)
        }
    }

    override fun onInterrupt() {}

    private fun cleanup() {
        controller?.destroy()
        controller = null
        instance = null
    }

    override fun onUnbind(intent: Intent?): Boolean {
        cleanup()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        cleanup()
        super.onDestroy()
    }

    /** Ambil cuplikan aplikasi saat ini (Android 11+), batas waktu 300 ms. */
    private fun captureCurrent(done: () -> Unit) {
        val pkg = RecentTracker.current
        if (pkg == null || Build.VERSION.SDK_INT < 30) {
            done()
            return
        }
        var finished = false
        val finish = {
            if (!finished) {
                finished = true
                done()
            }
        }
        handler.postDelayed({ finish() }, 300)
        try {
            screenshot(pkg) { finish() }
        } catch (t: Throwable) {
            finish()
        }
    }

    @RequiresApi(30)
    private fun screenshot(pkg: String, after: () -> Unit) {
        takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
            override fun onSuccess(result: ScreenshotResult) {
                val hb = result.hardwareBuffer
                try {
                    val hw: Bitmap? = Bitmap.wrapHardwareBuffer(hb, result.colorSpace)
                    if (hw != null) {
                        RecentTracker.putSnapshot(pkg, RecentTracker.downscale(hw))
                        hw.recycle()
                    }
                } catch (_: Throwable) {
                } finally {
                    hb.close()
                }
                after()
            }

            override fun onFailure(errorCode: Int) {
                after()
            }
        })
    }
}
