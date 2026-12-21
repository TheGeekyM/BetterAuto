package com.simoneluconi.betterauto.settings

import androidx.annotation.StringRes
import com.simoneluconi.betterauto.EventLog
import android.content.Context
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.assist.FuelReserve
import com.simoneluconi.betterauto.map.nav.FasterBy
import com.simoneluconi.betterauto.map.nav.TrafficReroute
import com.simoneluconi.betterauto.carcare.TireThreshold
import com.simoneluconi.betterauto.guide.TourGuideMode
import com.simoneluconi.betterauto.history.HistoryKeep
import com.simoneluconi.betterauto.car.TemperatureUnit
import com.simoneluconi.betterauto.car.UnitSystem
import com.simoneluconi.betterauto.media.MediaApps
import com.simoneluconi.betterauto.prayer.AsrJuristic
import com.simoneluconi.betterauto.prayer.AzanSound
import com.simoneluconi.betterauto.prayer.PrayerCity
import com.simoneluconi.betterauto.prayer.PrayerMethod
import com.simoneluconi.betterauto.prayer.RamadanOffset
import com.simoneluconi.betterauto.ui.theme.AmbientTheme
import kotlinx.coroutines.flow.StateFlow

/** Where a setting is being changed from, for the log, and where it is shown. */
enum class SettingsSurface { CAR, PHONE }

val Everywhere: Set<SettingsSurface> = setOf(SettingsSurface.CAR, SettingsSurface.PHONE)

/** Only a line in the car saying it is set up on the phone. */
val CarOnly: Set<SettingsSurface> = setOf(SettingsSurface.CAR)

/**
 * The settings' topics, in the order the phone's settings home and the car's settings list show them.
 * [summaryKeys]: the settings whose values the phone sums up on the category's row.
 */
enum class SettingsCategory(@param:StringRes val title: Int, val summaryKeys: List<String>) {
    HOME_SCREEN(R.string.settings_cat_home, listOf("home_widgets")),
    DISPLAY(R.string.settings_cat_display, listOf("theme", "app_bar")),
    MUSIC(R.string.settings_cat_music, listOf("auto_play", "car_audio_mode")),
    NOTIFICATIONS(R.string.settings_cat_notifications, listOf("quiet_mode", "notification_privacy")),
    VOICE(R.string.settings_cat_voice, listOf("voice_enabled", "voice_microphone")),
    AI(R.string.settings_cat_ai, listOf("voice_brain")),
    MAP(R.string.settings_cat_map, listOf("map_orientation")),
    VEHICLE(R.string.settings_cat_vehicle, listOf("units", "temperature_unit")),
    SMART_HOME(R.string.settings_cat_smart_home, emptyList()),
    ADVANCED(R.string.settings_cat_advanced, listOf("debug_overlay")),
}

/**
 * A user-facing setting. Declared once in [SettingsCatalog]: the car's settings screen and the
 * phone app both list the catalog, so a new entry shows up in both places, under its [category].
 */
sealed class SettingItem(
    /** Stable name, used in the log. */
    val key: String,
    val category: SettingsCategory,
    @param:StringRes val title: Int,
    /** What it does in a short plain line (and what Auto means, where there is one): shown under the title everywhere. */
    @param:StringRes val description: Int,
    /** Rarely changed: under the category's "More options". */
    val more: Boolean,
    val surfaces: Set<SettingsSurface>,
    /** Options of this home widget: listed under the home screen's widget options, saying so when it isn't placed. */
    val widget: WidgetType?,
)

data class SettingOption<T>(val value: T, @param:StringRes val label: Int)

/** The labels of a plain on/off: such settings show as a switch. */
private val SwitchLabels = setOf(R.string.option_off, R.string.option_on, R.string.option_hide, R.string.option_show)

/** Pick one of a few values, shown as a row of chips; two values off/on (or hide/show) are one switch. */
class ChoiceSetting<T>(
    key: String,
    category: SettingsCategory,
    @StringRes title: Int,
    @StringRes description: Int,
    val options: List<SettingOption<T>>,
    private val current: (LauncherSettings) -> StateFlow<T>,
    private val store: (LauncherSettings, T) -> Unit,
    more: Boolean = false,
    /** Why a value can't be picked now (a string), or null: e.g. hiding the last way to the notifications. */
    private val refuse: (LauncherSettings, T) -> Int? = { _, _ -> null },
) : SettingItem(key, category, title, description, more, Everywhere, null) {
    /**
     * Off and on (or hide and show): a switch, `true` meaning on. Two named choices that happen to be stored
     * as a boolean ("Where I left off" / "Home") stay chips: a switch would not say which one "on" is.
     */
    val isSwitch: Boolean get() = options.size == 2 && options.all { it.value is Boolean } &&
        options.all { it.label in SwitchLabels }

    fun state(settings: LauncherSettings): StateFlow<T> = current(settings)

    @StringRes
    fun label(value: T): Int? = options.firstOrNull { it.value == value }?.label

    /** Picks [value]; returns why it can't be (a string to show by the setting), or null when done. */
    @StringRes
    fun select(settings: LauncherSettings, value: T, from: SettingsSurface): Int? {
        if (current(settings).value == value) return null
        refuse(settings, value)?.let {
            EventLog.log("Setting $key: $value refused (from ${from.name.lowercase()})")
            return it
        }
        EventLog.log("Setting $key: ${current(settings).value} -> $value (from ${from.name.lowercase()})")
        store(settings, value)
        return null
    }
}

/**
 * The notifications screen always keeps a way in: the top bar's bell, or the app bar's Notifications
 * button (in the bar or a group). Hiding the last of the two is refused with the reason.
 */
object NotificationsWayIn {
    private fun buttonHidden(settings: LauncherSettings) =
        settings.railLayout.value.any { it.item == RailItem.NOTIFICATIONS && it.slot == RailSlot.HIDDEN }

    @StringRes
    fun refuseHidingBell(settings: LauncherSettings): Int? = R.string.notif_way_in_bell.takeIf { buttonHidden(settings) }

    @StringRes
    fun refuseHidingButton(settings: LauncherSettings): Int? = R.string.notif_way_in_button.takeIf { !settings.showBell.value }
}

/**
 * Things to tick (apps, calendars, chats, the bar's buttons, the home's widgets): a row with [summary]
 * that opens a list with one row per item. Each surface draws its own list.
 */
