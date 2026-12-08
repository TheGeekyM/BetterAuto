package com.simoneluconi.betterauto.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import org.maplibre.android.maps.Style

/**
 * The places on the map (the style's "poi" layer: cafés, restaurants, mosques, fuel…): a white disc ringed in its
 * kind's colour with the kind's emoji, drawn once per style load. The style has no sprite; these are its icons.
 *
 * ponytail: emoji glyphs, the phone's own emoji font; drawn vector icons if they look off on a head unit.
 */
internal object PoiIcons {
    private val Kinds = mapOf(
        "poi-cafe" to ("☕" to 0xFF8D5A3B), "poi-food" to ("🍴" to 0xFFE8710A), "poi-icecream" to ("🍦" to 0xFFE8710A),
        "poi-bakery" to ("🥐" to 0xFFE8710A), "poi-fuel" to ("⛽" to 0xFF1A73E8), "poi-parking" to ("🅿" to 0xFF1A73E8),
        "poi-hospital" to ("🏥" to 0xFFD93025), "poi-pharmacy" to ("💊" to 0xFFD93025), "poi-bank" to ("🏦" to 0xFF5F6368),
        "poi-shop" to ("🛒" to 0xFF9334E6), "poi-hotel" to ("🏨" to 0xFFC2185B), "poi-school" to ("🎓" to 0xFF5F6368),
        "poi-sight" to ("🏛" to 0xFF12B5CB), "poi-mosque" to ("🕌" to 0xFF188038), "poi-church" to ("⛪" to 0xFF188038),
        "poi-other" to ("📍" to 0xFF5F6368),
    )

    fun add(context: Context, style: Style) {
        val px = (30 * context.resources.displayMetrics.density).toInt()
        for ((name, kind) in Kinds) style.addImage(name, icon(px, kind.first, kind.second.toInt()))
    }

    private fun icon(px: Int, emoji: String, ring: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val r = px / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = 0x40000000
        canvas.drawCircle(r, r + px * 0.03f, r * 0.94f, paint)
        paint.color = ring
        canvas.drawCircle(r, r, r * 0.92f, paint)
        paint.color = 0xFFFFFFFF.toInt()
        canvas.drawCircle(r, r, r * 0.76f, paint)
        paint.textSize = px * 0.46f
        paint.textAlign = Paint.Align.CENTER
        val y = r - (paint.descent() + paint.ascent()) / 2
        canvas.drawText(emoji, r, y, paint)
        return bitmap
    }
}
