package com.simoneluconi.betterauto.game

import com.simoneluconi.betterauto.voice.CommandParser
import com.simoneluconi.betterauto.voice.VoiceCommand
import com.simoneluconi.betterauto.voice.cloud.CloudResult
import com.simoneluconi.betterauto.voice.cloud.CloudTools
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

class TriviaTest {
    private val arabic = listOf("القاهرة", "الإسكندرية", "الجيزة")
    private val english = listOf("Jupiter", "Saturn", "Earth")

    private fun choice(heard: String, choices: List<String> = arabic) = (TriviaAnswer.reply(heard, choices) as? TriviaReply.Choice)?.index

    @Test
    fun arabicPlacesAndLetters() {
        assertEquals(0, choice("الأول"))
        assertEquals(0, choice("الاولى"))
        assertEquals(1, choice("التاني"))
        assertEquals(1, choice("الثانية"))
        assertEquals(2, choice("التالت"))
        assertEquals(2, choice("التالتة"))
        assertEquals(1, choice("رقم اتنين"))
        assertEquals(2, choice("رقم ٣"))
        assertEquals(1, choice("الإجابة التانية"))
        assertEquals(0, choice("أ"))
        assertEquals(2, choice("ج"))
        // Two places at once is no answer yet
        assertNull(choice("الأول لا التاني"))
    }

    @Test
    fun englishAndItalianPlacesAndLetters() {
        assertEquals(0, choice("a", english))
        assertEquals(1, choice("B", english))
        assertEquals(2, choice("option c", english))
        assertEquals(1, choice("the second one", english))
        assertEquals(2, choice("third", english))
        assertEquals(0, choice("I think a", english))
        assertEquals(1, choice("la seconda", english))
        // "a" is also an article: "a planet" is not the first choice
        assertNull(choice("a planet", english))
    }

    @Test
    fun theAnswerItselfFuzzily() {
        assertEquals(0, choice("القاهره"))
        assertEquals(0, choice("قاهرة"))
        assertEquals(1, choice("أظن الإسكندريه"))
        assertEquals(2, choice("هي الجيزه"))
        assertEquals(0, choice("it's jupiter", english))
        assertEquals(1, choice("saturno", english))
        // The Pacific, only like the Indian Ocean
        assertEquals(0, choice("المحيط الهادي", listOf("الهادي", "الأطلنطي", "الهندي")))
        // Numbers only when equal
        assertEquals(0, choice("سنة 1869", listOf("1869", "1905", "1952")))
        assertNull(choice("1868", listOf("1869", "1905", "1952")))
        assertEquals(TriviaReply.Unknown, TriviaAnswer.reply("مش فاكر خالص الصراحة", arabic))
    }

    @Test
    fun stopRepeatAndPass() {
        assertEquals(TriviaReply.Stop, TriviaAnswer.reply("كفاية", arabic))
        assertEquals(TriviaReply.Stop, TriviaAnswer.reply("خلاص كفاية كده", arabic))
        assertEquals(TriviaReply.Stop, TriviaAnswer.reply("وقف اللعبة", arabic))
        assertEquals(TriviaReply.Stop, TriviaAnswer.reply("stop the game", english))
        assertEquals(TriviaReply.Stop, TriviaAnswer.reply("Stop", english))
        assertEquals(TriviaReply.Repeat, TriviaAnswer.reply("عيد السؤال", arabic))
        assertEquals(TriviaReply.Repeat, TriviaAnswer.reply("repeat please", english))
        assertEquals(TriviaReply.Pass, TriviaAnswer.reply("مش عارف", arabic))
        assertEquals(TriviaReply.Pass, TriviaAnswer.reply("I don't know", english))
        // "تاني" alone is the second, not "again"
        assertEquals(1, choice("تاني"))
    }

