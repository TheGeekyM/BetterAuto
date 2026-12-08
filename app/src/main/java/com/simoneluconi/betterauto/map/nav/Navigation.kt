package com.simoneluconi.betterauto.map.nav

import android.content.Context
import android.media.AudioAttributes
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.assist.AssistVoice
import com.simoneluconi.betterauto.audio.CarVoice
import com.simoneluconi.betterauto.map.MapFix
import com.simoneluconi.betterauto.map.MapLocation
import com.simoneluconi.betterauto.map.MapSource
import com.simoneluconi.betterauto.map.bearingDeg
import com.simoneluconi.betterauto.map.distanceM
import com.simoneluconi.betterauto.map.roads.RoadInfo
import com.simoneluconi.betterauto.map.roads.RoadSegment
import com.simoneluconi.betterauto.map.turnDeg
import com.simoneluconi.betterauto.settings.AppLocales
import com.simoneluconi.betterauto.voice.ClipPlayer
import com.simoneluconi.betterauto.voice.VoiceAssistant
import com.simoneluconi.betterauto.voice.Speech
import com.simoneluconi.betterauto.voice.TtsToPcm
import com.simoneluconi.betterauto.voice.VoiceClips
import com.simoneluconi.betterauto.settings.GuidanceVoice
import com.simoneluconi.betterauto.settings.LauncherSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Where the guidance stands: the route, the next maneuver and how far it is, what is left, the next stop. */
data class NavState(
    val route: NavRoute,
    val next: Maneuver?,
    val toNextM: Double,
    val remainingM: Double,
    val remainingS: Double,
    val arrived: Boolean = false,
    val rerouting: Boolean = false,
    /** The next stop on the way (null with none left), and how far along the route it is. */
    val stop: Destination? = null,
    val toStopM: Double = 0.0,
)

/** Why there is a trip but no route to follow: being calculated, none exists, or the server can't be reached. */
enum class RoutePlanning { CALCULATING, NO_ROUTE, OFFLINE }

/**
 * Turn-by-turn guidance along the [Trip], while a car screen is up: a route from Valhalla through the stops to
 * the destination, followed with [MapLocation]'s position, the next maneuver and the distance to it, a new route
 * when the car leaves this one or the trip changes (a stop added, moved, reached), the instructions spoken as a
 * navigation app does (the car's guidance stream, or the phone with the music lowered). While a route is on, the
 * position is followed even with no map on screen; with no trip or no car screen nothing runs.
 *
 * Everything on the main thread (the work per position is small; the network has its own threads), so the
 * state, the voice and the trip are never changed from two threads at once.
 *
 * The route comes from Google's Routes API, with the traffic, when the build has a Google key ([GoogleRoutes]);
 * otherwise, or with Google out of reach, from Valhalla (the driver's server, or the public demonstration one).
 */
object Navigation {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _state = MutableStateFlow<NavState?>(null)
    val state: StateFlow<NavState?> = _state

    private val _planning = MutableStateFlow<RoutePlanning?>(null)

    /** Set while a trip waits for its route (null once one is followed, or with no trip). */
    val planning: StateFlow<RoutePlanning?> = _planning

    private val retrySignal = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    private val _alternatives = MutableStateFlow<List<NavRoute>>(emptyList())

    /** Other routes for the trip just started (Google's), offered a while: [chooseRoute] takes one. */
    val alternatives: StateFlow<List<NavRoute>> = _alternatives
    private var offerJob: Job? = null
    private var routedPlaces: List<Destination> = emptyList()

    private var screens = 0
    private var watch: Job? = null
    private var job: Job? = null
    private var goneJob: Job? = null
    private var arrivalJob: Job? = null
    private var releaseLocation: (() -> Unit)? = null
    private var voice: NavVoice? = null
    private var appContext: Context? = null
    private val client = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()

    // Following the route
    private var lastIndex = 0
    private var lastAlong = 0.0
    private var lastFixAt = 0L
    private var offRouteFixes = 0
    private var nextRerouteAt = 0L
    private var rerouteGap = REROUTE_EVERY_MS
    private var onRouteSince = 0L
    private var standingNearSince = 0L

    /** How this driver keeps to Valhalla's times: the arrival time comes from it. */
    private val pace = TripPace()

    // The maneuvers already announced, by where they are: a new route (the trip changed, a reroute) brings the same
    // turn again under another index, and the driver heard it already
    private var spokenSoon: SpokenManeuver? = null
    private var spokenNow: SpokenManeuver? = null

    /** How much the faster route the driver turned down would have saved: not offered again for as little. */
    private var declinedSaves: Double? = null

    /** When the driver was last asked about a faster road on this trip (elapsed realtime), null when not yet. */
    private var fasterAskedAt: Long? = null

    /** The lanes being asked for the route just taken ([Lanes]). */
    private var lanesJob: Job? = null

    /** The bridges ahead being looked at in the road data ([BridgeGuide]), and how far along the route they have been. */
    private var bridgeJob: Job? = null
    private var bridgesCheckedM = 0.0

    /**
     * A car screen came up: the trip there is, or one set later, is guided while a screen is up. A trip broken off
     * (the car switched off on the way) goes on, without the places reached during the break. Back within a few
     * seconds (the screen rebuilt, the link dropped for a moment) the guidance simply goes on. Main thread.
     */
    fun screenShown(context: Context) {
        Trip.init(context)
        appContext = context.applicationContext
        if (screens++ > 0) return
        goneJob?.let {
            it.cancel()
            goneJob = null
            EventLog.log("Navigation: the car screen is back, guidance goes on")
            return
        }
        Trip.expireOld()
        var first = true
        watch = scope.launch {
            Trip.places.collect { places ->
                when {
                    places.isEmpty() -> pause()
                    job == null -> follow(resumed = first && Trip.interrupted)
                }
                first = false
            }
        }
    }

    /**
     * The car screen went away: after a few seconds without it the guidance stops, the trip stays for the next
     * connection. Meanwhile nothing is said. Main thread.
     */
    fun screenGone() {
        if (screens == 0) return
        if (--screens > 0) return
        voice?.silence()
        goneJob = scope.launch {
            delay(GONE_GRACE_MS)
            goneJob = null
            watch?.cancel()
            watch = null
            if (job != null) MapLocation.fix.value.let { Trip.interrupt(it?.latitude, it?.longitude) }
            // A choice nobody will see: not asked again at the next connection
            Trip.clearOffer()
            pause()
        }
    }

