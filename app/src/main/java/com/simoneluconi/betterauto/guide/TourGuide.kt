package com.simoneluconi.betterauto.guide

import android.content.Context
import android.os.SystemClock
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.audio.CarVoice
import com.simoneluconi.betterauto.audio.NavPrompts
import com.simoneluconi.betterauto.map.MapFix
import com.simoneluconi.betterauto.map.MapLocation
import com.simoneluconi.betterauto.map.distanceM
import com.simoneluconi.betterauto.map.nav.Destination
import com.simoneluconi.betterauto.map.nav.Destinations
import com.simoneluconi.betterauto.map.nav.NavState
import com.simoneluconi.betterauto.map.nav.Navigation
import com.simoneluconi.betterauto.map.nav.Trip
import com.simoneluconi.betterauto.phone.Calls
import com.simoneluconi.betterauto.settings.AppLocales
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.settings.Section
import com.simoneluconi.betterauto.voice.CommandParser
import com.simoneluconi.betterauto.voice.MessageReader
import com.simoneluconi.betterauto.voice.Speech
import com.simoneluconi.betterauto.voice.VoiceAssistant
import com.simoneluconi.betterauto.voice.VoiceState
import com.simoneluconi.betterauto.voice.cloud.AiKeys
import com.simoneluconi.betterauto.voice.cloud.Persona
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * The tour guide (held by the driving assistant for the car session, as its setting allows: on, or only on a long trip
 * ([LongTrip])): the notable landmarks along the way from OpenStreetMap ([GuideSources], one query for the corridor of
 * the route ahead, else a circle ahead, as often as [FetchPlan] allows, kept for the trip), and when one comes within
 * [GuideGeometry.REACH_M] ahead or beside the car, a short story about it in the persona's voice ("On your right, the
 * Citadel. …"): written online by Claude ([Storyteller]) from its Wikipedia summary, asked for a little before it is in
 * reach; offline only where it is and its name. Never over a call, a voice turn, a navigation prompt or a message, near
 * a turn, or within four minutes of the last story ([GuideCadence]). Shown under the green ring: the name and one line.
 * The driver's words ([command]): on, off, quiet for this trip, one more fact, the place as a stop. A trip is the car's
 * drive: a session started within [TRIP_GAP_MS] of the last one goes on with it. Logs counts, never a place. Main thread.
 */
object TourGuide {
    private val storyteller = Storyteller()

    /** A story asked for: its words (null: Claude gave none, the name alone is said), its caption, what it came from. */
    private class Prepared(val text: String?, val caption: String?, val summary: WikiSummary?, val language: String)

    /** The last landmark told, for "قولي أكتر" and "وديني هناك". */
    private class Told(val poi: Poi, val said: String?, val summary: WikiSummary?, val at: Long)

    // The trip: what is known along the way, and what was said
    private val pois = LinkedHashMap<String, Poi>()
    private val told = HashSet<String>()
    private val stories = HashMap<String, Prepared>()
    private var drivenM = 0.0
    private var lastFix: MapFix? = null
    private var fetchedAtM: Double? = null
    private var fetchTriedAt: Long? = null
    private var refused = false
    private var routedAtFetch = false
    private var fetching = false
    private var preparing: String? = null
    private var offForTrip = false
    private var cadence = GuideCadence()
    private var last: Told? = null
    private var lastActiveAt = 0L
    private var telling = false
    private var tripCount = -1

    /** Until cancelled: follows the setting, and the way while it is on. */
    suspend fun watch(context: Context) {
        val app = context.applicationContext
        if (SystemClock.elapsedRealtime() - lastActiveAt > TRIP_GAP_MS) newTrip()
        val settings = LauncherSettings.get(app)
        try {
            settings.tourGuide.collectLatest { mode ->
                if (mode == TourGuideMode.OFF) return@collectLatest
                coroutineScope { follow(app, this) }
            }
        } finally {
            lastActiveAt = SystemClock.elapsedRealtime()
        }
    }

