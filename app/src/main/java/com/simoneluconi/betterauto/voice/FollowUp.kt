package com.simoneluconi.betterauto.voice

/**
 * What the assistant does once its reply has been heard: close, listen again because it still needs the driver
 * (it asked something, or did not get what was said), or listen a moment longer for a follow-up after an answer
 * to a chat question. Each reply says what [Kind] it is where it is made; the reply's text only tells a question.
 * Pure.
 */
object FollowUp {
    enum class Kind {
        /** A command ran and the reply says so ("the AC is on"): over, unless the reply asks something. */
        COMMAND,
        /** The driver said something the assistant did not get, or a contact or place it cannot find: once more. */
        MISSED,
        /** The online assistant's own answer: a question of its own wants the answer, anything else a moment for more. */
        ANSWER,
        /**
         * Nothing to go on with: nothing was said, no speech recognition or language, the end of a question someone
         * else asked ([VoiceAssistant.report]), or a line whose question someone else asks next (messages read aloud).
         */
        FINAL,
    }

    enum class Next {
        CLOSE,
        /** Listen for the answer to what the reply asked, or for the command said again. */
        ANSWER,
        /** Listen for a few seconds: no speech closes quietly. */
        MORE,
    }

    /** Follow-ups in a row at most: then the conversation closes, whatever the reply. */
    const val MAX = 4

    /** After a reply of [kind] saying [reply], with [count] follow-ups already in a row. */
    fun next(kind: Kind, reply: String, count: Int): Next {
        if (count >= MAX) return Next.CLOSE
        return when (kind) {
            Kind.FINAL -> Next.CLOSE
            Kind.MISSED -> Next.ANSWER
            Kind.COMMAND -> if (asks(reply)) Next.ANSWER else Next.CLOSE
            Kind.ANSWER -> if (asks(reply)) Next.ANSWER else Next.MORE
        }
    }

    /** [text] ends with a question mark, Latin or Arabic, closing quotes and brackets aside. */
    fun asks(text: String): Boolean = text.trimEnd { it.isWhitespace() || it in Closers }.let { it.endsWith('?') || it.endsWith('؟') }

    private const val Closers = "\"'”’»)]"
}