    /** The driver ends the trip. */
    fun end() {
        EventLog.log("Navigation: ended")
        Trip.clear()
    }

    /** The driver asks for the route again, after none could be found or the server could not be reached. */
    fun retry() {
        if (job != null) retrySignal.tryEmit(Unit)
    }

    /** The driver picks one of the [alternatives]. Main thread. */
    fun chooseRoute(route: NavRoute) {
        if (route !in _alternatives.value) return
        dismissRoutes()
        EventLog.log("Navigation: another route chosen${route.description?.let { ", via $it" } ?: ""}")
        adopt(route, routedPlaces, speakFirst = true)
        // The car drove on while the driver chose: found anywhere along the new route, not only near its start
        offRouteFixes = OFF_ROUTE_FIXES
    }

    /** No other route, thanks (or the offer is over). */
    fun dismissRoutes() {
        offerJob?.cancel()
        offerJob = null
        _alternatives.value = emptyList()
    }

    private fun follow(resumed: Boolean) {
        val context = appContext ?: return
        // Guidance needs the position even with no map on screen
        releaseLocation = MapLocation.request(context)
        voice = NavVoice(context)
        // Nothing carried over from the last trip
        lastFixAt = 0L
        nextRerouteAt = 0L
        rerouteGap = REROUTE_EVERY_MS
        onRouteSince = 0L
        spokenSoon = null
        spokenNow = null
        declinedSaves = null
        fasterAskedAt = null
        pace.reset()
        _planning.value = RoutePlanning.CALCULATING
        EventLog.log(if (resumed) "Navigation: trip resumed" else "Navigation: started")
        // A new trip faces the way the car goes, as other maps do on "Start"; north up stays a tap away (compass)
        if (!resumed) LauncherSettings.get(context).setMapOrientation(com.simoneluconi.betterauto.settings.MapOrientation.HEADING)
        job = scope.launch {
            // Muted while speaking: quiet at once
            launch { LauncherSettings.get(context).guidanceVoice.collect { if (it == GuidanceVoice.MUTE) voice?.silence() } }
            val start = waitForFix()
            // After a short break the driver already heard the first instruction
            var quiet = false
            if (resumed) {
                quiet = Trip.breakMs() < Trip.MIN_BREAK_MS
                val dropped = Trip.resume(start.latitude, start.longitude)
                if (dropped > 0) EventLog.log("Navigation: $dropped place(s) reached during the break")
            }
            var firstTrip = true
            // A new route whenever the trip changes; until then, the way along this one
            Trip.places.collectLatest { places ->
                if (places.isEmpty()) return@collectLatest
                // A trip being edited (a stop dragged place by place) is routed once, when it settles
                if (!firstTrip) delay(TRIP_SETTLE_MS)
                firstTrip = false
                routeUntilFound(places, speakFirst = !quiet, offer = true)
                quiet = false
                launch {
                    while (true) {
                        delay(TRAFFIC_CHECK_MS)
                        checkFaster(places)
                    }
                }
                MapLocation.fix.filterNotNull().conflate().collect { onFix(it, places) }
            }
        }
    }

    private fun pause() {
        dismissRoutes()
        lanesJob?.cancel()
        lanesJob = null
        bridgeJob?.cancel()
        bridgeJob = null
        arrivalJob?.cancel()
        arrivalJob = null
        _planning.value = null
        if (job == null && _state.value == null) return
        job?.cancel()
        job = null
        releaseLocation?.invoke()
        releaseLocation = null
        voice?.shutdown()
        voice = null
        _state.value = null
        EventLog.log("Navigation: guidance off")
    }

    /** A position from now, not the one kept from the last time a map was open (maybe hours ago, elsewhere). */
    private suspend fun waitForFix(): MapFix =
        MapLocation.fix.filterNotNull().first { SystemClock.elapsedRealtime() - it.at < FRESH_FIX_MS }

    /**
     * Routes until a route is found: with no route at all, waits for the driver to ask again ([retry]); with the
     * server out of reach, tries again later and later (or at once when asked).
     */
    private suspend fun routeUntilFound(places: List<Destination>, speakFirst: Boolean, offer: Boolean = false) {
        var wait = RETRY_MS
        while (true) {
            when (route(waitForFix(), places, speakFirst, offer)) {
                RouteResult.FOUND -> return
                RouteResult.NO_ROUTE -> {
                    // Nothing to follow: the old route would lead to the old trip
                    _state.value = null
                    _planning.value = RoutePlanning.NO_ROUTE
                    retrySignal.first()
                }
                RouteResult.FAILED -> {
                    _state.value = _state.value?.copy(rerouting = true)
                    _planning.value = RoutePlanning.OFFLINE
                    withTimeoutOrNull(wait) { retrySignal.first() }
                    wait = min(wait * 2, MAX_RETRY_MS)
                }
            }
            _planning.value = RoutePlanning.CALCULATING
        }
    }

    private enum class RouteResult { FOUND, NO_ROUTE, FAILED }

    /**
     * A new route from [from] through [places]; why not when none could be had (logged). [offer]: the other routes
     * found offered to the driver for a while.
     */
    private suspend fun route(from: MapFix, places: List<Destination>, speakFirst: Boolean = true, offer: Boolean = false): RouteResult {
        val context = appContext ?: return RouteResult.FAILED
        dismissRoutes()
        _state.value = _state.value?.copy(rerouting = true)
        val server = LauncherSettings.get(context).routeServer.value
        var others = emptyList<NavRoute>()
        val route = try {
            val routes = fetchRoute(context, server, from, places, alternatives = offer, traffic = LauncherSettings.get(context).routeTraffic.value)
            val raw = routes.first()
            if (raw.size < 2) throw RouteRefused("an empty route")
            others = routes.drop(1).filter { it.size >= 2 }.map { withStopNames(context, it, places) }
            withStopNames(context, raw, places)
        } catch (e: CancellationException) {
            throw e
        } catch (e: RouteRefused) {
            EventLog.log("Navigation: no route (${e.message})")
            _state.value = _state.value?.copy(rerouting = false)
            return RouteResult.NO_ROUTE
        } catch (e: Exception) {
            // Which one, not its address: the log may be shared
            EventLog.log("Navigation: ${if (server == null) "demo" else "own"} route server not reached (${e.message})")
            _state.value = _state.value?.copy(rerouting = false)
            return RouteResult.FAILED
        }
        EventLog.log("Navigation: route of ${(route.lengthM / 1000).format1()} km, ${route.maneuvers.size} maneuvers, ${places.size - 1} stop(s)")
        routedPlaces = places
        adopt(route, places, speakFirst)
        if (others.isNotEmpty()) {
            EventLog.log("Navigation: ${others.size} other route(s) offered")
            _alternatives.value = others
            offerJob = scope.launch {
                delay(ROUTE_OFFER_MS)
                offerJob = null
                _alternatives.value = emptyList()
            }
        }
        return RouteResult.FOUND
    }

