package com.fandi.homebackrecent

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import rikka.shizuku.Shizuku

/** Layar pengaturan bergaya iOS (daftar berkelompok). */
class MainActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private val d by lazy { resources.displayMetrics.density }
    private val dark by lazy {
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }
    private val cBg get() = if (dark) Color.BLACK else 0xFFF2F2F7.toInt()
    private val cGroup get() = if (dark) 0xFF1C1C1E.toInt() else Color.WHITE
    private val cText get() = if (dark) Color.WHITE else Color.BLACK
    private val cSub get() = 0xFF8E8E93.toInt()
    private val cSep get() = if (dark) 0xFF38383A.toInt() else 0xFFC6C6C8.toInt()
    private val cBlue get() = if (dark) 0xFF0A84FF.toInt() else 0xFF007AFF.toInt()
    private val cGreen = 0xFF34C759.toInt()
    private val cRed = 0xFFFF3B30.toInt()

    private lateinit var root: LinearLayout
    private val refreshers = ArrayList<() -> Unit>()

    private val shizukuListener = Shizuku.OnRequestPermissionResultListener { _, _ ->
        runOnUiThread { refresh() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
        runCatching { Shizuku.addRequestPermissionResultListener(shizukuListener) }
        build()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onDestroy() {
        runCatching { Shizuku.removeRequestPermissionResultListener(shizukuListener) }
        super.onDestroy()
    }

    private fun refresh() = refreshers.forEach { it() }

    // ------------------------------------------------------------ builders

    private fun build() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((16 * d).toInt(), 0, (16 * d).toInt(), (48 * d).toInt())
        }
        val scroll = ScrollView(this).apply {
            setBackgroundColor(cBg)
            isVerticalScrollBarEnabled = false
            addView(root, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }
        setContentView(scroll)

        root.addView(TextView(this).apply {
            text = "Home Back Recent"
            setTextColor(cText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 32f)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setPadding((4 * d).toInt(), (20 * d).toInt(), 0, (2 * d).toInt())
        })
        root.addView(TextView(this).apply {
            text = "Navigasi gestur & Recent gaya iPhone"
            setTextColor(cSub)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setPadding((4 * d).toInt(), 0, 0, (8 * d).toInt())
        })

        heroCard()

        section("IZIN", "Cukup salah satu: Aksesibilitas, Shizuku, atau Root. Aksesibilitas memberi transisi paling mulus.") {
            statusRow("Aksesibilitas", { HbrAccessibilityService.instance != null }) {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
            statusRow("Tampil di atas aplikasi", { Settings.canDrawOverlays(this@MainActivity) }) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            }
            statusRow("Akses penggunaan", { RecentTracker.hasUsageAccess(this@MainActivity) }) {
                startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            }
            valueRow("Shizuku", {
                when {
                    Shell.shizukuReady() -> "Siap"
                    Shell.shizukuRunning() -> "Minta izin"
                    else -> "Tidak berjalan"
                }
            }) { requestShizuku() }
            valueRow("Root", {
                when (Shell.rootAvailable) {
                    true -> "Tersedia"
                    false -> "Tidak tersedia"
                    null -> "Cek"
                }
            }) { checkRoot() }
            actionRow("Beri semua izin otomatis", last = true) { autoGrant() }
        }

        section("MODE") {
            valueRow("Cara menjalankan aksi", { Prefs.mode(this@MainActivity).label }, last = true) {
                pick("Cara menjalankan aksi", Mode.values().map { it.label }, Prefs.mode(this@MainActivity).ordinal) {
                    Prefs.setMode(this@MainActivity, Mode.values()[it])
                    if (Mode.values()[it] == Mode.ROOT && Shell.rootAvailable == null) checkRoot()
                    refresh()
                }
            }
        }

        section("GESTUR BAR", "Swipe ke atas lalu tahan sebentar untuk membuka Recent. Swipe ke kanan untuk kembali ke aplikasi sebelumnya; ulangi cepat untuk mundur lebih jauh.") {
            Gesture.values().forEachIndexed { i, g ->
                valueRow(g.label, { Prefs.action(this@MainActivity, g).label }, last = i == Gesture.values().size - 1) {
                    val acts = GestureAction.values()
                    pick(g.label, acts.map { it.label }, Prefs.action(this@MainActivity, g).ordinal) {
                        Prefs.setAction(this@MainActivity, g, acts[it])
                        refresh()
                    }
                }
            }
        }

        section("TAMPILAN BAR") {
            sliderRow("Lebar", 20, 70, { Prefs.pillWidthPercent(this@MainActivity) }, "%") {
                Prefs.setPillWidthPercent(this@MainActivity, it); OverlayController.active?.refreshPill()
            }
            sliderRow("Ketebalan", 3, 8, { Prefs.pillThickness(this@MainActivity) }, " dp") {
                Prefs.setPillThickness(this@MainActivity, it); OverlayController.active?.refreshPill()
            }
            sliderRow("Jarak dari bawah", 0, 24, { Prefs.pillOffset(this@MainActivity) }, " dp") {
                Prefs.setPillOffset(this@MainActivity, it); OverlayController.active?.refreshPill()
            }
            sliderRow("Opasitas", 30, 100, { Prefs.pillOpacity(this@MainActivity) }, "%") {
                Prefs.setPillOpacity(this@MainActivity, it); OverlayController.active?.refreshPill()
            }
            valueRow("Warna", { Prefs.pillColor(this@MainActivity).label }) {
                pick("Warna bar", PillColor.values().map { it.label }, Prefs.pillColor(this@MainActivity).ordinal) {
                    Prefs.setPillColor(this@MainActivity, PillColor.values()[it])
                    OverlayController.active?.refreshPill()
                    refresh()
                }
            }
            switchRow("Getaran (haptic)", { Prefs.haptics(this@MainActivity) }, last = true) {
                Prefs.setHaptics(this@MainActivity, it)
            }
        }

        section("RECENT", "Tekan lama kartu untuk mengunci aplikasi (tidak ikut terhapus), membuka info aplikasi, atau menutupnya.") {
            switchRow("Recent gaya iOS", { Prefs.iosRecents(this@MainActivity) }) {
                Prefs.setIosRecents(this@MainActivity, it)
            }
            switchRow("Tampilkan info RAM", { Prefs.showRam(this@MainActivity) }, last = true) {
                Prefs.setShowRam(this@MainActivity, it)
            }
        }

        section("TANPA AKSESIBILITAS", "Untuk Root/Shizuku saja. Transisi interaktif butuh Aksesibilitas karena cuplikan layar lewat shell lebih lambat.") {
            actionRow("Jalankan bar (Root/Shizuku)") { startOverlayService() }
            actionRow("Hentikan bar", red = true) {
                stopService(Intent(this@MainActivity, OverlayService::class.java))
                handler.postDelayed({ refresh() }, 300)
            }
            switchRow("Nyalakan otomatis saat HP hidup", { Prefs.autostart(this@MainActivity) }, last = true) {
                Prefs.setAutostart(this@MainActivity, it)
            }
        }

        section("TES") {
            actionRow("Home") { Actions.home(this@MainActivity) }
            actionRow("Back") { Actions.back(this@MainActivity) }
            actionRow("Recent bawaan sistem", last = true) { Actions.systemRecents(this@MainActivity) }
        }

        root.addView(TextView(this).apply {
            text = "Versi ${BuildConfig.VERSION_NAME}"
            setTextColor(cSub)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            gravity = Gravity.CENTER
            setPadding(0, (24 * d).toInt(), 0, 0)
        })
    }

    private fun groupBg(): GradientDrawable = GradientDrawable().apply {
        setColor(cGroup)
        cornerRadius = 12 * d
    }

    private fun heroCard() {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = groupBg()
            val p = (18 * d).toInt()
            setPadding(p, p, p, p)
        }
        val dot = View(this)
        val title = TextView(this).apply {
            setTextColor(cText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(dot, LinearLayout.LayoutParams((12 * d).toInt(), (12 * d).toInt()).apply {
                marginEnd = (10 * d).toInt()
            })
            addView(title)
        }
        val sub = TextView(this).apply {
            setTextColor(cSub)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(0, (6 * d).toInt(), 0, 0)
        }
        card.addView(row)
        card.addView(sub)
        root.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = (12 * d).toInt() })
        refreshers.add {
            val a11y = HbrAccessibilityService.instance != null
            val on = a11y || OverlayService.running
            dot.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (on) cGreen else cRed)
            }
            title.text = if (on) "Bar aktif" else "Bar belum aktif"
            sub.text = when {
                a11y -> "Berjalan lewat Aksesibilitas · transisi interaktif penuh"
                OverlayService.running -> "Berjalan lewat Root/Shizuku"
                else -> "Aktifkan Aksesibilitas di bawah untuk mulai"
            }
        }
    }

    private inner class Group(val box: LinearLayout)

    private fun section(header: String?, footer: String? = null, body: Group.() -> Unit) {
        if (header != null) root.addView(TextView(this).apply {
            text = header
            setTextColor(cSub)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding((16 * d).toInt(), (28 * d).toInt(), 0, (7 * d).toInt())
        })
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = groupBg()
            clipToOutline = true
        }
        root.addView(box, LinearLayout.LayoutParams(-1, -2).apply {
            if (header == null) topMargin = (28 * d).toInt()
        })
        Group(box).body()
        if (footer != null) root.addView(TextView(this).apply {
            text = footer
            setTextColor(cSub)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setLineSpacing(0f, 1.15f)
            setPadding((16 * d).toInt(), (7 * d).toInt(), (16 * d).toInt(), 0)
        })
    }

    private fun Group.row(last: Boolean, clickable: Boolean, content: LinearLayout.() -> Unit): LinearLayout {
        val r = LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = (48 * d).toInt()
            setPadding((16 * d).toInt(), (6 * d).toInt(), (14 * d).toInt(), (6 * d).toInt())
            if (clickable) {
                background = RippleDrawable(
                    ColorStateList.valueOf(if (dark) 0x22FFFFFF else 0x14000000), null,
                    GradientDrawable().apply { setColor(Color.WHITE) }
                )
            }
            content()
        }
        box.addView(r, LinearLayout.LayoutParams(-1, -2))
        if (!last) box.addView(View(this@MainActivity).apply { setBackgroundColor(cSep) },
            LinearLayout.LayoutParams(-1, (0.5f * d).toInt().coerceAtLeast(1)).apply {
                marginStart = (16 * d).toInt()
            })
        return r
    }

    private fun LinearLayout.label(t: String, color: Int = cText): TextView {
        val tv = TextView(context).apply {
            text = t
            setTextColor(color)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        }
        addView(tv, LinearLayout.LayoutParams(0, -2, 1f))
        return tv
    }

    private fun LinearLayout.chevron() {
        addView(TextView(context).apply {
            text = "›"
            setTextColor(0xFFC4C4C7.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            setPadding((8 * d).toInt(), 0, 0, (3 * d).toInt())
        })
    }

    private fun Group.valueRow(title: String, value: () -> String, last: Boolean = false, onClick: () -> Unit) {
        lateinit var v: TextView
        row(last, true) {
            label(title)
            v = TextView(context).apply {
                setTextColor(cSub)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                maxWidth = (170 * d).toInt()
                isSingleLine = true
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            addView(v)
            chevron()
            setOnClickListener { onClick() }
        }
        val upd = { v.text = value() }
        upd()
        refreshers.add(upd)
    }

    private fun Group.statusRow(title: String, ok: () -> Boolean, last: Boolean = false, onClick: () -> Unit) {
        lateinit var v: TextView
        row(last, true) {
            label(title)
            v = TextView(context).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f) }
            addView(v)
            chevron()
            setOnClickListener { onClick() }
        }
        val upd = {
            val o = ok()
            v.text = if (o) "Aktif" else "Nonaktif"
            v.setTextColor(if (o) cGreen else cSub)
        }
        upd()
        refreshers.add(upd)
    }

    private fun Group.actionRow(title: String, last: Boolean = false, red: Boolean = false, onClick: () -> Unit) {
        row(last, true) {
            label(title, if (red) cRed else cBlue)
            setOnClickListener { onClick() }
        }
    }

    private fun Group.switchRow(title: String, get: () -> Boolean, last: Boolean = false, set: (Boolean) -> Unit) {
        val sw = IosSwitch(this@MainActivity, dark)
        row(last, false) {
            label(title)
            addView(sw)
        }
        sw.setChecked(get(), false)
        sw.onChange = set
    }

    private fun Group.sliderRow(title: String, min: Int, max: Int, get: () -> Int, unit: String, set: (Int) -> Unit) {
        row(false, false) {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.START
            val top = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            top.label(title)
            val value = TextView(context).apply {
                setTextColor(cSub)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                text = "${get()}$unit"
            }
            top.addView(value)
            addView(top, LinearLayout.LayoutParams(-1, -2).apply { topMargin = (6 * d).toInt() })
            addView(SeekBar(context).apply {
                this.max = max - min
                progress = get() - min
                progressTintList = ColorStateList.valueOf(cBlue)
                thumbTintList = ColorStateList.valueOf(Color.WHITE)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                        if (!fromUser) return
                        set(p + min)
                        value.text = "${p + min}$unit"
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) { Haptics.tick(context) }
                })
            }, LinearLayout.LayoutParams(-1, -2))
        }
    }

    private fun pick(title: String, items: List<String>, selected: Int, onPick: (Int) -> Unit) {
        AlertDialog.Builder(this)
            .setTitle(title)
            .setSingleChoiceItems(items.toTypedArray(), selected) { dlg, which ->
                onPick(which)
                dlg.dismiss()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    // -------------------------------------------------------------- actions

    private fun checkRoot() {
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
            Shell.exec(b, "appops set $pkg ACCESS_RESTRICTED_SETTINGS allow")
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
                handler.postDelayed({ refresh() }, 700)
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
