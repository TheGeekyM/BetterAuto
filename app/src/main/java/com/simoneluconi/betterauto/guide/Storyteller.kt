package com.simoneluconi.betterauto.guide

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.models.beta.AnthropicBeta
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.beta.messages.BetaThinkingConfigDisabled
import com.anthropic.models.beta.messages.BetaWebSearchTool20250305
import com.anthropic.models.beta.messages.BetaWebSearchTool20260209
import com.anthropic.models.beta.messages.MessageCreateParams
import com.simoneluconi.betterauto.EventLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Duration

/**
 * The tour guide's stories, written by Claude (the driver's chosen model, effort low, like the voice assistant's own
 * turns in `ClaudeAgent`): the system prompt and the place as [StoryPrompt] builds them, web search (once) only when
 * the place has no Wikipedia summary. Off the main thread; null on any failure (the guide then says only the name).
 */
class Storyteller(private val timeoutMs: Long = 20_000) {
    private var client: AnthropicClient? = null
    private var clientKey: String? = null

    @Synchronized
    private fun client(key: String): AnthropicClient {
        if (key != clientKey) {
            client?.close()
            client = AnthropicOkHttpClient.builder()
                .apiKey(key)
                .timeout(Duration.ofMillis(timeoutMs))
                // A story late is a story for a place already passed: no retries
                .maxRetries(0)
                .build()
            clientKey = key
        }
        return client!!
    }

    /** Claude's words for [user] under [system]; [search]: it may look the place up on the web once. */
    suspend fun tell(key: String, model: String, system: String, user: String, search: Boolean): String? = withContext(Dispatchers.IO) {
        var params = params(model, system, user, search)
        try {
            repeat(MAX_ROUNDS) {
                val message = client(key).beta().messages().create(params)
                when (message.stopReason().orElse(null)) {
                    BetaStopReason.REFUSAL, BetaStopReason.MAX_TOKENS -> {
                        EventLog.log("Guide: Claude stopped (${message.stopReason().orElse(null)?.asString()})")
                        return@withContext null
                    }
                    // The server's search loop paused: its turn goes back as it is and it carries on
                    BetaStopReason.PAUSE_TURN -> {
                        params = params.toBuilder().addMessage(message).build()
                        return@repeat
                    }
                    else -> {
                        // Only the words after the last search: what comes before is Claude thinking aloud
                        val text = StringBuilder()
                        for (block in message.content()) {
                            if (block.isServerToolUse() || block.isWebSearchToolResult()) text.setLength(0)
                            block.text().ifPresent { text.append(it.text()) }
                        }
                        return@withContext text.toString().takeIf { it.isNotBlank() }
                    }
                }
            }
            null
        } catch (e: AnthropicServiceException) {
            EventLog.log("Guide: Claude HTTP ${e.statusCode()}")
            null
        } catch (e: Exception) {
            EventLog.log("Guide: Claude failed (${e.javaClass.simpleName})")
            null
        }
    }

    private fun params(model: String, system: String, user: String, search: Boolean): MessageCreateParams {
        val haiku = model == "claude-haiku-5-5"
        return MessageCreateParams.builder()
            .model(model)
            .maxTokens(1024L)
            .system(system)
            .outputConfig(BetaOutputConfig.builder().effort(BetaOutputConfig.Effort.LOW).build())
            .apply {
                // As in ClaudeAgent: Haiku 5.5 without thinking; the others think adaptively, short at effort low
                if (haiku) thinking(BetaThinkingConfigDisabled.builder().build())
                addUserMessage(user)
                if (search) {
                    if (haiku) addTool(BetaWebSearchTool20250305.builder().maxUses(1L).build())
                    else addTool(BetaWebSearchTool20260209.builder().maxUses(1L).build())
                }
                // Refusal fallback on the server; Claude Haiku 5.5 has none (the field is a 400 there)
                if (!haiku) addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01).fallbacksDefault()
            }
            .build()
    }

    private companion object {
        const val MAX_ROUNDS = 3
    }
}
