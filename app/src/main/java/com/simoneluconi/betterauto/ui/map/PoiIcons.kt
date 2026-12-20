package com.simoneluconi.betterauto.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.core.graphics.PathParser
import org.maplibre.android.maps.Style

/**
 * The places on the map (the style's "poi" layer: cafés, restaurants, mosques, fuel…) as modern map pins: a teardrop
 * in the kind's colour, a white edge and a soft shadow so it reads on the light map and the dark one, a clean
 * white symbol drawn on a 24-unit grid. Drawn once per style load. The style has no sprite; these are its icons.
 */
internal object PoiIcons {
    private class Kind(val color: Int, val strokes: List<String> = emptyList(), val fills: List<String> = emptyList())

    // One colour per family, as map apps do: food and drink orange, shops purple, driving blue, health red
    private const val FOOD = 0xFFF2711C.toInt()
    private const val SHOP = 0xFF8E44EC.toInt()
    private const val DRIVE = 0xFF1E7BE6.toInt()
    private const val HEALTH = 0xFFE5383B.toInt()
    private const val MONEY = 0xFF12A27A.toInt()
    private const val STAY = 0xFFE5487D.toInt()
    private const val LEARN = 0xFF5B6CD9.toInt()
    private const val SIGHT = 0xFF0FA3B1.toInt()
    private const val FAITH = 0xFF2E8B57.toInt()
    private const val OTHER = 0xFF6F7F96.toInt()

    private val Kinds = mapOf(
        "poi-food" to Kind(FOOD, listOf("M7 3v18", "M4 3v5a3 3 0 0 0 6 0V3", "M17 21V3c-2 1-3 4-3 8h3")),
        "poi-cafe" to Kind(
            FOOD, listOf("M16 10h1.5a2.5 2.5 0 0 1 0 5H16", "M9 3.5v2.5", "M12.5 3.5v2.5", "M4 21h14"),
            fills = listOf("M5 8.5h11v5a5 5 0 0 1-5 5h-1a5 5 0 0 1-5-5z"),
        ),
        "poi-icecream" to Kind(FOOD, fills = listOf("M8 12h8l-4 9.5z", circle(12f, 8.5f, 4.5f))),
        "poi-bakery" to Kind(FOOD, listOf("M4.5 12a7.5 5 0 0 1 15 0v7h-15z", "M9 8.5l-1.5 3", "M13 8l-1.5 3", "M16.8 9l-1.2 2.5")),
        "poi-fuel" to Kind(
            DRIVE, listOf("M5 21V5a2 2 0 0 1 2-2h5a2 2 0 0 1 2 2v16", "M3 21h13", "M14 10h1.5a1.5 1.5 0 0 1 1.5 1.5v4a1.5 1.5 0 0 0 3 0V8.5L17 5.5"),
            fills = listOf("M7.5 6h4v4h-4z"),
        ),
        "poi-parking" to Kind(DRIVE, listOf("M8.5 20V4.5h5a4.5 4.5 0 0 1 0 9h-5")),
        "poi-hospital" to Kind(HEALTH, fills = listOf("M9.8 3.5h4.4v6.3h6.3v4.4h-6.3v6.3H9.8v-6.3H3.5V9.8h6.3z")),
        "poi-pharmacy" to Kind(
            HEALTH, listOf("M6.3 17.7a3.5 3.5 0 0 1 0-5l6.4-6.4a3.5 3.5 0 0 1 5 5l-6.4 6.4a3.5 3.5 0 0 1-5 0z"),
            fills = listOf("M6.3 17.7a3.5 3.5 0 0 1 0-5l3.2-3.2 5 5-3.2 3.2a3.5 3.5 0 0 1-5 0z"),
        ),
        "poi-bank" to Kind(MONEY, listOf("M3 6.5h18v11H3z", circle(12f, 12f, 2.6f)), fills = listOf(circle(6.5f, 12f, 1f), circle(17.5f, 12f, 1f))),
        "poi-shop" to Kind(SHOP, listOf("M9 8V6.5a3 3 0 0 1 6 0V8"), fills = listOf("M4.5 8h15l-1.2 13H5.7z")),
        "poi-hotel" to Kind(STAY, listOf("M3 19V5.5", "M3 15h18v4", "M21 15v-3a3 3 0 0 0-3-3h-7v6"), fills = listOf(circle(7f, 11.2f, 2f))),
        "poi-school" to Kind(
            LEARN, listOf("M6.5 11.5V16c3 2.5 8 2.5 11 0v-4.5", "M20.5 9.5V15"),
            fills = listOf("M12 4l10 5-10 5L2 9z"),
        ),
        "poi-sight" to Kind(SIGHT, listOf("M5.5 10.5v7.5", "M10 10.5v7.5", "M14 10.5v7.5", "M18.5 10.5v7.5", "M3 20.5h18"), fills = listOf("M12 3l9.5 5H2.5z")),
        "poi-mosque" to Kind(
            FAITH, listOf("M3 21h18", "M5 21v-6a5 5 0 0 1 10 0v6", "M10 10V7.5", "M18.5 21V9", "M17 9h3", "M18.5 9V6"),
            fills = listOf("M10 3.5a2 2 0 1 0 1.6 3.2 1.6 1.6 0 1 1 0-2.4A2 2 0 0 0 10 3.5z"),
        ),
        "poi-church" to Kind(
            FAITH, listOf("M12 2.5v6", "M9.5 5h5", "M6 21v-8l6-4.5 6 4.5v8", "M10 21v-3.5a2 2 0 0 1 4 0V21", "M4 21h16"),
        ),
        "poi-other" to Kind(OTHER, listOf("M12 21s-6.5-6-6.5-11a6.5 6.5 0 0 1 13 0c0 5-6.5 11-6.5 11z"), fills = listOf(circle(12f, 10f, 2.4f))),
    )

