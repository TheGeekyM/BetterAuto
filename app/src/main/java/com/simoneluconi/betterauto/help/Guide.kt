package com.simoneluconi.betterauto.help

import androidx.annotation.StringRes
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.carcare.LogPeriod
import com.simoneluconi.betterauto.settings.Section
import com.simoneluconi.betterauto.voice.CommandParser
import com.simoneluconi.betterauto.voice.VoiceCommand
import kotlin.reflect.KClass

/** The guide's chapters, in the order the phone page and the car page list them. */
enum class GuideGroup(@param:StringRes val title: Int) {
    VOICE(R.string.guide_group_voice),
    MUSIC(R.string.guide_group_music),
    NAVIGATION(R.string.guide_group_navigation),
    CALLS(R.string.guide_group_calls),
    CAR(R.string.guide_group_car),
    ASSIST(R.string.guide_group_assist),
    LOOK(R.string.guide_group_look),
}

/** Which code understands a phrase: what the guide's test runs it through, and whether the car page may show it. */
enum class Heard {
    /** [CommandParser.parse] gives the phrase's [Phrase.command], on the phone, offline. */
    COMMAND,
    /**
     * Means something only right after the assistant told something (the tour guide's story: "قولي أكتر"): run with
     * that moment set; never shown in the car or said as an example, the card's line says when.
     */
    FOLLOW,
    /** A yes to the assistant's own question ([CommandParser.yesNo]): a caller, a faster route, a fuel stop. */
    YES,
    /** A no to it. */
    NO,
    /** Said in a follow-up, it ends the conversation ([CommandParser.endsConversation]). */
    ENDS,
    /** The hands-free wake phrase (`WakeMatcher`). */
    WAKE,
    /** Only the online brain (Gemini and Claude) understands it: marked "online" wherever it is shown. */
    ONLINE,
    /** The feature's words are not in the parser yet: listed on the phone, never shown in the car or spoken. */
    PENDING,
}

/**
 * Something to say, word for word, as the chip shows it (Arabic in Egyptian, or English). [command]: the kind of
 * command it gives; [exact] the very command, where what is in it is the point (on or off, up or down, fuel or km).
 */
data class Phrase(
    val text: String,
    val heard: Heard,
    val command: KClass<out VoiceCommand>? = null,
    val exact: VoiceCommand? = null,
) {
    val arabic: Boolean get() = text.any { it in '؀'..'ۿ' }

    /** Shown in the car and said as an example: understood today, by the phone or online. */
    val ready: Boolean get() = heard != Heard.PENDING
}

/** Where a feature is turned on or found. */
sealed interface Where {
    /** A setting by its key: a [com.simoneluconi.betterauto.settings.SettingsCatalog] entry or a phone-only section. */
    data class Setting(val key: String) : Where

    /** Somewhere that is not a setting ("the mic button, top right"). */
    data class Place(@param:StringRes val text: Int) : Where
}

/**
 * One feature of the guide: [title], what it does in one line ([what]), where to turn it on ([where]) and the exact
 * words to say ([phrases], Arabic first, then English). [rev] is the [Guide.REVISION] that brought it, for "What's
 * new"; [sections] the car screens where its first phrase is a good example to say while driving.
 */
data class GuideCard(
    val id: String,
    val group: GuideGroup,
    @param:StringRes val title: Int,
    @param:StringRes val what: Int,
    val where: List<Where>,
    val phrases: List<Phrase>,
    val rev: Int,
    val sections: Set<Section> = emptySet(),
)

/**
 * The in-app guide: every feature, where it is, and what to say. Pure, so every phrase is run through the parser
 * that will hear it ([Heard]) by `HelpGuideTest`: a phrase in the guide is a phrase that works. The phone page,
 * the car's "What can I say?" page, the spoken examples and "What's new" all read this one list.
 */
object Guide {
    /**
     * Bumped with every batch of new cards (each card has the revision that brought it). The phone keeps the last
     * one it showed in "What's new": 1 is what the first releases had, 2 the voice assistant and everything after.
     */
    const val REVISION = 2

