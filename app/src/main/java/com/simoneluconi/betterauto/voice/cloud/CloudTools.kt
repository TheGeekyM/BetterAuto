package com.simoneluconi.betterauto.voice.cloud

import com.simoneluconi.betterauto.carcare.LogPeriod
import com.simoneluconi.betterauto.game.TriviaCategory
import com.simoneluconi.betterauto.guide.GuideAction
import com.simoneluconi.betterauto.map.hazards.HazardKind
import com.simoneluconi.betterauto.map.nav.SavedPlace
import com.simoneluconi.betterauto.settings.Section
import com.simoneluconi.betterauto.voice.CommandParser
import com.simoneluconi.betterauto.voice.NewsTopic
import com.simoneluconi.betterauto.voice.VoiceCommand

/** What Claude decided: one of the assistant's own commands, a spoken answer, or nothing understood. */
sealed interface CloudResult {
    data class Command(val command: VoiceCommand) : CloudResult
    data class Answer(val text: String) : CloudResult
    data object NotUnderstood : CloudResult
}

/**
 * The tools Claude may call, one per [VoiceCommand] (strict JSON schemas as plain maps), and the way back from a
 * tool call to the command BetterAuto already knows how to run. Pure: tested without Android or the SDK.
 */
object CloudTools {
    class Spec(val name: String, val description: String, val properties: Map<String, Map<String, Any>>, val required: List<String>) {
        fun schema(): Map<String, Any> =
            mapOf("type" to "object", "properties" to properties, "required" to required, "additionalProperties" to false)
    }

    private fun string(description: String) = mapOf("type" to "string", "description" to description)
    private fun choice(vararg values: String) = mapOf("type" to "string", "enum" to values.toList())
    private val bool = mapOf("type" to "boolean")
    private val int = mapOf("type" to "integer")
    private val none = emptyMap<String, Map<String, Any>>()

    private val Weekdays = java.time.DayOfWeek.entries.associateBy { it.name.lowercase() }

    private val Sections = mapOf(
        "home" to Section.HOME, "music" to Section.MUSIC, "map" to Section.MAP, "phone" to Section.PHONE,
        "vehicle" to Section.VEHICLE, "notifications" to Section.NOTIFICATIONS, "settings" to Section.SETTINGS,
        "smart_home" to Section.SMART_HOME, "radio" to Section.RADIO, "my_car" to Section.MY_CAR,
    )