    fun add(context: Context, style: Style) {
        val px = (30 * context.resources.displayMetrics.density).toInt()
        for ((name, kind) in Kinds) style.addImage(name, pin(px, kind))
    }

    /**
     * The pin, as map apps draw a place: a teardrop in the kind's colour edged in white over a soft shadow, its tip on
     * the place (the style anchors it at the bottom), the symbol in white in its round head.
     */
    private fun pin(px: Int, kind: Kind, edge: Int = 0xFFFFFFFF.toInt()): Bitmap {
        val height = (px * PIN_HEIGHT).toInt()
        val bitmap = Bitmap.createBitmap(px, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val c = px / 2f
        val ring = px * 0.06f
        val radius = c - px * 0.1f
        val cy = radius + px * 0.08f
        // The head's circle down to the tip along its two tangents
        val shape = Path().apply {
            arcTo(RectF(c - radius, cy - radius, c + radius, cy + radius), 90f + PIN_TANGENT, 360f - 2 * PIN_TANGENT)
            lineTo(c, cy + radius * PIN_TIP)
            close()
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.strokeJoin = Paint.Join.ROUND
        paint.style = Paint.Style.FILL_AND_STROKE
        paint.strokeWidth = ring * 2
        paint.color = edge
        paint.setShadowLayer(px * 0.05f, 0f, px * 0.03f, 0x55000000)
        canvas.drawPath(shape, paint)
        paint.clearShadowLayer()
        paint.style = Paint.Style.FILL
        paint.color = kind.color
        canvas.drawPath(shape, paint)

        val glyph = radius * 2f * 0.6f
        canvas.save()
        canvas.translate(c - glyph / 2f, cy - glyph / 2f)
        canvas.scale(glyph / 24f, glyph / 24f)
        paint.color = 0xFFFFFFFF.toInt()
        for (d in kind.fills) PathParser.createPathFromPathData(d)?.let { canvas.drawPath(it, paint) }
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2.4f
        paint.strokeCap = Paint.Cap.ROUND
        for (d in kind.strokes) PathParser.createPathFromPathData(d)?.let { canvas.drawPath(it, paint) }
        canvas.restore()
        return bitmap
    }

    /**
     * A speed camera's pin, [px] wide: the places' teardrop, dark under an [edge] in the warning's colour so it is taken
     * for no café or shop, a camera in white lines in its head.
     */
    fun camera(px: Int, fill: Int, edge: Int): Bitmap = pin(
        px,
        Kind(fill, listOf("M4 9h3.2l1.6-2.5h6.4L16.8 9H20v9.5H4z", circle(12f, 13.6f, 2.9f))),
        edge,
    )

    /** The pin's height to its width; how far under the head's centre the tip is (radii); where the sides leave it. */
    private const val PIN_HEIGHT = 1.3f
    private const val PIN_TIP = 1.55f
    private const val PIN_TANGENT = 49.8f

    private fun circle(cx: Float, cy: Float, r: Float) =
        "M${cx - r} ${cy}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0"
}
