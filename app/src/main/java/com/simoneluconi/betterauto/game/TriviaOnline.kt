package com.simoneluconi.betterauto.game

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaTextBlockParam
import com.anthropic.models.beta.messages.BetaThinkingConfigDisabled
import com.anthropic.models.beta.messages.MessageCreateParams
import com.simoneluconi.betterauto.EventLog
import java.time.Duration

/**
 * Fresh trivia questions from Claude: a batch of [BATCH] for one category in the players' language, as JSON, checked
 * by [TriviaJson] (what fails the checks is dropped). Only the category, the language and the questions already
 * asked this game go out: nothing about the driver. Blocking: off the main thread. Not a voice turn, so a longer
 * time limit than [com.simoneluconi.betterauto.voice.cloud.ClaudeAgent]'s, and no tools.
 */
class TriviaOnline(private val timeoutMs: Long = 45_000) {
    private var client: AnthropicClient? = null
    private var clientKey: String? = null

    @Synchronized
    private fun client(key: String): AnthropicClient {
        if (key != clientKey) {
            client?.close()
            client = AnthropicOkHttpClient.builder().apiKey(key).timeout(Duration.ofMillis(timeoutMs)).maxRetries(1).build()
            clientKey = key
        }
        return client!!
    }

    /** [language]: "ar" (Egyptian Arabic), "it" or anything else for English. Empty when Claude fails. */
    fun fetch(key: String, model: String, category: TriviaCategory, language: String, avoid: List<String>): List<TriviaQuestion> {
        val params = MessageCreateParams.builder()
            .model(model)
            .maxTokens(4096L)
            .systemOfBetaTextBlockParams(listOf(BetaTextBlockParam.builder().text(SYSTEM).build()))
            .outputConfig(BetaOutputConfig.builder().effort(BetaOutputConfig.Effort.LOW).build())
            .apply { if (model == "claude-haiku-5-5") thinking(BetaThinkingConfigDisabled.builder().build()) }
            .addUserMessage(prompt(category, language, avoid))
            .build()
        val started = System.currentTimeMillis()
        val text = runCatching {
            client(key).beta().messages().create(params).content().mapNotNull { it.text().orElse(null)?.text() }.joinToString("")
        }.onFailure { EventLog.log("Trivia: Claude failed ($it)") }.getOrNull() ?: return emptyList()
        val questions = TriviaJson.parse(text, category)
        EventLog.log("Trivia: ${questions.size} questions on ${category.key} from Claude in ${System.currentTimeMillis() - started} ms")
        return questions
    }

    fun close() = synchronized(this) {
        client?.close()
        client = null
        clientKey = null
    }

    companion object {
        const val BATCH = 10

        private const val SYSTEM = "You write questions for a spoken trivia game that passengers play on a long car trip. " +
            "Every question is heard, not read: short, clear, one fact, with exactly one right answer among three short " +
            "choices. Only well-established facts that do not change over time: no current holders, records, rankings, " +
            "ages or \"latest\" anything. No trick questions, nothing offensive or political. Reply with JSON only."

        fun prompt(category: TriviaCategory, language: String, avoid: List<String>): String = buildString {
            appendLine("Write $BATCH questions about: ${topic(category)}.")
            appendLine(
                when (language) {
                    "ar" -> "Language: Egyptian colloquial Arabic (عامية مصرية), as Egyptians speak it, for the questions and the choices."
                    "it" -> "Language: Italian."
                    else -> "Language: English."
                },
            )
            appendLine("Rules: questions under 20 words; each choice 1 to 4 words; the three choices clearly different; no " +
                "choice that is only 1, 2 or 3, a letter, or a word like first/second/third; mostly easy and medium.")
            if (avoid.isNotEmpty()) {
                appendLine("Already asked, don't repeat them or ask the same fact again:")
                avoid.takeLast(MAX_AVOID).forEach { appendLine("- $it") }
            }
            append("""Answer with: {"questions":[{"q":"…","choices":["…","…","…"],"answer":0}]} where answer is the index (0 to 2) of the right choice.""")
        }

        private fun topic(category: TriviaCategory): String = when (category) {
            TriviaCategory.EGYPT -> "Egypt: its history from the pharaohs to modern times, geography, cities, monuments and culture"
            TriviaCategory.FOOTBALL -> "football (soccer), with many questions on Egyptian football, its clubs, players and national team, and the World Cup"
            TriviaCategory.MOVIES_SONGS -> "Egyptian movies and songs: classic and well-known films, actors, singers and composers " +
                "(never quote song lyrics or film dialogue)"
            TriviaCategory.GENERAL -> "general knowledge: science, nature, geography of the world, inventions, art"
            TriviaCategory.ISLAMIC -> "the Quran and Islamic culture, respectfully and factually: basic, uncontested knowledge " +
                "such as surah names and order, prophets mentioned in the Quran, the pillars, the Hijra and the early history. " +
                "No rulings or fatwas, nothing disputed between schools, no quoting or paraphrasing of verses"
        }

        private const val MAX_AVOID = 40
    }
}
