package com.simoneluconi.betterauto.help

import com.simoneluconi.betterauto.PhoneSettingsSections
import com.simoneluconi.betterauto.guide.GuideMoment
import com.simoneluconi.betterauto.settings.Section
import com.simoneluconi.betterauto.settings.SettingsCatalog
import com.simoneluconi.betterauto.voice.CommandParser
import com.simoneluconi.betterauto.voice.VoiceCommand
import com.simoneluconi.betterauto.voice.cloud.CloudResult
import com.simoneluconi.betterauto.voice.cloud.CloudTools
import com.simoneluconi.betterauto.voice.wake.WakeMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every phrase the guide lists is understood, by the code that will hear it: a phrase in the guide is a phrase that works. */
class HelpGuideTest {
    /** The names the guide's phrases use. */
    private val parser = CommandParser(listOf("أحمد", "ماما", "Sara Ali"))

    private val phrases = Guide.cards.flatMap { card -> card.phrases.map { card to it } }

    @Test
    fun everyCommandPhraseGivesItsCommand() {
        // Cold: no story just told, as the car page and the spoken examples will have them
        GuideMoment.toldAt = 0L
        val wrong = phrases.filter { (_, p) -> p.heard == Heard.COMMAND }.mapNotNull { (card, p) -> check(card, p) }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    @Test
    fun followUpsWorkRightAfterAStory() {
        GuideMoment.toldAt = System.currentTimeMillis()
        val wrong = phrases.filter { (_, p) -> p.heard == Heard.FOLLOW }.mapNotNull { (card, p) -> check(card, p) }
        GuideMoment.toldAt = 0L
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    private fun check(card: GuideCard, p: Phrase): String? {
        val got = parser.parse(p.text)
        val expected = p.command ?: return "${card.id}: \"${p.text}\" has no expected command"
        return when {
            got == null || !expected.isInstance(got) -> "${card.id}: \"${p.text}\" gave $got, not ${expected.simpleName}"
            p.exact != null && p.exact != got -> "${card.id}: \"${p.text}\" gave $got, not ${p.exact}"
            else -> null
        }
    }

    @Test
    fun answersToTheAssistantsQuestions() {
        for ((card, p) in phrases) {
            when (p.heard) {
                Heard.YES -> assertEquals("${card.id}: ${p.text}", true, CommandParser.yesNo(p.text))
                Heard.NO -> assertEquals("${card.id}: ${p.text}", false, CommandParser.yesNo(p.text))
                Heard.ENDS -> assertTrue("${card.id}: ${p.text}", CommandParser.endsConversation(p.text))
                Heard.WAKE -> assertTrue("${card.id}: ${p.text}", WakeMatcher.matches(p.text, WakeMatcher.threshold(0.5f)))
                else -> Unit
            }
        }
    }

    @Test
    fun onlinePhrasesAreNotTakenByTheLocalParser() {
        // In Auto a phrase the phone understands runs on the phone: an "online" one must reach the cloud untouched
        for ((card, p) in phrases.filter { it.second.heard == Heard.ONLINE }) {
            assertNull("${card.id}: ${p.text}", parser.parse(p.text))
        }
    }

    @Test
    fun pendingPhrasesAreListed() {
        // Not asserted: the features' own parsers have not landed yet; listed so they are checked again
        phrases.filter { it.second.heard == Heard.PENDING }.forEach { (card, p) ->
            println("Guide: not verified yet, ${card.id}: \"${p.text}\" -> ${parser.parse(p.text)}")
        }
    }

    @Test
    fun onlyCommandsCarryACommand() {
        for ((card, p) in phrases) {
            if (p.heard != Heard.COMMAND && p.heard != Heard.FOLLOW) assertNull("${card.id}: ${p.text}", p.command)
        }
    }

    @Test
    fun arabicFirstThenEnglish() {
        for (card in Guide.cards.filter { c -> c.phrases.any { it.arabic } && c.phrases.any { !it.arabic } }) {
            assertTrue(card.id, card.phrases.first().arabic)
        }
    }

    @Test
    fun cardsAreUniqueAndEveryGroupHasSome() {
        assertEquals(Guide.cards.size, Guide.cards.map { it.id }.toSet().size)
        for (group in GuideGroup.entries) assertTrue(group.name, Guide.of(group).isNotEmpty())
    }

    @Test
    fun everySettingNamedExists() {
        val keys = SettingsCatalog.all.map { it.key }.toSet() + PhoneSettingsSections.all.map { it.key }
        for (card in Guide.cards) {
            for (where in card.where.filterIsInstance<Where.Setting>()) assertTrue("${card.id}: ${where.key}", where.key in keys)
        }
    }

    @Test
    fun threeExamplesForEveryScreenInBothLanguages() {
        for (section in Section.entries) {
            for (arabic in listOf(true, false)) {
                val examples = Guide.examples(section, arabic)
                assertEquals("$section $arabic", Guide.EXAMPLES, examples.size)
                for (e in examples) {
                    assertEquals(e, arabic, e.any { it in '؀'..'ۿ' })
                    assertTrue(e, parser.parse(e) != null)
                }
            }
        }
        // The screen's own first: the map's examples are about driving somewhere
        assertTrue(parser.parse(Guide.examples(Section.MAP, true).first()) is VoiceCommand.Navigate)
    }

    @Test
    fun carPhrasesAreReadyAndInTheVoiceLanguage() {
        // Only what to say after the mic, understood on the phone (checked cold above): no answers, follow-ups or online
        for (card in Guide.cards) {
            for (arabic in listOf(true, false)) {
                assertTrue(card.id, Guide.carPhrases(card, arabic).all { it.heard == Heard.COMMAND && it.arabic == arabic })
            }
        }
        assertTrue(Guide.carPhrases(Guide.cards.first { it.id == "tour" }, arabic = true).none { it.text == "قولي أكتر" })
        assertTrue(Guide.carPhrases(Guide.cards.first { it.id == "announce" }, arabic = true).isEmpty())
        val radio = Guide.cards.first { it.id == "radio" }
        assertEquals(listOf("شغّلي إذاعة القرآن", "افتح الراديو"), Guide.carPhrases(radio, arabic = true).map { it.text })
        assertTrue(Guide.carPhrases(radio, arabic = false).none { it.arabic })
    }

    @Test
    fun whatsNewSinceTheLastRevisionSeen() {
        assertTrue(Guide.whatsNew(null).isNotEmpty())
        assertTrue(Guide.whatsNew(null).all { it.rev == Guide.REVISION })
        assertTrue(Guide.whatsNew(Guide.REVISION).isEmpty())
        val sinceFirst = Guide.whatsNew(1)
        assertTrue(sinceFirst.isNotEmpty() && sinceFirst.all { it.rev > 1 })
        assertTrue(sinceFirst.none { it.id == "call" })
    }

    @Test
    fun searchByAnyWordOrPhrase() {
        val none: (GuideCard) -> String = { "" }
        assertTrue(Guide.search("مطب", none).any { it.id == "hazards" })
        assertTrue(Guide.search("POTHOLE", none).any { it.id == "hazards" })
        // Spelled with or without the hamza
        assertTrue(Guide.search("اذاعة القران", none).any { it.id == "radio" })
        assertEquals(Guide.cards, Guide.search("  ", none))
        assertTrue(Guide.search("zzzz", none).isEmpty())
        assertEquals(listOf("lyrics"), Guide.search("lyrics", { if (it.id == "lyrics") "Lyrics" else "" }).map { it.id })
    }

    @Test
    fun whatCanISayIsWholeSentencesOnly() {
        assertEquals(VoiceCommand.WhatCanISay, parser.parse("إيه اللي أقدر أقوله؟"))
        assertEquals(VoiceCommand.WhatCanISay, parser.parse("ممكن أقول إيه؟"))
        assertEquals(VoiceCommand.WhatCanISay, parser.parse("What can I say?"))
        assertEquals(VoiceCommand.WhatCanISay, parser.parse("cosa posso dire"))
        assertNotEquals(VoiceCommand.WhatCanISay, parser.parse("قولي إيه الأخبار"))
        assertNotEquals(VoiceCommand.WhatCanISay, parser.parse("what can I say to Ahmed"))
    }

    @Test
    fun theOnlineAssistantOpensTheGuideToo() {
        assertEquals(CloudResult.Command(VoiceCommand.WhatCanISay), CloudTools.result("open_section", mapOf("section" to "help")) { _, _ -> null })
    }
}
