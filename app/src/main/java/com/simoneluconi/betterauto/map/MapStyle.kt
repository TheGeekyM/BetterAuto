package com.simoneluconi.betterauto.map

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.settings.AppLocales
import com.simoneluconi.betterauto.ui.theme.MapColors
import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.PropertyValue
import java.util.Locale

/**
 * Our map style: `res/raw/map_style.json` (OpenFreeMap's vector tiles, OpenMapTiles schema) with the
 * colors as placeholders ("@water", names from [MapColors]). Places and streets carry their local names,
 * as on the road signs ("Firenze", whatever the phone's language), in Latin letters where the map has them; in Arabic
 * when the app or the voice speaks it (the "$name" placeholder, [labels]). The day/night fade changes the colors in
 * place ([apply]), a new language the names ([applyLabels]): the map is never reloaded for either.
 */
object MapStyle {
    private var template: String? = null
    private var themed: List<ThemedPaint>? = null
    private var labelled: List<LabelSlot>? = null

    fun template(context: Context): String = template
        ?: context.resources.openRawResource(R.raw.map_style).bufferedReader().use { it.readText() }.also { template = it }

    /**
     * The style to load, in [colors]. With a map kept for offline use, on that download's tiles ([OfflineMap]): a new
     * week's tiles would be other addresses, none of them on the phone.
     */
    fun json(context: Context, colors: MapColors, arabic: Boolean = arabic(context)): String {
        val tiles = OfflineMap.pinnedTiles(context)
        val template = template(context)
        return fill(labels(if (tiles != null) pinTiles(template, tiles) else template, arabic), colors.byName())
    }

    /** The style a download for offline use takes: ours on [tiles], its colors any (they don't change what is downloaded). */
    fun offline(context: Context, tiles: String): String =
        labels(pinTiles(template(context), tiles), arabic = false).replace(Placeholder, "\"#808080\"")

    /** Names in Arabic: the app's language (the phone's) or the voice's is Arabic. */
    fun arabic(context: Context): Boolean =
        Locale.getDefault().language == "ar" || AppLocales.voice(context).language == "ar"

    /**
     * The names in the map's own data, for [arabic] or not: in Arabic where the map has them, else the local name;
     * otherwise in Latin letters (the local name written so, then the English one), else the local name.
     */
    internal fun labelExpression(arabic: Boolean): String =
        if (arabic) """["coalesce", ["get", "name:ar"], ["get", "name"]]"""
        else """["coalesce", ["get", "name:latin"], ["get", "name:en"], ["get", "name"]]"""

    /** Spacing between letters of the small district names: none in Arabic, whose letters join. */
    internal fun letterSpacing(arabic: Boolean): String = if (arabic) "0" else "0.08"

    /** [template] with its name placeholders ("$name", "$spacing") filled for [arabic]. */
    internal fun labels(template: String, arabic: Boolean): String = template
        .replace("\"\$name\"", labelExpression(arabic))
        .replace("\"\$spacing\"", letterSpacing(arabic))

    /** One layout property of the template set to a name placeholder, so [applyLabels] knows what to change. */
    data class LabelSlot(val layer: String, val property: String, val placeholder: String)

    internal fun labelSlots(template: String): List<LabelSlot> {
        val layers = JSONObject(template).getJSONArray("layers")
        val out = ArrayList<LabelSlot>()
        for (i in 0 until layers.length()) {
            val layer = layers.getJSONObject(i)
            val layout = layer.optJSONObject("layout") ?: continue
            for (key in layout.keys()) {
                val value = layout.opt(key) as? String ?: continue
                if (value.startsWith("$")) out += LabelSlot(layer.getString("id"), key, value.removePrefix("$"))
            }
        }
        return out
    }

    /** The names of a loaded style in [arabic] or not (the language changed while the map was up). */
    fun applyLabels(context: Context, style: Style, arabic: Boolean) {
        val slots = labelled ?: labelSlots(template(context)).also { labelled = it }
        for (slot in slots) {
            val layer = style.getLayer(slot.layer) ?: continue
            when (slot.placeholder) {
                "name" -> layer.setProperties(PropertyValue(slot.property, Expression.raw(labelExpression(arabic))))
                "spacing" -> layer.setProperties(PropertyValue(slot.property, letterSpacing(arabic).toFloat()))
            }
        }
    }

    /** The buildings standing up from zoom 15 ([on], a setting), or only their outlines on the ground. */
    fun setBuildings3d(style: Style, on: Boolean) {
        // The trees stand up with the buildings, under the same switch
        for (id in listOf(BUILDINGS_3D, "trees_3d", "park_trees_3d")) {
            style.getLayer(id)?.setProperties(PropertyFactory.visibility(if (on) Property.VISIBLE else Property.NONE))
        }
    }

    /** The style's 3D buildings: what the route goes under, so it is never drawn over a roof. */
    const val BUILDINGS_3D = "building_3d"

    /**
     * [template] with OpenFreeMap's tiles taken from [tiles] ("https://…/planet/<version>/{z}/{x}/{y}.pbf") instead of
     * the address that names this week's version. Zoom 14 is their last: deeper, MapLibre draws those larger.
     */
    internal fun pinTiles(template: String, tiles: String): String {
        val style = JSONObject(template)
        val sources = style.getJSONObject("sources")
        val source = JSONObject()
            .put("type", "vector")
            .put("tiles", JSONArray().put(tiles))
            .put("minzoom", 0)
            .put("maxzoom", OfflineTiles.SOURCE_MAX_ZOOM)
        sources.optJSONObject(SOURCE)?.optString("attribution")?.takeIf { it.isNotEmpty() }?.let { source.put("attribution", it) }
        sources.put(SOURCE, source)
        return style.toString()
    }

    private const val SOURCE = "openmaptiles"
    private val Placeholder = Regex("\"@[A-Za-z0-9_]+\"")

    /** Recolors a loaded style, e.g. on every frame of the day/night fade. */
    fun apply(context: Context, style: Style, colors: MapColors) {
        val byName = colors.byName()
        val slots = themed ?: themedPaint(template(context)).also { themed = it }
        for (slot in slots) {
            val value: Any = slot.expression?.let { Expression.raw(fill(it, byName)) } ?: css(byName[slot.color] ?: continue)
            style.getLayer(slot.layer)?.setProperties(PropertyValue(slot.property, value))
        }
    }

    /** One paint property that takes a palette color, or an [expression] with palette colors in it (the buildings'). */
    data class ThemedPaint(val layer: String, val property: String, val color: String, val expression: String? = null)

    internal fun fill(template: String, colors: Map<String, Color>): String {
        var s = template
        for ((name, color) in colors) s = s.replace("\"@$name\"", "\"${css(color)}\"")
        return s
    }

    /** Every paint property of the template set to a placeholder, so [apply] knows what to change. */
    internal fun themedPaint(template: String): List<ThemedPaint> {
        val layers = JSONObject(template).getJSONArray("layers")
        val out = ArrayList<ThemedPaint>()
        for (i in 0 until layers.length()) {
            val layer = layers.getJSONObject(i)
            val paint = layer.optJSONObject("paint") ?: continue
            for (key in paint.keys()) {
                val raw = paint.opt(key)
                if (raw is JSONArray && raw.toString().contains("\"@")) out += ThemedPaint(layer.getString("id"), key, "", raw.toString())
                val value = raw as? String ?: continue
                if (value.startsWith("@")) out += ThemedPaint(layer.getString("id"), key, value.removePrefix("@"))
            }
        }
        return out
    }

    internal fun css(color: Color): String = "#%06X".format(color.toArgb() and 0xFFFFFF)
}