    private fun newTrip() {
        pois.clear()
        told.clear()
        stories.clear()
        drivenM = 0.0
        lastFix = null
        fetchedAtM = null
        fetchTriedAt = null
        refused = false
        routedAtFetch = false
        preparing = null
        offForTrip = false
        cadence = GuideCadence()
        last = null
    }

    private suspend fun follow(context: Context, scope: CoroutineScope) {
        val settings = LauncherSettings.get(context)
        while (true) {
            delay(TICK_MS)
            val now = SystemClock.elapsedRealtime()
            lastActiveAt = now
            val fix = MapLocation.fix.value?.takeIf { now - it.at < FRESH_MS } ?: continue
            lastFix?.let { before ->
                val d = distanceM(before.latitude, before.longitude, fix.latitude, fix.longitude)
                // A jump (a first fix after a tunnel, a correction) is not driving
                if (d < JUMP_M) drivenM += d
            }
            lastFix = fix
            // A new destination: its corridor is asked for (once the minimum gap allows)
            if (Trip.newTrips.value != tripCount) {
                tripCount = Trip.newTrips.value
                fetchedAtM = null
            }
            val nav = Navigation.state.value?.takeIf { !it.arrived && !it.rerouting }
            val long = LongTrip.long(nav?.route?.lengthM, drivenM, fromHome(context, fix))
            if (!LongTrip.active(settings.tourGuide.value, long, offForTrip)) continue
            val bearing = fix.bearing
            // Standing or crawling, the heading is noise
            if ((fix.speedMs ?: 0f) < MOVING_MS || bearing == null) continue
            if (!fetching && FetchPlan.due(fetchedAtM?.let { drivenM - it }, fetchTriedAt?.let { now - it }, refused, nav != null, routedAtFetch)) {
                fetching = true
                fetchTriedAt = now
                val line: DoubleArray
                val radius: Int
                if (nav != null) {
                    line = FetchPlan.corridor(nav.route, along(nav))
                    radius = FetchPlan.ROUTE_RADIUS_M
                } else {
                    line = GuideGeometry.pointAhead(fix.latitude, fix.longitude, bearing, FetchPlan.FREE_AHEAD_M)
                    radius = FetchPlan.FREE_RADIUS_M
                }
                val routed = nav != null
                scope.launch { fetch(line, radius, routed) }
            }
            if (pois.isEmpty()) continue
            val where = { poi: Poi, reach: Double -> where(nav, fix, bearing, poi, reach) }
            val online = VoiceAssistant.online(context)
            val wall = System.currentTimeMillis()
            // The next story asked for a little before it is in reach, once the last one is far enough behind
            val soon = cadence.lastToldAt?.let { wall - it > GuideCadence.GAP_MS - PREPARE_LEAD_MS } ?: true
            val waiting = stories.keys.any { it !in told && pois[it]?.let { p -> where(p, GuideGeometry.PREPARE_M) } != null }
            if (online && GuideGeometry.mayPrepare(preparing != null, soon, Calls.current.value != null, waiting)) {
                GuideGeometry.pick(pois.values, told + stories.keys) { where(it, GuideGeometry.PREPARE_M) }?.let { ahead ->
                    preparing = ahead.poi.key
                    scope.launch { prepare(context, ahead) }
                }
            }
            val found = GuideGeometry.pickReady(pois.values, told, stories.keys) { where(it, GuideGeometry.REACH_M) } ?: continue
            if (!cadence.mayTell(wall, busy(context, nav))) continue
            val prepared = stories[found.poi.key]
            // Not written yet: asked for now, or waited for (a place passed meanwhile is let go)
            if (online && prepared == null) {
                if (preparing == null) {
                    preparing = found.poi.key
                    scope.launch { prepare(context, found) }
                }
                continue
            }
            tell(context, found, prepared.takeIf { online })
        }
    }

    private fun along(nav: NavState) = nav.route.cumulative.last() - nav.remainingM

