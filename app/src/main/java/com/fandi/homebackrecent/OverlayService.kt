package com.fandi.homebackrecent

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat

/** Menjalankan bar tanpa Aksesibilitas (mode root / Shizuku). */
class OverlayService : Service() {

    companion object {
        @Volatile
        var running = false
            private set
        private const val CHANNEL = "bar"
    }

    private val handler = Handler(Looper.getMainLooper())
    private var controller: OverlayController? = null

    private val poll = object : Runnable {
        override fun run() {
            Shell.async { RecentTracker.pollForeground(this@OverlayService) }
            handler.postDelayed(this, 700)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startAsForeground()
        if (HbrAccessibilityService.instance != null) {
            stopSelf()
            return
        }
        running = true
        RecentTracker.init(this)
        controller = OverlayController(
            this,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            object : OverlayController.Capturer {
                override val fast: Boolean get() = false
                override fun capture(done: (Bitmap?) -> Unit) = captureWithShell(done)
            }
        ).also { it.showPill() }
        handler.post(poll)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        controller?.destroy()
        controller = null
        running = false
        super.onDestroy()
    }

    private fun startAsForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Bar navigasi", NotificationManager.IMPORTANCE_MIN)
        )
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Home Back Recent aktif")
            .setContentText("Bar gestur berjalan (mode Root/Shizuku)")
            .setOngoing(true)
            .setContentIntent(pi)
            .build()
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, 1, n, type)
    }

    /** Cuplikan lewat `screencap` (lebih lambat dari Aksesibilitas). */
    private fun captureWithShell(done: (Bitmap?) -> Unit) {
        val b = Actions.privileged(this) ?: Actions.anyPrivileged()
        if (b == null) {
            done(null)
            return
        }
        var finished = false
        val finish = { bmp: Bitmap? ->
            if (!finished) {
                finished = true
                done(bmp)
            }
        }
        handler.postDelayed({ finish(null) }, 1200)
        Shell.async {
            val bytes = Shell.exec(b, "screencap -p")
            val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
            val bmp = bytes?.takeIf { it.isNotEmpty() }?.let {
                BitmapFactory.decodeByteArray(it, 0, it.size, opts)
            }
            handler.post { finish(bmp) }
        }
    }
}