    /**
     * Follows [route] from its start (where the car is now). [askLanes]: its lanes asked of Valhalla meanwhile (not for
     * the traffic check's route on the same roads, which keeps the old one's).
     */
    private fun adopt(route: NavRoute, places: List<Destination>, speakFirst: Boolean, askLanes: Boolean = true) {
        lastIndex = 0
        lastAlong = 0.0
        offRouteFixes = 0
        standingNearSince = 0L
        arrivalJob?.cancel()
        arrivalJob = null
        _planning.value = null
        pace.newRoute(SystemClock.elapsedRealtime())
        val first = route.maneuvers.firstOrNull()
        _state.value = NavState(
            route, route.maneuvers.getOrNull(1) ?: first, 0.0, route.lengthM, pace.remainingS(route, 0.0),
            stop = places.takeIf { it.size > 1 }?.first(),
        )
        // After what was being said (a stop reached), not over it
        if (speakFirst) first?.let { say(it.spokenNow, alert = false, queue = true, clips = listOf(VoiceClips.maneuver(it, soon = false))) }
        if (askLanes) askLanes(route, places)
        bridgeJob?.cancel()
        bridgesCheckedM = 0.0
        checkBridges()
    }

    /**
     * The forks on bridges and flyovers over the next [BRIDGES_AHEAD_M] of the route, from the road data: said as
     * staying on the bridge or going down a ramp, and the forks the route service gave no step for added
     * ([BridgeGuide]). Asked again as the car goes on; nothing without the road tiles. After the lanes, so neither
     * drops the other's work.
     */
    private fun checkBridges() {
        val context = appContext ?: return
        val current = _state.value ?: return
        if (bridgeJob?.isActive == true) return
        val route = current.route
        val from = max(lastAlong, bridgesCheckedM)
        val to = min(lastAlong + BRIDGES_AHEAD_M, route.cumulative.last())
        if (to - from < BRIDGES_STEP_M && to < route.cumulative.last()) return
        if (to <= from) return
        val lanes = lanesJob
        bridgeJob = scope.launch {
            val roads = withContext(Dispatchers.Default) {
                RoadInfo.init(context)
                val seen = HashSet<String>()
                val out = ArrayList<RoadSegment>()
                var m = from
                while (true) {
                    val (lat, lon) = BridgeGuide.pointAlong(route, min(m, to))
                    RoadInfo.roadsNear(lat, lon)?.forEach { if (seen.add(it.id)) out += it }
                    if (m >= to) break
                    m += BRIDGES_TILE_STEP_M
                }
                out
            }
            lanes?.join()
            val now = _state.value ?: return@launch
            // Still the same line (the lanes keep it), else a new route looks again
            if (now.route.points !== route.points) return@launch
            val words = BridgeGuide.words(AppLocales.voiceContext(context).resources)
            val updated = withContext(Dispatchers.Default) { BridgeGuide.apply(now.route, from, to, roads, words) }
            bridgesCheckedM = to
            val latest = _state.value ?: return@launch
            if (updated === now.route || latest.route !== now.route) return@launch
            EventLog.log("Navigation: bridges, ${updated.maneuvers.count { it.bridge != null }} fork(s) told, ${updated.maneuvers.size - now.route.maneuvers.size} added")
            _state.value = latest.copy(route = updated, next = updated.maneuvers.firstOrNull { it.beginIndex > lastIndex } ?: latest.next)
        }
    }

