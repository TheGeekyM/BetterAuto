package com.simoneluconi.betterauto.assist

import android.content.Context
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.map.MapLocation
import com.simoneluconi.betterauto.map.nav.Destination
import com.simoneluconi.betterauto.map.nav.PlaceSearch
import com.simoneluconi.betterauto.prayer.Prayer
import com.simoneluconi.betterauto.prayer.PrayerPlace
import com.simoneluconi.betterauto.prayer.prayerDay
import com.simoneluconi.betterauto.settings.AppLocales
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.voice.CommandParser
import com.simoneluconi.betterauto.voice.VoiceAssistant
import com.simoneluconi.betterauto.voice.cloud.Persona
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.ZonedDateTime
import kotlin.coroutines.resume

/**
 * The drowsy-driver check: in the risk window ([DrowsyWindow]: the night, or a long stretch of driving), every 20
 * minutes or so ([DrowsySchedule]) at speed, a friendly question that wants a spoken answer ("انت صاحي؟ قولي اسم
 * أكلة بتحبها"). Any answer is enough ([DrowsyAnswer]): a warm word back. None: a louder chime and a second try; still
 * none: a rest suggested, the nearest rest stop, café or station ahead offered as a stop, and the next check sooner.
 * Never over a call, a navigation prompt, a voice turn or a message read: it waits. Never within 5 minutes of the
 * rest reminder ([DrowsyPairing]). Only the outcome goes to the log, never what was said. Main thread.
 */
internal object DrowsyCheck {
    private const val TICK_MS = 15_000L
    private const val LISTEN_MS = 8_000L
    private const val YES_NO_MS = 6_000L
    /** A question said and answered in this much at most, or it is given up (nothing may stall the loop). */
    private const val ASK_TIMEOUT_MS = 45_000L
    private const val CHIME_GAP_MS = 1_200L
    private const val MAX_KM = 25.0

    /** When the check last spoke, and when the rest reminder did (wall clock): they keep apart. */
    @Volatile var spokeAt = 0L
        private set
    @Volatile var restSaidAt = 0L

    /** The day's sunrise and sunset (minutes of the day), worked out once a day and place. */
    private var sun: Triple<LocalDate, PrayerPlace, Pair<Int?, Int?>>? = null

    /**
     * For a car session: [speedKmh] and [moving] are the assistant's own (the car's, else the GPS's). The stretch of
     * driving is kept here (the rest reminder's is kept only while that setting is on).
     */
    suspend fun watch(context: Context, speedKmh: (Long) -> Double?, moving: (Long) -> Boolean) {
        val settings = LauncherSettings.get(context)
        val schedule = DrowsySchedule()
        val stretch = AssistStore.restTimer(context)
        while (true) {
            delay(TICK_MS)
            val now = System.currentTimeMillis()
            stretch.update(now, moving(now))
            if (!settings.assistDrowsy.value || !settings.voiceEnabled.value) {
                schedule.update(now, risky = false, speedKmh = null)
                continue
            }
            val driving = if (stretch.stretchStart > 0L) now - stretch.stretchStart else 0L
            val t = ZonedDateTime.now()
            val (sunrise, sunset) = sunTimes(context, t.toLocalDate())
            val risky = DrowsyWindow.risky(t.hour * 60 + t.minute, sunrise, sunset, driving)
            if (!schedule.update(now, risky, speedKmh(now))) continue
            // Due: wait for a quiet moment (the next tick), and for the rest reminder to be a while ago
            if (!AssistVoice.free(context) || DrowsyPairing.tooSoon(now, restSaidAt)) continue
            val outcome = check(context)
            schedule.done(System.currentTimeMillis(), outcome)
            EventLog.log("Assist: drowsy check ${outcome.name.lowercase()}, ${driving / 60_000} min into the drive, next in ${(schedule.nextAt - System.currentTimeMillis()) / 60_000} min")
        }
    }

    /** True when the check spoke within the last few minutes: the rest reminder keeps quiet. */
    fun spokeRecently(now: Long): Boolean = DrowsyPairing.tooSoon(now, spokeAt)

    private suspend fun check(context: Context): DrowsyOutcome {
        val res = AppLocales.voiceContext(context).resources
        val locale = AppLocales.voice(context)
        val settings = LauncherSettings.get(context)
        val who = Persona.callName(settings.driverName.value, settings.nicknames.value)
        val address = who?.let { if (locale.language == "ar") " يا $it" else ", $it" }.orEmpty()
        val hint = res.getString(R.string.assist_drowsy_hint)
        val question = String.format(locale, res.getStringArray(R.array.assist_drowsy_questions).random(), address)
        when (ask(context, question, hint)) {
            Heard.Skipped -> return DrowsyOutcome.SKIPPED
            is Heard.Awake -> return awake(context, DrowsyOutcome.AWAKE)
            Heard.Nothing -> Unit
        }
        AssistVoice.chime(loud = true)
        delay(CHIME_GAP_MS)
        val again = if (who != null) res.getString(R.string.assist_drowsy_again_named, who) else res.getString(R.string.assist_drowsy_again)
        when (ask(context, again, hint)) {
            Heard.Skipped -> return DrowsyOutcome.SKIPPED
            is Heard.Awake -> return awake(context, DrowsyOutcome.AWAKE_SECOND)
            Heard.Nothing -> Unit
        }
        suggestRest(context)
        return DrowsyOutcome.NO_ANSWER
    }