    /** 20 strict tools, the API's most (new wishes go into an existing tool's optional fields); at most 24 optional parameters. */
    val specs: List<Spec> = listOf(
        // "شغّلي" is also "switch on": a wish for the A/C must not become a search for music
        Spec("play_music", "Play a song, artist, album, playlist or podcast. Never for the car's A/C (\"شغّلي التكييف\" " +
            "is set_ac).", mapOf("query" to string("What to play, as said.")), listOf("query")),
        // The Quran radio here: the API takes 20 strict tools at most
        // The passengers' trivia game here too: the API takes 20 strict tools at most
        Spec("media", "Pause, resume, next or previous track; quran_radio tunes in to the Quran radio (\"شغّلي إذاعة القرآن\"); " +
            "trivia starts the passengers' quiz game (\"يلا نلعب\", \"let's play a game\"), with category when one is named.",
            mapOf("action" to choice("pause", "resume", "next", "previous", "quran_radio", "trivia"),
                "category" to choice(*TriviaCategory.entries.map { it.key }.toTypedArray())),
            listOf("action")),
        // "help": the guide's "What can I say?" page, here too (the API takes 20 strict tools at most)
        Spec("open_section", "Open a screen of the car's launcher (radio is the radio screen; my_car the trips, driving score, parked car, " +
            "the day's places and the service); help when the driver asks " +
            "what they can say or what the assistant can do (\"إيه اللي أقدر أقوله؟\").",
            mapOf("section" to choice(*Sections.keys.toTypedArray(), "help")), listOf("section")),
        Spec("quiet_mode", "Turn quiet mode (no notification sounds or banners) on or off.", mapOf("on" to bool), listOf("on")),
        // One tool for reading and replying: the API takes 20 strict tools at most
        Spec("read_notifications", "Read the latest messages and notifications aloud. To reply to a message instead, give " +
            "reply_to (the sender or chat as said, or \"last\" for the latest message) and text (the reply, word for word " +
            "as dictated, in the language spoken; empty to ask the driver what to say). To send the driver's arrival time " +
            "of the current trip (\"tell Mom I'm on my way\", \"ابعت لماما إني جاي\", \"send my ETA to Sam\"), give reply_to " +
            "and share_eta true, without text.",
            mapOf("reply_to" to string("Who to reply to, or \"last\"."), "text" to string("The reply as dictated."),
                "share_eta" to mapOf("type" to "boolean", "description" to "Send the live arrival time instead of a text.")),
            emptyList()),
        // Road hazard reports here: the API takes 20 strict tools at most
        Spec("navigate", "Start navigation to a place: an address, a town, a shop or restaurant, home, work. Or to the " +
            "location someone sent in a chat (\"take me to the location Ahmed sent\", \"وديني للوكيشن اللي أحمد بعته\"): " +
            "sent_by instead of place. Or, the driver telling of a speed bump or pothole just passed (\"مطب\", \"فيه حفرة\", " +
            "\"there was a pothole\"): road_hazard alone, saved where the car was; \"gone\" when the driver says the one " +
            "just warned about is not there any more (\"مفيش\", \"اتصلح\"). Or the tour guide, alone: on or off " +
            "(\"شغّلي المرشد السياحي\", \"tour guide off\"), quiet for this trip (\"كفاية مرشد\"), more (one more fact about " +
            "the landmark it just told of: \"قولي أكتر\"), go_there (that landmark as a stop: \"وديني هناك\"). Or, to save the " +
            "place in front of the driver as home or work (\"البيت ده\", \"خلي ده الشغل\", \"set this as home\"): save_as alone; " +
            "\"take me home\" is place home, which goes to the saved one.",
            mapOf("place" to string("The place, as said."),
                "sent_by" to string("Who sent the location, as said; \"anyone\" for the latest one sent."),
                "road_hazard" to choice("bump", "pothole", "other", "gone"),
                "tour_guide" to choice("on", "off", "quiet", "more", "go_there"),
                "save_as" to choice("home", "work")),
            emptyList()),
        Spec("add_stop", "Add a stop on the way of the current trip.", mapOf("place" to string("The place, as said.")), listOf("place")),
        Spec("skip_stop", "Skip the next stop of the trip.", none, emptyList()),
        Spec("end_navigation", "Stop the navigation.", none, emptyList()),
        Spec("call_contact", "Call a contact of the phone.",
            mapOf("name" to string("The contact's name, spelled as in the contact list when it is there."),
                "number" to choice("main", "mobile", "home", "work")),
            listOf("name", "number")),
        Spec("set_ac", "Turn the car's A/C (climate control; التكييف, المكيف) on or off: on for \"شغّلي التكييف\", " +
            "\"ممكن تفتحي التكييف\", \"عايز التكييف\", \"turn on the AC\"; off for \"اقفلي التكييف\", \"طفّي المكيف\".",
            mapOf("on" to bool), listOf("on")),
        Spec("set_climate_auto", "Put the car's climate control on automatic.", none, emptyList()),
        Spec("set_temperature", "Set the cabin temperature: value in °C (16 to 32), or delta in degrees (+ warmer, - cooler).",
            mapOf("value" to int, "delta" to int), emptyList()),
        Spec("set_fan", "Make the fan stronger (+) or weaker (-), in steps. Also the A/C turned up or down without a " +
            "temperature: \"علّي التكييف\" (more A/C) is +1, \"وطّي التكييف\" -1.", mapOf("delta" to int), listOf("delta")),
        Spec("set_volume", "The car's volume: up, down, mute or unmute.", mapOf("action" to choice("up", "down", "mute", "unmute")), listOf("action")),
        Spec("tyres_status", "Check the tyre pressures.", none, emptyList()),
        // The trip log here too: the API takes 20 strict tools at most
        Spec("recent_trips", "List the recent trips / destinations. For how far the driver drove, or how much fuel they " +
            "used and what it cost (\"مشيت كام النهارده؟\", \"صرفت كام بنزين الشهر ده؟\"), give about and period; " +
            "about score for the week's driving score (\"سكوري كام الأسبوع ده؟\", \"how's my driving\"); about places with " +
            "day for where the driver went on a day (\"روحت فين امبارح؟\", \"كنت فين يوم الخميس\", \"where did I go yesterday\").",
            mapOf("about" to choice("distance", "fuel", "score", "places"), "period" to choice("today", "week", "month"),
                "day" to choice("today", "yesterday", "day_before_yesterday", *Weekdays.keys.toTypedArray())), emptyList()),
        Spec("cancel", "The driver wants nothing: never mind, cancel, close.", none, emptyList()),
        Spec("not_understood", "Only when the transcript is unintelligible.", none, emptyList()),
        // Today's headlines here too (read one at a time by the app): the API takes 20 strict tools at most
        Spec("answer", "Answer a question or chat: general knowledge, explanations, advice, small talk, news " +
            "(after web_search when it needs fresh information). When the driver asks for today's news or headlines " +
            "(\"إيه الأخبار\", \"أخبار الكورة\", \"what's the news\"), give news_topic and an empty text, without searching: " +
            "the app finds and reads the headlines itself. A question about one story is a normal answer.",
            mapOf("text" to string("The spoken answer for a driver: 1 to 3 short sentences, at most about 40 words, in " +
                "the driver's language and dialect (Egyptian Arabic if they spoke Arabic). No lists, markdown, links or sources."),
                "news_topic" to mapOf("type" to "string", "enum" to NewsTopic.entries.map { it.key },
                    "description" to "Today's headlines on this topic: general (the driver's country), egypt, sports (football), economy, world, tech.")),
            listOf("text")),
    )

