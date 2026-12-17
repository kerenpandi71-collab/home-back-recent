package com.fandi.homebackrecent

import android.content.pm.PackageManager
import android.util.Log
import rikka.shizuku.Shizuku
import java.util.concurrent.Executors

enum class Backend { SHIZUKU, ROOT }

object Shell {
    private const val TAG = "HBR-Shell"

    @Volatile
    var rootAvailable: Boolean? = null

    private val io = Executors.newSingleThreadExecutor()

    fun async(block: () -> Unit) {
        io.execute {
            try {
                block()
            } catch (t: Throwable) {
                Log.w(TAG, "async failed", t)
            }
        }
    }

    fun shizukuRunning(): Boolean = try {
        Shizuku.pingBinder()
    } catch (t: Throwable) {
        false
    }

    fun shizukuReady(): Boolean = try {
        Shizuku.pingBinder() && !Shizuku.isPreV11() &&
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (t: Throwable) {
        false
    }

    /** Harus dipanggil di background thread. */
    fun checkRoot(): Boolean {
        val ok = try {
            val p = Runtime.getRuntime().exec(arrayOf("su", "-c", "id"))
            val out = p.inputStream.bufferedReader().readText()
            p.waitFor()
            out.contains("uid=0")
        } catch (t: Throwable) {
            false
        }
        rootAvailable = ok
        return ok
    }

    fun execRoot(cmd: String): ByteArray? = try {
        val p = Runtime.getRuntime().exec(arrayOf("su", "-c", cmd))
        val bytes = p.inputStream.readBytes()
        p.errorStream.readBytes()
        p.waitFor()
        bytes
    } catch (t: Throwable) {
        Log.w(TAG, "root exec failed: $cmd", t)
        null
    }

    /**
     * Shizuku 13 menyembunyikan newProcess(), jadi dipanggil lewat reflection.
     * Proses berjalan sebagai uid shell (2000).
     */
    fun execShizuku(cmd: String): ByteArray? = try {
        val m = Shizuku::class.java.getDeclaredMethod(
            "newProcess",
            Array<String>::class.java,
            Array<String>::class.java,
            String::class.java
        )
        m.isAccessible = true
        val p = m.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process
        val bytes = p.inputStream.readBytes()
        p.errorStream.readBytes()
        p.waitFor()
        bytes
    } catch (t: Throwable) {
        Log.w(TAG, "shizuku exec failed: $cmd", t)
        null
    }

    fun exec(b: Backend, cmd: String): ByteArray? =
        if (b == Backend.ROOT) execRoot(cmd) else execShizuku(cmd)
}
