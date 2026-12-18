package com.fandi.homebackrecent

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Outline
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView

/**
 * Satu kartu aplikasi. Ukurannya selalu = ukuran layar, lalu diperkecil dengan scale,
 * jadi bisa membesar mulus sampai layar penuh. Sudut dipotong lewat outline (GPU).
 */
@SuppressLint("ViewConstructor")
class CardView(ctx: Context, val pkg: String, w: Int, h: Int, shot: Bitmap?, dark: Boolean) : FrameLayout(ctx) {

    var radius = 0f
        set(v) {
            if (field != v) {
                field = v
                invalidateOutline()
            }
        }

    init {
        layoutParams = LayoutParams(w, h)
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, radius)
            }
        }
        clipToOutline = true
        setBackgroundColor(if (dark) 0xFF1C1C1E.toInt() else 0xFFF2F2F7.toInt())
        if (shot != null && !shot.isRecycled) {
            addView(ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageBitmap(shot)
            }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        } else {
            val s = (120 * resources.displayMetrics.density).toInt()
            addView(ImageView(ctx).apply {
                setImageDrawable(AppInfoCache.icon(ctx, pkg))
            }, LayoutParams(s, s, Gravity.CENTER))
        }
    }
}