sealed class ListSetting(
    key: String,
    category: SettingsCategory,
    @StringRes title: Int,
    @StringRes description: Int,
    /** The row's value, e.g. "Shown: %1$d of %2$d": what is ticked, out of how many. */
    @param:StringRes val summary: Int,
    more: Boolean,
    widget: WidgetType?,
) : SettingItem(key, category, title, description, more, Everywhere, widget)

/** Pick apps from a list (pinned to the bar, allowed to notify...). */
class AppsSetting(
    key: String,
    category: SettingsCategory,
    @StringRes title: Int,
    @StringRes description: Int,
    @StringRes summary: Int,
    /** Shown when there are no apps to pick yet. */
    @param:StringRes val empty: Int,
    private val candidates: (Context, LauncherSettings) -> List<String>,
    /** The stored list; [listedMeansSelected] says whether being in it means on or off. */
    private val stored: (LauncherSettings) -> StateFlow<List<String>>,
    private val listedMeansSelected: Boolean,
    private val toggleStored: (LauncherSettings, String) -> Unit,
    /** A line under the list, when picking needs explaining. */
    @param:StringRes val note: Int? = null,
) : ListSetting(key, category, title, description, summary, more = false, widget = null) {
    fun apps(context: Context, settings: LauncherSettings): List<String> = candidates(context, settings)

    fun state(settings: LauncherSettings): StateFlow<List<String>> = stored(settings)

    fun isSelected(storedList: List<String>, packageName: String) = (packageName in storedList) == listedMeansSelected

    fun toggle(settings: LauncherSettings, packageName: String, from: SettingsSurface) {
        val selected = !isSelected(stored(settings).value, packageName)
        EventLog.log("Setting $key: $packageName ${if (selected) "on" else "off"} (from ${from.name.lowercase()})")
        toggleStored(settings, packageName)
    }
}

/** Chats muted from the notifications widget, to bring them back. */
class MutedChatsSetting(
    key: String,
    category: SettingsCategory,
    @StringRes title: Int,
    @StringRes description: Int,
    @StringRes summary: Int,
) : ListSetting(key, category, title, description, summary, more = false, widget = null) {
    fun unmute(settings: LauncherSettings, conversationKey: String, from: SettingsSurface) {
        EventLog.log("Setting $key: unmute a chat of ${conversationKey.substringBefore('|')} (from ${from.name.lowercase()})")
        settings.toggleMutedChat(conversationKey)
    }

    companion object {
        /** "package|chat" to the chat name. */
        fun chatName(conversationKey: String) = conversationKey.substringAfter('|')

        fun packageOf(conversationKey: String) = conversationKey.substringBefore('|')
    }
}

/** Order and place (bar, group, hidden) of the app bar's items; in the car, the bar's own editor. */
class RailLayoutSetting(
    key: String,
    category: SettingsCategory,
    @StringRes title: Int,
    @StringRes description: Int,
    @StringRes summary: Int,
) : ListSetting(key, category, title, description, summary, more = false, widget = null) {
    fun move(settings: LauncherSettings, item: RailItem, delta: Int, from: SettingsSurface) {
        EventLog.log("Setting $key: move ${item.name} ${if (delta < 0) "up" else "down"} (from ${from.name.lowercase()})")
        settings.moveRailItem(item, delta)
    }

    /** Puts [item] in [slot]; returns why it can't be (a string to show), or null when done. */
    @StringRes
    fun place(settings: LauncherSettings, item: RailItem, slot: RailSlot, from: SettingsSurface): Int? {
        if (settings.railLayout.value.firstOrNull { it.item == item }?.slot == slot) return null
        if (item == RailItem.NOTIFICATIONS && slot == RailSlot.HIDDEN) {
            NotificationsWayIn.refuseHidingButton(settings)?.let {
                EventLog.log("Setting $key: hiding ${item.name} refused (from ${from.name.lowercase()})")
                return it
            }
        }
        EventLog.log("Setting $key: ${item.name} -> ${slot.name} (from ${from.name.lowercase()})")
        settings.placeRailItem(item, slot)
        return null
    }

    /** The default bar; with the bell hidden its Notifications button stays, the last way in. */
    fun reset(settings: LauncherSettings, from: SettingsSurface) {
        val default = if (settings.showBell.value) RailLayout.Default
        else RailLayout.Default.map { if (it.item == RailItem.NOTIFICATIONS) it.copy(slot = RailSlot.BAR) else it }
        if (settings.railLayout.value == default) return
        EventLog.log("Setting $key: default (from ${from.name.lowercase()})")
        settings.setRailLayout(default)
    }

    /** Buttons that show (in the bar or a group), out of all. */
    fun shown(layout: List<RailEntry>): Int = layout.count { it.slot != RailSlot.HIDDEN }
}

/**
 * The home's widgets: how many, where each goes and how big ([HomeArrangement], one per kind of car screen),
 * offering what `ui/widgets/HomeWidgets` says this phone can show; in the car, the home screen's own edit mode.
 */
class WidgetSlotsSetting(
    key: String,
    category: SettingsCategory,
    @StringRes title: Int,
    @StringRes description: Int,
    @StringRes summary: Int,
) : ListSetting(key, category, title, description, summary, more = false, widget = null) {
    /** Any change to the home for [shape], logged as [what] (no widget parameters: they may name a room). */
    fun change(settings: LauncherSettings, shape: ScreenShape, what: String, from: SettingsSurface, change: (HomeArrangement) -> HomeArrangement) {
        val before = settings.home(shape).value
        val after = change(before)
        if (after == before) return
        EventLog.log("Setting $key (${shape.name.lowercase()}): $what -> ${describe(after)} (from ${from.name.lowercase()})")
        settings.setHome(shape, after)
    }

    fun pick(settings: LauncherSettings, shape: ScreenShape, index: Int, choice: WidgetChoice, from: SettingsSurface) =
        change(settings, shape, "place ${index + 1} shows ${choice.type.name}", from) { it.pick(index, choice) }

    /** "rows MUSIC | CLOCK+MAP, NOTIFICATIONS": the lines, their places, a place's swipe-away widgets after '+'. */
    private fun describe(home: HomeArrangement): String = (if (home.rows) "rows " else "columns ") +
        home.lines.joinToString(" | ") { line -> line.places.joinToString(", ") { place -> place.pages.joinToString("+") { it.type.name } } }
}

