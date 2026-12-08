package com.simoneluconi.betterauto.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.car.VehicleData
import com.simoneluconi.betterauto.map.MapLocation
import com.simoneluconi.betterauto.map.MapSource
import com.simoneluconi.betterauto.notifications.CarNotification
import com.simoneluconi.betterauto.notifications.CarNotifications
import com.simoneluconi.betterauto.phone.PhoneBook
import com.simoneluconi.betterauto.settings.AppLocales
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.settings.NameOrder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * "I'm driving, I'll call you when I get there 🚗" (Settings > Notifications, off by default): a contact's message that
 * comes while the car moves, not answered by voice within a minute, gets the text set on the phone through the chat's
 * own reply action. The rules are [AutoReplyRules]; every auto-reply, and why one was not sent, goes to the log (the
 * app only, never who or what). Main thread.
 */
object AutoReply {
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    /** For the whole run of the app: a car reconnecting within the hour doesn't answer the same chat again. */
    private val limiter = AutoReplyRules.Limiter()
    /** Chats waiting for their minute, by conversation. */
    private val pending = HashMap<String, Runnable>()
    /** The phone's contacts, normalized, loaded once a session when first needed. */
    private var contacts: Set<String>? = null

    fun arrived(context: Context, n: CarNotification) {
        val settings = LauncherSettings.get(context)
        if (!settings.autoReply.value) return
        // Only the chat apps read aloud, never a chat the driver muted or an app they hid
        if (n.packageName !in settings.readAloudApps.value || CarNotifications.visible(listOf(n), settings).isEmpty()) return
        val key = n.conversationKey
        // Already waiting: the minute of the first message counts
        if (key in pending || !limiter.allowed(key, System.currentTimeMillis())) return
        val speed = speedKmh()
        scope.launch {
            val names = contacts ?: loadContacts(context).also { contacts = it }
            AutoReplyRules.refusal(n, speed, names)?.let { why ->
                // Groups and the driver's own replies come all the time: not worth a line each
                if (why != "a group" && why != "the driver's own message") EventLog.log("Messages: no auto-reply ($why)")
                return@launch
            }
            if (key in pending) return@launch
            schedule(context.applicationContext, key, AutoReplyRules.WAIT_MS)
        }
    }

    /** The driver said "no" to the reply question: this chat is not answered for them either. */
    fun declined(conversationKey: String) {
        pending.remove(conversationKey)?.let {
            main.removeCallbacks(it)
            EventLog.log("Messages: auto-reply dropped, the driver declined to reply")
        }
    }

    fun stop() {
        pending.values.forEach(main::removeCallbacks)
        pending.clear()
        contacts = null
    }

    private fun schedule(context: Context, key: String, delayMs: Long, tries: Int = 0) {
        val run = Runnable { fire(context, key, tries) }
        pending[key] = run
        main.postDelayed(run, delayMs)
    }

    private fun fire(context: Context, key: String, tries: Int) {
        pending.remove(key)
        val settings = LauncherSettings.get(context)
        val now = System.currentTimeMillis()
        if (!settings.autoReply.value || !limiter.allowed(key, now)) return
        val n = CarNotifications.all.value.firstOrNull { it.conversationKey == key }
        when {
            // Read or answered on the phone (by someone aboard), or dismissed
            n == null -> EventLog.log("Messages: no auto-reply, the chat is gone")
            n.last?.fromMe != false -> EventLog.log("Messages: no auto-reply, the chat was answered")
            // The driver is being asked for the reply right now: a little longer
            (MessageReader.busy || VoiceAssistant.asking) && tries < MAX_TRIES -> schedule(context, key, RETRY_MS, tries + 1)
            else -> {
                val text = settings.autoReplyText.value.ifBlank { AppLocales.voiceContext(context).getString(R.string.auto_reply_default) }
                val ok = MessageReader.send(context, n, text)
                if (ok) limiter.sent(key, now)
                EventLog.log("Messages: auto-reply to a chat of ${n.packageName} ${if (ok) "sent" else "refused by the app"}")
            }
        }
    }

    /** The car's own speed, else a fresh GPS fix's; null when neither is known (no auto-reply then). */
    private fun speedKmh(): Double? {
        VehicleData.snapshot.value.speed?.takeIf { System.currentTimeMillis() - it.at < SPEED_FRESH_MS }?.let { return it.value.kmh }
        val fix = MapLocation.fix.value ?: return null
        if (fix.source == MapSource.ESTIMATED || SystemClock.elapsedRealtime() - fix.at > SPEED_FRESH_MS) return null
        return fix.speedMs?.let { it * 3.6 }
    }

    private suspend fun loadContacts(context: Context): Set<String> {
        if (!PhoneBook.canRead(context)) return emptySet()
        return runCatching { PhoneBook.contacts(context, NameOrder.FIRST_LAST) }.getOrDefault(emptyList())
            .map { CommandParser.normalize(it.name) }.filter { it.isNotEmpty() }.toSet()
    }

    private const val SPEED_FRESH_MS = 3_000L
    private const val RETRY_MS = 15_000L
    private const val MAX_TRIES = 4
}
