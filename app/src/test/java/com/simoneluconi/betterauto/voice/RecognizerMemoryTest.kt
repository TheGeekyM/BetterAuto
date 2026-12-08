package com.simoneluconi.betterauto.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecognizerMemoryTest {
    @Test
    fun aRefusedLanguageIsNotAskedAgainForAWhile() {
        val memory = RecognizerMemory(forgetMs = 60_000)
        assertNull(memory.refused("ar-EG", 0))
        // The car's log: error 9 (no permission to record), then 12 (no ar-EG), within 0.1 s of the start
        assertTrue(memory.error("ar-EG", RecognizerMemory.INSUFFICIENT_PERMISSIONS, 1_000))
        assertEquals(RecognizerMemory.INSUFFICIENT_PERMISSIONS, memory.refused("ar-EG", 2_000))
        assertTrue(memory.error("ar-EG", RecognizerMemory.LANGUAGE_NOT_SUPPORTED, 1_100))
        assertEquals(RecognizerMemory.LANGUAGE_NOT_SUPPORTED, memory.refused("ar-EG", 30_000))
        // Another language may still work
        assertNull(memory.refused("en-US", 30_000))
        // After a while it is tried again (a permission granted, a language installed)
        assertNull(memory.refused("ar-EG", 61_100))
        assertNull(memory.refused("ar-EG", 61_200))
    }

    @Test
    fun ordinaryErrorsAreForThisTurnOnly() {
        val memory = RecognizerMemory()
        // No match, speech timeout, network, busy, language unavailable (a model to download)
        listOf(7, 6, 2, 8, 13).forEach { assertFalse("$it", memory.error("ar-EG", it, 0)) }
        assertNull(memory.refused("ar-EG", 1))
    }
}
