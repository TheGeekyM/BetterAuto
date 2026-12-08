package com.simoneluconi.betterauto.map.nav

import com.simoneluconi.betterauto.map.nav.SharedLocation.Found
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Locations in chat messages: map links, geo links, coordinates, WhatsApp's pin, and where short links lead. */
class SharedLocationTest {
    @Test
    fun `links with coordinates`() {
        assertEquals(Found.Coordinates(45.1234, 9.5678), SharedLocation.find("https://maps.google.com/?q=45.1234,9.5678"))
        assertEquals(Found.Coordinates(45.1234, 9.5678), SharedLocation.find("تعالى هنا https://maps.google.com/maps?q=45.1234,9.5678&z=16"))
        assertEquals(Found.Coordinates(45.1234, 9.5678), SharedLocation.find("geo:45.1234,9.5678?z=15"))
        assertEquals(Found.Coordinates(45.1234, 9.5678), SharedLocation.find("https://www.google.com/maps/@45.1234,9.5678,17z"))
        assertEquals(
            Found.Coordinates(45.1234, 9.5678, "Bar Centrale"),
            SharedLocation.find("Bar Centrale\nhttps://www.google.com/maps/place/Bar+Centrale/@45.12,9.56,17z/data=!3m1!4b1!8m2!3d45.1234!4d9.5678"),
        )
        // Written out, without a link
        assertEquals(Found.Coordinates(45.1234, 9.5678), SharedLocation.find("I'm at 45.1234, 9.5678"))
    }

    @Test
    fun `links with a place but no coordinates`() {
        assertEquals(Found.Query("Piazza del Campo, Siena"), SharedLocation.find("geo:0,0?q=Piazza%20del%20Campo%2C%20Siena"))
        assertEquals(Found.Query("Bar Centrale"), SharedLocation.find("https://www.google.com/maps/place/Bar+Centrale/data=!4m2"))
        assertEquals(Found.Query("Via Roma 12"), SharedLocation.find("https://maps.google.com/?q=Via+Roma+12"))
    }

    @Test
    fun `short links are followed later`() {
        assertEquals(Found.ShortLink("https://maps.app.goo.gl/AbCdEf123"), SharedLocation.find("شوف ده https://maps.app.goo.gl/AbCdEf123."))
        assertEquals(Found.ShortLink("https://goo.gl/maps/xyz"), SharedLocation.find("https://goo.gl/maps/xyz"))
        assertTrue(SharedLocation.isShortLink("http://maps.app.goo.gl/x"))
        assertFalse(SharedLocation.isShortLink("https://maps.google.com/?q=1.5,2.5"))
    }

    @Test
    fun `whatsapp pins`() {
        listOf("📍 Location", "📍 Live location", "📍 الموقع", "📍 موقع مباشر", "📍", "Live location", "📍 Posizione").forEach {
            assertEquals(it, Found.PinOnly, SharedLocation.find(it))
        }
        assertEquals(Found.Query("City Mall"), SharedLocation.find("📍 City Mall"))
        assertEquals(Found.Coordinates(45.1234, 9.5678), SharedLocation.find("📍 45.1234, 9.5678"))
    }

    @Test
    fun `no location`() {
        listOf("", "أنا جاي", "Call me at 12.30", "see https://example.com/page?q=45.1234,9.5678", "the code is 4821 9930").forEach {
            assertNull(it, SharedLocation.find(it))
        }
        assertFalse(SharedLocation.isMapLink("https://example.com/maps"))
        assertTrue(SharedLocation.isMapLink("https://www.google.com/maps/place/X"))
    }

    @Test
    fun `where a redirect leads`() {
        val short = "https://maps.app.goo.gl/AbCdEf123"
        val full = "https://www.google.com/maps/place/Bar+Centrale/@45.12,9.56,17z/data=!3d45.1234!4d9.5678?entry=tts"
        assertEquals(full, SharedLocation.redirectTarget(short, full))
        // Relative, and none
        assertEquals("https://maps.app.goo.gl/next", SharedLocation.redirectTarget(short, "/next"))
        assertNull(SharedLocation.redirectTarget(short, null))
        assertNull(SharedLocation.redirectTarget(short, " "))
        assertEquals(Found.Coordinates(45.1234, 9.5678, "Bar Centrale"), SharedLocation.fromTarget(full))
        assertEquals(Found.Query("Via Roma 12, Prato"), SharedLocation.fromTarget("https://maps.google.com/maps?q=Via+Roma+12,+Prato&ftid=0x1"))
        // Google's consent page carries the real address
        val consent = "https://consent.google.com/m?continue=https://www.google.com/maps/@45.1234,9.5678,15z&gl=IT"
        assertEquals(Found.Coordinates(45.1234, 9.5678), SharedLocation.fromTarget(consent))
        // A hop that doesn't say yet
        assertNull(SharedLocation.fromTarget("https://maps.app.goo.gl/AbCdEf123?g_st=ic"))
    }
}
