package com.simoneluconi.betterauto.voice

import com.simoneluconi.betterauto.notifications.CarNotification
import com.simoneluconi.betterauto.notifications.MessageText

/**
 * When the "I'm driving" auto-reply may answer a message. Pure, so it is tested: [AutoReply] gives it the facts.
 *
 * Only a 1:1 chat that can be answered, from a saved contact (the chat's name is a contact's, exactly: never a
 * number or a stranger), not a verification code, the newest message not the driver's own; the car moving faster
 * than [MIN_KMH] when it came. At most once an hour per chat ([Limiter]).
 */
object AutoReplyRules {
    const val MIN_KMH = 10.0
    /** How long the driver has to reply by voice before the auto-reply goes. */
    const val WAIT_MS = 60_000L
    const val EVERY_MS = 60 * 60_000L

    /** Why a message gets no auto-reply (for the log), or null when it may. */
    fun refusal(n: CarNotification, speedKmh: Double?, contacts: Set<String>): String? {
        val last = n.last
        return when {
            n.isGroup -> "a group"
            n.reply == null -> "no reply action"
            last == null || last.fromMe -> "the driver's own message"
            speedKmh == null -> "speed unknown"
            speedKmh <= MIN_KMH -> "not moving"
            n.messages.any { !it.fromMe && MessageText.looksLikeCode(it.text) } -> "a code"
            looksLikeNumber(n.title) -> "an unknown number"
            CommandParser.normalize(n.title) !in contacts -> "not a contact"
            else -> null
        }
    }

    /** "+20 100 123 4567", "Unknown": a chat named by its number is no contact. */
    fun looksLikeNumber(title: String): Boolean {
        val t = title.filter { !it.isWhitespace() }
        return t.isEmpty() || t.count { it.isDigit() || it in '٠'..'٩' } >= t.length / 2
    }

    /** Once per chat per [EVERY_MS]: kept for the app's life, so a reconnection doesn't send it again. */
    class Limiter(private val everyMs: Long = EVERY_MS) {
        private val sentAt = HashMap<String, Long>()

        fun allowed(chat: String, now: Long): Boolean = sentAt[chat]?.let { now - it >= everyMs } ?: true

        fun sent(chat: String, now: Long) {
            sentAt[chat] = now
            sentAt.entries.removeAll { now - it.value >= everyMs }
        }
    }
}
