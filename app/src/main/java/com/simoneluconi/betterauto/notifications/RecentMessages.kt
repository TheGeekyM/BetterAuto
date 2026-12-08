package com.simoneluconi.betterauto.notifications

/**
 * The chats of this car session, newest first, each with its latest messages and reply action: what "the location
 * Ahmed sent" or "tell Mom I'm coming" look in, after the notification itself may be gone (read on the phone, or
 * replaced). Memory only, emptied when the car screen goes: never saved, never logged. Apps post the whole chat
 * again with every message, so messages are kept once by time and text. Not thread-safe: one thread (main).
 */
class RecentMessages(private val maxChats: Int = MAX_CHATS, private val maxMessages: Int = MAX_MESSAGES) {
    /** One chat as last seen: the newest notification of it (its reply action) and the messages gathered so far. */
    data class Chat(val latest: CarNotification, val messages: List<NotificationMessage>)

    private val chats = LinkedHashMap<String, Chat>()

    /** [n] came (or came again): its messages joined to what was kept, the chat moved to the front. */
    fun add(n: CarNotification) {
        val old = chats.remove(n.conversationKey)
        val known = old?.messages.orEmpty()
        val fresh = n.messages.filter { m -> m.text.isNotBlank() && known.none { it.time == m.time && it.text == m.text } }
        val messages = (known + fresh).sortedBy { it.time }.takeLast(maxMessages)
        chats[n.conversationKey] = Chat(n, messages)
        while (chats.size > maxChats) chats.remove(chats.keys.first())
    }

    /** Newest chat first, by its newest message. */
    fun chats(): List<Chat> = chats.values.sortedByDescending { c -> maxOf(c.latest.time, c.messages.lastOrNull()?.time ?: 0L) }

    fun clear() = chats.clear()

    /**
     * Messages from others (newest first) with what [pick] finds in them, each with its chat; [sender]: only from
     * the chats or senders whose name [matches] it.
     */
    fun <T : Any> latest(sender: String?, matches: (String, String) -> Boolean, pick: (String) -> T?): Pair<Chat, Pair<NotificationMessage, T>>? {
        for (chat in chats()) {
            for (m in chat.messages.asReversed()) {
                if (m.fromMe) continue
                if (sender != null && !fromWhom(chat, m).any { matches(sender, it) }) continue
                val found = pick(m.text) ?: continue
                return chat to (m to found)
            }
        }
        return null
    }

    /** Who [m] may be said to be from: its sender, and in a 1:1 chat the chat's name. */
    private fun fromWhom(chat: Chat, m: NotificationMessage): List<String> =
        listOfNotNull(m.sender?.takeIf { it.isNotBlank() }, chat.latest.title.takeIf { !chat.latest.isGroup })

    companion object {
        const val MAX_CHATS = 30
        const val MAX_MESSAGES = 20
    }
}