    /**
     * A tool call as a [CloudResult]. [call] finds the contact (the phone's own fuzzy matcher). Anything out of
     * place (unknown tool or value, no such contact) is not understood; numbers are clamped.
     */
    fun result(name: String, input: Map<String, Any?>, call: (String, String?) -> VoiceCommand?): CloudResult {
        val command: VoiceCommand? = when (name) {
            // "شغل الأغاني" comes as the query "أغاني": that is the player going on, not a search (it found nothing)
            "play_music" -> text(input["query"])?.let { if (CommandParser.justMusic(it)) VoiceCommand.Resume else VoiceCommand.Play(it) }
            "media" -> when (input["action"]) {
                "pause" -> VoiceCommand.Pause
                "resume" -> VoiceCommand.Resume
                "next" -> VoiceCommand.Next
                "previous" -> VoiceCommand.Previous
                "quran_radio" -> VoiceCommand.QuranRadio
                "trivia" -> VoiceCommand.Trivia(TriviaCategory.of(input["category"] as? String))
                else -> null
            }
            "open_section" -> if (input["section"] == "help") VoiceCommand.WhatCanISay else Sections[input["section"]]?.let { VoiceCommand.Open(it) }
            "quiet_mode" -> (input["on"] as? Boolean)?.let { VoiceCommand.Quiet(it) }
            "read_notifications" -> {
                val to = text(input["reply_to"])
                val said = (input["text"] as? String)?.trim().orEmpty()
                val last = to == null || to.equals("last", ignoreCase = true)
                if (input["share_eta"] == true) VoiceCommand.ShareEta(to.takeUnless { last })
                else if (to == null && said.isEmpty()) VoiceCommand.ReadNotifications
                else VoiceCommand.Reply(to?.takeUnless { it.equals("last", ignoreCase = true) }, said)
            }
            "navigate" -> saveAs(input["save_as"]) ?: tourGuide(input["tour_guide"]) ?: roadHazard(input["road_hazard"]) ?: text(input["sent_by"])
                ?.let { VoiceCommand.NavigateShared(it.takeUnless { w -> w.lowercase() in setOf("anyone", "any", "last", "someone") }) }
                ?: text(input["place"])?.let { VoiceCommand.Navigate(it) }
            "add_stop" -> text(input["place"])?.let { VoiceCommand.AddStop(it) }
            "skip_stop" -> VoiceCommand.SkipStop
            "end_navigation" -> VoiceCommand.EndNavigation
            "call_contact" -> text(input["name"])?.let { call(it, (input["number"] as? String)?.takeIf { n -> n != "main" }) }
            "set_ac" -> (input["on"] as? Boolean)?.let { VoiceCommand.AcPower(it) }
            "set_climate_auto" -> VoiceCommand.AcAuto
            "set_temperature" -> {
                val value = (input["value"] as? Number)?.toInt()?.coerceIn(16, 32)
                val delta = (input["delta"] as? Number)?.toInt()?.coerceIn(-8, 8) ?: 0
                if (value != null) VoiceCommand.AcTemp(value = value) else delta.takeIf { it != 0 }?.let { VoiceCommand.AcTemp(delta = it) }
            }
            "set_fan" -> (input["delta"] as? Number)?.toInt()?.coerceIn(-7, 7)?.takeIf { it != 0 }?.let { VoiceCommand.Fan(it) }
            "set_volume" -> (input["action"] as? String)?.takeIf { it in setOf("up", "down", "mute", "unmute") }?.let { VoiceCommand.Volume(it) }
            "tyres_status" -> VoiceCommand.Tires
            "recent_trips" -> if (input["about"] == "score") VoiceCommand.DrivingScore
            else if (input["about"] == "places") when (val day = input["day"]) {
                null, "today" -> VoiceCommand.Visits(0)
                "yesterday" -> VoiceCommand.Visits(1)
                "day_before_yesterday" -> VoiceCommand.Visits(2)
                else -> (day as? String)?.let { Weekdays[it] }?.let { VoiceCommand.Visits(null, it) }
            } else {
                val fuel = input["about"] == "fuel"
                val period = when (input["period"]) {
                    "today" -> LogPeriod.TODAY
                    "week" -> LogPeriod.WEEK
                    "month" -> LogPeriod.MONTH
                    else -> null
                }
                if (input["about"] == null && period == null) VoiceCommand.Trips
                else VoiceCommand.CarLog(period ?: if (fuel) LogPeriod.MONTH else LogPeriod.TODAY, fuel)
            }
            "cancel" -> VoiceCommand.Cancel
            "answer" -> NewsTopic.of(input["news_topic"] as? String)?.let { VoiceCommand.News(it) } ?: return answer(input["text"] as? String)
            else -> null
        }
        return command?.let { CloudResult.Command(it) } ?: CloudResult.NotUnderstood
    }