    /**
     * The lanes at [route]'s turns, from the Valhalla server (the driver's, else the demo one) in its OSRM-shaped
     * answer, put on the route while it is still the one followed ([Lanes]). Nothing when the setting is off, the
     * server says nothing in time, or the map data has no lanes there; the guidance never waits for them.
     */
    private fun askLanes(route: NavRoute, places: List<Destination>) {
        lanesJob?.cancel()
        lanesJob = null
        val context = appContext ?: return
        val settings = LauncherSettings.get(context)
        if (!settings.laneGuidance.value || route.size < 2) return
        lanesJob = scope.launch {
            val turns = try {
                // From the route's own start, the way it leaves: the same roads as far as Valhalla agrees
                val start = MapFix(route.lat(0), route.lon(0), bearingDeg(route.lat(0), route.lon(0), route.lat(1), route.lon(1)), null, null, MapSource.ESTIMATED, 0L)
                val text = withTimeoutOrNull(LANES_WAIT_MS) {
                    requestRoute(settings.routeServer.value, start, places, AppLocales.voice(context).toLanguageTag(), osrm = true)
                } ?: return@launch
                withContext(Dispatchers.Default) { Lanes.parseOsrm(text) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                EventLog.log("Navigation: no lanes (${e.message})")
                return@launch
            }
            if (_state.value?.route !== route) return@launch
            val laned = withContext(Dispatchers.Default) { Lanes.attach(route, turns) }
            // Positions came meanwhile: the state of now, as long as it still follows this route
            val now = _state.value ?: return@launch
            if (laned === route || now.route !== route) return@launch
            EventLog.log("Navigation: lanes at ${laned.maneuvers.count { it.lanes != null }} of ${laned.maneuvers.size} maneuvers")
            // The next maneuver the one of the new route at the same place in the list
            val next = route.maneuvers.indexOfFirst { it === now.next }.let { laned.maneuvers.getOrNull(it) } ?: now.next
            _state.value = now.copy(route = laned, next = next)
        }
    }

    /**
     * How many seconds the drive from [from] to [place] takes now, by the same route service as the guidance (Google's
     * with today's traffic when this build can); null when no route came. For the driving assistant's brief.
     */
    internal suspend fun eta(context: Context, from: MapFix, place: Destination): Double? = try {
        val app = context.applicationContext
        // The time only: no traffic along the line (a dearer request, for the map)
        fetchRoute(app, LauncherSettings.get(app).routeServer.value, from, listOf(place), traffic = false).firstOrNull()?.durationS
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        EventLog.log("Navigation: no time for the brief (${e.message})")
        null
    }

    /** Google's route with today's traffic when this build can, else (or with Google out of reach) Valhalla's. */
    private suspend fun fetchRoute(
        context: Context, server: String?, from: MapFix, places: List<Destination>, alternatives: Boolean = false, traffic: Boolean = true,
    ): List<NavRoute> {
        val language = AppLocales.voice(context).toLanguageTag()
        if (server == null && GoogleRoutes.available) {
            val text = try {
                client.newCall(GoogleRoutes.request(context, from, places, language, alternatives, traffic)).await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Only the code: never the request, which carries the key
                EventLog.log("Navigation: Google Routes not reached (${e.message}), Valhalla instead")
                null
            }
            if (text != null) return withContext(Dispatchers.Default) { GoogleRoutes.parseAll(text) }.ifEmpty { throw RouteRefused("Google found none") }
        }
        return listOf(withContext(Dispatchers.Default) { NavRoute.fromValhalla(requestRoute(server, from, places, language)) })
    }

    /**
     * Every few minutes on the way, the route asked again with the traffic of now: quietly taken when it keeps to the
     * same roads (a fresher arrival time); by other roads and quicker by the driver's threshold, offered with a yes or
     * no, or taken and said, as the faster route setting says ([FasterRoute]).
     */
    private suspend fun checkFaster(places: List<Destination>) {
        val context = appContext ?: return
        if (!GoogleRoutes.available || LauncherSettings.get(context).routeServer.value != null) return
        val current = _state.value ?: return
        if (current.arrived || current.rerouting || offRouteFixes > 0 || arrivalJob != null) return
        val fix = MapLocation.fix.value?.takeIf { SystemClock.elapsedRealtime() - it.at < FRESH_FIX_MS } ?: return
        val fresh = try {
            val traffic = LauncherSettings.get(context).routeTraffic.value
            val text = client.newCall(GoogleRoutes.request(context, fix, places, AppLocales.voice(context).toLanguageTag(), traffic = traffic)).await()
            withContext(Dispatchers.Default) { GoogleRoutes.parse(text) } ?: return
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return
        }
        // The guidance moved on meanwhile (a reroute, an arrival): that one stands
        if (_state.value?.route !== current.route || offRouteFixes > 0 || arrivalJob != null) return
        val left = current.route.durationS - current.route.secondsTo(lastAlong)
        val saves = left - fresh.durationS
        val from = lastIndex
        val sameRoads = (0 until fresh.size step SAME_ROAD_EVERY).all { i ->
            RouteProgress.locate(current.route, fresh.lat(i), fresh.lon(i), from).offRouteM < SAME_ROAD_M
        }
        val settings = LauncherSettings.get(context)
        var mode = settings.trafficReroute.value
        // A question nobody can answer (voice commands off) is the old way: taken and said
        if (mode == TrafficReroute.ASK && !settings.voiceEnabled.value) mode = TrafficReroute.SWITCH
        val sinceAsked = fasterAskedAt?.let { SystemClock.elapsedRealtime() - it }
        val action = FasterRoute.decide(saves, sameRoads, settings.trafficFasterBy.value.minutes * 60.0, mode, declinedSaves, sinceAsked)
        if (action == FasterRoute.Action.KEEP) return
        EventLog.log("Navigation: traffic check, ${if (sameRoads) "same roads" else "faster roads"}, ${(saves / 60).toInt()} min less")
        val named = withStopNames(context, fresh, places)
        when (action) {
            FasterRoute.Action.ASK -> askFaster(context, named, places, saves)
            FasterRoute.Action.SWITCH -> {
                adopt(named, places, speakFirst = false)
                say(AppLocales.voiceContext(context).resources.getString(R.string.nav_spoken_faster, (saves / 60).toInt()), alert = false, clips = listOf("faster"))
            }
            // The same roads: the same junctions, their lanes kept without asking again
            else -> adopt(Lanes.carryOver(named, current.route), places, speakFirst = false, askLanes = false)
        }
    }

    /**
     * "Traffic ahead, a road 7 minutes faster: shall I switch?", then the microphone for a yes or a no (as the fuel stop
     * asks). Yes takes [fresh], unless the guidance moved on meanwhile; no (or nothing) keeps this route, and the same
     * saving is not offered again ([declinedSaves]).
     */
    private fun askFaster(context: Context, fresh: NavRoute, places: List<Destination>, saves: Double) {
        val res = AppLocales.voiceContext(context).resources
        val asked = _state.value?.route ?: return
        val minutes = FasterRoute.minutes(saves)
        EventLog.log("Navigation: a faster route offered")
        val said = AssistVoice.say(context, res.getQuantityString(R.plurals.nav_ask_faster, minutes, minutes), show = true) {
            if (!AssistVoice.talkFree()) return@say
            // "غيّر" and "خليك" as well as a yes or a no, ending the listening as soon as heard
            val question = VoiceAssistant.Question(
                res.getString(R.string.nav_ask_faster_hint), ASK_LISTEN_MS, yesNo = true, quick = { FasterRoute.answer(it) != null },
            ) { words ->
                val yes = words?.let(FasterRoute::answer)
                EventLog.log("Navigation: faster route answer ${when (yes) { true -> "yes"; false -> "no"; null -> "none" }}")
                // Main thread, the assistant idle again: the answer is said back at once, as the fuel stop does
                if (yes != true) declinedSaves = saves
                when (yes) {
                    // The car drove on while asked: the old route may be gone, or the trip changed
                    true -> if (_state.value?.route !== asked || routedPlaces != places) {
                        VoiceAssistant.report(context, words.orEmpty(), res.getString(R.string.nav_faster_gone))
                    } else {
                        adopt(fresh, places, speakFirst = false)
                        // Found anywhere along the new route, not only near its start
                        offRouteFixes = OFF_ROUTE_FIXES
                        VoiceAssistant.report(context, words.orEmpty(), res.getString(R.string.nav_faster_taken))
                    }
                    false -> VoiceAssistant.report(context, words.orEmpty(), res.getString(R.string.nav_faster_kept))
                    null -> Unit
                }
            }
            VoiceAssistant.ask(context, question)
        }
        // Heard: not asked again for a while ([FasterRoute.MIN_ASK_GAP_MS]); a line dropped (the driver busy) may come again
        if (said) fasterAskedAt = SystemClock.elapsedRealtime()
    }

    /** The server answered that there is no such route (a 4xx): asking again the same won't help. */
    private class RouteRefused(message: String) : IOException(message)

    /** Valhalla's route; [osrm]: in its OSRM shape, which has the lanes ([Lanes]) and is read for them only. */
    private suspend fun requestRoute(server: String?, from: MapFix, places: List<Destination>, language: String, osrm: Boolean = false): String {
        val start = JSONObject().put("lat", from.latitude).put("lon", from.longitude)
        // Leave the way the car points, not behind it
        from.bearing?.let { start.put("heading", it.toInt()).put("heading_tolerance", 45) }
        val locations = JSONArray().put(start)
        // Every stop a "break": a leg of its own, with an arrival
        places.forEach { locations.put(JSONObject().put("lat", it.latitude).put("lon", it.longitude).put("type", "break")) }
        val body = JSONObject()
            .put("locations", locations)
            .put("costing", "auto")
            .put("directions_options", JSONObject().put("language", language).put("units", "kilometers"))
            .apply { if (osrm) put("format", "osrm") }
            .toString()
        val request = Request.Builder().url(RouteServer.routeUrl(server))
            .header("User-Agent", "BetterAuto (https://github.com/simoneluconi/BetterAuto)")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        return client.newCall(request).await()
    }

    /** The answer's text; the request is dropped as soon as nobody waits for it (the trip changed meanwhile). */
    private suspend fun Call.await(): String = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)

