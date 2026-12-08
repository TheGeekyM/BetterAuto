package com.simoneluconi.betterauto.assist

import android.content.Context
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.settings.AppLocales
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.voice.NewsTopic
import com.simoneluconi.betterauto.voice.VoiceAssistant
import com.simoneluconi.betterauto.voice.cloud.NewsFeed
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The day's top headline after the arrival brief (a setting, off by default; online only): looked for while the brief
 * is put together, said after it, never holding it up. Too late or not found: nothing, only a line in the log.
 */
internal object NewsBrief {
    private const val WAIT_MS = 40_000L
    private const val FREE_WAIT_MS = 60_000L

    /** Starts the search in [scope]; null when the setting is off or the assistant is offline. */
    fun fetch(scope: CoroutineScope, context: Context): Deferred<String?>? {
        if (!LauncherSettings.get(context).assistNewsBrief.value || !VoiceAssistant.online(context)) return null
        return scope.async { NewsFeed.headlines(context, NewsTopic.LOCAL, count = 1).firstOrNull() }
    }

    /** Once the brief has been said and nothing else talks: the headline, if it came in time. */
    suspend fun say(context: Context, headline: Deferred<String?>) {
        val line = withTimeoutOrNull(WAIT_MS) { headline.await() }
        if (line == null) {
            EventLog.log("Assist: no headline for the brief")
            return
        }
        // The brief itself is still being said: after it
        delay(1_000)
        if (withTimeoutOrNull(FREE_WAIT_MS) { while (!AssistVoice.free(context)) delay(500); true } != true) return
        val res = AppLocales.voiceContext(context).resources
        if (AssistVoice.say(context, res.getString(R.string.assist_brief_news, line), show = true)) EventLog.log("Assist: headline after the brief")
    }
}
