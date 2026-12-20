package com.simoneluconi.betterauto.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class YouTubeLookupTest {
    @Test
    fun theFirstRealVideoIsTakenNotTheArtistMixNorAShort() {
        val page = """{"watchEndpoint":{"videoId":"aaaaaaaaaaa","playlistId":"RDEMxyz"}},{"reelWatchEndpoint":{"videoId":"sssssssssss"}},""" +
            """{"videoWithContextRenderer":{"headline":{"runs":[{"text":"A song"}]},"navigationEndpoint":{"watchEndpoint":{"videoId":"bbbbbbb-b_b"}}}}"""
        assertEquals("bbbbbbb-b_b", YouTubeLookup.firstVideo(page))
        assertEquals("bbbbbbb-b_b", YouTubeLookup.firstVideo(page.replace("\"", "\\x22").replace("{", "\\x7b")))
        assertEquals("aaaaaaaaaaa", YouTubeLookup.firstVideo("""{"watchEndpoint":{"videoId":"aaaaaaaaaaa","playlistId":"RDEMxyz"}}"""))
        assertNull(YouTubeLookup.firstVideo("<html>consent</html>"))
    }
}