            override fun onResponse(call: Call, response: Response) {
                val text = runCatching {
                    response.use { r ->
                        val body = r.body?.string().orEmpty()
                        when {
                            r.isSuccessful -> body
                            // Too many requests is the server's state, not the route's
                            r.code in 400..499 && r.code != 429 -> throw RouteRefused("HTTP ${r.code}")
                            else -> throw IOException("HTTP ${r.code}")
                        }
                    }
                }
                text.fold({ continuation.resume(it) }, { continuation.resumeWithException(it) })
            }
        })
    }

    /** The arrivals at the stops named and said as stops (the server calls each one a destination). */
    private fun withStopNames(context: Context, route: NavRoute, places: List<Destination>): NavRoute {
        val res = AppLocales.voiceContext(context).resources
        val maneuvers = route.maneuvers.map { m ->
            // Google's arrival at the destination comes without words
            if (m.kind == ManeuverKind.ARRIVE && m.stop == null && m.spokenNow.isBlank()) {
                val place = places.last()
                return@map m.copy(
                    instruction = place.name,
                    street = place.name,
                    spokenNow = res.getString(R.string.nav_spoken_destination_now, place.name),
                    spokenSoon = res.getString(R.string.nav_spoken_destination_soon, place.name),
                )
            }
            val place = m.stop?.let { places.getOrNull(it) } ?: return@map m
            m.copy(
                instruction = place.name,
                street = place.name,
                spokenNow = res.getString(R.string.nav_spoken_stop_now, place.name),
                spokenSoon = res.getString(R.string.nav_spoken_stop_soon, place.name),
            )
        }
        // Forks on a bridge named so: "keep left to stay on the bridge"
        return BridgeGuide.byNames(route.withManeuvers(maneuvers), BridgeGuide.words(res))
    }

    private suspend fun onFix(fix: MapFix, places: List<Destination>) {
        val current = _state.value ?: return
        val route = current.route
        val now = SystemClock.elapsedRealtime()
        val speed = max(fix.speedMs?.toDouble() ?: 0.0, 0.0)
        val elapsedS = if (lastFixAt == 0L) 1.0 else ((now - lastFixAt) / 1000.0).coerceAtLeast(1.0)
        lastFixAt = now
        // The car moves on by so much since the last fix: a later part of the route passing close by (the way back
        // on the other carriageway) is not where it is. Long off the route it may have rejoined it anywhere
        val maxAhead = if (offRouteFixes >= OFF_ROUTE_FIXES) Double.MAX_VALUE else RouteProgress.aheadAllowance(speed, elapsedS)
        // The heading only when moving well: crawling in a queue or turning in a car park, it is noise
        val heading = fix.bearing.takeIf { speed > HEADING_MIN_MS }
        val progress = RouteProgress.locate(route, fix.latitude, fix.longitude, lastIndex, maxAhead, heading, lastAlong)

        // Standing a while by the next place: reached, even where the road the route ends on is out of reach (a
        // car park beside it)
        val target = places.first()
        val nearTarget = distanceM(fix.latitude, fix.longitude, target.latitude, target.longitude) < NEAR_PLACE_M
        if (nearTarget && speed < STANDING_MS) {
            if (standingNearSince == 0L) standingNearSince = now
        } else {
            standingNearSince = 0L
        }
        val stoodThere = standingNearSince != 0L && now - standingNearSince >= STOOD_NEAR_MS
        if (stoodThere && places.size > 1) return stopReached(places)

        // Turned round on the route's own road: still on its line, so 45 m away from it would come late (a road test:
        // 12 s after the U-turn). Driving well along it the other way counts as off it
        val wrongWay = progress.againstM < WRONG_WAY_M && progress.offRouteM > progress.againstM + WRONG_WAY_MARGIN_M
        // Off the route for a few fixes in a row: a new one from here, less and less often while it goes on
        if (progress.offRouteM > OFF_ROUTE_M || wrongWay) {
            onRouteSince = 0L
            if (stoodThere) return arrive()
            // An estimate (a tunnel) or a vague fix is no proof, and by the place the car is looking for a spot
            val reliable = fix.source != MapSource.ESTIMATED && (fix.accuracyM ?: 0f) <= OFF_ROUTE_M
            if (!reliable || nearTarget) return
            if (++offRouteFixes >= OFF_ROUTE_FIXES && now >= nextRerouteAt) {
                nextRerouteAt = now + rerouteGap
                rerouteGap = min(rerouteGap * 2, MAX_REROUTE_GAP_MS)
                EventLog.log(if (wrongWay) "Navigation: turned round, a new route" else "Navigation: off the route, a new one")
                // Not the way to start again ("head east, then…"): the next turn is announced as it comes
                route(fix, places, speakFirst = false)
            }
            return
        }
        offRouteFixes = 0
        if (onRouteSince == 0L) onRouteSince = now else if (now - onRouteSince > BACK_ON_ROUTE_MS) rerouteGap = REROUTE_EVERY_MS
        lastIndex = progress.index
        lastAlong = progress.alongM
        if (lastAlong + BRIDGES_AHEAD_M - BRIDGES_STEP_M > bridgesCheckedM) checkBridges()
        val along = progress.alongM
        pace.onRoute(route, along, now)
        // A stop reached: off the trip, which brings a route on to the next place
        val toStop = if (places.size > 1 && route.legEnds.size > 1) progress.cumulative[route.legEnds[0]] - along else null
        if (toStop != null && toStop < ARRIVED_M) return stopReached(places)
        val nextIndex = route.maneuvers.indexOfFirst { it.beginIndex > progress.index }
        val next = route.maneuvers.getOrNull(nextIndex)
        val toNext = if (next != null) progress.cumulative[next.beginIndex] - along else 0.0
        val end = progress.cumulative[route.size - 1]
        val remaining = (end - along).coerceAtLeast(0.0)
        val arrived = arrivalJob != null || (toStop == null && (next == null || remaining < ARRIVED_M || stoodThere))
        _state.value = NavState(
            // Valhalla's time for each stretch left, at the pace this driver keeps
            route, next, toNext, remaining, pace.remainingS(route, along), arrived,
            stop = places.takeIf { toStop != null }?.first(), toStopM = toStop ?: 0.0,
        )
        if (arrived) arrive()
        if (next == null) return
        // Spoken twice: well ahead (time to change lanes), then right before
        val pace = max(speed, MIN_SPEED_MS)
        val spoken = SpokenManeuver(next.kind, route.lat(next.beginIndex), route.lon(next.beginIndex))
        if (!spoken.same(spokenSoon) && toNext < max(SOON_MIN_M, pace * SOON_S) && toNext > pace * NOW_S * 2) {
            spokenSoon = spoken
            appContext?.let {
                // Time to change lanes: which ones, when only some lead the way. A recording of the hint missing (none
                // yet), the whole line goes to the phone's voice: never two voices in one sentence
                val hint = Lanes.hint(next.lanes)
                val ahead = NavVoice.aheadPhrase(it, toNext, next.spokenSoon)
                val text = hint?.let { h -> NavVoice.withLanes(it, ahead, h) } ?: ahead
                val clips = VoiceClips.ahead(toNext, next)?.let { c -> if (hint != null) c + hint.clip else c }
                say(text, alert = next.kind == ManeuverKind.ARRIVE, clips = clips)
            }
        }
        if (!spoken.same(spokenNow) && toNext < max(NOW_MIN_M, pace * NOW_S)) {
            spokenNow = spoken
            spokenSoon = spoken
            say(next.spokenNow, alert = next.kind == ManeuverKind.ARRIVE, clips = listOf(VoiceClips.maneuver(next, soon = false)))
        }
    }

    /**
     * Where the map draws the car while it follows the route: on the line, heading along it, when the GPS puts it
     * within [SNAP_M] and going its way (a fix wanders a few metres to either side of the road). Null otherwise: off
     * the route, or no route. Looks from where the guidance last placed the car, so a later part of the route passing
     * close by is not taken. Main thread.
     */
    fun snapToRoute(fix: MapFix): MapFix? {
        val route = _state.value?.route ?: return null
        val speed = max(fix.speedMs?.toDouble() ?: 0.0, 0.0)
        val heading = fix.bearing.takeIf { speed > HEADING_MIN_MS }
        val progress = RouteProgress.locate(route, fix.latitude, fix.longitude, lastIndex, RouteProgress.aheadAllowance(speed, 2.0), heading, lastAlong)
        if (progress.offRouteM > SNAP_M) return null
        val (lat, lon, bearing) = progress.pointOn(route)
        // Standing, the arrow keeps the way it pointed; moving, the road's way is steadier than the GPS's
        return fix.copy(latitude = lat, longitude = lon, bearing = if (speed > HEADING_MIN_MS) bearing else fix.bearing)
    }

    /** A maneuver announced: what it is and where, the same in any route that passes there. */
    internal data class SpokenManeuver(val kind: ManeuverKind, val latitude: Double, val longitude: Double) {
        fun same(other: SpokenManeuver?) =
            other != null && other.kind == kind && distanceM(latitude, longitude, other.latitude, other.longitude) < SAME_MANEUVER_M
    }

    private fun stopReached(places: List<Destination>) {
        EventLog.log("Navigation: stop reached")
        standingNearSince = 0L
        appContext?.let { say(AppLocales.voiceContext(it).resources.getString(R.string.nav_spoken_stop_reached, places[1].name), alert = true, clips = listOf("stop_reached")) }
        // By the place, not its index: the trip may have been changed meanwhile
        Trip.remove(places[0])
    }

    /** Arrived: the card says so a moment, then the trip is over (also when no more positions come). */
    private fun arrive() {
        if (arrivalJob != null) return
        EventLog.log("Navigation: arrived")
        // How far off Valhalla's times were, to learn from later trips
        pace.summary()?.let { EventLog.log("Navigation: pace, $it") }
        _state.value = _state.value?.copy(arrived = true)
        arrivalJob = scope.launch {
            delay(ARRIVED_KEEP_MS)
            arrivalJob = null
            Trip.clear()
        }
    }

    /** Says [text] as the voice setting allows: everything, only the arrivals ([alert]), or nothing; never with no screen. */
    private fun say(text: String, alert: Boolean, queue: Boolean = false, clips: List<String>? = null) {
        val context = appContext ?: return
        if (screens == 0) return
        when (LauncherSettings.get(context).guidanceVoice.value) {
            GuidanceVoice.FULL -> voice?.say(text, queue, clips)
            GuidanceVoice.ALERTS -> if (alert) voice?.say(text, queue, clips)
            GuidanceVoice.MUTE -> Unit
        }
    }

    private fun Double.format1() = "%.1f".format(this)

    private const val OFF_ROUTE_M = 45.0
    private const val OFF_ROUTE_FIXES = 3

    /**
     * The route going the other way this close to the car, and the nearest part going its way farther by the margin:
     * the car turned round on it (the heading is known only when moving well).
     */
    private const val WRONG_WAY_M = 15.0
    private const val WRONG_WAY_MARGIN_M = 10.0
    private const val REROUTE_EVERY_MS = 10_000L

    /** How long the other routes are offered when a trip starts. */
    private const val ROUTE_OFFER_MS = 30_000L

    /** How often the traffic is looked at again on the way (Google only: Valhalla has no traffic). */
    private const val TRAFFIC_CHECK_MS = 5 * 60_000L

    /** How long the lanes are waited for after a route is taken: later, the first turns are behind already. */
    private const val LANES_WAIT_MS = 8_000L

    /** The bridges are looked at this far ahead, again once the car has gone [BRIDGES_STEP_M] on. */
    private const val BRIDGES_AHEAD_M = 3_000.0
    private const val BRIDGES_STEP_M = 1_000.0

    /** The road tiles asked along the route this often (a tile is some 2 km across, its neighbours come near an edge). */
    private const val BRIDGES_TILE_STEP_M = 500.0

    /** How long the yes or no to a faster route is listened for. */
    private const val ASK_LISTEN_MS = 6_000L

    /** A new route keeps to the same roads when every [SAME_ROAD_EVERY]th point is this close to the old one. */
    private const val SAME_ROAD_M = 40.0
    private const val SAME_ROAD_EVERY = 20
    private const val MAX_REROUTE_GAP_MS = 80_000L

    /** Back on a route this long: the next time it is left, a new route comes quickly again. */
    private const val BACK_ON_ROUTE_MS = 30_000L
    private const val RETRY_MS = 10_000L
    private const val MAX_RETRY_MS = 120_000L
    private const val TRIP_SETTLE_MS = 1_000L
    private const val FRESH_FIX_MS = 10_000L
    private const val GONE_GRACE_MS = 8_000L
    private const val ARRIVED_M = 30.0
    /** The "arrived" card a moment, then the trip is over: longer, it looked like the navigation would not stop. */
    private const val ARRIVED_KEEP_MS = 5_000L

    /** Standing this close to the next place for [STOOD_NEAR_MS]: reached. */
    private const val NEAR_PLACE_M = 80.0
    private const val STOOD_NEAR_MS = 15_000L
    private const val STANDING_MS = 1.5
    private const val HEADING_MIN_MS = 4.0
    private const val MIN_SPEED_MS = 8.0
    private const val SOON_S = 20.0
    private const val SOON_MIN_M = 250.0
    private const val NOW_S = 5.0
    private const val NOW_MIN_M = 40.0

    /** Two routes' maneuvers this close, of the same kind, are the same turn. */
    private const val SAME_MANEUVER_M = 30.0

    /**
     * The GPS this close to the route: the car is on it, drawn on the line. A car GPS is a few metres off (an Audi on a
     * test drive: 95% of its fixes within 5 m of the road); much more, and a car that took another road, or crosses a
     * car park beside it, would still be drawn on the route.
     */
    private const val SNAP_M = 10.0
}

