package com.simoneluconi.betterauto.help

import android.content.Context
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.car.CarMotion
import com.simoneluconi.betterauto.car.CarMotionState
import com.simoneluconi.betterauto.settings.AppLocales
import com.simoneluconi.betterauto.settings.Section
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The car's "What can I say?" page: open or not, for the launcher to draw it over the screen
 * (`ui/help/SayGuideScreen`). Opened by the voice ("إيه اللي أقدر أقوله؟") or from Settings; only while the car
 * stands ([CarMotion]: no data counts as standing, as for the settings). While driving the assistant says three
 * examples instead.
 */
object SayGuide {
    private val _open = MutableStateFlow(false)
    val open: StateFlow<Boolean> = _open

    /** Whether the page may be shown now. */
    val allowed: Boolean get() = CarMotionState.state.value != CarMotion.MOVING

    /** Opens the page; false (nothing opened) while the car moves. */
    fun show(): Boolean {
        if (!allowed) return false
        if (!_open.value) EventLog.log("Guide: what can I say, opened")
        _open.value = true
        return true
    }

    fun close() {
        if (_open.value) EventLog.log("Guide: what can I say, closed")
        _open.value = false
    }

    /**
     * The assistant's answer to "what can I say?" on [section], in the voice language: standing, the page opens and
     * says so; moving, three things to say on this screen ([Guide.examples]).
     */
    fun answer(context: Context, section: Section): String {
        val res = AppLocales.voiceContext(context).resources
        if (show()) return res.getString(R.string.guide_voice_opened)
        val examples = Guide.examples(section, arabic = AppLocales.voice(context).language == "ar")
        EventLog.log("Guide: driving, ${examples.size} examples said for ${section.name.lowercase()}")
        return res.getString(R.string.guide_voice_examples, examples[0], examples[1], examples[2])
    }
}