    private fun say(text: String, command: KClass<out VoiceCommand>) = Phrase(text, Heard.COMMAND, command)
    private fun say(text: String, exact: VoiceCommand) = Phrase(text, Heard.COMMAND, exact::class, exact)
    private fun follow(text: String, command: KClass<out VoiceCommand>) = Phrase(text, Heard.FOLLOW, command)
    private fun yes(text: String) = Phrase(text, Heard.YES)
    private fun no(text: String) = Phrase(text, Heard.NO)
    private fun ends(text: String) = Phrase(text, Heard.ENDS)
    private fun online(text: String) = Phrase(text, Heard.ONLINE)
    private fun pending(text: String) = Phrase(text, Heard.PENDING)
    private fun setting(vararg keys: String) = keys.map { Where.Setting(it) }
    private fun place(@StringRes text: Int) = listOf(Where.Place(text))

    private fun card(
        id: String, group: GuideGroup, @StringRes title: Int, @StringRes what: Int, where: List<Where>, rev: Int,
        vararg phrases: Phrase, sections: Set<Section> = emptySet(),
    ) = GuideCard(id, group, title, what, where, phrases.toList(), rev, sections)

    private val V = GuideGroup.VOICE
    private val M = GuideGroup.MUSIC
    private val N = GuideGroup.NAVIGATION
    private val C = GuideGroup.CALLS
    private val A = GuideGroup.CAR
    private val S = GuideGroup.ASSIST
    private val L = GuideGroup.LOOK

