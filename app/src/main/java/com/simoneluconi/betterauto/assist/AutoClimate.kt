package com.simoneluconi.betterauto.assist

import android.content.Context
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.car.CarControl
import com.simoneluconi.betterauto.car.VehicleData
import com.simoneluconi.betterauto.settings.AppLocales
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.car.TemperatureUnit
import com.simoneluconi.betterauto.phone.PhoneCountry
import com.simoneluconi.betterauto.voice.CommandParser
import com.simoneluconi.betterauto.voice.VoiceAssistant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

/**
 * At the start of a drive, when the cabin is uncomfortably hot or cold, the A/C is offered by voice ("The cabin
 * is 41°, cool it down?") and set only if the driver says yes (or taps). The target is [AutoClimateRules]'s,
 * weather-smart from the car's outside temperature. Only cars whose head unit app exposes climate ([CarControl]
 * "hvac"); pre-cooling a parked car is impossible, since the head unit is off until the car is on.
 */
internal object AutoClimate {
    /** How long the yes or no is listened for. */
    private const val LISTEN_MS = 6_000L

    /** The head unit's hello carrying its capabilities comes in the first seconds, like the tyres' ([CarCare]). */
    private const val HELLO_WAIT_MS = 8_000L

    /** How long to let the arrival brief (or anything else) finish talking before the offer. */
    private const val FREE_WAIT_MS = 120_000L

    suspend fun offer(context: Context, scope: CoroutineScope) {
        if (withTimeoutOrNull(HELLO_WAIT_MS) { CarControl.caps.first { "hvac" in it } } == null) return
        val snapshot = VehicleData.snapshot.value
        val cabin = snapshot.hvac?.value?.currentC
        val outside = snapshot.environment?.value?.temperatureC
        val decision = AutoClimateRules.decide(cabin, outside)
        if (decision.action == AutoClimateRules.Action.NONE || cabin == null) return

        // Let the arrival brief (and anything else) finish before the offer
        if (withTimeoutOrNull(FREE_WAIT_MS) { while (!AssistVoice.free(context)) delay(1_000); true } != true) return

        val res = AppLocales.voiceContext(context).resources
        val cabinShown = degrees(context, cabin)
        val targetShown = degrees(context, decision.targetC.toDouble())
        val prompt = res.getString(
            if (decision.action == AutoClimateRules.Action.COOL) R.string.assist_climate_hot else R.string.assist_climate_cold,
            cabinShown,
        )
        EventLog.log("Assist: auto-climate ${decision.action} (cabin ${cabin.roundToInt()}°, outside ${outside?.roundToInt()}°), target ${decision.targetC}°")
        // Once said, the microphone opens for a yes or a no
        AssistVoice.say(context, prompt, show = true) {
            // Not the full check: the end of our own line may still be in the car's queue
            if (!AssistVoice.talkFree()) return@say
            VoiceAssistant.ask(
                context,
                VoiceAssistant.Question(res.getString(R.string.assist_climate_hint), LISTEN_MS, yesNo = true) { words ->
                    val yes = words?.let(CommandParser::yesNo)
                    EventLog.log("Assist: auto-climate answer ${when (yes) { true -> "yes"; false -> "no"; null -> "none" }}")
                    when (yes) {
                        true -> scope.launch {
                            apply(decision.targetC)
                            val done = res.getString(
                                if (decision.action == AutoClimateRules.Action.COOL) R.string.assist_climate_cooling else R.string.assist_climate_warming,
                                targetShown,
                            )
                            VoiceAssistant.report(context, words.orEmpty(), done)
                        }
                        false -> VoiceAssistant.report(context, words.orEmpty(), res.getString(R.string.assist_climate_declined))
                        null -> Unit
                    }
                },
            )
        }
    }

    /** Turn the A/C on, set the target, and let the car's own auto mode manage the fan to reach it. */
    private suspend fun apply(targetC: Int) {
        CarControl.request("hvac.power") { put("on", true) }
        CarControl.request("hvac.temp") { put("value", targetC) }
        CarControl.request("hvac.auto") { put("on", true) }
    }

    /** The temperature with its degree mark, in the unit the settings (or the phone's country) choose. */
    private fun degrees(context: Context, celsius: Double): String {
        val fahrenheit = when (LauncherSettings.get(context).temperatureUnit.value) {
            TemperatureUnit.FAHRENHEIT -> true
            TemperatureUnit.CELSIUS -> false
            TemperatureUnit.AUTO -> PhoneCountry.of(context) == "US"
        }
        return "${(if (fahrenheit) celsius * 9 / 5 + 32 else celsius).roundToInt()}°"
    }
}
