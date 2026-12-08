package com.simoneluconi.betterauto.history

import android.content.Context
import android.content.res.Resources
import android.location.Address
import android.location.Geocoder
import android.os.SystemClock
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.assist.AssistStore
import com.simoneluconi.betterauto.assist.BriefText
import com.simoneluconi.betterauto.map.nav.Destinations
import com.simoneluconi.betterauto.map.nav.Trip
import com.simoneluconi.betterauto.settings.AppLocales
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.smarthome.SmartHome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/**
 * The visits as words: the places' names ([PlaceNames] over what the phone knows), the spoken day for "روحت فين
 * امبارح؟", and the geocoder's area names, looked up only while the driver looks at a day in the phone app.
 */
object VisitPlaces {
    /** The places the phone has names for: recent destinations, the trip now, the trips set before. */
    fun known(context: Context): List<KnownPlace> {
        Destinations.init(context)
        Trip.init(context)
        return (Destinations.recents.value + Trip.places.value).map { KnownPlace(it.name, it.latitude, it.longitude) } +
            AssistStore.tripStarts(context).map { KnownPlace(it.name, it.latitude, it.longitude) }
    }

    /** The smart home's home, else where the car spends the nights. */
    fun home(visits: List<Visit>): Pair<Double, Double>? =
        SmartHome.linked.value.firstNotNullOfOrNull { it.catalog.value?.home }?.let { it.latitude to it.longitude }
            ?: VisitDays.homeGuess(visits, ZoneId.systemDefault(), System.currentTimeMillis())

    fun label(res: Resources, label: PlaceLabel): String = when (label) {
        PlaceLabel.Home -> res.getString(R.string.history_home)
        PlaceLabel.Work -> res.getString(R.string.history_work)
        is PlaceLabel.Named -> label.name
        is PlaceLabel.Area -> label.name
        is PlaceLabel.Near -> res.getString(R.string.history_near, label.road)
        PlaceLabel.Somewhere -> res.getString(R.string.history_somewhere)
    }

    /** The answer to "روحت فين امبارح؟", "كنت فين يوم الخميس": a few places said, in the voice language. */
    fun answer(context: Context, daysAgo: Int?, weekday: DayOfWeek?): String {
        VisitStore.init(context)
        val res = AppLocales.voiceContext(context).resources
        val locale = AppLocales.voice(context)
        if (LauncherSettings.get(context).historyKeep.value == HistoryKeep.OFF) return res.getString(R.string.history_voice_off)
        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        val date = VisitDays.date(LocalDate.now(zone), daysAgo, weekday)
        val visits = VisitStore.visits.value
        val stays = VisitDays.day(visits, date, zone, now)
        val day = dayWord(res, date, LocalDate.now(zone), locale)
        val home = home(visits)
        val known = known(context)
        val twelve = !AppLocales.is24Hours(context, AppLocales.formats(context))
        val homeWord = res.getString(R.string.history_home)
        val text = VisitSummary.compose(
            day, stays,
            label = { label(res, PlaceNames.pick(it, home, known)) },
            time = { at -> spokenTime(at, zone, locale, twelve) },
            length = { length(res, it, locale) },
            words = words(res, homeWord),
        )
        EventLog.log("History: a day asked, ${stays.size} stays")
        return text ?: res.getString(R.string.history_voice_none, day)
    }

    /** "امبارح", "Today", "يوم الخميس". */
    fun dayWord(res: Resources, date: LocalDate, today: LocalDate, locale: Locale): String = when (today.toEpochDay() - date.toEpochDay()) {
        0L -> res.getString(R.string.history_today)
        1L -> res.getString(R.string.history_yesterday)
        2L -> res.getString(R.string.history_day_before)
        else -> res.getString(R.string.history_on_day, date.dayOfWeek.getDisplayName(TextStyle.FULL, locale))
    }

