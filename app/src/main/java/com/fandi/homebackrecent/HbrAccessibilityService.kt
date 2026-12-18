package com.fandi.homebackrecent

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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
    private var lastShotAt = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        RecentTracker.init(this)
        stopService(Intent(this, OverlayService::class.java))
        OverlayController.active?.destroy()
        controller = OverlayController(
            this,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            object : OverlayController.Capturer {
                override val fast: Boolean get() = Build.VERSION.SDK_INT >= 30
                override fun capture(done: (Bitmap?) -> Unit) = captureScreen(done)
            }
        ).also { it.showPill() }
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

    /** Cuplikan layar lewat Aksesibilitas (Android 11+). Hasilnya bitmap HARDWARE, tanpa salin memori. */
    private fun captureScreen(done: (Bitmap?) -> Unit) {
        if (Build.VERSION.SDK_INT < 30) {
            done(null)
            return
        }
        // Android membatasi takeScreenshot ~3x per detik
        val wait = 340 - (SystemClock.uptimeMillis() - lastShotAt)
        if (wait > 0) {
            handler.postDelayed({ captureScreen(done) }, wait)
            return
        }
        lastShotAt = SystemClock.uptimeMillis()
        var finished = false
        val finish = { b: Bitmap? ->
            if (!finished) {
                finished = true
                done(b)
            }
        }
        handler.postDelayed({ finish(null) }, 600)
        try {
            screenshot(finish)
        } catch (t: Throwable) {
            finish(null)
        }
    }

    @RequiresApi(30)
    private fun screenshot(done: (Bitmap?) -> Unit) {
        takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
            override fun onSuccess(result: ScreenshotResult) {
                val hb = result.hardwareBuffer
                val bmp = try {
                    Bitmap.wrapHardwareBuffer(hb, result.colorSpace)
                } catch (_: Throwable) {
                    null
                } finally {
                    hb.close()
                }
                done(bmp)
            }

            override fun onFailure(errorCode: Int) {
                done(null)
            }
        })
    }
}
