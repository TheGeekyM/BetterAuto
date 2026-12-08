package com.simoneluconi.betterauto.voice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SmsManager
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.map.nav.SharedLocation
import com.simoneluconi.betterauto.notifications.CarNotification
import com.simoneluconi.betterauto.notifications.CarNotifications
import com.simoneluconi.betterauto.notifications.RecentMessages
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * The chats of this car session, for the commands that use them: where "tell Mom I'm on my way" goes (her chat's own
 * reply action, else an SMS), the location "Ahmed sent", and the messages [AutoReply] may answer. Held while a car
 * screen is up ([start]/[stop] with [MessageReader]), in memory only. Main thread.
 */
object ChatActions {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    private val recent = RecentMessages()

    fun start(context: Context) {
        val app = context.applicationContext
        job?.cancel()
        recent.clear()
        EtaUpdates.stop()
        job = scope.launch {
            CarNotifications.arrived.collect { n ->
                recent.add(n)
                AutoReply.arrived(app, n)
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        recent.clear()
        AutoReply.stop()
        EtaUpdates.stop()
    }

    /** The chats there are now joined to the ones kept: one that was on the phone before the car came is there too. */
    private fun chats(): List<RecentMessages.Chat> {
        CarNotifications.all.value.forEach(recent::add)
        return recent.chats()
    }

    /** A 1:1 chat to send to, and whether its name surely is the one said ([exact]). */
    class ChatTarget(val chat: CarNotification, val exact: Boolean)

    /** The 1:1 chat with a reply action whose name fits [contact] best; with null, the newest one. */
    fun chatFor(contact: String?): ChatTarget? {
        val list = chats().map { it.latest }.filter { !it.isGroup && it.reply != null }
        // Nobody named: the newest chat is a guess, asked about first
        if (contact == null) return list.firstOrNull()?.let { ChatTarget(it, exact = false) }
        val call = CommandParser(list.map { it.title }.distinct()).callCommand(contact, null) ?: return null
        val chat = list.firstOrNull { it.title == call.candidates.first() } ?: return null
        return ChatTarget(chat, call.exact && call.candidates.size == 1)
    }

    /**
     * The newest notification of [chat]'s conversation that can still be answered: a reply action held a while (an
     * ETA update minutes later) may be gone with the notification it came with.
     */
    fun fresh(chat: CarNotification): CarNotification =
        chats().map { it.latest }.firstOrNull { it.conversationKey == chat.conversationKey && it.reply != null } ?: chat

    /** A location found in a message: who sent it (as the chat names them) and what it holds. */
    class Pin(val who: String, val found: SharedLocation.Found)

    /**
     * The newest message holding a location, from [contact] (a sender or a 1:1 chat whose name fits) or from anyone
     * when null. [anyFrom] false: nobody in the chats fits the name.
     */
    fun sharedLocation(contact: String?): Pair<Pin?, Boolean> {
        val all = chats()
        val names = all.flatMap { c -> c.messages.mapNotNull { it.sender } + listOfNotNull(c.latest.title.takeIf { !c.latest.isGroup }) }
            .filter { it.isNotBlank() }.distinct()
        val best = contact?.let { CommandParser(names).matchContacts(CommandParser.normalize(it)).toSet() }
        if (best != null && best.isEmpty()) return null to false
        val hit = recent.latest(contact, { _, name -> best == null || name in best }, SharedLocation::find) ?: return null to true
        val (chat, found) = hit
        val who = found.first.sender?.takeIf { it.isNotBlank() } ?: chat.latest.title
        return Pin(who, found.second) to true
    }

    enum class Sms { SENT, NOT_ALLOWED, FAILED }

    /** [text] by SMS to [number] (the phone's default SIM), when the driver allowed it on the phone. */
    fun sms(context: Context, number: String, text: String): Sms {
        if (context.checkSelfPermission(Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            EventLog.log("Messages: SMS not sent, SEND_SMS not granted")
            return Sms.NOT_ALLOWED
        }
        return runCatching {
            @Suppress("DEPRECATION") // the default subscription's manager; getSystemService's needs API 31
            val manager = if (Build.VERSION.SDK_INT >= 31) context.getSystemService(SmsManager::class.java) else SmsManager.getDefault()
            manager.sendMultipartTextMessage(number, null, manager.divideMessage(text), null, null)
        }.fold(
            onSuccess = { EventLog.log("Messages: SMS of ${text.length} characters sent"); Sms.SENT },
            onFailure = { EventLog.log("Messages: SMS not sent (${it.javaClass.simpleName})"); Sms.FAILED },
        )
    }
}
