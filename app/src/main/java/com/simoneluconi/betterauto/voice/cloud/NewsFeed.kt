package com.simoneluconi.betterauto.voice.cloud

import android.content.Context
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.phone.PhoneCountry
import com.simoneluconi.betterauto.settings.AppLocales
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.voice.NewsTopic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.Locale

/**
 * Today's headlines, asked of Claude with its web search ([NewsText]), in the voice language. Online only: the
 * caller checks the internet first. Shared by the voice command and the arrival brief.
 */
object NewsFeed {
    /** A web search and the headlines take longer than a voice turn's answer. */
    private val agent = ClaudeAgent(timeoutMs = 30_000)

    /** The headlines, best first; empty when the search failed, found nothing trustworthy, or the call failed. */
    suspend fun headlines(context: Context, topic: NewsTopic, count: Int = NewsText.MAX_HEADLINES): List<String> = withContext(Dispatchers.IO) {
        val key = AiKeys.anthropic(context)
        if (key.isBlank()) return@withContext emptyList()
        val settings = LauncherSettings.get(context)
        val code = PhoneCountry.of(context)
        val country = Locale("", code).getDisplayCountry(Locale.ENGLISH).takeIf { it.isNotBlank() && it != code } ?: "Egypt"
        val language = AppLocales.voice(context).language
        try {
            val reply = agent.news(
                key, settings.claudeModel.value.id, NewsText.system(),
                NewsText.request(topic, country, language, LocalDate.now(), count),
            )
            val lines = NewsText.headlines(reply.text)
            // Nothing from a search is nothing to say, whatever the text: never a headline from memory
            EventLog.log("News: ${topic.key}, ${lines.size} headline(s)${if (reply.searched) "" else ", no search results"}")
            if (reply.searched) lines.take(count) else emptyList()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            EventLog.log("News: failed (${e.message})")
            emptyList()
        }
    }
}