    /** Rounded to 5 minutes, as people say it: "٩", "9:05 AM". */
    private fun spokenTime(at: Long, zone: ZoneId, locale: Locale, twelveHour: Boolean): String {
        val t = Instant.ofEpochMilli(at + 150_000L).atZone(zone)
        return BriefText.time(t.hour, t.minute / 5 * 5, locale, twelveHour)
    }

    private fun length(res: Resources, minutes: Int, locale: Locale): String = when (minutes) {
        30 -> res.getString(R.string.history_half_hour)
        60 -> res.getString(R.string.history_hour)
        75 -> res.getString(R.string.history_hour_quarter)
        90 -> res.getString(R.string.history_hour_half)
        else -> res.getString(R.string.history_minutes, String.format(locale, "%d", minutes))
    }

    private fun words(res: Resources, homeWord: String) = VisitSummary.Words(
        left = { p, t -> res.getString(R.string.history_left, p, t) },
        stayed = { p -> res.getString(R.string.history_stayed, p) },
        wentUntil = { p, t -> res.getString(R.string.history_went_until, p, t) },
        wentFor = { p, d -> res.getString(R.string.history_went_for, p, d) },
        went = { p -> res.getString(R.string.history_went, p) },
        thenUntil = { p, t -> res.getString(R.string.history_then_until, p, t) },
        thenFor = { p, d -> res.getString(R.string.history_then_for, p, d) },
        then = { p -> res.getString(R.string.history_then, p) },
        back = { p, t -> if (p == homeWord) res.getString(R.string.history_back_home, t) else res.getString(R.string.history_back, p, t) },
        endedAt = { p, t -> res.getString(R.string.history_ended_at, p, t) },
        stillAt = { p, t -> res.getString(R.string.history_still_at, p, t) },
        more = { n -> res.getQuantityString(R.plurals.history_more, n, n) },
        first = { s -> res.getString(R.string.history_first, s) },
        separator = res.getString(R.string.history_separator),
        sentence = { d, s -> res.getString(R.string.history_sentence, d, s) },
    )

    private var lastLookup = 0L

    /**
     * The geocoder's area for the stays the phone has no name for, a few at a time and [LOOKUP_GAP_MS] apart (the
     * phone's geocoder may ask Google): only while a day is open in the phone app. Kept with the visits.
     */
    suspend fun lookUp(context: Context, stays: List<Visit>, home: Pair<Double, Double>?, known: List<KnownPlace>) {
        val wanted = stays.filter { PlaceNames.wantsArea(it, home, known) }.distinctBy { it.latitude to it.longitude }.take(MAX_LOOKUPS)
        if (wanted.isEmpty() || !Geocoder.isPresent()) return
        val locale = AppLocales.voice(context)
        var found = 0
        for (v in wanted) {
            val wait = lastLookup + LOOKUP_GAP_MS - SystemClock.elapsedRealtime()
            if (wait > 0) delay(wait)
            lastLookup = SystemClock.elapsedRealtime()
            val area = withContext(Dispatchers.IO) { reverse(context, locale, v.latitude, v.longitude) } ?: continue
            VisitStore.setArea(v.latitude, v.longitude, area)
            found++
        }
        // Counts only: never the place
        EventLog.log("History: $found of ${wanted.size} place names looked up")
    }

    @Suppress("DEPRECATION") // the blocking call, on an IO thread: the listener version needs API 33
    private fun reverse(context: Context, locale: Locale, lat: Double, lon: Double): String? = runCatching {
        Geocoder(context, locale).getFromLocation(lat, lon, 1)?.firstOrNull()?.let(::areaOf)
    }.getOrNull()

    /** "26th of July St, Zamalek": the street and the district, what a driver calls a place. */
    internal fun areaOf(a: Address): String? =
        listOfNotNull(a.thoroughfare, a.subLocality ?: a.locality).filter { it.isNotBlank() }.distinct().joinToString(", ").ifBlank { null }

    private const val LOOKUP_GAP_MS = 1_500L
    private const val MAX_LOOKUPS = 6
}
