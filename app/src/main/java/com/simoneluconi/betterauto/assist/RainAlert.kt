package com.simoneluconi.betterauto.assist

import android.content.Context
import android.location.Geocoder
import android.text.format.DateFormat
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.map.nav.Destination
import com.simoneluconi.betterauto.map.nav.NavState
import com.simoneluconi.betterauto.map.nav.Navigation
import com.simoneluconi.betterauto.map.nav.Trip
import com.simoneluconi.betterauto.settings.AppLocales
import com.simoneluconi.betterauto.settings.LauncherSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Rain on the way: while a route is followed, Open-Meteo's forecast at the start, the middle and the destination for
 * when the car will be there ([RainForecast]), when the trip starts and every [EVERY_MS]; rain likely somewhere is
 * said once per trip ("rain expected on the way near Tanta around 5"). Only the route's points go to Open-Meteo,
 * and never into the log. Runs for the car session ([DrivingAssist]), main thread.
 */
internal object RainAlert {
    private val client = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()

    suspend fun watch(context: Context) {
        val settings = LauncherSettings.get(context)
        var trip: Destination? = null
        var warned = false
        var nextAt = 0L
        while (true) {
            val place = Trip.places.value.lastOrNull()
            // A new destination is a new trip: asked again, may be said again
            if (place != trip) {
                trip = place
                warned = false
                nextAt = 0L
            }
            val state = Navigation.state.value
            val now = System.currentTimeMillis()
            if (place != null && state != null && !state.rerouting && !state.arrived && !warned && now >= nextAt && settings.assistRain.value) {
                nextAt = now + EVERY_MS
                when (val result = check(state, now)) {
                    Failed -> nextAt = now + RETRY_MS
                    is Found -> warned = say(context, result, place)
                    null -> Unit
                }
            }
            delay(TICK_MS)
        }
    }

    private sealed interface Result
    private data object Failed : Result
    private class Found(val rain: RainForecast.Rain, val point: RainForecast.Point, val last: Boolean) : Result

    private suspend fun check(state: NavState, now: Long): Result? {
        val route = state.route
        val points = RainForecast.points(route, route.cumulative.last() - state.remainingM, state.remainingS, now)
        val json = try {
            withContext(Dispatchers.IO) {
                val request = Request.Builder().url(RainForecast.url(points)).header("User-Agent", USER_AGENT).build()
                client.newCall(request).execute().use { r ->
                    if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                    r.body?.string().orEmpty()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The reason only: the address carries the route's points
            EventLog.log("Assist: rain forecast not loaded (${if (e.message?.startsWith("HTTP") == true) e.message else e.javaClass.simpleName})")
            return Failed
        }
        val rain = runCatching { RainForecast.rainOnRoute(json, points) }.getOrNull()
        EventLog.log(if (rain == null) "Assist: no rain on the route" else "Assist: rain expected on the route (point ${rain.point + 1} of ${points.size})")
        return rain?.let { Found(it, points[it.point], it.point == points.size - 1) }
    }

    /** Said once the car is quiet; false when it could not be (the driver busy all along). */
    private suspend fun say(context: Context, found: Found, place: Destination): Boolean {
        val res = AppLocales.voiceContext(context).resources
        val locale = AppLocales.voice(context)
        val hour = BriefText.time(found.rain.hour, 0, locale, !DateFormat.is24HourFormat(context))
        val name = if (found.last) place.name else nameOf(context, found.point)
        val text = if (name != null) res.getString(R.string.assist_rain_near, name, hour) else res.getString(R.string.assist_rain_on_way, hour)
        val free = withTimeoutOrNull(FREE_WAIT_MS) {
            while (!AssistVoice.free(context)) delay(1_000)
            true
        } == true
        return free && AssistVoice.say(context, text)
    }

    /** The town or district at [point] in the voice's language, from the phone's geocoder; null without one. */
    @Suppress("DEPRECATION")
    private suspend fun nameOf(context: Context, point: RainForecast.Point): String? = withContext(Dispatchers.IO) {
        runCatching {
            if (!Geocoder.isPresent()) return@runCatching null
            val address = Geocoder(context, AppLocales.voice(context)).getFromLocation(point.latitude, point.longitude, 1)?.firstOrNull()
            (address?.locality ?: address?.subAdminArea)?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private const val EVERY_MS = 30 * 60_000L
    private const val RETRY_MS = 5 * 60_000L
    private const val TICK_MS = 20_000L
    private const val FREE_WAIT_MS = 120_000L
    private const val USER_AGENT = "BetterAuto (https://github.com/simoneluconi/BetterAuto)"
}