/**
 * Where the car is along a route: the point it has passed, how far along, and how far off the line. [againstM]: how
 * far the nearest part of the route going the other way from the car is (with a bearing given), else infinite.
 */
internal class RouteProgress(
    val index: Int,
    val alongM: Double,
    val offRouteM: Double,
    val cumulative: DoubleArray,
    val againstM: Double = Double.MAX_VALUE,
) {
    /** The point on the route's line where the car is, and the line's direction there (latitude, longitude, bearing). */
    fun pointOn(route: NavRoute): Triple<Double, Double, Float> {
        val i = index.coerceIn(0, route.size - 2)
        val length = cumulative[i + 1] - cumulative[i]
        val t = if (length <= 0) 0.0 else ((alongM - cumulative[i]) / length).coerceIn(0.0, 1.0)
        val lat = route.lat(i) + (route.lat(i + 1) - route.lat(i)) * t
        val lon = route.lon(i) + (route.lon(i + 1) - route.lon(i)) * t
        return Triple(lat, lon, bearingDeg(route.lat(i), route.lon(i), route.lat(i + 1), route.lon(i + 1)))
    }

    companion object {
        /**
         * Looks a little behind [fromIndex] and ahead of it, at most [maxAheadM] past [fromAlongM] (where the car
         * was last seen along the route): the car moves on along the route, not backwards, and not farther than it
         * can have driven. With the car's [bearing], a part of the route going the other way (the way back on the
         * other carriageway) is not taken.
         */
        fun locate(
            route: NavRoute,
            latitude: Double,
            longitude: Double,
            fromIndex: Int,
            maxAheadM: Double = Double.MAX_VALUE,
            bearing: Float? = null,
            fromAlongM: Double? = null,
        ): RouteProgress {
            val cumulative = cumulative(route)
            val cosLat = cos(Math.toRadians(latitude))
            var best = Double.MAX_VALUE
            var bestIndex = fromIndex
            var bestAlong = cumulative.getOrElse(fromIndex) { 0.0 }
            var against = Double.MAX_VALUE
            val startI = (fromIndex - 2).coerceAtLeast(0)
            // From the car, not from the start of its segment: along a straight road a segment is long, and counted
            // from its start the car drove out of reach of the next one ("off the route" on a straight road)
            val limit = (fromAlongM ?: cumulative.getOrElse(fromIndex) { 0.0 }) + maxAheadM
            for (i in startI until route.size - 1) {
                if (cumulative[i] > limit) break
                val ax = Math.toRadians(route.lon(i) - longitude) * cosLat * R
                val ay = Math.toRadians(route.lat(i) - latitude) * R
                val dx = Math.toRadians(route.lon(i + 1) - route.lon(i)) * cosLat * R
                val dy = Math.toRadians(route.lat(i + 1) - route.lat(i)) * R
                val len2 = dx * dx + dy * dy
                val t = if (len2 == 0.0) 0.0 else ((-ax) * dx + (-ay) * dy).div(len2).coerceIn(0.0, 1.0)
                val px = ax + t * dx
                val py = ay + t * dy
                val d = sqrt(px * px + py * py)
                if (bearing != null && len2 > MIN_HEADING_LEN_M * MIN_HEADING_LEN_M) {
                    val segment = bearingDeg(route.lat(i), route.lon(i), route.lat(i + 1), route.lon(i + 1))
                    if (abs(turnDeg(bearing, segment)) > OPPOSITE_DEG) {
                        against = min(against, d)
                        continue
                    }
                }
                if (d < best) {
                    best = d
                    bestIndex = i
                    bestAlong = cumulative[i] + t * sqrt(len2)
                }
                // Far ahead along the route already: the car is not there yet
                if (cumulative[i] - cumulative[startI] > LOOK_AHEAD_M && best < 30) break
            }
            return RouteProgress(bestIndex, bestAlong, best, cumulative, against)
        }

        /** How far along the route the car can have gone in [seconds] at [speedMs] (generous: fixes are late, speeds wrong). */
        fun aheadAllowance(speedMs: Double, seconds: Double): Double = max(speedMs, MIN_ALLOWANCE_MS) * seconds * 2 + AHEAD_MARGIN_M

        private fun cumulative(route: NavRoute): DoubleArray = route.cumulative

        private const val R = 6_371_000.0
        private const val LOOK_AHEAD_M = 2_000.0
        private const val MIN_ALLOWANCE_MS = 15.0
        private const val AHEAD_MARGIN_M = 150.0

        /** Further from the car's way than this, a part of the route goes the other way. */
        private const val OPPOSITE_DEG = 120.0

        /** Shorter segments have no direction to speak of. */
        private const val MIN_HEADING_LEN_M = 10.0
    }
}