/** Which of the phone's calendars the calendar widget shows (all by default). */
class CalendarsSetting(
    key: String,
    category: SettingsCategory,
    @StringRes title: Int,
    @StringRes description: Int,
    @StringRes summary: Int,
) : ListSetting(key, category, title, description, summary, more = false, widget = WidgetType.CALENDAR) {
    fun isShown(hidden: List<String>, calendarId: Long) = calendarId.toString() !in hidden

    fun toggle(settings: LauncherSettings, calendarId: Long, from: SettingsSurface) {
        val shown = !isShown(settings.hiddenCalendars.value, calendarId)
        EventLog.log("Setting $key: calendar $calendarId ${if (shown) "shown" else "hidden"} (from ${from.name.lowercase()})")
        settings.toggleCalendar(calendarId.toString())
    }
}

/** Set up on the phone only: in the car, a short line saying so where the driver would look for it. */
class PhoneNote(
    key: String,
    category: SettingsCategory,
    @StringRes title: Int,
    @StringRes description: Int,
    widget: WidgetType? = null,
) : SettingItem(key, category, title, description, more = false, CarOnly, widget)

object SettingsCatalog {
    private val onOff = listOf(SettingOption(false, R.string.option_off), SettingOption(true, R.string.option_on))

    private val shownHidden = listOf(SettingOption(false, R.string.option_hide), SettingOption(true, R.string.option_show))

    private val home = SettingsCategory.HOME_SCREEN
    private val display = SettingsCategory.DISPLAY
    private val music = SettingsCategory.MUSIC
    private val notifications = SettingsCategory.NOTIFICATIONS
    private val voice = SettingsCategory.VOICE
    private val ai = SettingsCategory.AI
    private val vehicle = SettingsCategory.VEHICLE