    private fun where(nav: NavState?, fix: MapFix, bearing: Float, poi: Poi, reach: Double): PoiAhead? =
        if (nav != null) GuideGeometry.onRoute(nav.route, along(nav), fix.latitude, fix.longitude, poi, reach)
        else GuideGeometry.byHeading(fix.latitude, fix.longitude, bearing, poi, reach)

    private suspend fun fetch(line: DoubleArray, radius: Int, routed: Boolean) {
        try {
            val result = GuideSources.landmarks(line, radius)
            refused = result.refused
            val list = result.pois ?: return
            fetchedAtM = drivenM
            routedAtFetch = routed
            var added = 0
            for (p in list) {
                if (pois.size >= MAX_POIS) break
                if (pois.putIfAbsent(p.key, p) == null) added++
            }
            EventLog.log("Guide: ${list.size} landmarks ${if (routed) "along the route" else "ahead"}, $added new")
        } finally {
            fetching = false
        }
    }

    private suspend fun prepare(context: Context, ahead: PoiAhead) {
        val poi = ahead.poi
        try {
            val settings = LauncherSettings.get(context)
            val language = language(context)
            val summary = if (poi.wikipedia.isNotEmpty() || poi.wikidata != null) GuideSources.summary(poi, language) else null
            val persona = Persona.prompt(settings.driverName.value, settings.nicknames.value)
            val words = storyWords(poi.nameIn(language))
            val text = storyteller.tell(
                AiKeys.anthropic(context), settings.claudeModel.value.id, StoryPrompt.system(persona, language, words),
                StoryPrompt.story(poi, ahead.side, language, summary), search = summary == null,
            )?.let { StoryPrompt.clean(it, words) }
            stories[poi.key] = Prepared(text, StoryPrompt.caption(summary, text), summary, language)
            EventLog.log("Guide: a story ready (${if (summary != null) "from Wikipedia" else "no summary"}, ${text?.let(StoryPrompt::wordCount) ?: 0} words)")
        } finally {
            preparing = null
        }
    }

    private fun tell(context: Context, ahead: PoiAhead, prepared: Prepared?) {
        val res = AppLocales.voiceContext(context).resources
        val language = prepared?.language ?: language(context)
        val name = ahead.poi.nameIn(language)
        val where = res.getString(
            when (ahead.side) {
                Side.RIGHT -> R.string.guide_on_right
                Side.LEFT -> R.string.guide_on_left
                Side.AHEAD -> R.string.guide_ahead
            },
            name,
        )
        val story = prepared?.text
        val spoken = if (story != null) "$where $story" else where
        val shown = prepared?.caption?.let { "$name\n$it" } ?: where
        val wall = System.currentTimeMillis()
        told += ahead.poi.key
        cadence.told(wall)
        last = Told(ahead.poi, story, prepared?.summary, wall)
        telling = true
        GuideMoment.toldAt = wall
        EventLog.log("Guide: ${if (story != null) "a story told, ${StoryPrompt.wordCount(spoken)} words" else "a landmark named"}")
        val token = VoiceAssistant.showSpoken(context, shown)
        Speech.sayHeard(context, spoken, VoiceAssistant.online(context)) {
            VoiceAssistant.endSpoken(token)
            telling = false
            GuideMoment.toldAt = System.currentTimeMillis()
        }
    }

    private fun busy(context: Context, nav: NavState?) = GuideBusy(
        call = Calls.current.value != null,
        voiceTurn = VoiceAssistant.state.value !is VoiceState.Idle || VoiceAssistant.asking,
        navPrompt = NavPrompts.speaking(context) || CarVoice.guiding,
        reading = MessageReader.busy,
        speaking = CarVoice.speaking || telling,
        maneuverM = nav?.takeIf { it.next != null }?.toNextM,
    )

    /** The driver's answer to [action], and whether it came from Claude (said in the Gemini voice then). */
    class Reply(val text: String, val online: Boolean)

