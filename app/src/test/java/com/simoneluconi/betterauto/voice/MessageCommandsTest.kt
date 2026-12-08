package com.simoneluconi.betterauto.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Tell Mom I'm on my way" and "take me to the location Sam sent", against the replies and places they look like. */
class MessageCommandsTest {
    private val parser = CommandParser(listOf("أحمد علي", "ماما", "Sam Fox", "Giulia Bianchi"))
    private fun eta(who: String?) = VoiceCommand.ShareEta(who)
    private fun pin(who: String?) = VoiceCommand.NavigateShared(who)

    @Test
    fun `the arrival time sent`() {
        assertEquals(eta("ماما"), parser.parse("ابعت لماما إني جاي"))
        assertEquals(eta("ماما"), parser.parse("ابعتي لماما إني جاي"))
        assertEquals(eta("ماما"), parser.parse("ابعتي لماما اني جايه"))
        assertEquals(eta("احمد"), parser.parse("قول لأحمد إني جاي"))
        assertEquals(eta("احمد"), parser.parse("قولي لـأحمد اني في الطريق"))
        assertEquals(eta("ماما"), parser.parse("ابعت رسالة لماما قوليلها إني جاي"))
        assertEquals(eta("ماما"), parser.parse("ممكن تبعتي لماما إني جاية"))
        assertEquals(eta("ماما"), parser.parse("ابعت ميعاد وصولي لماما"))
        assertEquals(eta("sam"), parser.parse("send my ETA to Sam"))
        assertEquals(eta("sam"), parser.parse("share my arrival time with Sam"))
        assertEquals(eta("sam"), parser.parse("tell Sam I'm on my way"))
        assertEquals(eta("mom"), parser.parse("let Mom know I'm coming"))
        assertEquals(eta("sam"), parser.parse("send Sam my ETA"))
        assertEquals(eta("giulia"), parser.parse("di' a Giulia che sto arrivando"))
        assertEquals(eta("giulia"), parser.parse("manda il mio orario di arrivo a Giulia"))
    }

    @Test
    fun `dictated replies stay replies`() {
        assertEquals(VoiceCommand.Reply("احمد", "أنا جاي في الطريق"), parser.parse("رد على أحمد قوله أنا جاي في الطريق"))
        assertEquals(VoiceCommand.Reply("ماما", "جاي على الغدا"), parser.parse("ابعت رسالة لماما قوليلها جاي على الغدا"))
        assertEquals(VoiceCommand.Reply("ماما", "اتأخرت"), parser.parse("ابعت لماما إني اتأخرت"))
        assertEquals(VoiceCommand.Reply(null, "on my way"), parser.parse("reply on my way"))
    }

    @Test
    fun `a location sent in a chat`() {
        assertEquals(pin("احمد"), parser.parse("وديني للوكيشن اللي أحمد بعته"))
        assertEquals(pin("احمد"), parser.parse("وديني على الموقع اللي بعتهولي أحمد"))
        assertEquals(pin("احمد"), parser.parse("خدني للمكان اللي بعته أحمد"))
        assertEquals(pin(null), parser.parse("وديني للوكيشن"))
        assertEquals(pin(null), parser.parse("وديني للوكيشن اللي اتبعت"))
        assertEquals(pin("sam"), parser.parse("navigate to the location Sam sent"))
        assertEquals(pin("sam"), parser.parse("take me to the place Sam sent me"))
        assertEquals(pin("sam"), parser.parse("navigate to Sam's location"))
        assertEquals(pin("sam"), parser.parse("take me to the location from Sam"))
        assertEquals(pin(null), parser.parse("navigate to the location"))
        assertEquals(pin(null), parser.parse("navigate to the last location"))
        assertEquals(pin("marco"), parser.parse("portami alla posizione che mi ha mandato Marco"))
        assertEquals(pin("marco"), parser.parse("portami alla posizione di Marco"))
    }

    @Test
    fun `phrases that only look like them`() {
        assertEquals(eta("my wife"), parser.parse("tell my wife I'm on my way"))
        listOf(
            "text Sam saying I'm on my way", "send a message to Sam saying on my way", "tell me when the rain is coming",
            "take me to Joe's Place", "take me to the place by the river",
        ).forEach { said ->
            val got = parser.parse(said)
            assertTrue("$said -> $got", got !is VoiceCommand.ShareEta && got !is VoiceCommand.NavigateShared)
        }
        assertEquals(VoiceCommand.Reply("sam", "I'm on my way"), parser.parse("text Sam saying I'm on my way"))
    }

    @Test
    fun `places stay places`() {
        assertEquals(VoiceCommand.Navigate("موقع الشغل"), parser.parse("وديني موقع الشغل"))
        assertEquals(VoiceCommand.Navigate("place des vosges"), parser.parse("navigate to place des vosges"))
        assertEquals(VoiceCommand.Navigate("city stars"), parser.parse("take me to City Stars"))
    }

    @Test
    fun `the name said finds the chat however it is saved`() {
        // The chats' titles as the phone has them: emoji, another script, a word more
        fun found(said: String, vararg titles: String) = CommandParser(titles.toList()).callCommand(said, null)
        assertEquals("Mama ❤️", found("ماما", "Mama ❤️", "Sam Fox")?.candidates?.first())
        assertEquals("ماما حبيبتي 💕", found("ماما", "ماما حبيبتي 💕", "Sam Fox")?.candidates?.first())
        // Spelled the same: sent at once; across scripts it is a guess the driver confirms
        assertTrue(found("ماما", "ماما حبيبتي 💕", "Sam Fox")!!.exact)
        assertTrue(!found("ماما", "Mama ❤️", "Sam Fox")!!.exact)
        assertEquals("Mamma", found("mama", "Mamma", "Sam Fox")?.candidates?.first())
    }
}
