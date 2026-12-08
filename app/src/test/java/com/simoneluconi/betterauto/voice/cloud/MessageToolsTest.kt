package com.simoneluconi.betterauto.voice.cloud

import com.simoneluconi.betterauto.voice.VoiceCommand
import org.junit.Assert.assertEquals
import org.junit.Test

/** The arrival time and a sent location through the existing tools' optional fields (no 21st tool). */
class MessageToolsTest {
    private fun r(name: String, vararg input: Pair<String, Any?>) = CloudTools.result(name, mapOf(*input)) { _, _ -> null }
    private fun cmd(c: VoiceCommand) = CloudResult.Command(c)

    @Test
    fun `share the arrival time`() {
        assertEquals(cmd(VoiceCommand.ShareEta("Mom")), r("read_notifications", "reply_to" to "Mom", "share_eta" to true))
        assertEquals(cmd(VoiceCommand.ShareEta(null)), r("read_notifications", "reply_to" to "last", "share_eta" to true))
        assertEquals(cmd(VoiceCommand.Reply("Mom", "أنا جاي")), r("read_notifications", "reply_to" to "Mom", "text" to "أنا جاي", "share_eta" to false))
    }

    @Test
    fun `navigate to a sent location`() {
        assertEquals(cmd(VoiceCommand.NavigateShared("Ahmed")), r("navigate", "sent_by" to "Ahmed"))
        assertEquals(cmd(VoiceCommand.NavigateShared(null)), r("navigate", "sent_by" to "anyone"))
        assertEquals(cmd(VoiceCommand.Navigate("City Stars")), r("navigate", "place" to "City Stars", "sent_by" to " "))
        assertEquals(CloudResult.NotUnderstood, r("navigate"))
    }
}
