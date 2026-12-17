package com.fandi.homebackrecent

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.LinearSnapHelper
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.abs
import kotlin.math.min

/** Layar Recent gaya iOS: kartu horizontal, tap untuk buka, swipe ke atas untuk tutup. */
@SuppressLint("ViewConstructor")
class RecentsView(
    ctx: Context,
    private val sw: Int,
    private val sh: Int,
    items: List<String>,
    private val cb: Callback
) : FrameLayout(ctx) {

    interface Callback {
        fun onDismiss()
        fun onLaunch(pkg: String)
        fun onKill(pkg: String)
        fun onKillAll(pkgs: List<String>)
        fun onHome()
    }

    private val d = resources.displayMetrics.density
    private val pm = ctx.packageManager
    private val data = items.filter { runCatching { pm.getApplicationInfo(it, 0) }.isSuccess }.toMutableList()
    private val cardW = (sw * 0.66f).toInt()
    private val cardH = min((cardW * sh.toFloat() / sw).toInt(), (sh * 0.62f).toInt())
    private val rv = RecyclerView(ctx)

    init {
        isFocusable = true
        isFocusableInTouchMode = true

        val dim = View(ctx).apply {
            setBackgroundColor(0xB3000000.toInt())
            setOnClickListener { cb.onDismiss() }
        }
        addView(dim, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        if (data.isEmpty()) {
            val empty = TextView(ctx).apply {
                text = "Belum ada aplikasi terbaru"
                setTextColor(Color.WHITE)
                textSize = 16f
                gravity = Gravity.CENTER
            }
            addView(empty, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        } else {
            setupList(ctx)
            val clear = TextView(ctx).apply {
                text = "Hapus semua"
                setTextColor(Color.WHITE)
                textSize = 14f
                setTypeface(typeface, Typeface.BOLD)
                val p = (10 * d).toInt()
                setPadding(p * 2, p, p * 2, p)
                background = GradientDrawable().apply {
                    setColor(0x40FFFFFF)
                    cornerRadius = 20 * d
                }
                setOnClickListener {
                    cb.onKillAll(data.toList())
                    cb.onDismiss()
                }
            }
            addView(
                clear,
                LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = (56 * d).toInt() }
            )
        }

        val bar = GestureBarView(ctx, object : GestureBarView.Listener {
            override fun onHome() = cb.onHome()
            override fun onBack() = cb.onDismiss()
            override fun onPrevious() = cb.onDismiss()
            override fun onRecents() {}
        })
        addView(
            bar,
            LayoutParams((sw * 0.4f + 48 * d).toInt(), (30 * d).toInt(),
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        )
        alpha = 0f
    }

    private fun setupList(ctx: Context) {
        rv.layoutManager = LinearLayoutManager(ctx, RecyclerView.HORIZONTAL, true)
        rv.clipToPadding = false
        rv.clipChildren = false
        rv.overScrollMode = OVER_SCROLL_NEVER
        val gap = (10 * d).toInt()
        val side = (sw - cardW) / 2 - gap
        rv.setPadding(side, 0, side, 0)
        rv.addItemDecoration(object : RecyclerView.ItemDecoration() {
            override fun getItemOffsets(out: Rect, v: View, parent: RecyclerView, state: RecyclerView.State) {
                out.left = gap
                out.right = gap
            }
        })
        rv.adapter = Adapter()
        LinearSnapHelper().attachToRecyclerView(rv)
        rv.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) = applyScale()
        })
        rv.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyScale() }

        ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.UP) {
            override fun onMove(
                rv: RecyclerView, vh: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder
            ) = false

            override fun getSwipeThreshold(vh: RecyclerView.ViewHolder) = 0.25f

            override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) {
                val pos = vh.bindingAdapterPosition
                if (pos == RecyclerView.NO_POSITION || pos >= data.size) return
                val pkg = data.removeAt(pos)
                rv.adapter?.notifyItemRemoved(pos)
                cb.onKill(pkg)
                if (data.isEmpty()) cb.onDismiss()
            }
        }).attachToRecyclerView(rv)

        addView(
            rv,
            LayoutParams(LayoutParams.MATCH_PARENT, cardH + (48 * d).toInt(), Gravity.CENTER)
        )
        rv.scrollToPosition(0)
    }

    private fun applyScale() {
        val w = rv.width
        if (w == 0) return
        val cx = w / 2f
        for (i in 0 until rv.childCount) {
            val c = rv.getChildAt(i)
            val ccx = (c.left + c.right) / 2f
            val f = min(1f, abs(cx - ccx) / w)
            val s = 1f - 0.14f * f
            c.scaleX = s
            c.scaleY = s
        }
    }

    fun animateIn() {
        alpha = 0f
        rv.scaleX = 1.12f
        rv.scaleY = 1.12f
        animate().alpha(1f).setDuration(170).start()
        rv.animate().scaleX(1f).scaleY(1f).setDuration(240)
            .setInterpolator(DecelerateInterpolator()).start()
    }

    fun animateOut(end: () -> Unit) {
        animate().alpha(0f).setDuration(130).withEndAction(end).start()
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (e.keyCode == KeyEvent.KEYCODE_BACK) {
            if (e.action == KeyEvent.ACTION_UP) cb.onDismiss()
            return true
        }
        return super.dispatchKeyEvent(e)
    }

    private inner class VH(
        root: View,
        val icon: ImageView,
        val label: TextView,
        val shot: ImageView,
        val bigIcon: ImageView
    ) : RecyclerView.ViewHolder(root)

    private inner class Adapter : RecyclerView.Adapter<VH>() {
        override fun getItemCount() = data.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val c = parent.context
            val root = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = RecyclerView.LayoutParams(cardW, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            val header = LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding((4 * d).toInt(), 0, 0, (8 * d).toInt())
            }
            val icon = ImageView(c)
            header.addView(icon, LinearLayout.LayoutParams((26 * d).toInt(), (26 * d).toInt()))
            val label = TextView(c).apply {
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTypeface(typeface, Typeface.BOLD)
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
            }
            header.addView(label, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = (8 * d).toInt()
            })
            root.addView(header)

            val card = FrameLayout(c).apply {
                background = GradientDrawable().apply {
                    setColor(0xFFF2F2F7.toInt())
                    cornerRadius = 26 * d
                }
                clipToOutline = true
                elevation = 10 * d
            }
            val shot = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
            card.addView(shot, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            val big = ImageView(c)
            card.addView(big, FrameLayout.LayoutParams((72 * d).toInt(), (72 * d).toInt(), Gravity.CENTER))
            root.addView(card, LinearLayout.LayoutParams(cardW, cardH))

            val vh = VH(root, icon, label, shot, big)
            card.setOnClickListener {
                val pos = vh.bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION && pos < data.size) cb.onLaunch(data[pos])
            }
            return vh
        }

        override fun onBindViewHolder(h: VH, position: Int) {
            val pkg = data[position]
            val appIcon = runCatching { pm.getApplicationIcon(pkg) }.getOrNull()
            h.icon.setImageDrawable(appIcon)
            h.label.text = runCatching {
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            }.getOrDefault(pkg)
            val bmp = RecentTracker.snapshot(pkg)
            if (bmp != null && !bmp.isRecycled) {
                h.shot.setImageBitmap(bmp)
                h.bigIcon.visibility = View.GONE
            } else {
                h.shot.setImageDrawable(null)
                h.bigIcon.setImageDrawable(appIcon)
                h.bigIcon.visibility = View.VISIBLE
            }
            h.itemView.translationY = 0f
            h.itemView.alpha = 1f
        }
    }
}