    val all: List<SettingItem> = listOf(
        // Home screen
        ChoiceSetting(
            "start_section", home, R.string.settings_start_section, R.string.settings_start_section_desc,
            listOf(SettingOption(false, R.string.option_start_last), SettingOption(true, R.string.option_start_home)),
            { it.startOnHome }, LauncherSettings::setStartOnHome,
        ),
        WidgetSlotsSetting("home_widgets", home, R.string.settings_home_widgets, R.string.settings_home_widgets_desc, R.string.settings_home_widgets_summary),
        CalendarsSetting(
            "widget_calendars", home, R.string.settings_widget_calendars, R.string.settings_widget_calendars_desc,
            R.string.settings_shown_summary,
        ),
        PhoneNote("weather_note", home, R.string.weather_title, R.string.settings_weather_car_desc, widget = WidgetType.WEATHER),
        // The prayer times widget and the Azan
        ChoiceSetting(
            "prayer_method", home, R.string.settings_prayer_method, R.string.settings_prayer_method_desc,
            listOf(
                SettingOption(PrayerMethod.EGYPTIAN, R.string.option_prayer_egyptian),
                SettingOption(PrayerMethod.UMM_AL_QURA, R.string.option_prayer_umm_al_qura),
                SettingOption(PrayerMethod.MWL, R.string.option_prayer_mwl),
                SettingOption(PrayerMethod.ISNA, R.string.option_prayer_isna),
                SettingOption(PrayerMethod.KARACHI, R.string.option_prayer_karachi),
            ),
            { it.prayerMethod }, LauncherSettings::setPrayerMethod, more = true,
        ),
        ChoiceSetting(
            "asr_juristic", home, R.string.settings_asr, R.string.settings_asr_desc,
            listOf(SettingOption(AsrJuristic.SHAFII, R.string.option_asr_shafii), SettingOption(AsrJuristic.HANAFI, R.string.option_asr_hanafi)),
            { it.asrJuristic }, LauncherSettings::setAsrJuristic, more = true,
        ),
        ChoiceSetting(
            "prayer_city", home, R.string.settings_prayer_city, R.string.settings_prayer_city_desc,
            PrayerCity.entries.map { SettingOption(it, it.label) },
            { it.prayerCity }, LauncherSettings::setPrayerCity, more = true,
        ),

        // Display
        ChoiceSetting(
            "theme", display, R.string.settings_theme, R.string.settings_theme_desc,
            listOf(
                SettingOption(ThemeMode.AUTO, R.string.option_auto),
                SettingOption(ThemeMode.DAY, R.string.option_day),
                SettingOption(ThemeMode.NIGHT, R.string.option_night),
            ),
            { it.themeMode }, LauncherSettings::setThemeMode,
        ),
        ChoiceSetting(
            "ambient_theme", display, R.string.settings_ambient_theme, R.string.settings_ambient_theme_desc,
            listOf(
                SettingOption(AmbientTheme.OFF, R.string.option_off),
                SettingOption(AmbientTheme.TIME_OF_DAY, R.string.option_ambient_time_of_day),
                SettingOption(AmbientTheme.RAMADAN, R.string.option_ambient_ramadan),
                SettingOption(AmbientTheme.BOTH, R.string.option_ambient_both),
            ),
            { it.ambientTheme }, LauncherSettings::setAmbientTheme,
        ),
        ChoiceSetting(
            "ramadan_offset", display, R.string.settings_ramadan_offset, R.string.settings_ramadan_offset_desc,
            listOf(
                SettingOption(RamadanOffset.EARLIER, R.string.option_day_earlier),
                SettingOption(RamadanOffset.NONE, R.string.option_ramadan_as_calendar),
                SettingOption(RamadanOffset.LATER, R.string.option_day_later),
            ),
            { it.ramadanOffset }, LauncherSettings::setRamadanOffset, more = true,
        ),
        ChoiceSetting(
            "app_bar", display, R.string.settings_app_bar, R.string.settings_app_bar_desc,
            listOf(
                SettingOption(BarPosition.AUTO, R.string.option_auto),
                SettingOption(BarPosition.LEFT, R.string.option_bar_side),
                SettingOption(BarPosition.BOTTOM, R.string.option_bottom),
            ),
            { it.barPosition }, LauncherSettings::setBarPosition,
        ),
        ChoiceSetting(
            "driver_side", display, R.string.settings_driver_side, R.string.settings_driver_side_desc,
            listOf(
                SettingOption(DriverSide.AUTO, R.string.option_auto),
                SettingOption(DriverSide.LEFT, R.string.option_left),
                SettingOption(DriverSide.RIGHT, R.string.option_right),
            ),
            { it.driverSide }, LauncherSettings::setDriverSide, more = true,
        ),
        ChoiceSetting(
            "ui_size", display, R.string.settings_ui_size, R.string.settings_ui_size_desc,
            listOf(
                SettingOption(UiSize.SMALLER, R.string.option_size_smaller),
                SettingOption(UiSize.AUTO, R.string.option_auto),
                SettingOption(UiSize.LARGER, R.string.option_size_larger),
                SettingOption(UiSize.LARGEST, R.string.option_size_largest),
            ),
            { it.uiSize }, LauncherSettings::setUiSize,
        ),
        RailLayoutSetting("rail_layout", display, R.string.settings_rail_layout, R.string.settings_rail_layout_desc, R.string.settings_shown_summary),
        ChoiceSetting(
            "clock", display, R.string.settings_clock, R.string.settings_clock_desc,
            listOf(
                SettingOption(ClockStyle.AUTO, R.string.option_clock_auto),
                SettingOption(ClockStyle.H24, R.string.option_clock_24),
                SettingOption(ClockStyle.H12, R.string.option_clock_12),
                SettingOption(ClockStyle.HIDDEN, R.string.option_hide),
            ),
            { it.clockStyle }, LauncherSettings::setClockStyle,
        ),
        ChoiceSetting(
            "date", display, R.string.settings_date, R.string.settings_date_desc,
            listOf(
                SettingOption(DateStyle.SHORT, R.string.option_date_short),
                SettingOption(DateStyle.LONG, R.string.option_date_long),
                SettingOption(DateStyle.NUMERIC, R.string.option_date_numeric),
                SettingOption(DateStyle.HIDDEN, R.string.option_hide),
            ),
            { it.dateStyle }, LauncherSettings::setDateStyle,
        ),
        ChoiceSetting(
            "bell", display, R.string.settings_bell, R.string.settings_bell_desc, shownHidden, { it.showBell }, LauncherSettings::setShowBell, more = true,
            refuse = { settings, show -> if (show) null else NotificationsWayIn.refuseHidingBell(settings) },
        ),
        ChoiceSetting(
            "phone_status", display, R.string.settings_phone_status, R.string.settings_phone_status_desc, shownHidden,
            { it.showPhoneStatus }, LauncherSettings::setShowPhoneStatus, more = true,
        ),

        // Music
        ChoiceSetting("auto_play", music, R.string.settings_auto_play, R.string.settings_auto_play_desc, onOff, { it.autoPlay }, LauncherSettings::setAutoPlay),
        ChoiceSetting(
            "car_audio_mode", music, R.string.settings_car_audio, R.string.settings_car_audio_desc,
            listOf(
                SettingOption(CarAudioMode.AUTO, R.string.option_auto),
                SettingOption(CarAudioMode.BLUETOOTH, R.string.option_car_audio_bluetooth),
                SettingOption(CarAudioMode.PROJECTION, R.string.option_car_audio_projection),
            ),
            { it.carAudioMode }, LauncherSettings::setCarAudioMode,
        ),
        ChoiceSetting(
            "video_on_car", music, R.string.settings_video_on_car, R.string.settings_video_on_car_desc, onOff,
            { it.videoOnCar }, LauncherSettings::setVideoOnCar,
        ),
        AppsSetting(
            "bar_apps", music, R.string.settings_bar_apps, R.string.settings_bar_apps_desc, R.string.settings_pinned_summary,
            R.string.settings_no_apps,
            { context, _ -> MediaApps.installed(context) },
            { it.pinnedApps }, listedMeansSelected = true, LauncherSettings::togglePinned,
            note = R.string.settings_bar_apps_note,
        ),


        // Notifications and calls
        ChoiceSetting("quiet_mode", notifications, R.string.settings_quiet_mode, R.string.settings_quiet_mode_desc, onOff, { it.quietMode }, LauncherSettings::setQuietMode),
        ChoiceSetting(
            "notification_privacy", notifications, R.string.settings_notification_privacy, R.string.settings_notification_privacy_desc,
            listOf(
                SettingOption(NotificationPrivacy.AUTO, R.string.option_auto),
                SettingOption(NotificationPrivacy.OFF, R.string.option_off),
                SettingOption(NotificationPrivacy.ON, R.string.option_on),
            ),
            { it.notificationPrivacy }, LauncherSettings::setNotificationPrivacy,
        ),
        AppsSetting(
            "notification_apps", notifications, R.string.settings_notification_apps, R.string.settings_notification_apps_desc,
            R.string.settings_allowed_summary, R.string.settings_no_notification_apps,
            { _, settings -> settings.notificationApps.value },
            { it.notificationHiddenApps }, listedMeansSelected = false, LauncherSettings::toggleNotificationApp,
        ),
        MutedChatsSetting("muted_chats", notifications, R.string.settings_muted_chats, R.string.settings_muted_chats_desc, R.string.settings_muted_summary),
        ChoiceSetting(
            "contact_names", notifications, R.string.settings_contact_names, R.string.settings_contact_names_desc,
            listOf(
                SettingOption(NameOrder.FIRST_LAST, R.string.option_first_last),
                SettingOption(NameOrder.LAST_FIRST, R.string.option_last_first),
            ),
            { it.nameOrder }, LauncherSettings::setNameOrder,
        ),
        ChoiceSetting(
            "notification_groups", notifications, R.string.settings_notification_groups, R.string.settings_notification_groups_desc, shownHidden,
            { it.notificationGroups }, LauncherSettings::setNotificationGroups, more = true,
        ),
        ChoiceSetting(
            "read_messages", notifications, R.string.settings_read_messages, R.string.settings_read_messages_desc,
            listOf(
                SettingOption(ReadMessages.OFF, R.string.option_off),
                SettingOption(ReadMessages.ANNOUNCE, R.string.option_read_announce),
                SettingOption(ReadMessages.READ_REPLY, R.string.option_read_reply),
            ),
            { it.readMessages }, LauncherSettings::setReadMessages,
        ),
        AppsSetting(
            "read_messages_apps", notifications, R.string.settings_read_messages_apps, R.string.settings_read_messages_apps_desc,
            R.string.settings_allowed_summary, R.string.settings_no_notification_apps,
            // The chat apps of the phone, and any app that sent a notification
            { context, settings ->
                (com.simoneluconi.betterauto.notifications.MessageText.DefaultApps + settings.readAloudApps.value + settings.notificationApps.value)
                    .distinct().filter { runCatching { context.packageManager.getPackageInfo(it, 0) }.isSuccess }
            },
            { it.readAloudApps }, listedMeansSelected = true, LauncherSettings::toggleReadAloudApp,
        ),
        ChoiceSetting(
            "announce_calls", notifications, R.string.settings_announce_calls, R.string.settings_announce_calls_desc, onOff,
            { it.announceCalls }, LauncherSettings::setAnnounceCalls,
        ),
        ChoiceSetting(
            "auto_reply", notifications, R.string.settings_auto_reply, R.string.settings_auto_reply_desc, onOff,
            { it.autoReply }, LauncherSettings::setAutoReply,
        ),
        PhoneNote("auto_reply_text_note", notifications, R.string.settings_auto_reply_text, R.string.settings_auto_reply_text_car_desc),

        // ETA updates after "send my ETA to…" (voice/EtaUpdates)
        ChoiceSetting(
            "eta_updates", notifications, R.string.settings_eta_updates, R.string.settings_eta_updates_desc, onOff,
            { it.etaUpdates }, LauncherSettings::setEtaUpdates,
        ),

        // Voice
        ChoiceSetting(
            "voice_language", voice, R.string.language_voice, R.string.settings_voice_language_desc,
            listOf(
                SettingOption(VoiceLanguage.AUTO, R.string.option_auto),
                SettingOption(VoiceLanguage.ENGLISH, R.string.option_language_english),
                SettingOption(VoiceLanguage.ARABIC, R.string.option_language_arabic),
            ),
            { it.voiceLanguage }, LauncherSettings::setVoiceLanguage,
        ),
        ChoiceSetting(
            "spoken_voice", voice, R.string.settings_spoken_voice, R.string.settings_spoken_voice_desc,
            listOf(
                SettingOption(SpokenVoice.AUTONOE, R.string.option_voice_autonoe),
                SettingOption(SpokenVoice.SORAYA, R.string.option_voice_soraya),
                SettingOption(SpokenVoice.NADINE, R.string.option_voice_nadine),
                SettingOption(SpokenVoice.PHONE, R.string.option_voice_phone),
            ),
            { it.spokenVoice }, LauncherSettings::setSpokenVoice,
        ),
        ChoiceSetting("wake_phrase", voice, R.string.settings_wake_phrase, R.string.settings_wake_phrase_desc, onOff, { it.wakePhrase }, LauncherSettings::setWakePhrase),
        ChoiceSetting(
            "wake_sensitivity", voice, R.string.settings_wake_sensitivity, R.string.settings_wake_sensitivity_desc,
            listOf(
                SettingOption(WakeSensitivity.STRICT, R.string.option_wake_strict),
                SettingOption(WakeSensitivity.NORMAL, R.string.option_wake_normal),
                SettingOption(WakeSensitivity.EAGER, R.string.option_wake_eager),
            ),
            { it.wakeSensitivity }, LauncherSettings::setWakeSensitivity, more = true,
        ),
        ChoiceSetting("voice_enabled", voice, R.string.settings_voice, R.string.settings_voice_desc, onOff, { it.voiceEnabled }, LauncherSettings::setVoiceEnabled),
        ChoiceSetting(
            "azan", voice, R.string.settings_azan, R.string.settings_azan_desc,
            listOf(
                SettingOption(AzanSound.SPOKEN, R.string.option_azan_spoken),
                SettingOption(AzanSound.CHIME, R.string.option_azan_chime),
                SettingOption(AzanSound.OFF, R.string.option_off),
            ),
            { it.azanSound }, LauncherSettings::setAzanSound,
        ),
        ChoiceSetting(
            "voice_microphone", voice, R.string.settings_voice_microphone, R.string.settings_voice_microphone_desc,
            // CAR is stored as before: it already meant the car's microphone when there is one, else the phone's
            listOf(SettingOption(MicSource.CAR, R.string.option_auto), SettingOption(MicSource.PHONE, R.string.option_mic_phone)),
            { it.voiceMicrophone }, LauncherSettings::setVoiceMicrophone,
        ),
        ChoiceSetting("voice_replies", voice, R.string.settings_voice_replies, R.string.settings_voice_replies_desc, onOff, { it.voiceReplies }, LauncherSettings::setVoiceReplies),
        PhoneNote("driver_name_note", voice, R.string.settings_driver_name, R.string.settings_driver_name_car_desc),
        ChoiceSetting("mic_button", voice, R.string.settings_mic_button, R.string.settings_mic_button_desc, shownHidden, { it.showMicButton }, LauncherSettings::setShowMicButton),
        // The driving assistant's spoken words
        ChoiceSetting("assist_brief", voice, R.string.settings_assist_brief, R.string.settings_assist_brief_desc, onOff, { it.assistBrief }, LauncherSettings::setAssistBrief),
        ChoiceSetting("assist_rest", voice, R.string.settings_assist_rest, R.string.settings_assist_rest_desc, onOff, { it.assistRest }, LauncherSettings::setAssistRest),
        ChoiceSetting("assist_drowsy", voice, R.string.settings_assist_drowsy, R.string.settings_assist_drowsy_desc, onOff, { it.assistDrowsy }, LauncherSettings::setAssistDrowsy),
        ChoiceSetting("assist_news_brief", voice, R.string.settings_assist_news_brief, R.string.settings_assist_news_brief_desc, onOff, { it.assistNewsBrief }, LauncherSettings::setAssistNewsBrief, more = true),

        // AI: the online assistant; its keys are typed on the phone
        ChoiceSetting(
            "voice_brain", ai, R.string.settings_voice_brain, R.string.settings_voice_brain_desc,
            listOf(
                SettingOption(VoiceBrain.AUTO, R.string.option_auto),
                SettingOption(VoiceBrain.ONLINE, R.string.option_brain_online),
                SettingOption(VoiceBrain.OFFLINE, R.string.option_brain_offline),
            ),
            { it.voiceBrain }, LauncherSettings::setVoiceBrain,
        ),
        ChoiceSetting(
            "claude_model", ai, R.string.settings_claude_model, R.string.settings_claude_model_desc,
            listOf(
                SettingOption(ClaudeModel.HAIKU, R.string.option_claude_haiku),
                SettingOption(ClaudeModel.SONNET, R.string.option_claude_sonnet),
                SettingOption(ClaudeModel.OPUS, R.string.option_claude_opus),
            ),
            { it.claudeModel }, LauncherSettings::setClaudeModel, more = true,
        ),
        ChoiceSetting(
            "stt_model", ai, R.string.settings_stt_model, R.string.settings_stt_model_desc,
            listOf(SettingOption(SttModel.FLASH_LITE, R.string.option_stt_flash_lite), SettingOption(SttModel.FLASH, R.string.option_stt_flash)),
            { it.sttModel }, LauncherSettings::setSttModel, more = true,
        ),
        // One voice, shown in two groups: the one picked is selected in its own group
        ChoiceSetting(
            "gemini_voice_female", ai, R.string.settings_gemini_voice_female, R.string.settings_gemini_voice_female_desc,
            GeminiVoice.entries.filter { it.female }.map { SettingOption(it, geminiVoiceLabel(it)) },
            { it.geminiVoice }, LauncherSettings::setGeminiVoice, more = true,
        ),
        ChoiceSetting(
            "gemini_voice_male", ai, R.string.settings_gemini_voice_male, R.string.settings_gemini_voice_male_desc,
            GeminiVoice.entries.filter { !it.female }.map { SettingOption(it, geminiVoiceLabel(it)) },
            { it.geminiVoice }, LauncherSettings::setGeminiVoice, more = true,
        ),
        PhoneNote("ai_keys_note", ai, R.string.settings_ai_keys, R.string.settings_ai_keys_car_desc),

        // Map
        ChoiceSetting(
            "map_orientation", SettingsCategory.MAP, R.string.settings_map_orientation, R.string.settings_map_orientation_desc,
            listOf(
                SettingOption(MapOrientation.HEADING, R.string.option_map_heading),
                SettingOption(MapOrientation.NORTH, R.string.option_map_north),
            ),
            { it.mapOrientation }, LauncherSettings::setMapOrientation,
        ),
        ChoiceSetting(
            "car_icon", SettingsCategory.MAP, R.string.settings_car_icon, R.string.settings_car_icon_desc,
            CarIcon.entries.map { SettingOption(it, carIconLabel(it)) },
            { it.carIcon }, LauncherSettings::setCarIcon,
        ),
        ChoiceSetting(
            "map_zoom", SettingsCategory.MAP, R.string.settings_map_zoom, R.string.settings_map_zoom_desc,
            listOf(
                SettingOption(MapZoom.CLOSE, R.string.option_map_close),
                SettingOption(MapZoom.MEDIUM, R.string.option_map_medium),
                SettingOption(MapZoom.FAR, R.string.option_map_far),
            ),
            { it.mapZoom }, LauncherSettings::setMapZoom,
        ),
        ChoiceSetting(
            "map_auto_zoom", SettingsCategory.MAP, R.string.settings_map_auto_zoom, R.string.settings_map_auto_zoom_desc, onOff,
            { it.mapAutoZoom }, LauncherSettings::setMapAutoZoom,
        ),
        ChoiceSetting(
            "map_nav_tilt", SettingsCategory.MAP, R.string.settings_map_nav_tilt, R.string.settings_map_nav_tilt_desc, onOff,
            { it.mapNavTilt }, LauncherSettings::setMapNavTilt,
        ),
        ChoiceSetting(
            "map_3d_buildings", SettingsCategory.MAP, R.string.settings_map_3d_buildings, R.string.settings_map_3d_buildings_desc, onOff,
            { it.map3dBuildings }, LauncherSettings::setMap3dBuildings, more = true,
        ),
        ChoiceSetting(
            "speed_limit", SettingsCategory.MAP, R.string.settings_speed_limit, R.string.settings_speed_limit_desc, shownHidden,
            { it.showSpeedLimit }, LauncherSettings::setShowSpeedLimit,
        ),
        ChoiceSetting(
            "unknown_limit", SettingsCategory.MAP, R.string.settings_unknown_limit, R.string.settings_unknown_limit_desc,
            listOf(
                SettingOption(UnknownLimit.GUESS, R.string.option_limit_guess),
                SettingOption(UnknownLimit.FIXED, R.string.option_limit_fixed),
                SettingOption(UnknownLimit.OFF, R.string.option_off),
            ),
            { it.unknownLimit }, LauncherSettings::setUnknownLimit,
        ),
        ChoiceSetting(
            "fixed_limit", SettingsCategory.MAP, R.string.settings_fixed_limit, R.string.settings_fixed_limit_desc,
            FixedLimit.entries.map { SettingOption(it, fixedLimitLabel(it)) },
            { it.fixedLimit }, LauncherSettings::setFixedLimit, more = true,
        ),
        ChoiceSetting(
            "map_speed", SettingsCategory.MAP, R.string.settings_map_speed, R.string.settings_map_speed_desc, shownHidden,
            { it.mapShowSpeed }, LauncherSettings::setMapShowSpeed,
        ),
        ChoiceSetting(
            "junction_view", SettingsCategory.MAP, R.string.settings_junction_view, R.string.settings_junction_view_desc, onOff,
            { it.junctionView }, LauncherSettings::setJunctionView,
        ),
        ChoiceSetting(
            "route_strip", SettingsCategory.MAP, R.string.settings_route_strip, R.string.settings_route_strip_desc, shownHidden,
            { it.routeStrip }, LauncherSettings::setRouteStrip,
        ),
        ChoiceSetting(
            "arrival_parking", SettingsCategory.MAP, R.string.settings_arrival_parking, R.string.settings_arrival_parking_desc, onOff,
            { it.arrivalParking }, LauncherSettings::setArrivalParking,
        ),
        ChoiceSetting(
            "assist_speed", SettingsCategory.MAP, R.string.settings_assist_speed, R.string.settings_assist_speed_desc, onOff,
            { it.assistSpeed }, LauncherSettings::setAssistSpeed,
        ),
        ChoiceSetting(
            "assist_cameras", SettingsCategory.MAP, R.string.settings_assist_cameras, R.string.settings_assist_cameras_desc, onOff,
            { it.assistCameras }, LauncherSettings::setAssistCameras,
        ),
        ChoiceSetting(
            "tour_guide", SettingsCategory.MAP, R.string.settings_tour_guide, R.string.settings_tour_guide_desc,
            listOf(
                SettingOption(TourGuideMode.OFF, R.string.option_off),
                SettingOption(TourGuideMode.ON, R.string.option_on),
                SettingOption(TourGuideMode.LONG_TRIPS, R.string.option_tour_guide_long),
            ),
            { it.tourGuide }, LauncherSettings::setTourGuide,
        ),
        ChoiceSetting(
            "hazard_reports", SettingsCategory.MAP, R.string.settings_hazard_reports, R.string.settings_hazard_reports_desc, onOff,
            { it.hazardReports }, LauncherSettings::setHazardReports,
        ),
        ChoiceSetting(
            "hazard_warnings", SettingsCategory.MAP, R.string.settings_hazard_warnings, R.string.settings_hazard_warnings_desc, onOff,
            { it.hazardWarnings }, LauncherSettings::setHazardWarnings,
        ),
        ChoiceSetting(
            "guidance_voice", SettingsCategory.MAP, R.string.settings_guidance_voice, R.string.settings_guidance_voice_desc,
            listOf(
                SettingOption(GuidanceVoice.FULL, R.string.option_guidance_full),
                SettingOption(GuidanceVoice.ALERTS, R.string.option_guidance_alerts),
                SettingOption(GuidanceVoice.MUTE, R.string.option_guidance_mute),
            ),
            { it.guidanceVoice }, LauncherSettings::setGuidanceVoice,
        ),
        ChoiceSetting(
            "traffic_reroute", SettingsCategory.MAP, R.string.settings_traffic_reroute, R.string.settings_traffic_reroute_desc,
            listOf(
                SettingOption(TrafficReroute.ASK, R.string.option_traffic_ask),
                SettingOption(TrafficReroute.SWITCH, R.string.option_traffic_switch),
                SettingOption(TrafficReroute.OFF, R.string.option_off),
            ),
            { it.trafficReroute }, LauncherSettings::setTrafficReroute,
        ),
        ChoiceSetting(
            "traffic_faster_by", SettingsCategory.MAP, R.string.settings_traffic_faster_by, R.string.settings_traffic_faster_by_desc,
            listOf(
                SettingOption(FasterBy.MIN_3, R.string.option_minutes_3),
                SettingOption(FasterBy.MIN_5, R.string.option_minutes_5),
                SettingOption(FasterBy.MIN_10, R.string.option_minutes_10),
            ),
            { it.trafficFasterBy }, LauncherSettings::setTrafficFasterBy, more = true,
        ),
        ChoiceSetting(
            "route_traffic", SettingsCategory.MAP, R.string.settings_route_traffic, R.string.settings_route_traffic_desc, onOff,
            { it.routeTraffic }, LauncherSettings::setRouteTraffic, more = true,
        ),
        ChoiceSetting(
            "lane_guidance", SettingsCategory.MAP, R.string.settings_lane_guidance, R.string.settings_lane_guidance_desc, onOff,
            { it.laneGuidance }, LauncherSettings::setLaneGuidance, more = true,
        ),
        ChoiceSetting(
            "assist_rain", SettingsCategory.MAP, R.string.settings_assist_rain, R.string.settings_assist_rain_desc, onOff,
            { it.assistRain }, LauncherSettings::setAssistRain,
        ),

        // Vehicle and units
        ChoiceSetting(
            "units", vehicle, R.string.settings_units, R.string.settings_units_desc,
            listOf(
                SettingOption(UnitSystem.AUTO, R.string.option_auto),
                SettingOption(UnitSystem.METRIC, R.string.option_metric),
                SettingOption(UnitSystem.IMPERIAL, R.string.option_imperial),
            ),
            { it.unitSystem }, LauncherSettings::setUnitSystem,
        ),
        ChoiceSetting(
            "temperature_unit", vehicle, R.string.settings_temperature_unit, R.string.settings_temperature_unit_desc,
            listOf(
                SettingOption(TemperatureUnit.AUTO, R.string.option_auto),
                SettingOption(TemperatureUnit.CELSIUS, R.string.option_celsius),
                SettingOption(TemperatureUnit.FAHRENHEIT, R.string.option_fahrenheit),
            ),
            { it.temperatureUnit }, LauncherSettings::setTemperatureUnit,
        ),
        ChoiceSetting(
            "page_car", vehicle, R.string.settings_page_car, R.string.settings_page_car_desc,
            listOf(
                SettingOption(PageCar.COUPE, R.string.option_page_car_coupe),
                SettingOption(PageCar.MUSCLE, R.string.option_page_car_muscle),
                SettingOption(PageCar.RACER, R.string.option_page_car_racer),
            ),
            { it.pageCar }, LauncherSettings::setPageCar,
        ),
        ChoiceSetting("engine_light", vehicle, R.string.settings_engine_light, R.string.settings_engine_light_desc, shownHidden, { it.showEngineLight }, LauncherSettings::setShowEngineLight),
        ChoiceSetting("assist_fuel", vehicle, R.string.settings_assist_fuel, R.string.settings_assist_fuel_desc, onOff, { it.assistFuel }, LauncherSettings::setAssistFuel),
        ChoiceSetting(
            "keep_cabin", vehicle, R.string.settings_keep_cabin, R.string.settings_keep_cabin_desc,
            listOf(SettingOption(0, R.string.option_off), SettingOption(LauncherSettings.KEEP_CABIN_SMART, R.string.option_keep_smart)) + (21..25).map { SettingOption(it, KeepCabinLabels.getValue(it)) },
            { it.keepCabin }, LauncherSettings::setKeepCabin,
        ),
        ChoiceSetting("auto_climate", vehicle, R.string.settings_auto_climate, R.string.settings_auto_climate_desc, onOff, { it.autoClimate }, LauncherSettings::setAutoClimate),
        ChoiceSetting(
            "assist_fuel_reserve", vehicle, R.string.settings_assist_fuel_reserve, R.string.settings_assist_fuel_reserve_desc,
            listOf(
                SettingOption(FuelReserve.LOW, R.string.option_fuel_reserve_low),
                SettingOption(FuelReserve.NORMAL, R.string.option_fuel_reserve_normal),
                SettingOption(FuelReserve.HIGH, R.string.option_fuel_reserve_high),
            ),
            { it.fuelReserve }, LauncherSettings::setFuelReserve, more = true,
        ),
        ChoiceSetting("assist_parked", vehicle, R.string.settings_assist_parked, R.string.settings_assist_parked_desc, onOff, { it.assistParked }, LauncherSettings::setAssistParked),
        ChoiceSetting(
            "assist_parked_notify", vehicle, R.string.settings_assist_parked_notify, R.string.settings_assist_parked_notify_desc, onOff,
            { it.assistParkedNotify }, LauncherSettings::setAssistParkedNotify, more = true,
        ),
        // Car care: tyres, service, the trip log; the service items and the fuel price are typed on the phone
        ChoiceSetting("care_tires", vehicle, R.string.settings_care_tires, R.string.settings_care_tires_desc, onOff, { it.careTires }, LauncherSettings::setCareTires),
        ChoiceSetting(
            "care_tire_threshold", vehicle, R.string.settings_care_tire_threshold, R.string.settings_care_tire_threshold_desc,
            listOf(
                SettingOption(TireThreshold.BAR_1_8, R.string.option_tire_1_8),
                SettingOption(TireThreshold.BAR_2_0, R.string.option_tire_2_0),
                SettingOption(TireThreshold.BAR_2_2, R.string.option_tire_2_2),
                SettingOption(TireThreshold.BAR_2_4, R.string.option_tire_2_4),
            ),
            { it.tireThreshold }, LauncherSettings::setTireThreshold, more = true,
        ),
        ChoiceSetting("care_service", vehicle, R.string.settings_care_service, R.string.settings_care_service_desc, onOff, { it.careService }, LauncherSettings::setCareService),
        ChoiceSetting("care_trips", vehicle, R.string.settings_care_trips, R.string.settings_care_trips_desc, onOff, { it.careTrips }, LauncherSettings::setCareTrips),
        ChoiceSetting("care_score_voice", vehicle, R.string.settings_care_score, R.string.settings_care_score_desc, onOff, { it.careScoreVoice }, LauncherSettings::setCareScoreVoice),
        ChoiceSetting(
            "history_keep", vehicle, R.string.settings_history, R.string.settings_history_desc,
            listOf(
                SettingOption(HistoryKeep.OFF, R.string.option_off),
                SettingOption(HistoryKeep.DAYS_30, R.string.option_history_30),
                SettingOption(HistoryKeep.DAYS_90, R.string.option_history_90),
                SettingOption(HistoryKeep.DAYS_365, R.string.option_history_365),
            ),
            { it.historyKeep }, LauncherSettings::setHistoryKeep,
        ),
        PhoneNote("care_note", vehicle, R.string.care_title, R.string.settings_care_car_desc),

        // Smart home: linked and chosen on the phone
        PhoneNote("smart_home_note", SettingsCategory.SMART_HOME, R.string.smarthome_title, R.string.settings_smart_home_car_desc),

        // Advanced
        ChoiceSetting(
            "unknown_audio", SettingsCategory.ADVANCED, R.string.settings_unknown_audio, R.string.settings_unknown_audio_desc, onOff,
            { it.unknownAudio }, LauncherSettings::setUnknownAudio,
        ),
        ChoiceSetting("debug_overlay", SettingsCategory.ADVANCED, R.string.settings_debug, R.string.settings_debug_desc, onOff, { it.debugOverlay }, LauncherSettings::setDebugOverlay),
    )

