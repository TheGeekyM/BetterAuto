package com.simoneluconi.betterauto.assist

import android.content.Context
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.car.CarControl
import com.simoneluconi.betterauto.car.VehicleData
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.ui.widgets.CarDock
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * "Keep the cabin at" (a setting, Smart by default): at the start of every drive the climate is turned on at that
 * temperature (Smart: [SmartCabin]'s for the outside temperature, picked again every [SMART_EVERY_MS] as it changes)
 * in the car's own AUTO, which then holds it (fan, air mix, compressor: the car's job, not ours). During
 * the drive the cabin is looked at every minute: far from the target for [CabinDrift.CHECKS] minutes in a row and AUTO
 * off (someone touched the fan), AUTO goes back on. A fixed temperature set by hand is left as it is; Smart sets its own
 * again when the weather moves it. Only with our head unit ([CarControl] "hvac").
 */
internal object CabinKeeper {
    private const val HELLO_WAIT_MS = 8_000L
    private const val CHECK_MS = 60_000L
    private const val SMART_EVERY_MS = 15 * 60_000L

    /** The temperature kept now, for the home's tile; null while not keeping. */
    val target = MutableStateFlow<Int?>(null)

    private fun outsideC() = VehicleData.snapshot.value.environment?.value?.temperatureC

    private fun targetFor(keep: Int) = if (keep == LauncherSettings.KEEP_CABIN_SMART) SmartCabin.target(outsideC()) else keep

    suspend fun keep(context: Context) {
        if (withTimeoutOrNull(HELLO_WAIT_MS) { CarControl.caps.first { "hvac" in it } } == null) return
        val settings = LauncherSettings.get(context)
        // Turned on during the drive: set at once, then kept
        val first = targetFor(settings.keepCabin.first { it != 0 })
        target.value = first
        EventLog.log("Climate keeper: on at $first° (outside ${outsideC()?.roundToInt()}°), AUTO")
        CarControl.request("hvac.power") { put("on", true) }
        CarControl.request("hvac.temp") { put("value", first) }
        CarControl.request("hvac.auto") { put("on", true) }
        CarDock.refresh()
        var drift = 0
        var setAt = System.currentTimeMillis()
        while (true) {
            delay(CHECK_MS)
            val keep = settings.keepCabin.value
            if (keep == 0) {
                target.value = null
                return keep(context)
            }
            val now = targetFor(keep)
            // Smart: the weather moved the target; not more often than every SMART_EVERY_MS, so it does not flutter
            if (now != target.value && (keep != LauncherSettings.KEEP_CABIN_SMART || System.currentTimeMillis() - setAt >= SMART_EVERY_MS)) {
                EventLog.log("Climate keeper: now $now° (outside ${outsideC()?.roundToInt()}°)")
                CarControl.request("hvac.temp") { put("value", now) }
                CarDock.refresh()
                target.value = now
                setAt = System.currentTimeMillis()
            }
            drift = CabinDrift.next(drift, VehicleData.snapshot.value.hvac?.value?.currentC, now)
            if (drift < CabinDrift.CHECKS) continue
            drift = 0
            CarDock.refresh()
            if (CarDock.hvac.value?.auto == false) {
                EventLog.log("Climate keeper: cabin ${VehicleData.snapshot.value.hvac?.value?.currentC?.roundToInt()}° for ${CabinDrift.CHECKS} min, AUTO back on")
                CarControl.request("hvac.power") { put("on", true) }
                CarControl.request("hvac.auto") { put("on", true) }
                CarDock.refresh()
            }
        }
    }
}

/** Pure: minutes in a row the cabin has been more than [MARGIN_C] from the target (unknown counts as fine). */
internal object CabinDrift {
    const val MARGIN_C = 2.0
    const val CHECKS = 5

    fun next(count: Int, cabinC: Double?, targetC: Int): Int =
        if (cabinC != null && abs(cabinC - targetC) > MARGIN_C) count + 1 else 0
}

/**
 * Pure: the cabin's temperature for the weather outside. Mild weather: 22°. Hotter outside, a little warmer inside, so
 * the step out of the car is not a shock and the A/C does not run flat out (24° from 35°, 25° from 40°). Cold outside, a
 * little warmer too, as the body asks (23° under 15°, 24° under 5°). Unknown: 22°.
 */
internal object SmartCabin {
    fun target(outsideC: Double?): Int = when {
        outsideC == null -> 22
        outsideC >= 40 -> 25
        outsideC >= 35 -> 24
        outsideC >= 30 -> 23
        outsideC >= 15 -> 22
        outsideC >= 5 -> 23
        else -> 24
    }
}
