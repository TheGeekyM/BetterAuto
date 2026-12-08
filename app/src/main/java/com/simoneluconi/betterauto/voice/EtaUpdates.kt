package com.simoneluconi.betterauto.voice

import android.content.Context
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.assist.AssistVoice
import com.simoneluconi.betterauto.map.distanceM
import com.simoneluconi.betterauto.map.nav.Destination
import com.simoneluconi.betterauto.map.nav.Navigation
import com.simoneluconi.betterauto.map.nav.Trip
import com.simoneluconi.betterauto.notifications.CarNotification
import com.simoneluconi.betterauto.settings.AppLocales
import com.simoneluconi.betterauto.settings.LauncherSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * When to send the person the ETA went to one more short message (pure, so it is tested): the arrival time moved by
 * [SHIFT_MS] or more from the one last told, and stayed moved for [HOLD_MS] (a reroute or one traffic check is not
 * worth a message); or the car is [ALMOST_S] from the destination, unless the first message was already about that
 * close. [MAX_UPDATES] in all, per trip. [toldArrivalAt]: the arrival time sent (epoch ms); [toldRemainingS] how far
 * off it was then; [sentBefore] the updates already sent on this trip (the ETA sent again, to someone else too).
 */
internal class EtaFollowUp(toldArrivalAt: Long, toldRemainingS: Double, sentBefore: Int = 0) {
    enum class Update { CHANGED, ALMOST }

    private var told = toldArrivalAt
    private var shiftedSince: Long? = null
    private var almostTold = toldRemainingS <= ALMOST_S * 2

    var sent = sentBefore
        private set

    /** Nothing more will be sent. */
    val done: Boolean get() = sent >= MAX_UPDATES || almostTold && closeNow

    private var closeNow = false

    /** The update to send at [now] with [remainingS] left, or null; counted as sent. */
    fun next(now: Long, remainingS: Double): Update? {
        if (sent >= MAX_UPDATES) return null
        val arrival = now + (remainingS * 1000).toLong()
        if (remainingS <= ALMOST_S) {
            closeNow = true
            shiftedSince = null
            if (almostTold) return null
            almostTold = true
            told = arrival
            sent++
            return Update.ALMOST
        }
        // The clock time of the arrival, not the time left (which always shrinks)
        if (abs(arrival - told) < SHIFT_MS) {
            shiftedSince = null
            return null
        }
        val since = shiftedSince ?: now.also { shiftedSince = it }
        if (now - since < HOLD_MS) return null
        shiftedSince = null
        told = arrival
        sent++
        return Update.CHANGED
    }

    companion object {
        const val SHIFT_MS = 5 * 60_000L
        const val HOLD_MS = 60_000L
        const val ALMOST_S = 3 * 60.0
        const val MAX_UPDATES = 2
    }
}

/**
 * "Keep them updated": after "ابعت لماما إني جاي" sent the arrival time, the same chat (or SMS) gets up to two short
 * updates on that trip, as [EtaFollowUp] decides (setting Notifications > ETA updates, on by default). Ends with the
 * trip, its destination changed, the arrival, the setting turned off or the car session ([stop]). The ETA sent again
 * (or to someone else) on the same trip follows only the last person, and the two updates are for the whole trip.
 * Main thread; never logs a name or a text.
 */
object EtaUpdates {
    /** Where the first message went: a chat's own reply action, or an SMS number. */
    sealed interface To {
        class Chat(val chat: CarNotification) : To
        class Sms(val number: String) : To
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null

    /** The trip followed last and the updates sent on it: the cap holds across a second "send my ETA". */
    private var followed: Destination? = null
    private var sentOnTrip = 0

    /**
     * Follows the trip after a first message to [to] ([name] as said back to the driver), sent with [remainingS] left;
     * [message] writes the text for a time left, as the first one was.
     */
    fun follow(context: Context, to: To, name: String, remainingS: Double, message: (Double) -> String) {
        val app = context.applicationContext
        stop()
        val settings = LauncherSettings.get(app)
        if (!settings.etaUpdates.value) return
        val destination = Trip.places.value.lastOrNull() ?: return
        val before = followed?.takeIf { near(it, destination) }?.let { sentOnTrip } ?: 0
        followed = destination
        sentOnTrip = before
        val rule = EtaFollowUp(System.currentTimeMillis() + (remainingS * 1000).toLong(), remainingS, before)
        EventLog.log("Messages: ETA updates on for this trip")
        job = scope.launch {
            while (!rule.done) {
                delay(CHECK_MS)
                if (!settings.etaUpdates.value || !sameTrip(destination)) break
                val nav = Navigation.state.value ?: continue
                if (nav.arrived) break
                if (nav.rerouting) continue
                val update = rule.next(System.currentTimeMillis(), nav.remainingS) ?: continue
                sentOnTrip = rule.sent
                val text = message(nav.remainingS)
                val ok = when (to) {
                    is To.Chat -> MessageReader.send(app, ChatActions.fresh(to.chat), text)
                    is To.Sms -> ChatActions.sms(app, to.number, text) == ChatActions.Sms.SENT
                }
                EventLog.log("Messages: ETA update (${update.name.lowercase()}) ${if (ok) "sent" else "not sent"}")
                if (ok) {
                    val words = AppLocales.voiceContext(app).getString(R.string.voice_eta_update_sent, name, text)
                    AssistVoice.say(app, words, show = true)
                }
            }
            EventLog.log("Messages: ETA updates over")
            // The trip is over: the next one, even to the same place, starts its own count
            if (!sameTrip(destination) || Navigation.state.value?.arrived == true) followed = null
            job = null
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    /** The trip still ends where it did when the ETA was sent. */
    private fun sameTrip(destination: Destination): Boolean = Trip.places.value.lastOrNull()?.let { near(it, destination) } == true

    private fun near(a: Destination, b: Destination) = distanceM(a.latitude, a.longitude, b.latitude, b.longitude) < SAME_PLACE_M

    private const val CHECK_MS = 20_000L
    private const val SAME_PLACE_M = 50.0
}
