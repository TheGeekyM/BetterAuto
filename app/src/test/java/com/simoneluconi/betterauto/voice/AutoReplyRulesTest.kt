package com.simoneluconi.betterauto.voice

import com.simoneluconi.betterauto.notifications.CarNotification
import com.simoneluconi.betterauto.notifications.MessageReply
import com.simoneluconi.betterauto.notifications.NotificationMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoReplyRulesTest {
    private val contacts = setOf("sam fox", "ماما")

    private fun chat(title: String, text: String = "hi", group: Boolean = false, reply: Boolean = true, mine: Boolean = false) = CarNotification(
        key = "k", packageName = "com.whatsapp", appLabel = "WhatsApp", appIcon = null, conversationKey = "com.whatsapp|$title",
        title = title, isGroup = group, messages = listOf(NotificationMessage(title, text, 1L, fromMe = mine)), time = 1L, avatar = null,
        reply = if (reply) MessageReply { _, _ -> true } else null,
    )

    @Test
    fun `who gets it`() {
        assertNull(AutoReplyRules.refusal(chat("Sam Fox"), 50.0, contacts))
        assertNull(AutoReplyRules.refusal(chat("ماما", "إنت فين؟"), 11.0, contacts))
        assertEquals("not moving", AutoReplyRules.refusal(chat("Sam Fox"), 10.0, contacts))
        assertEquals("speed unknown", AutoReplyRules.refusal(chat("Sam Fox"), null, contacts))
        assertEquals("a group", AutoReplyRules.refusal(chat("Family", group = true), 50.0, contacts))
        assertEquals("no reply action", AutoReplyRules.refusal(chat("Sam Fox", reply = false), 50.0, contacts))
        assertEquals("the driver's own message", AutoReplyRules.refusal(chat("Sam Fox", mine = true), 50.0, contacts))
        assertEquals("a code", AutoReplyRules.refusal(chat("Sam Fox", "Your code is 482913"), 50.0, contacts))
        assertEquals("an unknown number", AutoReplyRules.refusal(chat("+20 100 123 4567"), 50.0, contacts))
        assertEquals("not a contact", AutoReplyRules.refusal(chat("Stranger"), 50.0, contacts))
        assertTrue(AutoReplyRules.looksLikeNumber("٠١٠٠ ١٢٣ ٤٥٦٧"))
        assertFalse(AutoReplyRules.looksLikeNumber("Sam 2"))
    }

    @Test
    fun `once an hour per chat`() {
        val limiter = AutoReplyRules.Limiter(everyMs = 3_600_000L)
        assertTrue(limiter.allowed("a", 0L))
        limiter.sent("a", 1_000L)
        assertFalse(limiter.allowed("a", 1_000L + 3_599_999L))
        assertTrue(limiter.allowed("b", 2_000L))
        assertTrue(limiter.allowed("a", 1_000L + 3_600_000L))
        limiter.sent("b", 5_000_000L)
        // The old entry is forgotten, the new one counts
        assertTrue(limiter.allowed("a", 5_000_000L))
        assertFalse(limiter.allowed("b", 5_000_001L))
    }
}
