package com.simoneluconi.betterauto.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import org.maplibre.android.maps.Style

/**
 * The places on the map (the style's "poi" layer: cafés, restaurants, mosques, fuel…): the kind's emoji alone, no disc
 * around it, with a faint shadow so it reads on a light map and a dark one; drawn once per style load. Restaurants and
 * shops are drawn by us in their colour (the emoji font made them thin and grey). The style has no sprite; these are
 * its icons.
 *
 * ponytail: emoji glyphs, the phone's own emoji font; drawn vector icons if they look off on a head unit.
 */
internal object PoiIcons {
    /** Google Maps' colours for food and shopping places. */
    private const val FOOD_ORANGE = 0xFFE8710A.toInt()
    private const val SHOP_PURPLE = 0xFF9334E6.toInt()

    private val Kinds = mapOf(
        "poi-cafe" to "☕", "poi-icecream" to "🍦", "poi-bakery" to "🥐", "poi-fuel" to "⛽",
        "poi-parking" to "🅿", "poi-hospital" to "🏥", "poi-pharmacy" to "💊", "poi-bank" to "🏦",
        "poi-hotel" to "🏨", "poi-school" to "🎓", "poi-sight" to "🏛", "poi-mosque" to "🕌", "poi-church" to "⛪",
        "poi-other" to "📍",
    )

    fun add(context: Context, style: Style) {
        val px = (30 * context.resources.displayMetrics.density).toInt()
        for ((name, emoji) in Kinds) style.addImage(name, icon(px, emoji))
        style.addImage("poi-food", drawn(px, FOOD_ORANGE, ::forkAndKnife))
        style.addImage("poi-shop", drawn(px, SHOP_PURPLE, ::cart))
    }

    /** An icon drawn on a 24-unit grid by [draw], in [color], 2-unit round strokes, with the emoji's faint shadow. */
    private fun drawn(px: Int, color: Int, draw: (Canvas, Paint) -> Unit): Bitmap {
        val bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.scale(px / 24f, px / 24f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            strokeWidth = 2.2f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            setShadowLayer(1.4f, 0f, 0.7f, 0x66000000)
        }
        draw(canvas, paint)
        return bitmap
    }

    private fun forkAndKnife(canvas: Canvas, paint: Paint) {
        paint.style = Paint.Style.STROKE
        // The fork: three tines, the bowl under them, the handle
        for (x in listOf(5.5f, 8f, 10.5f)) canvas.drawLine(x, 2.5f, x, 8f, paint)
        canvas.drawPath(Path().apply { moveTo(5.5f, 8f); quadTo(5.5f, 11.5f, 8f, 11.5f); quadTo(10.5f, 11.5f, 10.5f, 8f) }, paint)
        canvas.drawLine(8f, 11.5f, 8f, 21.5f, paint)
        // The knife: a filled blade, then its handle
        canvas.drawLine(17f, 12.5f, 17f, 21.5f, paint)
        paint.style = Paint.Style.FILL_AND_STROKE
        canvas.drawPath(Path().apply { moveTo(17f, 2.5f); quadTo(13.2f, 6.5f, 14f, 12.5f); lineTo(17f, 12.5f); close() }, paint)
    }

    private fun cart(canvas: Canvas, paint: Paint) {
        paint.style = Paint.Style.STROKE
        // The handle, the basket, its bottom
        canvas.drawPath(Path().apply { moveTo(2f, 3.5f); lineTo(5f, 3.5f); lineTo(7.5f, 15f); lineTo(18.5f, 15f); lineTo(21f, 6.5f); lineTo(5.8f, 6.5f) }, paint)
        paint.style = Paint.Style.FILL
        // The basket filled, lighter, so the cart reads as a shape and not a few lines
        paint.alpha = 0x70
        canvas.drawPath(Path().apply { moveTo(6.2f, 7.5f); lineTo(20f, 7.5f); lineTo(18f, 14f); lineTo(7.8f, 14f); close() }, paint)
        paint.alpha = 0xFF
        canvas.drawCircle(9f, 19.5f, 1.9f, paint)
        canvas.drawCircle(17f, 19.5f, 1.9f, paint)
    }

    private fun icon(px: Int, emoji: String): Bitmap {
        val bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val r = px / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.textSize = px * 0.72f
        paint.textAlign = Paint.Align.CENTER
        paint.setShadowLayer(px * 0.06f, 0f, px * 0.03f, 0x66000000)
        val y = r - (paint.descent() + paint.ascent()) / 2
        canvas.drawText(emoji, r, y, paint)
        return bitmap
    }
}