    val cards: List<GuideCard> = listOf(
        // Voice assistant basics
        card("mic", V, R.string.guide_mic_title, R.string.guide_mic_what, place(R.string.guide_where_mic) + setting("mic_button"), 1),
        card(
            "wake", V, R.string.guide_wake_title, R.string.guide_wake_what, setting("wake_phrase", "wake_sensitivity"), 2,
            Phrase("batata", Heard.WAKE), Phrase("hi batata", Heard.WAKE), Phrase("hey batata", Heard.WAKE),
        ),
        card(
            "follow_up", V, R.string.guide_follow_up_title, R.string.guide_follow_up_what, emptyList(), 2,
            say("خلاص", VoiceCommand.Cancel::class), ends("شكراً"), say("مش عايز حاجة", VoiceCommand.Cancel::class),
            ends("thanks"), say("never mind", VoiceCommand.Cancel::class), ends("that's all"),
        ),
        card(
            "brain", V, R.string.guide_brain_title, R.string.guide_brain_what, setting("voice_brain"), 2,
            online("الجو هيبقى عامل إيه بكرة في إسكندرية؟"), online("what's a good place to eat near me?"),
        ),
        card(
            "what_can_i_say", V, R.string.guide_say_title, R.string.guide_say_what, place(R.string.guide_where_say), 2,
            say("إيه اللي أقدر أقوله؟", VoiceCommand.WhatCanISay::class), say("أقول إيه؟", VoiceCommand.WhatCanISay::class),
            say("what can I say?", VoiceCommand.WhatCanISay::class),
        ),
        card(
            "language", V, R.string.guide_language_title, R.string.guide_language_what, setting("voice_language", "spoken_voice"), 2,
        ),

        // Music & radio
        card(
            "play", M, R.string.guide_play_title, R.string.guide_play_what, emptyList(), 1,
            say("شغّل عمرو دياب", VoiceCommand.Play::class), say("play Amr Diab", VoiceCommand.Play::class),
            sections = setOf(Section.HOME, Section.MUSIC),
        ),
        card(
            "skip", M, R.string.guide_skip_title, R.string.guide_skip_what, emptyList(), 1,
            say("غيرها", VoiceCommand.Next::class), say("اللي قبلها", VoiceCommand.Previous::class),
            say("وقف", VoiceCommand.Pause::class), say("كمل", VoiceCommand.Resume::class),
            say("next song", VoiceCommand.Next::class), say("previous song", VoiceCommand.Previous::class),
            say("pause", VoiceCommand.Pause::class),
            sections = setOf(Section.MUSIC, Section.RADIO),
        ),
        card(
            "radio", M, R.string.guide_radio_title, R.string.guide_radio_what, place(R.string.guide_where_radio), 2,
            say("شغّلي إذاعة القرآن", VoiceCommand.QuranRadio::class), say("افتح الراديو", VoiceCommand.Open(Section.RADIO)),
            say("play the Quran radio", VoiceCommand.QuranRadio::class), say("open radio", VoiceCommand.Open(Section.RADIO)),
            sections = setOf(Section.RADIO, Section.MUSIC),
        ),
        card("lyrics", M, R.string.guide_lyrics_title, R.string.guide_lyrics_what, place(R.string.guide_where_lyrics), 2),
        card("karaoke", M, R.string.guide_karaoke_title, R.string.guide_karaoke_what, place(R.string.guide_where_karaoke), 2),

        // Navigation & map
        card(
            "navigate", N, R.string.guide_navigate_title, R.string.guide_navigate_what, emptyList(), 1,
            say("خدني للمطار", VoiceCommand.Navigate::class), say("وديني البيت", VoiceCommand.Navigate::class),
            say("البيت ده", VoiceCommand.SavePlace::class), say("خلي ده الشغل", VoiceCommand.SavePlace::class),
            say("take me to the airport", VoiceCommand.Navigate::class), say("set this as home", VoiceCommand.SavePlace::class),
            sections = setOf(Section.HOME, Section.MAP),
        ),
        card(
            "stop", N, R.string.guide_stop_title, R.string.guide_stop_what, emptyList(), 2,
            say("اقف عند بنزينة", VoiceCommand.AddStop::class), say("عدي على الصيدلية", VoiceCommand.AddStop::class),
            say("add a stop at the pharmacy", VoiceCommand.AddStop::class),
            say("تخطى الوقفة", VoiceCommand.SkipStop::class), say("skip the stop", VoiceCommand.SkipStop::class),
            sections = setOf(Section.MAP),
        ),
        card(
            "end", N, R.string.guide_end_title, R.string.guide_end_what, emptyList(), 1,
            say("الغي الملاحة", VoiceCommand.EndNavigation::class), say("خلاص وصلنا", VoiceCommand.EndNavigation::class),
            say("stop navigation", VoiceCommand.EndNavigation::class),
        ),
        card(
            "shared_location", N, R.string.guide_shared_title, R.string.guide_shared_what, emptyList(), 2,
            say("وديني للوكيشن اللي أحمد بعته", VoiceCommand.NavigateShared::class),
            say("take me to the location Ahmed sent", VoiceCommand.NavigateShared::class),
            sections = setOf(Section.MAP, Section.NOTIFICATIONS),
        ),
        card(
            "eta", N, R.string.guide_eta_title, R.string.guide_eta_what, setting("auto_reply_text", "eta_updates"), 2,
            say("ابعت لماما إني جاي", VoiceCommand.ShareEta::class), say("send my ETA to Mom", VoiceCommand.ShareEta::class),
            sections = setOf(Section.MAP),
        ),
        card(
            "traffic", N, R.string.guide_traffic_title, R.string.guide_traffic_what, setting("traffic_reroute", "traffic_faster_by", "route_traffic"), 2,
            yes("أيوه"), no("لا"), yes("yes"), no("no"),
        ),
        card("lanes", N, R.string.guide_lanes_title, R.string.guide_lanes_what, setting("lane_guidance"), 2),
        card("cameras", N, R.string.guide_cameras_title, R.string.guide_cameras_what, setting("assist_cameras"), 2),
        card("rain", N, R.string.guide_rain_title, R.string.guide_rain_what, setting("assist_rain"), 2),
        card("offline_map", N, R.string.guide_offline_map_title, R.string.guide_offline_map_what, setting("offline_map"), 2),
        card("gestures", N, R.string.guide_gestures_title, R.string.guide_gestures_what, place(R.string.guide_where_map), 2),
        card("arrow", N, R.string.guide_arrow_title, R.string.guide_arrow_what, setting("map_nav_tilt"), 2),
        card(
            "panels", N, R.string.guide_panels_title, R.string.guide_panels_what, setting("junction_view", "route_strip", "arrival_parking"), 2,
        ),
        card(
            "hazards", N, R.string.guide_hazards_title, R.string.guide_hazards_what, setting("hazard_reports", "hazard_warnings", "road_reports"), 2,
            say("مطب", VoiceCommand.ReportHazard::class), say("فيه حفرة", VoiceCommand.ReportHazard::class),
            say("اتصلح", VoiceCommand.HazardGone::class), say("speed bump", VoiceCommand.ReportHazard::class),
            say("pothole", VoiceCommand.ReportHazard::class), say("it's fixed", VoiceCommand.HazardGone::class),
            sections = setOf(Section.MAP),
        ),

        // Calls & messages
        card(
            "call", C, R.string.guide_call_title, R.string.guide_call_what, emptyList(), 1,
            say("اتصل بأحمد", VoiceCommand.Call::class), say("كلم ماما", VoiceCommand.Call::class),
            say("call Ahmed", VoiceCommand.Call::class),
            sections = setOf(Section.HOME, Section.PHONE),
        ),
        card(
            "read", C, R.string.guide_read_title, R.string.guide_read_what, setting("read_messages", "read_messages_apps"), 2,
            say("اقرالي الرسايل", VoiceCommand.ReadNotifications::class), say("read my messages", VoiceCommand.ReadNotifications::class),
            sections = setOf(Section.NOTIFICATIONS, Section.PHONE),
        ),
        card(
            "reply", C, R.string.guide_reply_title, R.string.guide_reply_what, setting("read_messages"), 2,
            say("رد على أحمد قوله أنا جاي", VoiceCommand.Reply::class), say("reply to Ahmed saying I'm on my way", VoiceCommand.Reply::class),
            sections = setOf(Section.NOTIFICATIONS, Section.PHONE),
        ),
        card("auto_reply", C, R.string.guide_auto_reply_title, R.string.guide_auto_reply_what, setting("auto_reply", "auto_reply_text"), 2),
        card(
            "announce", C, R.string.guide_announce_title, R.string.guide_announce_what, setting("announce_calls"), 2,
            yes("رد"), no("اقفل"), yes("answer"), no("decline"),
        ),

        // The car
        card(
            "climate", A, R.string.guide_climate_title, R.string.guide_climate_what, place(R.string.guide_where_head_unit), 2,
            say("شغّلي التكييف", VoiceCommand.AcPower(true)), say("اقفل التكييف", VoiceCommand.AcPower(false)),
            say("خلي الحرارة ٢٢", VoiceCommand.AcTemp(value = 22)), say("علّي المروحة", VoiceCommand.Fan(1)),
            say("turn on the AC", VoiceCommand.AcPower(true)), say("temperature 22", VoiceCommand.AcTemp(value = 22)),
            sections = setOf(Section.VEHICLE),
        ),
        card(
            "volume", A, R.string.guide_volume_title, R.string.guide_volume_what, place(R.string.guide_where_head_unit), 2,
            say("علّي الصوت", VoiceCommand.Volume("up")), say("وطي الصوت", VoiceCommand.Volume("down")),
            say("اكتم الصوت", VoiceCommand.Volume("mute")), say("volume up", VoiceCommand.Volume("up")),
        ),
        card(
            "tyres", A, R.string.guide_tyres_title, R.string.guide_tyres_what, setting("care_tires", "care_tire_threshold"), 2,
            say("الكاوتش تمام؟", VoiceCommand.Tires::class), say("how are the tyres?", VoiceCommand.Tires::class),
            sections = setOf(Section.VEHICLE),
        ),
        card(
            "trips", A, R.string.guide_trips_title, R.string.guide_trips_what, setting("care_trips"), 2,
            say("مشيت كام النهارده؟", VoiceCommand.CarLog(LogPeriod.TODAY, fuel = false)),
            say("how far did I drive this week?", VoiceCommand.CarLog(LogPeriod.WEEK, fuel = false)),
            say("my trips", VoiceCommand.Trips::class),
            sections = setOf(Section.VEHICLE, Section.MY_CAR),
        ),
        card(
            "fuel", A, R.string.guide_fuel_title, R.string.guide_fuel_what, setting("care_trips", "car_care"), 2,
            say("صرفت كام بنزين الشهر ده؟", VoiceCommand.CarLog(LogPeriod.MONTH, fuel = true)),
            say("how much fuel did I use this month?", VoiceCommand.CarLog(LogPeriod.MONTH, fuel = true)),
            sections = setOf(Section.VEHICLE, Section.MY_CAR),
        ),
        card("service", A, R.string.guide_service_title, R.string.guide_service_what, setting("care_service", "car_care"), 2),
        card(
            "score", A, R.string.guide_score_title, R.string.guide_score_what, setting("care_score_voice"), 2,
            say("سكوري كام الأسبوع ده؟", VoiceCommand.DrivingScore::class),
            say("what's my driving score?", VoiceCommand.DrivingScore::class),
            sections = setOf(Section.VEHICLE, Section.MY_CAR),
        ),
        card(
            "my_car", A, R.string.guide_my_car_title, R.string.guide_my_car_what,
            place(R.string.guide_where_my_car) + setting("care_trips", "assist_parked", "care_service"), 2,
            say("افتح عربيتي", VoiceCommand.Open(Section.MY_CAR)), say("open my car", VoiceCommand.Open(Section.MY_CAR)),
        ),
        card(
            "low_fuel", A, R.string.guide_low_fuel_title, R.string.guide_low_fuel_what, setting("assist_fuel", "assist_fuel_reserve"), 2,
            yes("أيوه"), no("لا شكراً"), yes("yes"), no("no thanks"),
        ),

        // Assistant & safety
        card("brief", S, R.string.guide_brief_title, R.string.guide_brief_what, setting("assist_brief", "driver_name"), 2),
        card("rest", S, R.string.guide_rest_title, R.string.guide_rest_what, setting("assist_rest"), 2),
        card(
            "drowsy", S, R.string.guide_drowsy_title, R.string.guide_drowsy_what, setting("assist_drowsy"), 2,
            yes("أيوه"), no("لا"), yes("yes"), no("no"),
        ),
        card("speed", S, R.string.guide_speed_title, R.string.guide_speed_what, setting("assist_speed", "speed_limit"), 2),
        card("parked", S, R.string.guide_parked_title, R.string.guide_parked_what, setting("assist_parked", "assist_parked_notify"), 2),
        card("prayer", S, R.string.guide_prayer_title, R.string.guide_prayer_what, setting("azan", "prayer_method", "prayer_city"), 2),
        card(
            "news", S, R.string.guide_news_title, R.string.guide_news_what, setting("assist_news_brief"), 2,
            say("قوليلي أخبار النهارده", VoiceCommand.News::class), say("أخبار الكورة", VoiceCommand.News::class),
            say("what's the news today?", VoiceCommand.News::class), say("football news", VoiceCommand.News::class),
        ),
        card(
            "tour", S, R.string.guide_tour_title, R.string.guide_tour_what, setting("tour_guide"), 2,
            say("شغّلي المرشد السياحي", VoiceCommand.TourGuide::class), follow("قولي أكتر", VoiceCommand.TourGuide::class),
            follow("وديني هناك", VoiceCommand.TourGuide::class), say("كفاية مرشد", VoiceCommand.TourGuide::class),
            say("tour guide on", VoiceCommand.TourGuide::class), follow("tell me more", VoiceCommand.TourGuide::class),
            say("no more stories", VoiceCommand.TourGuide::class),
        ),
        card(
            "game", S, R.string.guide_game_title, R.string.guide_game_what, emptyList(), 2,
            say("يلا نلعب", VoiceCommand.Trivia::class), say("تعالوا نلعب كورة", VoiceCommand.Trivia::class),
            say("let's play a game", VoiceCommand.Trivia::class),
        ),
        card(
            "visits", S, R.string.guide_visits_title, R.string.guide_visits_what, setting("history_keep"), 2,
            say("روحت فين امبارح؟", VoiceCommand.Visits::class), say("كنت فين يوم الخميس؟", VoiceCommand.Visits::class),
            say("where did I go yesterday?", VoiceCommand.Visits::class),
        ),
        card(
            "quiet", S, R.string.guide_quiet_title, R.string.guide_quiet_what, setting("quiet_mode"), 1,
            say("الوضع الصامت", VoiceCommand.Quiet(true)), say("do not disturb", VoiceCommand.Quiet(true)),
        ),

        // The look
        card("glass", L, R.string.guide_glass_title, R.string.guide_glass_what, setting("theme"), 2),
        card("ambient", L, R.string.guide_ambient_title, R.string.guide_ambient_what, setting("ambient_theme"), 2),
        card("widgets", L, R.string.guide_widgets_title, R.string.guide_widgets_what, setting("home_widgets"), 2),
        card(
            "open", L, R.string.guide_open_title, R.string.guide_open_what, emptyList(), 1,
            say("افتح الخريطة", VoiceCommand.Open(Section.MAP)), say("open settings", VoiceCommand.Open(Section.SETTINGS)),
            sections = setOf(Section.HOME),
        ),
    )