    /** A category's settings on one surface, in the catalog's order. */
    fun items(category: SettingsCategory, surface: SettingsSurface): List<SettingItem> =
        all.filter { it.category == category && surface in it.surfaces }

    /** The categories with something to show in the car. */
    fun carCategories(): List<SettingsCategory> = SettingsCategory.entries.filter { items(it, SettingsSurface.CAR).isNotEmpty() }
}

/** The voices' names (proper names, the same in every language). */
private fun geminiVoiceLabel(voice: GeminiVoice): Int = when (voice) {
    GeminiVoice.ZEPHYR -> R.string.gemini_voice_zephyr
    GeminiVoice.KORE -> R.string.gemini_voice_kore
    GeminiVoice.LEDA -> R.string.gemini_voice_leda
    GeminiVoice.AOEDE -> R.string.gemini_voice_aoede
    GeminiVoice.CALLIRRHOE -> R.string.gemini_voice_callirrhoe
    GeminiVoice.AUTONOE -> R.string.gemini_voice_autonoe
    GeminiVoice.DESPINA -> R.string.gemini_voice_despina
    GeminiVoice.ERINOME -> R.string.gemini_voice_erinome
    GeminiVoice.LAOMEDEIA -> R.string.gemini_voice_laomedeia
    GeminiVoice.ACHERNAR -> R.string.gemini_voice_achernar
    GeminiVoice.GACRUX -> R.string.gemini_voice_gacrux
    GeminiVoice.PULCHERRIMA -> R.string.gemini_voice_pulcherrima
    GeminiVoice.VINDEMIATRIX -> R.string.gemini_voice_vindemiatrix
    GeminiVoice.SULAFAT -> R.string.gemini_voice_sulafat
    GeminiVoice.PUCK -> R.string.gemini_voice_puck
    GeminiVoice.CHARON -> R.string.gemini_voice_charon
    GeminiVoice.FENRIR -> R.string.gemini_voice_fenrir
    GeminiVoice.ORUS -> R.string.gemini_voice_orus
    GeminiVoice.ENCELADUS -> R.string.gemini_voice_enceladus
    GeminiVoice.IAPETUS -> R.string.gemini_voice_iapetus
    GeminiVoice.UMBRIEL -> R.string.gemini_voice_umbriel
    GeminiVoice.ALGIEBA -> R.string.gemini_voice_algieba
    GeminiVoice.ALGENIB -> R.string.gemini_voice_algenib
    GeminiVoice.RASALGETHI -> R.string.gemini_voice_rasalgethi
    GeminiVoice.ALNILAM -> R.string.gemini_voice_alnilam
    GeminiVoice.SCHEDAR -> R.string.gemini_voice_schedar
    GeminiVoice.ACHIRD -> R.string.gemini_voice_achird
    GeminiVoice.ZUBENELGENUBI -> R.string.gemini_voice_zubenelgenubi
    GeminiVoice.SADACHBIA -> R.string.gemini_voice_sadachbia
    GeminiVoice.SADALTAGER -> R.string.gemini_voice_sadaltager
}

