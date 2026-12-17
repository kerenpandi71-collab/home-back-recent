package com.fandi.homebackrecent

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import rikka.shizuku.Shizuku

class MainActivity : AppCompatActivity() {

    private lateinit var status: TextView
    private lateinit var root: LinearLayout
    private val handler = Handler(Looper.getMainLooper())
    private val d by lazy { resources.displayMetrics.density }

    private val shizukuListener = Shizuku.OnRequestPermissionResultListener { _, _ ->
        runOnUiThread { refresh() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching { Shizuku.addRequestPermissionResultListener(shizukuListener) }

        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = (20 * d).toInt()
            setPadding(p, (28 * d).toInt(), p, (40 * d).toInt())
        }

        root.addView(TextView(this).apply {
            text = getString(R.string.app_name)
            textSize = 26f
            setTypeface(typeface, Typeface.BOLD)
        })
        root.addView(TextView(this).apply {
            text = "Bar navigasi & Recent gaya iOS untuk Android"
            textSize = 14f
            alpha = 0.7f
            setPadding(0, 0, 0, (12 * d).toInt())
        })
        status = TextView(this).apply {
            textSize = 15f
            setLineSpacing(0f, 1.3f)
        }
        root.addView(status)

        header("1. Izin")
        button("Aktifkan Aksesibilitas") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        button("Izinkan tampil di atas aplikasi lain") {
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
        }
        button("Izinkan Akses penggunaan (daftar Recent)") {
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        }
        button("Minta izin Shizuku") { requestShizuku() }
        button("Cek akses Root") {
            Actions.toast(this, "Mengecek root…")
            Shell.async {
                val ok = Shell.checkRoot()
                Prefs.setRootOk(this, ok)
                runOnUiThread {
                    Actions.toast(this, if (ok) "Root tersedia" else "Root tidak tersedia / ditolak")
                    refresh()
                }
            }
        }
        button("Beri semua izin otomatis (pakai Root/Shizuku)") { autoGrant() }

        header("2. Mode eksekusi")
        val group = RadioGroup(this)
        val modes = listOf(
            Mode.AUTO to "Otomatis (Aksesibilitas → Shizuku → Root)",
            Mode.ACCESSIBILITY to "Aksesibilitas saja",
            Mode.SHIZUKU to "Shizuku",
            Mode.ROOT to "Root"
        )
        val current = Prefs.mode(this)
        modes.forEachIndexed { i, (m, label) ->
            group.addView(RadioButton(this).apply {
                id = 1000 + i
                text = label
                isChecked = m == current
            })
        }
        group.setOnCheckedChangeListener { _, checkedId ->
            val m = modes.getOrNull(checkedId - 1000)?.first ?: return@setOnCheckedChangeListener
            Prefs.setMode(this, m)
            if (m == Mode.ROOT && Shell.rootAvailable == null) {
                Shell.async { Prefs.setRootOk(this, Shell.checkRoot()); runOnUiThread { refresh() } }
            }
            refresh()
        }
        root.addView(group)

        header("3. Tampilan")
        root.addView(CheckBox(this).apply {
            text = "Recent gaya iOS (kartu, swipe ke atas untuk menutup)"
            isChecked = Prefs.iosRecents(this@MainActivity)
            setOnCheckedChangeListener { _, v -> Prefs.setIosRecents(this@MainActivity, v) }
        })
        val widthLabel = TextView(this).apply { setPadding(0, (8 * d).toInt(), 0, 0) }
        fun setWidthLabel(v: Int) { widthLabel.text = "Lebar bar: $v%" }
        setWidthLabel(Prefs.pillWidthPercent(this))
        root.addView(widthLabel)
        root.addView(SeekBar(this).apply {
            max = 50
            progress = Prefs.pillWidthPercent(this@MainActivity) - 20
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    Prefs.setPillWidthPercent(this@MainActivity, p + 20)
                    setWidthLabel(p + 20)
                    OverlayController.active?.refreshPill()
                }

                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        })

        header("4. Jalankan tanpa Aksesibilitas")
        root.addView(TextView(this).apply {
            text = "Kalau Aksesibilitas aktif, bar otomatis berjalan. Tombol di bawah untuk memakai Root/Shizuku saja (butuh izin tampil di atas aplikasi lain)."
            alpha = 0.75f
        })
        button("Jalankan bar (Root/Shizuku)") { startOverlayService() }
        button("Hentikan bar") {
            stopService(Intent(this, OverlayService::class.java))
            handler.postDelayed({ refresh() }, 300)
        }