    /** The cards in [group], in the guide's order. */
    fun of(group: GuideGroup): List<GuideCard> = cards.filter { it.group == group }

    /**
     * "What's new" after an install or update: the cards since [lastSeen] (the [REVISION] shown last time). Never
     * shown before (a new install, or the first build with the guide): this revision's cards.
     */
    fun whatsNew(lastSeen: Int?): List<GuideCard> = when {
        lastSeen == null -> cards.filter { it.rev == REVISION }
        else -> cards.filter { it.rev > lastSeen }
    }

    /**
     * The cards with every word of [query] somewhere in their title, line, setting path or phrases ([text] gives
     * a card's resolved texts); blank: all. Spellings folded like the parser's ("إ" is "ا", "ة" is "ه").
     */
    fun search(query: String, text: (GuideCard) -> String): List<GuideCard> {
        val words = fold(query).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return cards
        return cards.filter { card ->
            val all = fold(text(card) + " " + card.phrases.joinToString(" ") { it.text })
            words.all { it in all }
        }
    }

    /**
     * The phrases for the car's page: commands to say after the mic, in the voice language ([arabic], else English),
     * that the phone understands by itself. Not the answers to the assistant's questions, the words that follow a
     * story, the wake phrase (the page says it) or what only the online assistant gets.
     */
    fun carPhrases(card: GuideCard, arabic: Boolean): List<Phrase> = card.phrases.filter { it.heard == Heard.COMMAND && it.arabic == arabic }

    /**
     * Three things to say on [section], for the assistant to say while driving (the car's guide is for when it
     * stands): the screen's own examples first, then the home screen's. Only phrases the phone itself understands.
     */
    fun examples(section: Section, arabic: Boolean): List<String> {
        fun firstOf(s: Section) = cards.filter { s in it.sections }
            .mapNotNull { card -> card.phrases.firstOrNull { it.heard == Heard.COMMAND && it.arabic == arabic }?.text }
        return (firstOf(section) + firstOf(Section.HOME)).distinct().take(EXAMPLES)
    }

    const val EXAMPLES = 3

    private fun fold(s: String) = CommandParser.normalize(s).replace('ى', 'ي').replace('ة', 'ه')
}