/** The fixed limits, as the sign says them (km/h). */
private fun fixedLimitLabel(limit: FixedLimit): Int = when (limit) {
    FixedLimit.KMH_60 -> R.string.option_limit_60
    FixedLimit.KMH_80 -> R.string.option_limit_80
    FixedLimit.KMH_90 -> R.string.option_limit_90
    FixedLimit.KMH_100 -> R.string.option_limit_100
    FixedLimit.KMH_120 -> R.string.option_limit_120
}

/** The name of each look of the car on the map, in the settings and in the map's own choice. */
fun carIconLabel(icon: CarIcon): Int = when (icon) {
    CarIcon.ARROW -> R.string.option_car_icon_arrow
    CarIcon.CAR -> R.string.option_car_icon_car
    CarIcon.SUV -> R.string.option_car_icon_suv
    CarIcon.SPORT -> R.string.option_car_icon_sport
    CarIcon.SUV_WHITE -> R.string.option_car_icon_suv_white
    CarIcon.COUPE -> R.string.option_page_car_coupe
    CarIcon.MUSCLE -> R.string.option_page_car_muscle
    CarIcon.RACER -> R.string.option_page_car_racer
}

/** The "Keep the cabin at" chips. */
private val KeepCabinLabels = mapOf(
    21 to R.string.option_keep_21, 22 to R.string.option_keep_22, 23 to R.string.option_keep_23,
    24 to R.string.option_keep_24, 25 to R.string.option_keep_25,
)