    /** "شغّلي المرشد السياحي", "كفاية مرشد", "قولي أكتر", "وديني هناك": done, and the words to answer with. */
    suspend fun command(context: Context, action: GuideAction): Reply {
        val app = context.applicationContext
        val settings = LauncherSettings.get(app)
        val res = AppLocales.voiceContext(app).resources
        EventLog.log("Guide: ${action.name.lowercase()} asked")
        return when (action) {
            GuideAction.ON -> {
                settings.setTourGuide(TourGuideMode.ON)
                offForTrip = false
                Reply(res.getString(R.string.guide_turned_on), false)
            }
            GuideAction.OFF -> {
                settings.setTourGuide(TourGuideMode.OFF)
                Reply(res.getString(R.string.guide_turned_off), false)
            }
            GuideAction.QUIET -> {
                offForTrip = true
                Reply(res.getString(R.string.guide_quiet), false)
            }
            GuideAction.MORE -> {
                val told = recent() ?: return Reply(res.getString(R.string.guide_nothing_recent), false)
                if (!VoiceAssistant.online(app)) return Reply(res.getString(R.string.guide_more_offline), false)
                val language = language(app)
                val persona = Persona.prompt(settings.driverName.value, settings.nicknames.value)
                val text = storyteller.tell(
                    AiKeys.anthropic(app), settings.claudeModel.value.id, StoryPrompt.system(persona, language),
                    StoryPrompt.more(told.poi, language, told.summary, told.said.orEmpty()), search = told.summary == null,
                )?.let { StoryPrompt.clean(it) }
                    ?: return Reply(res.getString(R.string.guide_more_failed), false)
                last = Told(told.poi, listOfNotNull(told.said, text).joinToString(" "), told.summary, System.currentTimeMillis())
                GuideMoment.toldAt = System.currentTimeMillis()
                Reply(text, true)
            }
            GuideAction.GO_THERE -> {
                val told = recent() ?: return Reply(res.getString(R.string.guide_nothing_recent), false)
                Trip.init(app)
                val name = told.poi.nameIn(language(app))
                val place = Destination(name, null, told.poi.latitude, told.poi.longitude)
                if (Trip.places.value.isEmpty()) {
                    Trip.newDestination(place)
                    settings.setSection(Section.MAP)
                    Reply(res.getString(R.string.voice_navigating, name), false)
                } else {
                    val fix = MapLocation.fix.value
                    val added = Trip.addStop(place, fix?.latitude, fix?.longitude)
                    Reply(res.getString(if (added) R.string.voice_stop_added else R.string.voice_stop_already, name), false)
                }
            }
        }
    }

    private fun recent(): Told? = last?.takeIf { System.currentTimeMillis() - it.at <= GuidePhrases.FOLLOW_MS + FOLLOW_SLACK_MS }

    /** How far the car is from home: a recent place called home, else the prayer times' city. */
    private fun fromHome(context: Context, fix: MapFix): Double {
        Destinations.init(context)
        val home = Destinations.recents.value.firstOrNull { CommandParser.normalize(it.name) in HomeWords }
        val (lat, lon) = home?.let { it.latitude to it.longitude }
            ?: LauncherSettings.get(context).prayerCity.value.let { it.latitude to it.longitude }
        return distanceM(lat, lon, fix.latitude, fix.longitude)
    }

    /** The story's language: the voice's (Arabic, Italian), else English. */
    private fun language(context: Context): String = when (AppLocales.voice(context).language) {
        "ar" -> "ar"
        "it" -> "it"
        else -> "en"
    }

    /** Words left for Claude once "On your right, <name>." is said. */
    private fun storyWords(name: String) = (StoryPrompt.MAX_WORDS - StoryPrompt.wordCount(name) - 3).coerceAtLeast(15)

    private val HomeWords = setOf("home", "casa", "بيت", "البيت", "المنزل", "بيتي").map(CommandParser::normalize).toSet()

    private const val TICK_MS = 1_000L
    private const val FRESH_MS = 5_000L
    private const val MOVING_MS = 4f
    private const val JUMP_M = 1_000.0
    private const val MAX_POIS = 2_000
    private const val PREPARE_LEAD_MS = 60_000L
    private const val FOLLOW_SLACK_MS = 30_000L
    const val TRIP_GAP_MS = 30 * 60_000L
}