    private fun awake(context: Context, outcome: DrowsyOutcome): DrowsyOutcome {
        val res = AppLocales.voiceContext(context).resources
        spokeAt = System.currentTimeMillis()
        AssistVoice.say(context, res.getStringArray(R.array.assist_drowsy_ok).random(), show = true)
        return outcome
    }

    private sealed interface Heard {
        data object Awake : Heard
        data object Nothing : Heard
        data object Skipped : Heard
    }

    /** Says [text] under the green ring, then listens [LISTEN_MS] for any answer. */
    private suspend fun ask(context: Context, text: String, hint: String): Heard = withTimeoutOrNull<Heard>(ASK_TIMEOUT_MS) {
        // A moment for the chime (or anything else of ours) to leave the car's speakers
        withTimeoutOrNull(10_000L) { while (!AssistVoice.free(context)) delay(300) } ?: return@withTimeoutOrNull Heard.Skipped
        spokeAt = System.currentTimeMillis()
        suspendCancellableCoroutine<Heard> { cont ->
            fun done(h: Heard) {
                if (cont.isActive) cont.resume(h)
            }
            val said = AssistVoice.say(context, text, show = true, cut = { done(Heard.Skipped) }) {
                // Not the full check: the end of our own line may still be in the car's queue
                if (!AssistVoice.talkFree()) return@say done(Heard.Skipped)
                VoiceAssistant.ask(context, VoiceAssistant.Question(hint, LISTEN_MS, yesNo = false) { words ->
                    val answer = VoiceAssistant.lastAnswer
                    done(when {
                        answer.interrupted -> Heard.Skipped
                        DrowsyAnswer.awake(words, answer.speechMs) -> Heard.Awake
                        else -> Heard.Nothing
                    })
                })
            }
            if (!said) done(Heard.Skipped)
        }
    } ?: Heard.Skipped

    /** No answer twice: a rest, with the nearest place for one ahead offered as a stop when there is one. */
    private suspend fun suggestRest(context: Context) {
        val res = AppLocales.voiceContext(context).resources
        val stop = nearestRest(context)
        withTimeoutOrNull(10_000L) { while (!AssistVoice.free(context)) delay(300) }
        spokeAt = System.currentTimeMillis()
        if (stop == null) {
            AssistVoice.say(context, res.getString(R.string.assist_drowsy_rest), show = true)
            return
        }
        val (place, km, kind) = stop
        val text = res.getString(R.string.assist_drowsy_rest_place, res.getString(kind), FuelStop.spokenDistance(context, km, FuelStop.imperial(context)))
        AssistVoice.say(context, text, show = true) {
            if (!AssistVoice.talkFree()) return@say
            VoiceAssistant.ask(context, VoiceAssistant.Question(res.getString(R.string.assist_drowsy_rest_hint), YES_NO_MS, yesNo = true) { words ->
                val yes = words?.let(CommandParser::yesNo)
                EventLog.log("Assist: rest stop answer ${when (yes) { true -> "yes"; false -> "no"; null -> "none" }}")
                when (yes) {
                    true -> VoiceAssistant.report(context, words.orEmpty(), FuelStop.take(context, place))
                    false -> VoiceAssistant.report(context, words.orEmpty(), res.getString(R.string.assist_fuel_declined))
                    null -> Unit
                }
            })
        }
    }

    /** The nearest rest area, café or station ahead (else around), within [MAX_KM]: the place, km and its kind's name. */
    private suspend fun nearestRest(context: Context): Triple<Destination, Double, Int>? {
        val fix = MapLocation.fix.value ?: return null
        val language = AppLocales.voice(context).language
        val kinds = listOf(
            R.string.assist_drowsy_kind_rest to when (language) { "ar" -> "استراحة"; "it" -> "area di servizio"; else -> "rest area" },
            R.string.assist_drowsy_kind_cafe to when (language) { "ar" -> "كافيه"; "it" -> "bar"; else -> "cafe" },
            R.string.assist_drowsy_kind_fuel to when (language) { "ar" -> "بنزينة"; "it" -> "distributore di benzina"; else -> "gas station" },
        )
        val found = coroutineScope {
            kinds.map { (kind, query) ->
                async { runCatching { PlaceSearch.search(context, query, limit = 6) }.getOrNull().orEmpty().map { kind to it } }
            }.flatMap { it.await() }
        }
        val candidates = found.mapNotNull { (kind, r) ->
            val km = r.distanceM?.div(1000.0) ?: return@mapNotNull null
            val d = r.destination
            Triple(Triple(d, km, kind), km, RestStopPick.ahead(fix.latitude, fix.longitude, fix.bearing, d.latitude, d.longitude))
        }
        return RestStopPick.pick(candidates, MAX_KM).also { if (it == null) EventLog.log("Assist: no rest stop found nearby") }
    }

    private fun sunTimes(context: Context, date: LocalDate): Pair<Int?, Int?> {
        val settings = LauncherSettings.get(context)
        val place = PrayerPlace.of(context, settings)
        sun?.takeIf { it.first == date && it.second == place }?.let { return it.third }
        val day = runCatching { prayerDay(date, place, settings) }.getOrNull()
        val times = (day?.get(Prayer.SUNRISE)?.let { it.hour * 60 + it.minute }) to (day?.get(Prayer.MAGHRIB)?.let { it.hour * 60 + it.minute })
        sun = Triple(date, place, times)
        return times
    }
}
