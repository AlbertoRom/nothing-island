package com.albertorom.nothingisland

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import kotlin.math.max
import kotlin.math.roundToInt

object Bitmaps {

    fun fromIcon(ctx: Context, icon: Icon?, size: Int, tintWhite: Boolean): Bitmap? {
        if (icon == null) return null
        val dr = try {
            icon.loadDrawable(ctx)
        } catch (e: Exception) {
            null
        } ?: return null
        return fromDrawable(dr, size, tintWhite)
    }

    fun fromDrawable(dr: Drawable, size: Int, tintWhite: Boolean): Bitmap {
        val d = dr.mutate()
        if (tintWhite) d.setTint(Color.WHITE)
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        d.setBounds(0, 0, size, size)
        d.draw(c)
        return b
    }

    fun scale(src: Bitmap?, maxSide: Int): Bitmap? {
        if (src == null) return null
        if (src.width <= maxSide && src.height <= maxSide) return src
        val f = maxSide.toFloat() / max(src.width, src.height)
        return try {
            Bitmap.createScaledBitmap(
                src,
                (src.width * f).roundToInt().coerceAtLeast(1),
                (src.height * f).roundToInt().coerceAtLeast(1),
                true
            )
        } catch (e: Exception) {
            src
        }
    }
}
