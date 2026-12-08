package com.simoneluconi.betterauto.voice

import com.simoneluconi.betterauto.voice.FollowUp.Kind
import com.simoneluconi.betterauto.voice.FollowUp.Next
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FollowUpTest {
    @Test
    fun aQuestionOfTheAssistantsOwnWantsTheAnswer() {
        assertEquals(Next.ANSWER, FollowUp.next(Kind.ANSWER, "Which Ahmed, the one from work or your cousin?", 0))
        assertEquals(Next.ANSWER, FollowUp.next(Kind.ANSWER, "تحب أوديك أقرب محطة؟", 0))
        assertEquals(Next.ANSWER, FollowUp.next(Kind.ANSWER, "Vuoi che ti porti lì? ", 1))
        // A command whose reply asks something too
        assertEquals(Next.ANSWER, FollowUp.next(Kind.COMMAND, "Ho trovato due farmacie: quale?»", 0))
    }

    @Test
    fun anAnswerLeavesAMomentForMore() {
        assertEquals(Next.MORE, FollowUp.next(Kind.ANSWER, "Domani a Milano sole e 24 gradi.", 0))
        assertEquals(Next.MORE, FollowUp.next(Kind.ANSWER, "الجو بكرة حلو، ٢٤ درجة.", 2))
    }

    @Test
    fun notUnderstoodIsAskedAgain() {
        assertEquals(Next.ANSWER, FollowUp.next(Kind.MISSED, "I didn't get “blah”", 0))
    }

    @Test
    fun commandsAndFinalRepliesClose() {
        assertEquals(Next.CLOSE, FollowUp.next(Kind.COMMAND, "The AC is on", 0))
        assertEquals(Next.CLOSE, FollowUp.next(Kind.COMMAND, "Mario: a stop or the new destination? Choose on the screen.", 0))
        // Read aloud by the message reader, which asks for the reply itself
        assertEquals(Next.CLOSE, FollowUp.next(Kind.FINAL, "رسالة من أحمد: أنا جاي. ترد تقول إيه؟", 0))
        assertEquals(Next.CLOSE, FollowUp.next(Kind.FINAL, "Sent", 0))
    }

    @Test
    fun theConversationEndsAfterTheMostFollowUps() {
        assertEquals(Next.ANSWER, FollowUp.next(Kind.MISSED, "?", FollowUp.MAX - 1))
        assertEquals(Next.CLOSE, FollowUp.next(Kind.MISSED, "?", FollowUp.MAX))
        assertEquals(Next.CLOSE, FollowUp.next(Kind.ANSWER, "What else?", FollowUp.MAX))
    }

    @Test
    fun questionMarks() {
        listOf("Really?", "ليه؟", "Which one?\"", "Davvero? ", "(which one?)").forEach { assertTrue(it, FollowUp.asks(it)) }
        listOf("", "Done.", "?!", "Il «?» è un segno", "The AC is on").forEach { assertFalse(it, FollowUp.asks(it)) }
    }

    @Test
    fun theDriverEndsTheConversation() {
        listOf("شكراً", "شكرا يا حبيبتي", "خلاص", "thanks", "thank you", "no thanks", "no", "grazie mille", "that's all", "بس كده", "ok thanks")
            .forEach { assertTrue(it, CommandParser.endsConversation(it)) }
        // A yes, a new request, or the answer to a question are not the end
        listOf("ok", "تمام", "yes", "and tomorrow?", "شكرا بس عايز اروح البيت", "thanks, now call mom please", "")
            .forEach { assertFalse(it, CommandParser.endsConversation(it)) }
    }
}
