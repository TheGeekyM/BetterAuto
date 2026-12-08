package com.simoneluconi.betterauto.voice

/**
 * Voice languages the phone's recognizer refused in this run: error 9 (the speech app may not record) or 12 (it has
 * no such language). Seen on every turn of a drive on HyperOS, Google's speech service with ar-EG, both within 0.1 s
 * of the start. Such a language is not asked of the recognizer again for [forgetMs] (about a drive), so a turn costs
 * no recognizer and logs no errors: online our own recording goes on alone, offline the driver is told at once.
 * Pure; on the main thread.
 */
class RecognizerMemory(private val forgetMs: Long = 60 * 60_000L) {
    private val refused = HashMap<String, Refusal>()

    private class Refusal(val error: Int, val at: Long)

    /** The recognizer's [error] for [language] at [now] ms; true when it rules the language out (newly or again). */
    fun error(language: String, error: Int, now: Long): Boolean {
        if (error != INSUFFICIENT_PERMISSIONS && error != LANGUAGE_NOT_SUPPORTED) return false
        refused[language] = Refusal(error, now)
        return true
    }

    /** The error that ruled the recognizer out for [language], or null when it may be asked (again). */
    fun refused(language: String, now: Long): Int? {
        val r = refused[language] ?: return null
        if (now - r.at >= forgetMs) {
            refused.remove(language)
            return null
        }
        return r.error
    }

    companion object {
        /** SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS and ERROR_LANGUAGE_NOT_SUPPORTED (pure: no Android here). */
        const val INSUFFICIENT_PERMISSIONS = 9
        const val LANGUAGE_NOT_SUPPORTED = 12
    }
}
