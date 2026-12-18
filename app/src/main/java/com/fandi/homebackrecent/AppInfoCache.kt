package com.fandi.homebackrecent

import android.content.Context
import android.graphics.drawable.Drawable
import android.util.LruCache

object AppInfoCache {
    private val labels = HashMap<String, String>()
    private val icons = LruCache<String, Drawable>(64)

    fun label(c: Context, pkg: String): String = labels.getOrPut(pkg) {
        runCatching {
            val pm = c.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        }.getOrDefault(pkg)
    }

    /** Selalu mengembalikan salinan drawable supaya bisa dipakai di beberapa view. */
    fun icon(c: Context, pkg: String): Drawable? {
        val base = icons.get(pkg) ?: runCatching { c.packageManager.getApplicationIcon(pkg) }.getOrNull()
            ?.also { icons.put(pkg, it) } ?: return null
        return base.constantState?.newDrawable(c.resources)?.mutate() ?: base
    }

    fun exists(c: Context, pkg: String): Boolean =
        runCatching { c.packageManager.getApplicationInfo(pkg, 0) }.isSuccess
}