/**
 * The instructions, spoken as a navigation app speaks them (usage navigation guidance), in the voice language.
 * Safe from any thread: the engine reports ready on its own thread.
 */
internal class NavVoice(private val context: Context) {
    private val lock = Any()
    private var ready = false
    private var closed = false
    private val pending = ArrayList<String>()
    private val tts: TextToSpeech = TextToSpeech(context, { status ->
        if (status != TextToSpeech.SUCCESS) {
            EventLog.log("Navigation: no text-to-speech ($status)")
            return@TextToSpeech
        }
        synchronized(lock) {
            if (closed) return@TextToSpeech
            ready = true
            configure()
            pending.forEach { speakNow(it, queue = true) }
            pending.clear()
        }
    }, Speech.engine(context))

    private fun configure() {
        Speech.languageOf(tts, AppLocales.voice(context), "Navigation")
        tts.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build(),
        )
    }

    private val recorded = ClipPlayer(context, AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
    private val toCar = TtsToPcm(tts, context.cacheDir)

    /** Says [text], over what was being said unless [queue]: in the recorded voice when [clips] are all recorded. */
    fun say(text: String, queue: Boolean = false, clips: List<String>? = null) {
        synchronized(lock) {
            if (closed) return
            if (clips != null && recorded.play(clips, queued = queue)) {
                EventLog.log("Navigation: speaking (recorded)")
                if (ready && !queue) tts.stop()
                return
            }
            if (!queue) recorded.stop()
            if (ready) return speakNow(text, queue)
            if (!queue) pending.clear()
            pending.add(text)
        }
    }

    private fun speakNow(text: String, queue: Boolean) {
        EventLog.log("Navigation: speaking")
        // Into the car's stream while the audio is copied: played on the phone, the copy would not hear it
        if (!queue) tts.stop()
        val usage = AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE
        if (CarVoice.play(usage, queue, done = null) { toCar.pcm(text) }) return
        tts.speak(text, if (queue) TextToSpeech.QUEUE_ADD else TextToSpeech.QUEUE_FLUSH, null, "nav")
    }

    fun silence() {
        synchronized(lock) {
            pending.clear()
            recorded.stop()
            if (ready && !closed) tts.stop()
        }
    }

    fun shutdown() {
        synchronized(lock) {
            closed = true
            pending.clear()
            recorded.stop()
        }
        tts.shutdown()
    }

    companion object {
        /**
         * "In 300 metres, [maneuver]" in the voice language (which may not be the app's), the distance rounded as a
         * driver hears it: 50 m steps near, 100 m farther, tenths of a km beyond.
         */
        fun aheadPhrase(context: Context, metres: Double, maneuver: String): String {
            val locale = AppLocales.voice(context)
            val res = AppLocales.voiceContext(context).resources
            if (metres >= 950) {
                val tenths = Math.round(metres / 100)
                return if (tenths % 10 == 0L) {
                    val km = (tenths / 10).toInt()
                    res.getQuantityString(R.plurals.nav_spoken_in_km, km, km, maneuver)
                } else {
                    res.getString(R.string.nav_spoken_in_km_decimal, "%.1f".format(locale, tenths / 10.0), maneuver)
                }
            }
            val step = if (metres < 300) 50 else 100
            val m = (Math.round(metres / step) * step).coerceAtLeast(step.toLong()).toInt()
            return res.getString(R.string.nav_spoken_in_metres, m, maneuver)
        }

        /** [phrase] and which lanes to keep to ("…, keep to the two left lanes"), in the voice language. */
        fun withLanes(context: Context, phrase: String, hint: LaneHint): String {
            val res = AppLocales.voiceContext(context).resources
            val lanes = res.getQuantityString(
                when (hint.side) {
                    LaneHint.Side.LEFT -> R.plurals.nav_spoken_lanes_left
                    LaneHint.Side.RIGHT -> R.plurals.nav_spoken_lanes_right
                    LaneHint.Side.MIDDLE -> R.plurals.nav_spoken_lanes_middle
                },
                hint.count, hint.count,
            )
            return res.getString(R.string.nav_spoken_with_lanes, phrase, lanes)
        }
    }
}