    @Test
    fun quickAnswersAreAPlaceAloneOrStop() {
        assertTrue(TriviaAnswer.quick("التالت", arabic))
        assertTrue(TriviaAnswer.quick("b", english))
        assertTrue(TriviaAnswer.quick("كفاية", arabic))
        assertFalse(TriviaAnswer.quick("الأول لا", arabic))
        assertFalse(TriviaAnswer.quick("القاهرة", arabic))
        // Number words may start a year or a count: never quick
        assertFalse(TriviaAnswer.quick("واحد", arabic))
        assertFalse(TriviaAnswer.quick("one", english))
        // With numbers among the choices only stop is quick: "ألف…" is a year being said
        val years = listOf("1869", "1905", "1952")
        assertFalse(TriviaAnswer.quick("ألف", years))
        assertFalse(TriviaAnswer.quick("تلاتة", years))
        assertFalse(TriviaAnswer.quick("التاني", years))
        assertTrue(TriviaAnswer.quick("stop", years))
        // The whole answer still counts at the end
        assertEquals(1, choice("التاني", years))
        assertNull(choice("تلاتة وعشرين", years))
    }

    @Test
    fun claudeBatchIsCheckedQuestionByQuestion() {
        val text = """Here you go:
            ```json
            {"questions":[
              {"q":"What is the capital of Italy?","choices":["Rome","Milan","Turin"],"answer":0},
              {"q":"Which is the second planet?","choices":["Venus","Mars","2"],"answer":0},
              {"q":"Too few choices here?","choices":["Yes","No"],"answer":1},
              {"q":"Answer out of range?","choices":["One thing","Other","Third thing"],"answer":3},
              {"q":"Near duplicate choices?","choices":["Cairo","Kairo","Paris"],"answer":0},
              {"q":"Which is a letter choice?","choices":["B","Paris","London"],"answer":1},
              {"q":"What is the capital of Italy?","choices":["Rome","Naples","Bari"],"answer":0},
              {"q":"How many legs has a spider?","choices":["8","6","10"],"answer":"0"},
              {"q":"","choices":["a1","b1","c1"],"answer":0}
            ]}
            ```"""
        val questions = TriviaJson.parse(text, TriviaCategory.GENERAL)
        // The repeat of the first question, by its text, is left out too
        assertEquals(listOf("What is the capital of Italy?", "How many legs has a spider?"), questions.map { it.text })
        assertEquals(TriviaCategory.GENERAL, questions[0].category)
        assertEquals(0, questions[1].answer)
        assertTrue(TriviaJson.parse("not json at all", TriviaCategory.GENERAL).isEmpty())
        assertTrue(TriviaJson.parse("""{"questions": 5}""", TriviaCategory.GENERAL).isEmpty())
    }

    @Test
    fun shufflingKeepsTheAnswerOnItsChoice() {
        val q = TriviaQuestion(TriviaCategory.GENERAL, "What is the largest planet?", english, 0)
        repeat(20) { seed ->
            val s = q.shuffled(Random(seed))
            assertEquals("Jupiter", s.choices[s.answer])
            assertEquals(english.toSet(), s.choices.toSet())
        }
    }

    @Test
    fun aRoundNeverAsksTwiceAndTakesClaudesFirst() {
        val r = TriviaRound(TriviaCategory.EGYPT, Random(1))
        val bundled = (1..3).map { TriviaQuestion(TriviaCategory.EGYPT, "Bundled question $it?", arabic, 0) }
        r.add(bundled, fromBundle = true)
        r.add(listOf(TriviaQuestion(TriviaCategory.EGYPT, "Fresh question?", arabic, 1), TriviaQuestion(TriviaCategory.FOOTBALL, "Other category?", arabic, 1)))
        assertEquals("Fresh question?", r.next()?.text)
        // Claude makes one asked already: not asked again
        r.add(listOf(TriviaQuestion(TriviaCategory.EGYPT, "fresh  question", arabic, 2)))
        val rest = listOfNotNull(r.next(), r.next(), r.next(), r.next())
        assertEquals(3, rest.size)
        assertTrue(rest.all { it.text.startsWith("Bundled") })
        assertNull(r.next())
        assertEquals(4, r.asked)
        assertEquals(listOf("Fresh question?") + rest.map { it.text }, r.askedIn(TriviaCategory.EGYPT))
    }

