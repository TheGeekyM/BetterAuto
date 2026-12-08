package com.simoneluconi.betterauto.voice

import com.simoneluconi.betterauto.voice.cloud.CloudResult
import com.simoneluconi.betterauto.voice.cloud.CloudTools
import com.simoneluconi.betterauto.voice.cloud.NewsText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class NewsCommandTest {
    private val parser = CommandParser(listOf("Ahmed Ali"))
    private fun news(topic: NewsTopic) = VoiceCommand.News(topic)

    @Test
    fun theNewsAskedForInEveryLanguage() {
        assertEquals(news(NewsTopic.LOCAL), parser.parse("قوليلي أخبار النهارده"))
        assertEquals(news(NewsTopic.LOCAL), parser.parse("إيه الأخبار؟"))
        assertEquals(news(NewsTopic.LOCAL), parser.parse("ايه الاخبار النهاردة"))
        assertEquals(news(NewsTopic.LOCAL), parser.parse("News"))
        assertEquals(news(NewsTopic.LOCAL), parser.parse("What's the news today?"))
        assertEquals(news(NewsTopic.LOCAL), parser.parse("tell me the latest headlines"))
        assertEquals(news(NewsTopic.LOCAL), parser.parse("dimmi le notizie di oggi"))
    }

    @Test
    fun theTopicFromItsWords() {
        assertEquals(news(NewsTopic.SPORTS), parser.parse("أخبار الكورة"))
        assertEquals(news(NewsTopic.SPORTS), parser.parse("قوليلي أخبار الرياضة النهارده"))
        assertEquals(news(NewsTopic.SPORTS), parser.parse("football news"))
        assertEquals(news(NewsTopic.EGYPT), parser.parse("أخبار مصر"))
        assertEquals(news(NewsTopic.ECONOMY), parser.parse("أخبار الاقتصاد"))
        assertEquals(news(NewsTopic.WORLD), parser.parse("world news"))
        assertEquals(news(NewsTopic.TECH), parser.parse("أخبار التكنولوجيا"))
        assertEquals(news(NewsTopic.SPORTS), parser.parse("notizie di calcio"))
    }

    @Test
    fun aSentenceThatOnlyMentionsNewsIsNoRequest() {
        assertNotEquals(news(NewsTopic.LOCAL), parser.parse("I heard some bad news about the car yesterday"))
        assertNull(NewsCommands.parse(CommandParser.normalize("ابعت لأحمد الأخبار الحلوة دي يا جميل")))
        // A reply dictated stays a reply
        assertTrue(parser.parse("رد على أحمد قوله شفت الأخبار") is VoiceCommand.Reply)
        assertNull(NewsCommands.parse(CommandParser.normalize("شغلي عمرو دياب")))
    }

    @Test
    fun betweenTwoHeadlines() {
        assertEquals(NewsReaction.NEXT, NewsCommands.reaction("التالي"))
        assertEquals(NewsReaction.NEXT, NewsCommands.reaction("اللي بعده"))
        assertEquals(NewsReaction.NEXT, NewsCommands.reaction("next"))
        assertEquals(NewsReaction.STOP, NewsCommands.reaction("كفاية"))
        assertEquals(NewsReaction.STOP, NewsCommands.reaction("خلاص شكراً"))
        assertEquals(NewsReaction.STOP, NewsCommands.reaction("no more"))
        assertEquals(NewsReaction.STOP, NewsCommands.reaction("basta"))
        assertEquals(NewsReaction.MORE, NewsCommands.reaction("قولي أكتر عن دي"))
        assertEquals(NewsReaction.MORE, NewsCommands.reaction("tell me more about that"))
        assertEquals(NewsReaction.MORE, NewsCommands.reaction("dimmi di più"))
        assertNull(NewsCommands.reaction("شغلي عمرو دياب"))
        assertNull(NewsCommands.reaction(""))
    }

    @Test
    fun claudeAsksForTheHeadlinesThroughTheAnswerTool() {
        val call = { _: String, _: String? -> null }
        assertEquals(CloudResult.Command(news(NewsTopic.SPORTS)), CloudTools.result("answer", mapOf("text" to "", "news_topic" to "sports"), call))
        assertEquals(CloudResult.Command(news(NewsTopic.LOCAL)), CloudTools.result("answer", mapOf("text" to "", "news_topic" to "general"), call))
        assertEquals(CloudResult.Answer("Hi"), CloudTools.result("answer", mapOf("text" to "Hi"), call))
        assertEquals(CloudResult.Answer("Hi"), CloudTools.result("answer", mapOf("text" to "Hi", "news_topic" to "gossip"), call))
    }

    @Test
    fun headlinesOnePerLineCleanedUp() {
        val reply = """
            Here are today's top headlines:
            1. The central bank keeps interest rates unchanged at its meeting today [1].
            2) **Egypt** opens the new **monorail** line in East Cairo https://example.com/x
            - Al Ahly beat Zamalek two to one in the Cairo derby
            • Petrol prices stay the same until the end of the year, says the ministry
            ١. الحكومة تعلن مواعيد امتحانات نص السنة
            Sports:
            Al Ahly beat Zamalek two to one in the Cairo derby
            Six
        """.trimIndent()
        assertEquals(
            listOf(
                "The central bank keeps interest rates unchanged at its meeting today.",
                "Egypt opens the new monorail line in East Cairo",
                "Al Ahly beat Zamalek two to one in the Cairo derby",
                "Petrol prices stay the same until the end of the year, says the ministry",
                "الحكومة تعلن مواعيد امتحانات نص السنة",
            ),
            NewsText.headlines(reply),
        )
    }

    @Test
    fun noNewsIsNothingToSay() {
        assertEquals(emptyList<String>(), NewsText.headlines("NO_NEWS"))
        assertEquals(emptyList<String>(), NewsText.headlines("I could not find anything reliable. NO_NEWS"))
        assertEquals(emptyList<String>(), NewsText.headlines(""))
    }

    @Test
    fun atMostFiveHeadlinesOfFifteenWords() {
        val many = (1..8).joinToString("\n") { "Headline number $it about something that happened today" }
        assertEquals(5, NewsText.headlines(many).size)
        // A long line: its first sentence when short enough ("2.5%" is no sentence end)
        assertEquals(
            "Inflation falls to 2.5% in October.",
            NewsText.short("Inflation falls to 2.5% in October. The statistics agency says food prices rose less than expected this month."),
        )
        // Else its first fifteen words
        val long = (1..30).joinToString(" ") { "word$it" }
        assertEquals((1..15).joinToString(" ") { "word$it" }, NewsText.short(long))
    }

    @Test
    fun theRequestNamesTopicLanguageAndDay() {
        val r = NewsText.request(NewsTopic.SPORTS, "Egypt", "ar", LocalDate.of(2026, 11, 22), 5)
        assertTrue(r.contains("2026-11-22"))
        assertTrue(r.contains("football"))
        assertTrue(r.contains("Egyptian Arabic"))
        assertTrue(NewsText.request(NewsTopic.LOCAL, "Italy", "it", LocalDate.of(2026, 11, 22), 1).contains("in Italy"))
        assertTrue(NewsText.system().contains(NewsText.NONE))
    }
}
