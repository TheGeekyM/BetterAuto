package com.simoneluconi.betterauto.voice.cloud

import android.content.Context
import com.simoneluconi.betterauto.BuildConfig
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.smarthome.SecretStore
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** The two online services the assistant needs a key for. */
enum class AiProvider { GEMINI, ANTHROPIC }

/**
 * The online assistant's API keys: the one saved on the phone (AI > API keys, encrypted in [SecretStore]) wins over
 * the build's (`betterauto.geminiKey`/`anthropicKey` in local.properties); cleared, the build's is back. Every reader
 * goes through here. Keys are never logged, never shown back and never leave the phone except to their own service.
 * The precedence, the format check and the test's answer are pure, so they are tested.
 */
object AiKeys {
    /** Where the key in use comes from. */
    enum class Source { SAVED, BUILD, NONE }

    data class Resolved(val key: String, val source: Source)

    /** A saved key wins; a blank one counts as none. */
    fun resolve(saved: String?, build: String): Resolved = when {
        !saved.isNullOrBlank() -> Resolved(saved.trim(), Source.SAVED)
        build.isNotBlank() -> Resolved(build.trim(), Source.BUILD)
        else -> Resolved("", Source.NONE)
    }

    /** What is wrong with a typed key at a glance. */
    enum class Warning {
        /** Not something an HTTP header can carry (spaces, line breaks, odd characters) or far too short. */
        MALFORMED,

        /** "sk-ant-" but not "sk-ant-api": likely a Claude login (OAuth) token, which the API refuses. */
        LOGIN_TOKEN,
    }

    fun formatWarning(provider: AiProvider, key: String): Warning? {
        val k = key.trim()
        if (k.length !in 10..400 || !k.all { it in '!'..'~' }) return Warning.MALFORMED
        if (provider == AiProvider.ANTHROPIC && k.startsWith("sk-ant-") && !k.startsWith("sk-ant-api")) return Warning.LOGIN_TOKEN
        return null
    }

    /** Whether a test request was accepted, else the service's own words (never the key). */
    data class TestResult(val valid: Boolean, val message: String)

    /** One tiny request that costs nothing: list a single model. */
    fun testRequest(provider: AiProvider, key: String, base: String = baseOf(provider)): Request = when (provider) {
        AiProvider.GEMINI -> Request.Builder().url("$base/v1beta/models?pageSize=1").header("x-goog-api-key", key)
        AiProvider.ANTHROPIC -> Request.Builder().url("$base/v1/models?limit=1").header("x-api-key", key)
            .header("anthropic-version", ANTHROPIC_VERSION)
    }.get().build()

    /** The answer to [testRequest]: both services put their reason at `error.message`. [key] is scrubbed from it. */
    fun parseTest(code: Int, body: String, key: String): TestResult {
        if (code in 200..299) return TestResult(true, "")
        val error = runCatching { JSONObject(body).optJSONObject("error") }.getOrNull()
        val text = error?.optString("message").orEmpty().ifBlank { error?.optString("status").orEmpty() }
        val message = if (text.isBlank()) "HTTP $code" else "HTTP $code: ${text.take(200)}"
        return TestResult(false, scrub(message, key))
    }

    /** Makes the test request (blocking: call it off the main thread). */
    fun test(provider: AiProvider, key: String, base: String = baseOf(provider)): TestResult {
        val k = key.trim()
        if (formatWarning(provider, k) == Warning.MALFORMED) return TestResult(false, "")
        return runCatching {
            TestHttp.newCall(testRequest(provider, k, base)).execute().use { parseTest(it.code, it.body?.string().orEmpty(), k) }
        }.getOrElse { TestResult(false, scrub(it.message ?: it.javaClass.simpleName, k)) }
    }

    private fun scrub(text: String, key: String) = if (key.isBlank()) text else text.replace(key, "…")

    private fun baseOf(provider: AiProvider) = when (provider) {
        AiProvider.GEMINI -> Gemini.BASE
        AiProvider.ANTHROPIC -> ANTHROPIC_BASE
    }

    private const val ANTHROPIC_BASE = "https://api.anthropic.com"
    private const val ANTHROPIC_VERSION = "2023-06-01"
    private val TestHttp: OkHttpClient by lazy { OkHttpClient.Builder().callTimeout(10, TimeUnit.SECONDS).build() }

    // On the phone

    private const val STORE = "ai"
    private fun secretName(provider: AiProvider) = "${provider.name.lowercase()}_key"
    private fun buildKey(provider: AiProvider) = when (provider) {
        AiProvider.GEMINI -> BuildConfig.GEMINI_KEY
        AiProvider.ANTHROPIC -> BuildConfig.ANTHROPIC_KEY
    }

    /** The saved keys, read once (the Keystore costs a little and the assistant asks every turn). */
    @Volatile private var saved: Map<AiProvider, String?>? = null

    private fun saved(context: Context): Map<AiProvider, String?> = saved ?: synchronized(this) {
        saved ?: SecretStore(context, STORE).let { store -> AiProvider.entries.associateWith { store.get(secretName(it)) } }
            .also { saved = it }
    }

    fun resolved(context: Context, provider: AiProvider): Resolved = resolve(saved(context)[provider], buildKey(provider))

    fun gemini(context: Context): String = resolved(context, AiProvider.GEMINI).key

    fun anthropic(context: Context): String = resolved(context, AiProvider.ANTHROPIC).key

    /** The online assistant needs both. */
    fun hasBoth(context: Context): Boolean = gemini(context).isNotBlank() && anthropic(context).isNotBlank()

    /** Whether this build carries a key of its own (what Clear falls back to). */
    fun hasBuildKey(provider: AiProvider): Boolean = buildKey(provider).isNotBlank()

    /** Saves [key] (trimmed); false, nothing saved, when it can't be a key. */
    fun save(context: Context, provider: AiProvider, key: String): Boolean {
        val k = key.trim()
        if (formatWarning(provider, k) == Warning.MALFORMED) return false
        write(context, provider, k)
        EventLog.log("AI keys: ${provider.name.lowercase()} key saved on the phone")
        return true
    }

    /** Forgets the saved key: the build's is used again, if there is one. */
    fun clear(context: Context, provider: AiProvider) {
        write(context, provider, null)
        EventLog.log("AI keys: ${provider.name.lowercase()} key cleared (${if (hasBuildKey(provider)) "the build's" else "none"} in use)")
    }

    private fun write(context: Context, provider: AiProvider, key: String?) = synchronized(this) {
        SecretStore(context, STORE).put(secretName(provider), key)
        saved = saved(context) + (provider to key)
    }
}