    @Test
    fun mixedRoundTakesTheCategoriesInTurns() {
        val r = TriviaRound(null, Random(3))
        r.add(TriviaCategory.entries.flatMap { c -> (1..2).map { TriviaQuestion(c, "${c.key} question $it?", arabic, 0) } }, fromBundle = true)
        val firstFive = (1..5).map { r.next()!!.category }
        assertEquals(TriviaCategory.entries.toSet(), firstFive.toSet())
        val q = r.next()!!
        assertTrue(r.answer(q, q.answer))
        assertFalse(r.answer(q, (q.answer + 1) % 3))
        assertEquals(1, r.score)
        assertEquals(2, r.answered)
    }

    @Test
    fun bundledSetIsValidInBothLanguages() {
        val files = File("src/main/assets/trivia").listFiles { f -> f.name.endsWith(".json") }.orEmpty()
        assertEquals(TriviaCategory.entries.map { it.key + ".json" }.toSet(), files.map { it.name }.toSet())
        var total = 0
        for (file in files) {
            val text = file.readText()
            val raw = JSONObject(text).getJSONArray("questions").length()
            for (lang in listOf("ar", "en")) {
                val questions = TriviaJson.bundled(text, lang)
                // Every question passes the same checks as Claude's, in both languages
                assertEquals("${file.name} $lang", raw, questions.size)
                assertEquals(file.name, TriviaCategory.of(file.nameWithoutExtension), questions.first().category)
                if (lang == "ar") assertTrue(questions.all { q -> q.text.any { it in '؀'..'ۿ' } })
            }
            total += raw
        }
        assertTrue("about 60 questions, $total", total >= 55)
    }

    @Test
    fun startingTheGameByVoice() {
        val parser = CommandParser(emptyList())
        assertEquals(VoiceCommand.Trivia(null), parser.parse("يلا نلعب"))
        assertEquals(VoiceCommand.Trivia(TriviaCategory.FOOTBALL), parser.parse("تعالوا نلعب كورة"))
        assertEquals(VoiceCommand.Trivia(TriviaCategory.ISLAMIC), parser.parse("يلا نلعب أسئلة دينية"))
        assertEquals(VoiceCommand.Trivia(TriviaCategory.MOVIES_SONGS), parser.parse("يلا نلعب لعبة أفلام"))
        assertEquals(VoiceCommand.Trivia(null), parser.parse("let's play a game"))
        assertEquals(VoiceCommand.Trivia(TriviaCategory.EGYPT), parser.parse("Let's play trivia about Egypt"))
        assertEquals(VoiceCommand.Trivia(TriviaCategory.GENERAL), parser.parse("quiz general knowledge"))
        // "let's play" with a song after it is music
        assertTrue(parser.parse("let's play Despacito") !is VoiceCommand.Trivia)
        assertTrue(parser.parse("play a game of thrones soundtrack") !is VoiceCommand.Trivia)
    }

    @Test
    fun claudeStartsItThroughTheMediaTool() {
        val result = CloudTools.result("media", mapOf("action" to "trivia", "category" to "football")) { _, _ -> null }
        assertEquals(CloudResult.Command(VoiceCommand.Trivia(TriviaCategory.FOOTBALL)), result)
        val mixed = CloudTools.result("media", mapOf("action" to "trivia")) { _, _ -> null }
        assertEquals(CloudResult.Command(VoiceCommand.Trivia(null)), mixed)
        assertNotNull(CloudTools.specs.firstOrNull { it.name == "media" }?.properties?.get("category"))
    }
}
