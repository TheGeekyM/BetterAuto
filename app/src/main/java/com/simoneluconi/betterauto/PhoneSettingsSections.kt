package com.simoneluconi.betterauto

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import com.simoneluconi.betterauto.carcare.CarCarePhoneSettings
import com.simoneluconi.betterauto.carcare.carCareSummary
import com.simoneluconi.betterauto.exlap.ExlapPhoneSettings
import com.simoneluconi.betterauto.exlap.exlapSummary
import com.simoneluconi.betterauto.settings.SettingsCategory
import com.simoneluconi.betterauto.settings.WidgetType
import com.simoneluconi.betterauto.ui.map.HazardPhoneSettings
import com.simoneluconi.betterauto.ui.map.OfflineMapPhoneSettings
import com.simoneluconi.betterauto.ui.map.hazardSummary
import com.simoneluconi.betterauto.ui.map.RouteServerPhoneSettings
import com.simoneluconi.betterauto.ui.map.offlineMapSummary
import com.simoneluconi.betterauto.ui.map.routeServerSummary
import com.simoneluconi.betterauto.ui.smarthome.SmartHomePhoneSettings
import com.simoneluconi.betterauto.ui.smarthome.smartHomeSummary
import com.simoneluconi.betterauto.update.UpdatePhoneSettings
import com.simoneluconi.betterauto.update.updateSummary
import com.simoneluconi.betterauto.voice.cloud.AiKeysPhoneSettings

/**
 * A phone-only part of the settings (it needs the phone in hand: a sign-in, a system dialog, typing):
 * it plugs into a [category] of the phone's settings like a catalog entry, with its own [Content].
 * Add one to [PhoneSettingsSections.all]; if the car should mention it, add a `PhoneNote` to the catalog.
 */
interface PhoneSettingsSection {
    /** Stable name. */
    val key: String
    val category: SettingsCategory

    @get:StringRes
    val title: Int

    /** What it does, in a short plain line (and what Auto means): shown under the title, like every setting. */
    @get:StringRes
    val description: Int

    /** Rarely changed: under the category's "More options". */
    val more: Boolean

    /** The options of this home widget: listed under the home screen's widget options. */
    val widget: WidgetType?

    /** Its value in a few words, for the settings home; null to say nothing. */
    @Composable
    fun summary(): String?

    @Composable
    fun Content()
}

object PhoneSettingsSections {
    val all: List<PhoneSettingsSection> = listOf(
        Section("weather", SettingsCategory.HOME_SCREEN, R.string.weather_title, R.string.settings_weather_desc, widget = WidgetType.WEATHER,
            summary = { weatherSummary() }) { WeatherPhoneSettings() },
        Section("driver_name", SettingsCategory.VOICE, R.string.settings_driver_name, R.string.settings_driver_name_desc,
            summary = { driverNameSummary() }) { DriverNameSettings() },
        Section("ai_keys", SettingsCategory.AI, R.string.settings_ai_keys, R.string.settings_ai_keys_desc) { AiKeysPhoneSettings() },
        Section("auto_reply_text", SettingsCategory.NOTIFICATIONS, R.string.settings_auto_reply_text, R.string.settings_auto_reply_text_desc,
            summary = { autoReplySummary() }) { AutoReplySettings() },
        Section("formats", SettingsCategory.VEHICLE, R.string.language_formats, R.string.settings_formats_desc) { FormatSettings() },
        Section("car_care", SettingsCategory.VEHICLE, R.string.care_title, R.string.settings_care_desc,
            summary = { carCareSummary() }) { CarCarePhoneSettings() },
        // VW group cars only
        Section("exlap", SettingsCategory.VEHICLE, R.string.exlap_title, R.string.settings_exlap_desc, more = true,
            summary = { exlapSummary() }) { ExlapPhoneSettings() },
        Section("smart_home", SettingsCategory.SMART_HOME, R.string.smarthome_title, R.string.settings_smart_home_desc,
            summary = { smartHomeSummary() }) { SmartHomePhoneSettings() },
        Section("offline_map", SettingsCategory.MAP, R.string.offline_map_title, R.string.settings_offline_map_desc,
            summary = { offlineMapSummary() }) { OfflineMapPhoneSettings() },
        Section("road_reports", SettingsCategory.MAP, R.string.hazards_phone_title, R.string.settings_hazards_phone_desc,
            summary = { hazardSummary() }) { HazardPhoneSettings() },
        Section("route_server", SettingsCategory.MAP, R.string.route_server_title, R.string.settings_route_server_desc, more = true,
            summary = { routeServerSummary() }) { RouteServerPhoneSettings() },
        Section("updates", SettingsCategory.ADVANCED, R.string.update_title, R.string.settings_updates_desc,
            summary = { updateSummary() }) { UpdatePhoneSettings() },
    )

    private class Section(
        override val key: String,
        override val category: SettingsCategory,
        @param:StringRes override val title: Int,
        @param:StringRes override val description: Int,
        override val more: Boolean = false,
        override val widget: WidgetType? = null,
        private val summary: @Composable () -> String? = { null },
        private val content: @Composable () -> Unit,
    ) : PhoneSettingsSection {
        @Composable
        override fun summary(): String? = summary.invoke()

        @Composable
        override fun Content() = content()
    }
}
