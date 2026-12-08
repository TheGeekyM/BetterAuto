package com.simoneluconi.betterauto.map

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The offline areas' tile counts and sizes against OpenFreeMap's limits, and the style pinned to one tiles version. */
class OfflineMapTest {
    private val template = File("src/main/res/raw/map_style.json").readText()
    private val tiles = "https://tiles.openfreemap.org/planet/20261115_080022_pt/{z}/{x}/{y}.pbf"

    @Test
    fun tileNumbersAtKnownPlaces() {
        // Cairo's centre at zoom 14, the world at zoom 0
        assertEquals(9613, OfflineTiles.tileX(31.236, 14))
        assertEquals(6757, OfflineTiles.tileY(30.045, 14))
        assertEquals(0, OfflineTiles.tileX(179.9, 0))
        assertEquals(1, OfflineTiles.count(GeoBox(-80.0, -179.0, 80.0, 179.0), 0, 0))
        assertEquals(4, OfflineTiles.count(GeoBox(-80.0, -179.0, 80.0, 179.0), 1, 1))
    }

    @Test
    fun egyptFitsToZoomTenOnly() {
        val egypt = OfflineArea.EGYPT
        assertEquals(1_525L, egypt.tiles(10))
        assertTrue(egypt.allowed(10))
        // Zoom 11 is nearly 6,000 tiles; the whole country to 14 some 370,000
        assertFalse(egypt.allowed(11))
        assertTrue(egypt.tiles(14) > 360_000)
        assertTrue(egypt.zoomChoices.all { egypt.allowed(it) })
        val mb = egypt.estimatedBytes(10) / (1024.0 * 1024)
        assertTrue("about $mb MB", mb in 10.0..25.0)
    }

    @Test
    fun cairoToSixteenIsTheTilesToFourteen() {
        val cairo = OfflineArea.CAIRO_GIZA
        // The tiles stop at 14: asking for 16 downloads nothing more
        assertEquals(cairo.tiles(14), cairo.tiles(16))
        assertEquals(878L, cairo.tiles(16))
        assertTrue(cairo.allowed(16))
        assertTrue(cairo.estimatedBytes(16) < OfflineTiles.MAX_BYTES)
    }

    @Test
    fun pinnedStyleNamesTheVersionAndStopsAtFourteen() {
        val style = JSONObject(MapStyle.pinTiles(template, tiles))
        val source = style.getJSONObject("sources").getJSONObject("openmaptiles")
        assertFalse(source.has("url"))
        assertEquals(tiles, source.getJSONArray("tiles").getString(0))
        assertEquals(14, source.getInt("maxzoom"))
        // Same layers and glyphs: the same tiles and letters are asked for as by the map
        assertEquals(JSONObject(template).getJSONArray("layers").length(), style.getJSONArray("layers").length())
        assertEquals(JSONObject(template).getString("glyphs"), style.getString("glyphs"))
    }

    @Test
    fun tilesFromTileJson() {
        assertEquals(tiles, OfflineMap.tilesOf("""{"tilejson":"3.0.0","tiles":["$tiles"],"maxzoom":14}"""))
        assertNull(OfflineMap.tilesOf("""{"tiles":["https://elsewhere.example/{z}/{x}/{y}.pbf"]}"""))
        assertNull(OfflineMap.tilesOf("not json"))
        assertEquals("2026-11-15", OfflineMap.versionDate(tiles))
    }
}
