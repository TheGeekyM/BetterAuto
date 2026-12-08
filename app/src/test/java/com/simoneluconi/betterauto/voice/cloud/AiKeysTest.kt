package com.simoneluconi.betterauto.voice.cloud

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiKeysTest {
    @Test
    fun aKeySavedHereWinsOverTheBuilds() {
        assertEquals(AiKeys.Resolved("saved-key-123", AiKeys.Source.SAVED), AiKeys.resolve("saved-key-123", "build-key-456"))
        assertEquals(AiKeys.Resolved("saved-key-123", AiKeys.Source.SAVED), AiKeys.resolve("  saved-key-123\n", ""))
    }

    @Test
    fun clearedFallsBackToTheBuildThenToNone() {
        assertEquals(AiKeys.Resolved("build-key-456", AiKeys.Source.BUILD), AiKeys.resolve(null, "build-key-456"))
        assertEquals(AiKeys.Resolved("build-key-456", AiKeys.Source.BUILD), AiKeys.resolve("   ", "build-key-456"))
        assertEquals(AiKeys.Resolved("", AiKeys.Source.NONE), AiKeys.resolve(null, ""))
        assertEquals(AiKeys.Source.NONE, AiKeys.resolve("", " ").source)
    }

    @Test
    fun aClaudeLoginTokenIsFlagged() {
        assertEquals(AiKeys.Warning.LOGIN_TOKEN, AiKeys.formatWarning(AiProvider.ANTHROPIC, "sk-ant-oat01-abcdefghijklmnop"))
        assertNull(AiKeys.formatWarning(AiProvider.ANTHROPIC, "sk-ant-api03-abcdefghijklmnop"))
        // Only Anthropic's keys have that shape
        assertNull(AiKeys.formatWarning(AiProvider.GEMINI, "sk-ant-oat01-abcdefghijklmnop"))
        assertNull(AiKeys.formatWarning(AiProvider.GEMINI, "AIzaSyA-abcdefghijklmnopqrstuvwxyz"))
    }

    @Test
    fun whatAHeaderCantCarryIsMalformed() {
        assertEquals(AiKeys.Warning.MALFORMED, AiKeys.formatWarning(AiProvider.GEMINI, "AIza with space"))
        assertEquals(AiKeys.Warning.MALFORMED, AiKeys.formatWarning(AiProvider.GEMINI, "AIzaSyA-abc\ndefghij"))
        assertEquals(AiKeys.Warning.MALFORMED, AiKeys.formatWarning(AiProvider.ANTHROPIC, "short"))
        assertEquals(AiKeys.Warning.MALFORMED, AiKeys.formatWarning(AiProvider.ANTHROPIC, "sk-ant-api03-é-abcdefgh"))
        // Spaces around a pasted key are trimmed
        assertNull(AiKeys.formatWarning(AiProvider.ANTHROPIC, "  sk-ant-api03-abcdefghijklmnop\n"))
    }

    @Test
    fun okIsValid() {
        val gemini = """{"models":[{"name":"models/gemini-2.5-flash","displayName":"Gemini 2.5 Flash"}],"nextPageToken":"abc"}"""
        assertEquals(AiKeys.TestResult(true, ""), AiKeys.parseTest(200, gemini, "AIzaKey1234567"))
        val anthropic = """{"data":[{"type":"model","id":"claude-haiku-4-5"}],"has_more":true,"first_id":"x","last_id":"x"}"""
        assertEquals(AiKeys.TestResult(true, ""), AiKeys.parseTest(200, anthropic, "sk-ant-api03-key"))
    }

    @Test
    fun geminiRefusalSaysGooglesReason() {
        val body = """{"error":{"code":400,"message":"API key not valid. Please pass a valid API key.","status":"INVALID_ARGUMENT",
            "details":[{"@type":"type.googleapis.com/google.rpc.ErrorInfo","reason":"API_KEY_INVALID"}]}}"""
        val result = AiKeys.parseTest(400, body, "AIzaKey1234567")
        assertFalse(result.valid)
        assertEquals("HTTP 400: API key not valid. Please pass a valid API key.", result.message)
    }

    @Test
    fun anthropicRefusalSaysAnthropicsReason() {
        val body = """{"type":"error","error":{"type":"authentication_error","message":"invalid x-api-key"},"request_id":"req_1"}"""
        val result = AiKeys.parseTest(401, body, "sk-ant-api03-key")
        assertFalse(result.valid)
        assertEquals("HTTP 401: invalid x-api-key", result.message)
    }

    @Test
    fun theKeyIsNeverInTheMessage() {
        val key = "sk-ant-api03-secretsecret"
        val body = """{"type":"error","error":{"type":"permission_error","message":"key $key is disabled"}}"""
        val result = AiKeys.parseTest(403, body, key)
        assertFalse(key in result.message)
        assertEquals("HTTP 403: key … is disabled", result.message)
    }

    @Test
    fun aBodyThatIsNotJsonGivesTheStatus() {
        assertEquals(AiKeys.TestResult(false, "HTTP 502"), AiKeys.parseTest(502, "<html>Bad gateway</html>", "AIzaKey1234567"))
        assertEquals(AiKeys.TestResult(false, "HTTP 429: RESOURCE_EXHAUSTED"),
            AiKeys.parseTest(429, """{"error":{"status":"RESOURCE_EXHAUSTED"}}""", "AIzaKey1234567"))
    }

    @Test
    fun testRequestsCarryTheKeyInAHeaderOnly() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"models":[]}"""))
            server.enqueue(MockResponse().setResponseCode(401)
                .setBody("""{"type":"error","error":{"type":"authentication_error","message":"invalid x-api-key"}}"""))
            server.start()
            val base = server.url("/").toString().trimEnd('/')

            assertTrue(AiKeys.test(AiProvider.GEMINI, "AIzaKey1234567", base).valid)
            val gemini = server.takeRequest()
            assertEquals("/v1beta/models?pageSize=1", gemini.path)
            assertEquals("AIzaKey1234567", gemini.getHeader("x-goog-api-key"))
            assertEquals("GET", gemini.method)

            val refused = AiKeys.test(AiProvider.ANTHROPIC, "sk-ant-api03-key", base)
            assertEquals(AiKeys.TestResult(false, "HTTP 401: invalid x-api-key"), refused)
            val anthropic = server.takeRequest()
            assertEquals("/v1/models?limit=1", anthropic.path)
            assertEquals("sk-ant-api03-key", anthropic.getHeader("x-api-key"))
            assertEquals("2023-06-01", anthropic.getHeader("anthropic-version"))
            assertFalse("sk-ant-api03-key" in anthropic.path.orEmpty())
        }
    }
}
