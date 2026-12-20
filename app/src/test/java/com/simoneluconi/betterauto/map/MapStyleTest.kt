package com.simoneluconi.betterauto.map

import com.simoneluconi.betterauto.ui.theme.DayColors
import com.simoneluconi.betterauto.ui.theme.NightColors
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The style file and the palette must name the same colors, or a layer would stay unpainted. */
class MapStyleTest {
    private val template = File("src/main/res/raw/map_style.json").readText()

    @Test
    fun everyPlaceholderIsAPaletteColorAndBack() {
        val used = Regex("\"@([A-Za-z]+)\"").findAll(template).map { it.groupValues[1] }.toSet()
        assertEquals(DayColors.map.byName().keys, used)
    }

    @Test
    fun filledStyleIsValidJsonWithoutPlaceholders() {
        for (colors in listOf(DayColors.map, NightColors.map)) {
            for (arabic in listOf(false, true)) {
                val style = MapStyle.fill(MapStyle.labels(template, arabic), colors.byName())
                assertFalse(style.contains("\"@"))
                assertFalse(style.contains("\"$"))
                JSONObject(style)
            }
        }
    }

    @Test
    fun namesInArabicOrLatinLetters() {
        val arabic = JSONObject(MapStyle.labels(template, arabic = true)).layer("label_city").getJSONObject("layout")
        assertEquals(JSONArray("""["coalesce", ["get", "name:ar"], ["get", "name"]]""").toString(), arabic.getJSONArray("text-field").toString())
        val latin = JSONObject(MapStyle.labels(template, arabic = false)).layer("label_road").getJSONObject("layout")
        assertEquals(
            JSONArray("""["coalesce", ["get", "name:latin"], ["get", "name:en"], ["get", "name"]]""").toString(),
            latin.getJSONArray("text-field").toString(),
        )
        // Arabic letters join: the district names lose their letter spacing
        val quarter = { a: Boolean -> JSONObject(MapStyle.labels(template, a)).layer("label_quarter").getJSONObject("layout").getDouble("text-letter-spacing") }
        assertEquals(0.0, quarter(true), 0.0)
        assertTrue(quarter(false) > 0)
    }

    @Test
    fun labelSlotsFindEveryNamePlaceholder() {
        val slots = MapStyle.labelSlots(template)
        assertEquals(Regex("\"\\$[A-Za-z]+\"").findAll(template).count(), slots.size)
        assertTrue(MapStyle.LabelSlot("label_road", "text-field", "name") in slots)
        assertTrue(MapStyle.LabelSlot("label_quarter", "text-letter-spacing", "spacing") in slots)
        // Only names and spacing: applyLabels knows no other
        assertEquals(setOf("name", "spacing"), slots.map { it.placeholder }.toSet())
    }

    @Test
    fun buildingsStandUpFromTheirHeights() {
        val layer = JSONObject(template).layer(MapStyle.BUILDINGS_3D)
        assertEquals("fill-extrusion", layer.getString("type"))
        assertEquals(14, layer.getInt("minzoom"))
        val paint = layer.getJSONObject("paint").toString()
        assertTrue(paint.contains("render_height") && paint.contains("render_min_height"))
    }

    private fun JSONObject.layer(id: String): JSONObject {
        val layers = getJSONArray("layers")
        return (0 until layers.length()).map { layers.getJSONObject(it) }.first { it.getString("id") == id }
    }

    @Test
    fun themedPaintFindsEveryColoredProperty() {
        val slots = MapStyle.themedPaint(template)
        val placeholder = Regex("\"@[A-Za-z]+\"")
        val placeholders = placeholder.findAll(template).count()
        // A colour formula (the buildings') is one slot with several colours in it
        assertEquals(placeholders, slots.sumOf { slot -> slot.expression?.let { placeholder.findAll(it).count() } ?: 1 })
        assertTrue(MapStyle.ThemedPaint("land", "background-color", "land") in slots)
    }

    @Test
    fun cssColorIsHex() {
        assertEquals("#3b3d68", MapStyle.css(NightColors.map.land).lowercase())
    }
}