        header("Tes aksi")
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(
            "Home" to { Actions.home(this) },
            "Back" to { Actions.back(this) },
            "Recent" to { Actions.systemRecents(this) }
        ).forEach { (t, a) ->
            row.addView(Button(this).apply {
                text = t
                isAllCaps = false
                setOnClickListener { a() }
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
        root.addView(row)

        header("Cara pakai gestur")
        root.addView(TextView(this).apply {
            text = "• Swipe bar ke atas → Home\n" +
                "• Swipe ke atas lalu tahan sebentar → Recent\n" +
                "• Swipe bar ke kiri → Back\n" +
                "• Swipe bar ke kanan → aplikasi sebelumnya\n" +
                "• Di Recent: tap kartu untuk membuka, swipe kartu ke atas untuk menutup aplikasi"
            setLineSpacing(0f, 1.3f)
        })

        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(root, MATCH_PARENT, WRAP_CONTENT)
        })
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onDestroy() {
        runCatching { Shizuku.removeRequestPermissionResultListener(shizukuListener) }
        super.onDestroy()
    }

    private fun header(t: String) {
        root.addView(TextView(this).apply {
            text = t
            textSize = 18f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, (22 * d).toInt(), 0, (6 * d).toInt())
        })
    }

    private fun button(t: String, onClick: () -> Unit) {
        root.addView(Button(this).apply {
            text = t
            isAllCaps = false
            setOnClickListener { onClick() }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    private fun mark(ok: Boolean) = if (ok) "✅" else "❌"

    private fun refresh() {
        val a11y = HbrAccessibilityService.instance != null
        val overlay = Settings.canDrawOverlays(this)
        val usage = RecentTracker.hasUsageAccess(this)
        val shizuku = when {
            Shell.shizukuReady() -> "✅ siap"
            Shell.shizukuRunning() -> "⚠️ berjalan, izin belum diberikan"
            else -> "❌ tidak berjalan"
        }
        val rootTxt = when (Shell.rootAvailable) {
            true -> "✅ tersedia"
            false -> "❌ tidak tersedia"
            null -> "– belum dicek"
        }
        val bar = when {
            a11y -> "✅ aktif (Aksesibilitas)"
            OverlayService.running -> "✅ aktif (Root/Shizuku)"
            else -> "❌ tidak aktif"
        }
        status.text = "Bar: $bar\n" +
            "Aksesibilitas: ${mark(a11y)}\n" +
            "Tampil di atas aplikasi: ${mark(overlay)}\n" +
            "Akses penggunaan: ${mark(usage)}\n" +
            "Shizuku: $shizuku\n" +
            "Root: $rootTxt"
    }

    private fun requestShizuku() {
        try {
            when {
                !Shizuku.pingBinder() ->
                    Actions.toast(this, "Shizuku belum berjalan. Buka aplikasi Shizuku dan jalankan dulu.")
                Shizuku.isPreV11() -> Actions.toast(this, "Versi Shizuku terlalu lama, perbarui dulu.")
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED ->
                    Actions.toast(this, "Izin Shizuku sudah diberikan")
                else -> Shizuku.requestPermission(1001)
            }
        } catch (t: Throwable) {
            Actions.toast(this, "Shizuku error: ${t.message}")
        }
        refresh()
    }

    private fun autoGrant() {
        val b = Actions.anyPrivileged()
        if (b == null) {
            Actions.toast(this, "Berikan izin Shizuku atau cek Root dulu")
            return
        }
        Shell.async {
            val pkg = packageName
            Shell.exec(b, "appops set $pkg GET_USAGE_STATS allow")
            Shell.exec(b, "appops set $pkg SYSTEM_ALERT_WINDOW allow")
            if (Build.VERSION.SDK_INT >= 33) {
                Shell.exec(b, "pm grant $pkg android.permission.POST_NOTIFICATIONS")
            }
            val comp = "$pkg/${HbrAccessibilityService::class.java.name}"
            val cur = Shell.exec(b, "settings get secure enabled_accessibility_services")
                ?.toString(Charsets.UTF_8)?.trim().orEmpty()
            if (!cur.contains(comp)) {
                val nv = if (cur.isEmpty() || cur == "null") comp else "$cur:$comp"
                Shell.exec(b, "settings put secure enabled_accessibility_services $nv")
                Shell.exec(b, "settings put secure accessibility_enabled 1")
            }
            runOnUiThread {
                Actions.toast(this, "Izin diberikan")
                handler.postDelayed({ refresh() }, 600)
            }
        }
    }

    private fun startOverlayService() {
        if (HbrAccessibilityService.instance != null) {
            Actions.toast(this, "Bar sudah berjalan lewat Aksesibilitas")
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            Actions.toast(this, "Izinkan tampil di atas aplikasi lain dulu")
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2)
        }
        ContextCompat.startForegroundService(this, Intent(this, OverlayService::class.java))
        handler.postDelayed({ refresh() }, 500)
    }
}
