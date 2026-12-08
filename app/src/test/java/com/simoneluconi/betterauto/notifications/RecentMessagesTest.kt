package com.simoneluconi.betterauto.notifications

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RecentMessagesTest {
    private fun chat(title: String, group: Boolean, vararg messages: NotificationMessage) = CarNotification(
        key = "k:$title", packageName = "com.whatsapp", appLabel = "WhatsApp", appIcon = null, conversationKey = "com.whatsapp|$title",
        title = title, isGroup = group, messages = messages.toList(), time = messages.lastOrNull()?.time ?: 0L, avatar = null,
    )

    private fun m(sender: String?, text: String, time: Long, mine: Boolean = false) = NotificationMessage(sender, text, time, mine)
    private val same = { a: String, b: String -> a.equals(b, ignoreCase = true) }
    private val pin = { t: String -> t.takeIf { "maps" in it } }

    @Test
    fun `messages are gathered once, newest chat first`() {
        val store = RecentMessages(maxChats = 2, maxMessages = 3)
        store.add(chat("Sam", false, m("Sam", "a", 1)))
        store.add(chat("Sam", false, m("Sam", "a", 1), m("Sam", "b", 2)))
        store.add(chat("Family", true, m("Lina", "c", 3)))
        assertEquals(listOf("Family", "Sam"), store.chats().map { it.latest.title })
        assertEquals(listOf("a", "b"), store.chats()[1].messages.map { it.text })
        store.add(chat("Sam", false, m("Sam", "d", 4), m("Sam", "e", 5)))
        assertEquals(listOf("b", "d", "e"), store.chats()[0].messages.map { it.text })
        // A third chat pushes the oldest out
        store.add(chat("Other", false, m("Other", "f", 6)))
        assertEquals(listOf("Other", "Sam"), store.chats().map { it.latest.title })
    }

    @Test
    fun `the latest location from someone`() {
        val store = RecentMessages()
        store.add(chat("Sam", false, m("Sam", "https://maps.x/1", 1), m("Sam", "see you", 2)))
        store.add(chat("Family", true, m("Lina", "https://maps.x/2", 3), m("Me", "https://maps.x/mine", 4, mine = true)))
        assertEquals("https://maps.x/2", store.latest(null, same, pin)?.second?.second)
        assertEquals("https://maps.x/1", store.latest("sam", same, pin)?.second?.second)
        assertEquals("Lina", store.latest("lina", same, pin)?.second?.first?.sender)
        // A group is nobody's name
        assertNull(store.latest("family", same, pin))
        assertNull(store.latest("nobody", same, pin))
    }
}