    /** Free text (an answer, or Claude replying without a tool) as it can be said; blank is not understood. */
    fun answer(text: String?): CloudResult = speakable(text.orEmpty()).let { if (it.isEmpty()) CloudResult.NotUnderstood else CloudResult.Answer(it) }

    /** Links, URLs, markdown and citation marks out, whitespace collapsed, capped. */
    fun speakable(text: String): String = text
        .replace(Regex("\\[([^\\]]*)]\\([^)]*\\)"), "$1")
        .replace(Regex("https?://\\S+"), "")
        .replace(Regex("\\[\\d+(,\\s*\\d+)*]"), "")
        .replace(Regex("(?m)^\\s*([-*•]|\\d+\\.)\\s+"), "")
        .replace(Regex("[*_#`>]"), "")
        .replace(Regex("\\s+"), " ")
        .replace(Regex("\\s+([.,!?؟،])"), "$1")
        .trim()
        .take(400)

    /** An answer in sentences, so the first can be spoken while the rest is still being made. */
    fun sentences(text: String): List<String> =
        Regex("[^.!?؟]+[.!?؟]*").findAll(text).map { it.value.trim() }.filter { it.isNotEmpty() }.toList().ifEmpty { listOf(text) }

    private fun text(v: Any?) = (v as? String)?.trim()?.takeIf { it.isNotEmpty() }

    private fun tourGuide(v: Any?): VoiceCommand? = when (v) {
        "on" -> GuideAction.ON
        "off" -> GuideAction.OFF
        "quiet" -> GuideAction.QUIET
        "more" -> GuideAction.MORE
        "go_there" -> GuideAction.GO_THERE
        else -> null
    }?.let { VoiceCommand.TourGuide(it) }

    private fun saveAs(v: Any?): VoiceCommand? = when (v) {
        "home" -> VoiceCommand.SavePlace(SavedPlace.HOME)
        "work" -> VoiceCommand.SavePlace(SavedPlace.WORK)
        else -> null
    }

    private fun roadHazard(v: Any?): VoiceCommand? =
        if (v == "gone") VoiceCommand.HazardGone else HazardKind.of(v as? String)?.let { VoiceCommand.ReportHazard(it) }
}
