package com.simoneluconi.betterauto.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.simoneluconi.betterauto.assist.FuelReserve
import com.simoneluconi.betterauto.map.nav.FasterBy
import com.simoneluconi.betterauto.map.nav.TrafficReroute
import com.simoneluconi.betterauto.carcare.TireThreshold
import com.simoneluconi.betterauto.guide.TourGuideMode
import com.simoneluconi.betterauto.history.HistoryKeep
import com.simoneluconi.betterauto.car.TemperatureUnit
import com.simoneluconi.betterauto.car.UnitSystem
import com.simoneluconi.betterauto.prayer.AsrJuristic
import com.simoneluconi.betterauto.prayer.AzanSound
import com.simoneluconi.betterauto.prayer.PrayerCity
import com.simoneluconi.betterauto.prayer.PrayerMethod
import com.simoneluconi.betterauto.prayer.RamadanOffset
import com.simoneluconi.betterauto.ui.theme.AmbientTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs

enum class ThemeMode { AUTO, DAY, NIGHT }

/**
 * How the music reaches the car. BLUETOOTH: left on the phone's Bluetooth to the car (the car plays it as its own
 * Bluetooth music, shows the song in front of the driver, its wheel keys work); PROJECTION: moved or copied into
 * the session's audio stream; AUTO: Bluetooth whenever the phone has a Bluetooth audio link.
 */
enum class CarAudioMode { AUTO, BLUETOOTH, PROJECTION }

/** LEFT: beside the screen, on the driver's side (the name stays from before right-hand drive was handled). */
enum class BarPosition { AUTO, LEFT, BOTTOM }

/** Which side the driver sits: Auto follows the car (left when it says nothing). */
enum class DriverSide {
    AUTO, LEFT, RIGHT;

    /** True when the bar and the big home widget go on the right. */
    fun onRight(carSays: Boolean?): Boolean = when (this) {
        AUTO -> carSays == true
        LEFT -> false
        RIGHT -> true
    }
}

/** SMART_HOME shows the provider in [com.simoneluconi.betterauto.smarthome.SmartHome.screenProvider]. */
enum class Section { HOME, MUSIC, MAP, PHONE, VEHICLE, NOTIFICATIONS, SETTINGS, SMART_HOME, RADIO, MY_CAR }

/**
 * Kinds of home widget; what each one shows and when it is offered is in `ui/widgets/HomeWidgets`.
 * [takesParam]: only meaningful with a parameter (which smart-home group), never a blank default.
 */
enum class WidgetType(val takesParam: Boolean = false) { MUSIC, MAP, NOTIFICATIONS, CLOCK, CALENDAR, FAVORITES, WEATHER, SMART_HOME(takesParam = true), RADIO, PRAYER }

/** How contact names are written and sorted: "Mario Rossi" or "Rossi Mario". */
enum class NameOrder { FIRST_LAST, LAST_FIRST }

/** Whether notifications hide what they say: Auto follows who the car says is aboard. */
enum class NotificationPrivacy { AUTO, OFF, ON }

/** The map turns with the car (tilted, looking ahead) or keeps north at the top. */
enum class MapOrientation { HEADING, NORTH }

/**
 * How the car is drawn on the map: the navigation arrow, or one of the 3D cars ([CAR] the red sedan); [COUPE], [MUSCLE]
 * and [RACER] the driver's own models, as [PageCar] (the sports car when the build has no pictures of them).
 */
enum class CarIcon { ARROW, CAR, SUV, SPORT, SUV_WHITE, COUPE, MUSCLE, RACER }

/** The driver's own 3D car on the Vehicle page (assets/vehicle/page/<name in lower case>, scripts/render_model.py; local only). */
enum class PageCar { COUPE, MUSCLE, RACER }

/** How close the map starts and comes back to (MapLibre zoom levels); the knob still zooms from there. */
enum class MapZoom(val level: Double) { CLOSE(19.0), MEDIUM(17.0), FAR(16.0) }

/** What the navigation says: every instruction, only the arrivals (stops, destination), or nothing. */
enum class GuidanceVoice { FULL, ALERTS, MUTE }

/** The limit shown where the map data states none: guessed from the road's class, the driver's fixed one, or none. */
enum class UnknownLimit { GUESS, FIXED, OFF }

/** The driver's fixed limit for [UnknownLimit.FIXED], km/h. */
enum class FixedLimit(val kmh: Int) { KMH_60(60), KMH_80(80), KMH_90(90), KMH_100(100), KMH_120(120) }

/** New messages in the car: not read, only who wrote ("Message from Ahmed"), or read with a voice reply after. */
enum class ReadMessages { OFF, ANNOUNCE, READ_REPLY }

/** How big the car screen is drawn: [scale] times the density the car states (Auto: as it states). */
enum class UiSize(val scale: Double) { SMALLER(0.9), AUTO(1.0), LARGER(1.1), LARGEST(1.2) }

/**
 * Launcher preferences, persisted so the car screen comes back exactly as it was left.
 * Every setter saves immediately.
 */
class LauncherSettings private constructor(private val prefs: SharedPreferences) {
    private val _themeMode = MutableStateFlow(enumOf(KEY_THEME, ThemeMode.NIGHT))
    val themeMode: StateFlow<ThemeMode> = _themeMode

    private val _barPosition = MutableStateFlow(enumOf(KEY_BAR, BarPosition.AUTO))
    val barPosition: StateFlow<BarPosition> = _barPosition

    private val _driverSide = MutableStateFlow(enumOf(KEY_DRIVER_SIDE, DriverSide.AUTO))
    val driverSide: StateFlow<DriverSide> = _driverSide

    private val _uiSize = MutableStateFlow(enumOf(KEY_UI_SIZE, UiSize.AUTO))
    val uiSize: StateFlow<UiSize> = _uiSize

    init {
        // The fixed layouts (one, two or three widgets) before the free arrangement: started over, not carried on
        prefs.edit { for (key in OLD_HOME_KEYS) remove(key) }
    }

    private val _homes = ScreenShape.entries.associateWith { MutableStateFlow(loadHome(it)) }

    /**
     * The home's widgets for each kind of car screen, as the driver arranged them: a car with the other kind of
     * screen has its own, so changing car doesn't upset either. One never arranged follows the other, turned.
     */
    fun home(shape: ScreenShape): StateFlow<HomeArrangement> = fixedHomes.getValue(shape)

    private val fixedHomes = ScreenShape.entries.associateWith { MutableStateFlow(HomeArrangement.fixed(it)) }

    private val _homeShape = MutableStateFlow(enumOf(KEY_HOME_SHAPE, ScreenShape.LANDSCAPE))
    /** The kind of screen of the last car: what the phone edits first. */
    val homeShape: StateFlow<ScreenShape> = _homeShape

    private val _homeAreas = ScreenShape.entries.associateWith { MutableStateFlow(loadHomeArea(it)) }
    /** The home's area (design units) in the last car with each kind of screen: the phone draws it that shape. */
    fun homeArea(shape: ScreenShape): StateFlow<Pair<Float, Float>> = _homeAreas.getValue(shape)

    private val _section = MutableStateFlow(enumOf(KEY_SECTION, Section.HOME))
    val section: StateFlow<Section> = _section

    private val _musicPanel = MutableStateFlow(prefs.getBoolean(KEY_MUSIC_PANEL, true))
    /**
     * Music section: the music home and its sections with the mini player (true, the default) or the full-screen player
     * (false, opened from the mini player); the screen remembers how it was left.
     */
    val musicPanel: StateFlow<Boolean> = _musicPanel

    private val _musicTab = MutableStateFlow(prefs.getString(KEY_MUSIC_TAB, null))
    val musicTab: StateFlow<String?> = _musicTab

    private val _nameOrder = MutableStateFlow(enumOf(KEY_NAME_ORDER, NameOrder.FIRST_LAST))
    val nameOrder: StateFlow<NameOrder> = _nameOrder

    private val _phoneTab = MutableStateFlow(prefs.getString(KEY_PHONE_TAB, null))
    val phoneTab: StateFlow<String?> = _phoneTab

    private val _railLayout = MutableStateFlow(RailLayout.decode(prefs.getString(KEY_RAIL, null)))
    /** Order and place (bar, group, hidden) of the app bar's items. */
    val railLayout: StateFlow<List<RailEntry>> = _railLayout

    private val _clockStyle = MutableStateFlow(enumOf(KEY_CLOCK, ClockStyle.AUTO))
    val clockStyle: StateFlow<ClockStyle> = _clockStyle

    private val _dateStyle = MutableStateFlow(enumOf(KEY_DATE, DateStyle.SHORT))
    val dateStyle: StateFlow<DateStyle> = _dateStyle

    private val _mapOrientation = MutableStateFlow(enumOf(KEY_MAP_ORIENTATION, MapOrientation.HEADING))
    val mapOrientation: StateFlow<MapOrientation> = _mapOrientation
    private val _carIcon = MutableStateFlow(enumOf(KEY_CAR_ICON, CarIcon.ARROW))
    val carIcon: StateFlow<CarIcon> = _carIcon
    private val _pageCar = MutableStateFlow(enumOf(KEY_PAGE_CAR, PageCar.COUPE))
    val pageCar: StateFlow<PageCar> = _pageCar

    private val _mapZoom = MutableStateFlow(enumOf(KEY_MAP_ZOOM, MapZoom.MEDIUM))
    val mapZoom: StateFlow<MapZoom> = _mapZoom

    /** The map zooms out as the car goes faster. */
    private val _mapAutoZoom = boolFlow(KEY_MAP_AUTO_ZOOM, true)
    val mapAutoZoom: StateFlow<Boolean> = _mapAutoZoom

    /** The buildings stand up in 3D on the map, close in. */
    private val _map3dBuildings = boolFlow(KEY_MAP_3D_BUILDINGS, true)
    val map3dBuildings: StateFlow<Boolean> = _map3dBuildings

    /** The map tilts, looking ahead, while a route is followed (flat otherwise). */
    private val _mapNavTilt = boolFlow(KEY_MAP_NAV_TILT, true)
    val mapNavTilt: StateFlow<Boolean> = _mapNavTilt

    /** The speed limit of the road, on the map. */
    private val _showSpeedLimit = boolFlow(KEY_SHOW_SPEED_LIMIT, true)
    val showSpeedLimit: StateFlow<Boolean> = _showSpeedLimit

    /** Where the map data states no limit: a guess from the road's class (Egyptian defaults), a fixed one, or none. */
    private val _unknownLimit = MutableStateFlow(enumOf(KEY_UNKNOWN_LIMIT, UnknownLimit.GUESS))
    val unknownLimit: StateFlow<UnknownLimit> = _unknownLimit

    private val _fixedLimit = MutableStateFlow(enumOf(KEY_FIXED_LIMIT, FixedLimit.KMH_90))
    val fixedLimit: StateFlow<FixedLimit> = _fixedLimit

    /** The car's speed on the map, beside the limit. */
    private val _mapShowSpeed = boolFlow(KEY_MAP_SHOW_SPEED, true)
    val mapShowSpeed: StateFlow<Boolean> = _mapShowSpeed

    fun setMapShowSpeed(value: Boolean) = saveBool(KEY_MAP_SHOW_SPEED, value, _mapShowSpeed)

    /** The close-up of a complex junction (motorway exit, fork, big roundabout, lanes that split) as it comes. */
    private val _junctionView = boolFlow(KEY_JUNCTION_VIEW, true)
    val junctionView: StateFlow<Boolean> = _junctionView

    /** The rest of the route as a strip along the map's edge (traffic, stops, fuel, cameras, the arrival time). */
    private val _routeStrip = boolFlow(KEY_ROUTE_STRIP, true)
    val routeStrip: StateFlow<Boolean> = _routeStrip

    /** Parking places near the destination on the arrival card. */
    private val _arrivalParking = boolFlow(KEY_ARRIVAL_PARKING, true)
    val arrivalParking: StateFlow<Boolean> = _arrivalParking

    /** The navigation's voice, kept as the driver last left it (on the map or here). */
    private val _guidanceVoice = MutableStateFlow(enumOf(KEY_GUIDANCE_VOICE, GuidanceVoice.FULL))
    val guidanceVoice: StateFlow<GuidanceVoice> = _guidanceVoice

    private val _routeServer = MutableStateFlow(prefs.getString(KEY_ROUTE_SERVER, null))
    /** The driver's own Valhalla server (a base URL); null for the public demonstration one. */
    val routeServer: StateFlow<String?> = _routeServer

    fun setRouteServer(value: String?) {
        _routeServer.value = value
        prefs.edit { if (value == null) remove(KEY_ROUTE_SERVER) else putString(KEY_ROUTE_SERVER, value) }
    }

    private val _showEngineLight = boolFlow(KEY_SHOW_ENGINE, true)
    val showEngineLight: StateFlow<Boolean> = _showEngineLight

    private val _showBell = boolFlow(KEY_SHOW_BELL, true)
    val showBell: StateFlow<Boolean> = _showBell

    // Signal and battery were two settings: each keeps its saved value until the one setting changes both
    private val _showSignal = boolFlow(KEY_SHOW_SIGNAL, true)
    val showSignal: StateFlow<Boolean> = _showSignal

    private val _showBattery = boolFlow(KEY_SHOW_BATTERY, true)
    val showBattery: StateFlow<Boolean> = _showBattery

    private val _showPhoneStatus = MutableStateFlow(_showSignal.value || _showBattery.value)
    /** The phone's network, signal and battery in the top bar: on while either shows. */
    val showPhoneStatus: StateFlow<Boolean> = _showPhoneStatus

    fun setShowPhoneStatus(value: Boolean) {
        saveBool(KEY_SHOW_SIGNAL, value, _showSignal)
        saveBool(KEY_SHOW_BATTERY, value, _showBattery)
        _showPhoneStatus.value = value
    }

    private val _quietMode = MutableStateFlow(prefs.getBoolean(KEY_QUIET, false))
    /** No notification banners; notifications still collect in the widget. */
    val quietMode: StateFlow<Boolean> = _quietMode

    private val _notificationGroups = MutableStateFlow(prefs.getBoolean(KEY_NOTIF_GROUPS, true))
    /** Show notifications from group chats. */
    val notificationGroups: StateFlow<Boolean> = _notificationGroups

    private val _notificationApps = MutableStateFlow(loadList(KEY_NOTIF_APPS))
    /** Apps that sent notifications, so they can be filtered. */
    val notificationApps: StateFlow<List<String>> = _notificationApps

    private val _notificationHiddenApps = MutableStateFlow(loadList(KEY_NOTIF_HIDDEN))
    val notificationHiddenApps: StateFlow<List<String>> = _notificationHiddenApps

    private val _readMessages = MutableStateFlow(enumOf(KEY_READ_MESSAGES, ReadMessages.READ_REPLY))
    /** Messages read aloud while a car screen is up; see [com.simoneluconi.betterauto.voice.MessageReader]. */
    val readMessages: StateFlow<ReadMessages> = _readMessages

    fun setReadMessages(value: ReadMessages) = saveEnum(KEY_READ_MESSAGES, value, _readMessages)

    private val _readAloudApps = MutableStateFlow(
        if (prefs.contains(KEY_READ_APPS)) loadList(KEY_READ_APPS)
        else com.simoneluconi.betterauto.notifications.MessageText.DefaultApps,
    )
    /** The apps whose messages are read aloud (WhatsApp, Telegram and SMS until the driver picks). */
    val readAloudApps: StateFlow<List<String>> = _readAloudApps

    fun toggleReadAloudApp(packageName: String) {
        val list = readAloudApps.value
        saveList(KEY_READ_APPS, if (packageName in list) list - packageName else list + packageName, _readAloudApps)
    }

    private val _announceCalls = boolFlow(KEY_ANNOUNCE_CALLS, true)
    /** An incoming call is announced by name, and answered or declined by voice. */
    val announceCalls: StateFlow<Boolean> = _announceCalls

    fun setAnnounceCalls(value: Boolean) = saveBool(KEY_ANNOUNCE_CALLS, value, _announceCalls)

    private val _autoReply = boolFlow(KEY_AUTO_REPLY, false)
    /** A contact's message gets "I'm driving" when the car moves and the driver doesn't answer it within a minute. */
    val autoReply: StateFlow<Boolean> = _autoReply

    fun setAutoReply(value: Boolean) = saveBool(KEY_AUTO_REPLY, value, _autoReply)

    private val _autoReplyText = MutableStateFlow(prefs.getString(KEY_AUTO_REPLY_TEXT, null).orEmpty())
    /** What the auto-reply says, typed on the phone; empty: the standard text in the voice language. */
    val autoReplyText: StateFlow<String> = _autoReplyText

    fun setAutoReplyText(text: String) {
        _autoReplyText.value = text.trim()
        prefs.edit { putString(KEY_AUTO_REPLY_TEXT, text.trim()) }
    }

    private val _hiddenCalendars = MutableStateFlow(loadList(KEY_HIDDEN_CALENDARS))
    /** Calendars the calendar widget leaves out, by the provider's id: a new calendar shows up by default. */
    val hiddenCalendars: StateFlow<List<String>> = _hiddenCalendars

    fun toggleCalendar(id: String) {
        val list = hiddenCalendars.value
        saveList(KEY_HIDDEN_CALENDARS, if (id in list) list - id else list + id, _hiddenCalendars)
    }

    private val _mutedChats = MutableStateFlow(loadList(KEY_MUTED_CHATS, separator = "\n"))
    /** Muted chats, as "package|chat name". */
    val mutedChats: StateFlow<List<String>> = _mutedChats

    private val _voiceEnabled = boolFlow(KEY_VOICE, true)
    val voiceEnabled: StateFlow<Boolean> = _voiceEnabled

    private val _voiceReplies = boolFlow(KEY_VOICE_REPLIES, true)
    /** Spoken confirmations ("Calling Mario Rossi") through the car's speakers. */
    val voiceReplies: StateFlow<Boolean> = _voiceReplies

    private val _showMicButton = boolFlow(KEY_SHOW_MIC, true)
    val showMicButton: StateFlow<Boolean> = _showMicButton

    private val _voiceMicrophone = MutableStateFlow(enumOf(KEY_VOICE_MIC, MicSource.CAR))
    val voiceMicrophone: StateFlow<MicSource> = _voiceMicrophone

    fun setVoiceMicrophone(value: MicSource) = saveEnum(KEY_VOICE_MIC, value, _voiceMicrophone)

    private val _spokenVoice = MutableStateFlow(enumOf(KEY_SPOKEN_VOICE, SpokenVoice.DEFAULT))
    /** The voice of the directions and the replies; see [com.simoneluconi.betterauto.voice.VoiceClips]. */
    val spokenVoice: StateFlow<SpokenVoice> = _spokenVoice

    fun setSpokenVoice(value: SpokenVoice) = saveEnum(KEY_SPOKEN_VOICE, value, _spokenVoice)

    private val _driverName = MutableStateFlow(prefs.getString(KEY_DRIVER_NAME, null).orEmpty())
    /** What the assistant calls the driver; personal: on the phone only. Empty: no name. */
    val driverName: StateFlow<String> = _driverName

    private val _nicknames = MutableStateFlow(prefs.getString(KEY_NICKNAMES, null).orEmpty())
    /** The driver's nicknames, comma separated, for the online assistant's affectionate tone. */
    val nicknames: StateFlow<String> = _nicknames

    fun setDriverName(name: String, nicknames: String) {
        _driverName.value = name.trim()
        _nicknames.value = nicknames.trim()
        prefs.edit { putString(KEY_DRIVER_NAME, name.trim()).putString(KEY_NICKNAMES, nicknames.trim()) }
    }

    private val _voiceBrain = MutableStateFlow(enumOf(KEY_VOICE_BRAIN, VoiceBrain.AUTO))
    /** Where voice commands are understood: see [VoiceBrain]. */
    val voiceBrain: StateFlow<VoiceBrain> = _voiceBrain

    fun setVoiceBrain(value: VoiceBrain) = saveEnum(KEY_VOICE_BRAIN, value, _voiceBrain)

    private val _claudeModel = MutableStateFlow(enumOf(KEY_CLAUDE_MODEL, ClaudeModel.SONNET))
    val claudeModel: StateFlow<ClaudeModel> = _claudeModel

    fun setClaudeModel(value: ClaudeModel) = saveEnum(KEY_CLAUDE_MODEL, value, _claudeModel)

    private val _sttModel = MutableStateFlow(enumOf(KEY_STT_MODEL, SttModel.FLASH_LITE))
    val sttModel: StateFlow<SttModel> = _sttModel

    fun setSttModel(value: SttModel) = saveEnum(KEY_STT_MODEL, value, _sttModel)

    private val _geminiVoice = MutableStateFlow(enumOf(KEY_GEMINI_VOICE, GeminiVoice.KORE))
    /** The voice of the online assistant's own answers (the fixed replies stay [spokenVoice]'s recordings). */
    val geminiVoice: StateFlow<GeminiVoice> = _geminiVoice

    fun setGeminiVoice(value: GeminiVoice) = saveEnum(KEY_GEMINI_VOICE, value, _geminiVoice)

    private val _wakePhrase = MutableStateFlow(prefs.getBoolean(KEY_WAKE_PHRASE, false))
    /** Listening for "hi batata" on the phone's microphone while a car screen is up ([com.simoneluconi.betterauto.voice.wake.WakeListener]). */
    val wakePhrase: StateFlow<Boolean> = _wakePhrase

    fun setWakePhrase(value: Boolean) {
        prefs.edit().putBoolean(KEY_WAKE_PHRASE, value).apply()
        _wakePhrase.value = value
    }

    private val _wakeSensitivity = MutableStateFlow(enumOf(KEY_WAKE_SENSITIVITY, WakeSensitivity.NORMAL))
    /** How readily "hi batata" wakes the assistant: fewer misses against more false wakes. */
    val wakeSensitivity: StateFlow<WakeSensitivity> = _wakeSensitivity

    fun setWakeSensitivity(value: WakeSensitivity) = saveEnum(KEY_WAKE_SENSITIVITY, value, _wakeSensitivity)

    fun setVoiceEnabled(value: Boolean) = saveBool(KEY_VOICE, value, _voiceEnabled)

    fun setVoiceReplies(value: Boolean) = saveBool(KEY_VOICE_REPLIES, value, _voiceReplies)

    fun setShowMicButton(value: Boolean) = saveBool(KEY_SHOW_MIC, value, _showMicButton)

    private val _unitSystem = MutableStateFlow(enumOf(KEY_UNITS, UnitSystem.AUTO))
    /** Kilometres and bar, or miles and psi, on the vehicle screens. */
    val unitSystem: StateFlow<UnitSystem> = _unitSystem

    private val _temperatureUnit = MutableStateFlow(enumOf(KEY_TEMPERATURE, TemperatureUnit.AUTO))
    val temperatureUnit: StateFlow<TemperatureUnit> = _temperatureUnit

    fun setUnitSystem(value: UnitSystem) = saveEnum(KEY_UNITS, value, _unitSystem)

    fun setTemperatureUnit(value: TemperatureUnit) = saveEnum(KEY_TEMPERATURE, value, _temperatureUnit)

    private val _voiceLanguage = MutableStateFlow(enumOf(KEY_VOICE_LANGUAGE, VoiceLanguage.AUTO))
    /** What voice commands are heard and answered in; see [AppLocales]. */
    val voiceLanguage: StateFlow<VoiceLanguage> = _voiceLanguage

    fun setVoiceLanguage(value: VoiceLanguage) = saveEnum(KEY_VOICE_LANGUAGE, value, _voiceLanguage)

    private val _formatRegion = MutableStateFlow(enumOf(KEY_FORMAT_REGION, FormatRegion.AUTO))
    /** How dates, times and numbers are written in the car; see [AppLocales]. */
    val formatRegion: StateFlow<FormatRegion> = _formatRegion

    fun setFormatRegion(value: FormatRegion) = saveEnum(KEY_FORMAT_REGION, value, _formatRegion)

    private val _autoPlay = MutableStateFlow(prefs.getBoolean(KEY_AUTO_PLAY, true))
    val autoPlay: StateFlow<Boolean> = _autoPlay

    private val _unknownAudio = boolFlow(KEY_UNKNOWN_AUDIO, false)
    /** Also send the car the sound of apps that don't say what kind it is (some players do so); off by default. */
    val unknownAudio: StateFlow<Boolean> = _unknownAudio

    fun setUnknownAudio(value: Boolean) = saveBool(KEY_UNKNOWN_AUDIO, value, _unknownAudio)

    private val _carAudioMode = MutableStateFlow(enumOf(KEY_CAR_AUDIO_MODE, CarAudioMode.AUTO))
    val carAudioMode: StateFlow<CarAudioMode> = _carAudioMode

    fun setCarAudioMode(value: CarAudioMode) = saveEnum(KEY_CAR_AUDIO_MODE, value, _carAudioMode)

    private val _debugOverlay = MutableStateFlow(prefs.getBoolean(KEY_DEBUG, false))
    val debugOverlay: StateFlow<Boolean> = _debugOverlay

    private val _pinnedApps = MutableStateFlow(loadList(KEY_PINNED))
    val pinnedApps: StateFlow<List<String>> = _pinnedApps

    private val _recentApps = MutableStateFlow(loadList(KEY_RECENT))
    val recentApps: StateFlow<List<String>> = _recentApps

    fun setThemeMode(value: ThemeMode) = saveEnum(KEY_THEME, value, _themeMode)

    fun setBarPosition(value: BarPosition) = saveEnum(KEY_BAR, value, _barPosition)

    fun setDriverSide(value: DriverSide) = saveEnum(KEY_DRIVER_SIDE, value, _driverSide)

    fun setUiSize(value: UiSize) = saveEnum(KEY_UI_SIZE, value, _uiSize)

    /** The home for [shape] becomes [value]; the other kind of screen follows while never arranged itself. */
    fun setHome(shape: ScreenShape, value: HomeArrangement) {
        _homes.getValue(shape).value = value
        prefs.edit { putString(homeKey(shape), value.encode()) }
        for (other in ScreenShape.entries) {
            if (other != shape && prefs.getString(homeKey(other), null) == null) _homes.getValue(other).value = value.turned()
        }
    }

    fun updateHome(shape: ScreenShape, change: (HomeArrangement) -> HomeArrangement) = setHome(shape, change(home(shape).value))

    /** Back to the home out of the box, for [shape] only. */
    fun resetHome(shape: ScreenShape) {
        prefs.edit { remove(homeKey(shape)) }
        _homes.getValue(shape).value = loadHome(shape)
    }

    /** The car's home area measured, in design units: which kind of screen this car has, and its proportions. */
    fun noteHomeArea(width: Float, height: Float) {
        if (width <= 0f || height <= 0f) return
        val shape = ScreenShape.of(width, height)
        if (_homeShape.value != shape) saveEnum(KEY_HOME_SHAPE, shape, _homeShape)
        val area = _homeAreas.getValue(shape)
        val (w, h) = area.value
        if (abs(w - width) < 2f && abs(h - height) < 2f) return
        area.value = width to height
        prefs.edit { putString(homeAreaKey(shape), "$width,$height") }
    }

    /** The section shown before the current one (not saved): where the notifications screen goes back to. */
    private var previousSection = Section.HOME

    fun setSection(value: Section) {
        if (value != _section.value) previousSection = _section.value
        saveEnum(KEY_SECTION, value, _section)
    }

    private val _startOnHome = boolFlow(KEY_START_HOME, false)
    /** A new car session opens the home screen; otherwise the section left last time (the default). */
    val startOnHome: StateFlow<Boolean> = _startOnHome

    fun setStartOnHome(value: Boolean) = saveBool(KEY_START_HOME, value, _startOnHome)

    /**
     * The section a new car session opens: home, or where the driver left off. Settings and the notifications
     * are passing visits, not a place to come back to: the section before them, else home.
     */
    fun onSessionStart() {
        val left = _section.value
        val next = when {
            _startOnHome.value -> Section.HOME
            left == Section.SETTINGS || left == Section.NOTIFICATIONS ->
                previousSection.takeIf { it != Section.SETTINGS && it != Section.NOTIFICATIONS } ?: Section.HOME
            else -> left
        }
        if (next != left) setSection(next)
    }

    /** Back from the notifications to wherever the driver was. */
    fun closeNotifications() = setSection(previousSection.takeIf { it != Section.NOTIFICATIONS } ?: Section.HOME)

    fun setMusicPanel(value: Boolean) {
        _musicPanel.value = value
        prefs.edit { putBoolean(KEY_MUSIC_PANEL, value) }
    }

    fun setMusicTab(value: String) {
        _musicTab.value = value
        prefs.edit { putString(KEY_MUSIC_TAB, value) }
    }

    fun setNameOrder(value: NameOrder) = saveEnum(KEY_NAME_ORDER, value, _nameOrder)

    fun setPhoneTab(value: String) {
        _phoneTab.value = value
        prefs.edit { putString(KEY_PHONE_TAB, value) }
    }

    fun moveRailItem(item: RailItem, delta: Int) = saveRail(RailLayout.move(railLayout.value, item, delta))

    fun placeRailItem(item: RailItem, slot: RailSlot) = saveRail(RailLayout.place(railLayout.value, item, slot))

    fun setRailLayout(value: List<RailEntry>) = saveRail(value)

    private fun saveRail(value: List<RailEntry>) {
        _railLayout.value = value
        prefs.edit { putString(KEY_RAIL, RailLayout.encode(value)) }
    }

    fun setClockStyle(value: ClockStyle) = saveEnum(KEY_CLOCK, value, _clockStyle)

    fun setDateStyle(value: DateStyle) = saveEnum(KEY_DATE, value, _dateStyle)

    fun setMapOrientation(value: MapOrientation) = saveEnum(KEY_MAP_ORIENTATION, value, _mapOrientation)
    fun setCarIcon(value: CarIcon) = saveEnum(KEY_CAR_ICON, value, _carIcon)
    fun setPageCar(value: PageCar) = saveEnum(KEY_PAGE_CAR, value, _pageCar)

    fun setMapZoom(value: MapZoom) = saveEnum(KEY_MAP_ZOOM, value, _mapZoom)

    fun setMapAutoZoom(value: Boolean) = saveBool(KEY_MAP_AUTO_ZOOM, value, _mapAutoZoom)

    fun setMap3dBuildings(value: Boolean) = saveBool(KEY_MAP_3D_BUILDINGS, value, _map3dBuildings)

    fun setMapNavTilt(value: Boolean) = saveBool(KEY_MAP_NAV_TILT, value, _mapNavTilt)

    fun setShowSpeedLimit(value: Boolean) = saveBool(KEY_SHOW_SPEED_LIMIT, value, _showSpeedLimit)

    fun setUnknownLimit(value: UnknownLimit) = saveEnum(KEY_UNKNOWN_LIMIT, value, _unknownLimit)

    fun setFixedLimit(value: FixedLimit) = saveEnum(KEY_FIXED_LIMIT, value, _fixedLimit)

    fun setJunctionView(value: Boolean) = saveBool(KEY_JUNCTION_VIEW, value, _junctionView)

    fun setRouteStrip(value: Boolean) = saveBool(KEY_ROUTE_STRIP, value, _routeStrip)

    fun setArrivalParking(value: Boolean) = saveBool(KEY_ARRIVAL_PARKING, value, _arrivalParking)

    fun setGuidanceVoice(value: GuidanceVoice) = saveEnum(KEY_GUIDANCE_VOICE, value, _guidanceVoice)

    private val _prayerMethod = MutableStateFlow(enumOf(KEY_PRAYER_METHOD, PrayerMethod.EGYPTIAN))
    /** How the prayer times are computed (the widget and the Azan). */
    val prayerMethod: StateFlow<PrayerMethod> = _prayerMethod

    fun setPrayerMethod(value: PrayerMethod) = saveEnum(KEY_PRAYER_METHOD, value, _prayerMethod)

    private val _asrJuristic = MutableStateFlow(enumOf(KEY_ASR_JURISTIC, AsrJuristic.SHAFII))
    val asrJuristic: StateFlow<AsrJuristic> = _asrJuristic

    fun setAsrJuristic(value: AsrJuristic) = saveEnum(KEY_ASR_JURISTIC, value, _asrJuristic)

    private val _prayerCity = MutableStateFlow(enumOf(KEY_PRAYER_CITY, PrayerCity.CAIRO))
    /** The prayer times' place when neither the car nor the phone has a position. */
    val prayerCity: StateFlow<PrayerCity> = _prayerCity

    fun setPrayerCity(value: PrayerCity) = saveEnum(KEY_PRAYER_CITY, value, _prayerCity)

    private val _ambientTheme = MutableStateFlow(enumOf(KEY_AMBIENT_THEME, AmbientTheme.OFF))
    /** What the accent follows: nothing (the baby blue), the sun, Ramadan, or both. */
    val ambientTheme: StateFlow<AmbientTheme> = _ambientTheme

    fun setAmbientTheme(value: AmbientTheme) = saveEnum(KEY_AMBIENT_THEME, value, _ambientTheme)

    private val _ramadanOffset = MutableStateFlow(enumOf(KEY_RAMADAN_OFFSET, RamadanOffset.NONE))
    /** The local start of Ramadan against the Umm al-Qura calendar: a day earlier, the same, a day later. */
    val ramadanOffset: StateFlow<RamadanOffset> = _ramadanOffset

    fun setRamadanOffset(value: RamadanOffset) = saveEnum(KEY_RAMADAN_OFFSET, value, _ramadanOffset)

    private val _azanSound = MutableStateFlow(enumOf(KEY_AZAN_SOUND, AzanSound.SPOKEN))
    /** What is heard at prayer time in the car. */
    val azanSound: StateFlow<AzanSound> = _azanSound

    fun setAzanSound(value: AzanSound) = saveEnum(KEY_AZAN_SOUND, value, _azanSound)

    fun setShowEngineLight(value: Boolean) = saveBool(KEY_SHOW_ENGINE, value, _showEngineLight)

    fun setShowBell(value: Boolean) = saveBool(KEY_SHOW_BELL, value, _showBell)

    // The driving assistant (assist/DrivingAssist)
    private val _assistBrief = boolFlow(KEY_ASSIST_BRIEF, true)
    /** A few words at the start of a drive: greeting, temperature, next appointment, the road to work or home. */
    val assistBrief: StateFlow<Boolean> = _assistBrief

    fun setAssistBrief(value: Boolean) = saveBool(KEY_ASSIST_BRIEF, value, _assistBrief)

    private val _assistRest = boolFlow(KEY_ASSIST_REST, true)
    /** A spoken reminder to rest after two hours of driving. */
    val assistRest: StateFlow<Boolean> = _assistRest

    fun setAssistRest(value: Boolean) = saveBool(KEY_ASSIST_REST, value, _assistRest)

    private val _assistDrowsy = boolFlow(KEY_ASSIST_DROWSY, true)
    /** At night or on a long drive, a friendly spoken question now and then; no answer: a rest suggested. */
    val assistDrowsy: StateFlow<Boolean> = _assistDrowsy

    fun setAssistDrowsy(value: Boolean) = saveBool(KEY_ASSIST_DROWSY, value, _assistDrowsy)

    private val _assistNewsBrief = boolFlow(KEY_ASSIST_NEWS_BRIEF, false)
    /** Online, the day's top headline after the arrival brief. */
    val assistNewsBrief: StateFlow<Boolean> = _assistNewsBrief

    fun setAssistNewsBrief(value: Boolean) = saveBool(KEY_ASSIST_NEWS_BRIEF, value, _assistNewsBrief)

    private val _assistSpeed = boolFlow(KEY_ASSIST_SPEED, true)
    /** A soft chime over the road's known speed limit. */
    val assistSpeed: StateFlow<Boolean> = _assistSpeed

    fun setAssistSpeed(value: Boolean) = saveBool(KEY_ASSIST_SPEED, value, _assistSpeed)

    private val _assistCameras = boolFlow(KEY_ASSIST_CAMERAS, true)
    /** A speed camera 500 m ahead said once, with its limit (map/cameras: OpenStreetMap's, for Egypt). */
    val assistCameras: StateFlow<Boolean> = _assistCameras

    fun setAssistCameras(value: Boolean) = saveBool(KEY_ASSIST_CAMERAS, value, _assistCameras)

    private val _tourGuide = MutableStateFlow(enumOf(KEY_TOUR_GUIDE, TourGuideMode.OFF))
    /** Short stories about the landmarks passed: off, on, or on long trips only. */
    val tourGuide: StateFlow<TourGuideMode> = _tourGuide

    fun setTourGuide(value: TourGuideMode) = saveEnum(KEY_TOUR_GUIDE, value, _tourGuide)

    private val _hazardReports = boolFlow(KEY_HAZARD_REPORTS, true)
    /** Bumps and potholes reported by voice or the map's button, kept on the phone (map/hazards). */
    val hazardReports: StateFlow<Boolean> = _hazardReports

    fun setHazardReports(value: Boolean) = saveBool(KEY_HAZARD_REPORTS, value, _hazardReports)

    private val _hazardWarnings = boolFlow(KEY_HAZARD_WARNINGS, true)
    /** A saved bump or pothole ahead said once, a few seconds before (map/hazards/HazardWatch). */
    val hazardWarnings: StateFlow<Boolean> = _hazardWarnings

    fun setHazardWarnings(value: Boolean) = saveBool(KEY_HAZARD_WARNINGS, value, _hazardWarnings)

    private val _laneGuidance = boolFlow(KEY_LANE_GUIDANCE, true)
    /** The lanes at each turn, asked of the Valhalla server after a route is taken (map/nav/Lanes). */
    val laneGuidance: StateFlow<Boolean> = _laneGuidance

    fun setLaneGuidance(value: Boolean) = saveBool(KEY_LANE_GUIDANCE, value, _laneGuidance)

    private val _routeTraffic = boolFlow(KEY_ROUTE_TRAFFIC, true)
    /** Google's traffic along the route's line, for the map (a dearer request: Enterprise instead of Pro). */
    val routeTraffic: StateFlow<Boolean> = _routeTraffic

    fun setRouteTraffic(value: Boolean) = saveBool(KEY_ROUTE_TRAFFIC, value, _routeTraffic)

    private val _assistFuel = boolFlow(KEY_ASSIST_FUEL, true)
    /** The nearest station offered when the fuel runs low (cars that share their fuel level). */
    val assistFuel: StateFlow<Boolean> = _assistFuel

    fun setAssistFuel(value: Boolean) = saveBool(KEY_ASSIST_FUEL, value, _assistFuel)

    private val _autoClimate = boolFlow(KEY_AUTO_CLIMATE, true)
    /** At connect, when the cabin is hot or cold, the A/C is offered by voice (cars that share the climate). */
    val autoClimate: StateFlow<Boolean> = _autoClimate

    fun setAutoClimate(value: Boolean) = saveBool(KEY_AUTO_CLIMATE, value, _autoClimate)

    private val _keepCabin = MutableStateFlow(prefs.getInt(KEY_KEEP_CABIN, KEEP_CABIN_DEFAULT))
    /** The cabin's temperature (°C) the car's AUTO is kept at on every drive; [KEEP_CABIN_SMART]: by the weather; 0: off (`CabinKeeper`). */
    val keepCabin: StateFlow<Int> = _keepCabin

    fun setKeepCabin(value: Int) {
        _keepCabin.value = value
        prefs.edit { putInt(KEY_KEEP_CABIN, value) }
    }

    private val _fuelReserve = MutableStateFlow(enumOf(KEY_FUEL_RESERVE, FuelReserve.NORMAL))
    val fuelReserve: StateFlow<FuelReserve> = _fuelReserve

    fun setFuelReserve(value: FuelReserve) = saveEnum(KEY_FUEL_RESERVE, value, _fuelReserve)

    private val _assistParked = boolFlow(KEY_ASSIST_PARKED, true)
    /** Where the car was left at the end of a drive, kept on the phone. */
    val assistParked: StateFlow<Boolean> = _assistParked

    fun setAssistParked(value: Boolean) = saveBool(KEY_ASSIST_PARKED, value, _assistParked)

    private val _assistParkedNotify = boolFlow(KEY_ASSIST_PARKED_NOTIFY, true)
    val assistParkedNotify: StateFlow<Boolean> = _assistParkedNotify

    fun setAssistParkedNotify(value: Boolean) = saveBool(KEY_ASSIST_PARKED_NOTIFY, value, _assistParkedNotify)

    private val _trafficReroute = MutableStateFlow(enumOf(KEY_TRAFFIC_REROUTE, TrafficReroute.ASK))
    /** A faster route by other roads found by the traffic check (Google's routes): asked, taken, or let go. */
    val trafficReroute: StateFlow<TrafficReroute> = _trafficReroute

    fun setTrafficReroute(value: TrafficReroute) = saveEnum(KEY_TRAFFIC_REROUTE, value, _trafficReroute)

    private val _trafficFasterBy = MutableStateFlow(enumOf(KEY_TRAFFIC_FASTER_BY, FasterBy.MIN_5))
    /** How much quicker that route must be. */
    val trafficFasterBy: StateFlow<FasterBy> = _trafficFasterBy

    fun setTrafficFasterBy(value: FasterBy) = saveEnum(KEY_TRAFFIC_FASTER_BY, value, _trafficFasterBy)

    private val _assistRain = boolFlow(KEY_ASSIST_RAIN, true)
    /** Rain expected along the route, said once per trip (Open-Meteo's forecast). */
    val assistRain: StateFlow<Boolean> = _assistRain

    fun setAssistRain(value: Boolean) = saveBool(KEY_ASSIST_RAIN, value, _assistRain)

    // ETA updates: after "send my ETA to…", up to two short updates on that trip (voice/EtaUpdates)
    private val _etaUpdates = boolFlow(KEY_ETA_UPDATES, true)
    /** The person the arrival time went to hears again when it moves by 5 minutes or 3 minutes before the arrival. */
    val etaUpdates: StateFlow<Boolean> = _etaUpdates

    fun setEtaUpdates(value: Boolean) = saveBool(KEY_ETA_UPDATES, value, _etaUpdates)

    // Video on the car screen: a video app playing shows the phone's own screen there (projection/PhoneMirror)
    private val _videoOnCar = boolFlow(KEY_VIDEO_ON_CAR, true)
    val videoOnCar: StateFlow<Boolean> = _videoOnCar

    fun setVideoOnCar(value: Boolean) = saveBool(KEY_VIDEO_ON_CAR, value, _videoOnCar)

    private val _careTires = boolFlow(KEY_CARE_TIRES, true)
    /** Tyre alerts during a drive: a low or leaking tyre said, and a warning light in the status bar. */
    val careTires: StateFlow<Boolean> = _careTires

    fun setCareTires(value: Boolean) = saveBool(KEY_CARE_TIRES, value, _careTires)

    private val _tireThreshold = MutableStateFlow(enumOf(KEY_TIRE_THRESHOLD, TireThreshold.BAR_2_0))
    /** Under this pressure a tyre counts as low. */
    val tireThreshold: StateFlow<TireThreshold> = _tireThreshold

    fun setTireThreshold(value: TireThreshold) = saveEnum(KEY_TIRE_THRESHOLD, value, _tireThreshold)

    private val _careService = boolFlow(KEY_CARE_SERVICE, true)
    /** The service reminder at the start of a drive (oil change and the other items set on the phone). */
    val careService: StateFlow<Boolean> = _careService

    fun setCareService(value: Boolean) = saveBool(KEY_CARE_SERVICE, value, _careService)

    private val _careTrips = boolFlow(KEY_CARE_TRIPS, true)
    /** Each drive kept in the trip log, on the phone. */
    val careTrips: StateFlow<Boolean> = _careTrips

    fun setCareTrips(value: Boolean) = saveBool(KEY_CARE_TRIPS, value, _careTrips)

    private val _careScoreVoice = boolFlow(KEY_CARE_SCORE_VOICE, true)
    /** The drive's driving score said at the arrival (past 5 km). */
    val careScoreVoice: StateFlow<Boolean> = _careScoreVoice

    fun setCareScoreVoice(value: Boolean) = saveBool(KEY_CARE_SCORE_VOICE, value, _careScoreVoice)

    private val _historyKeep = MutableStateFlow(enumOf(KEY_HISTORY_KEEP, HistoryKeep.DAYS_90))
    /** The places history ("where did I go?"), on the phone only, kept this long; Off deletes it. */
    val historyKeep: StateFlow<HistoryKeep> = _historyKeep

    fun setHistoryKeep(value: HistoryKeep) = saveEnum(KEY_HISTORY_KEEP, value, _historyKeep)


    private fun boolFlow(key: String, default: Boolean) = MutableStateFlow(prefs.getBoolean(key, default))

    private fun saveBool(key: String, value: Boolean, flow: MutableStateFlow<Boolean>) {
        flow.value = value
        prefs.edit { putBoolean(key, value) }
    }

    private val _notificationPrivacy = MutableStateFlow(loadNotificationPrivacy())
    /**
     * Notifications show who and which app, not what they say (passengers, screen recordings): always,
     * never, or (Auto) while the car says someone besides the driver is aboard.
     */
    val notificationPrivacy: StateFlow<NotificationPrivacy> = _notificationPrivacy

    fun setNotificationPrivacy(value: NotificationPrivacy) = saveEnum(KEY_NOTIFICATION_PRIVACY_MODE, value, _notificationPrivacy)

    /**
     * Auto, unless the driver turned the earlier on/off setting on. Its off was the default, and Auto shows
     * contents just the same while the car doesn't say who is aboard.
     */
    private fun loadNotificationPrivacy(): NotificationPrivacy {
        if (prefs.contains(KEY_NOTIFICATION_PRIVACY_MODE)) return enumOf(KEY_NOTIFICATION_PRIVACY_MODE, NotificationPrivacy.AUTO)
        return if (prefs.getBoolean(KEY_NOTIFICATION_PRIVACY, false)) NotificationPrivacy.ON else NotificationPrivacy.AUTO
    }

    fun setQuietMode(value: Boolean) {
        _quietMode.value = value
        prefs.edit { putBoolean(KEY_QUIET, value) }
    }

    fun setNotificationGroups(value: Boolean) {
        _notificationGroups.value = value
        prefs.edit { putBoolean(KEY_NOTIF_GROUPS, value) }
    }

    fun markNotificationApp(packageName: String) {
        val list = notificationApps.value
        if (packageName in list) return
        saveList(KEY_NOTIF_APPS, (list + packageName).takeLast(MAX_NOTIF_APPS), _notificationApps)
    }

    fun toggleNotificationApp(packageName: String) {
        val list = notificationHiddenApps.value
        saveList(KEY_NOTIF_HIDDEN, if (packageName in list) list - packageName else list + packageName, _notificationHiddenApps)
    }

    fun toggleMutedChat(conversationKey: String) {
        val list = mutedChats.value
        saveList(
            KEY_MUTED_CHATS, if (conversationKey in list) list - conversationKey else list + conversationKey,
            _mutedChats, separator = "\n",
        )
    }

    fun setAutoPlay(value: Boolean) {
        _autoPlay.value = value
        prefs.edit { putBoolean(KEY_AUTO_PLAY, value) }
    }

    fun setDebugOverlay(value: Boolean) {
        _debugOverlay.value = value
        prefs.edit { putBoolean(KEY_DEBUG, value) }
    }

    fun togglePinned(packageName: String) {
        val list = pinnedApps.value
        val updated = if (packageName in list) list - packageName else list + packageName
        saveList(KEY_PINNED, updated, _pinnedApps)
    }

    /** Remembers the media app that was last playing, most recent first. */
    fun markRecent(packageName: String) {
        val list = recentApps.value
        if (list.firstOrNull() == packageName) return
        saveList(KEY_RECENT, (listOf(packageName) + (list - packageName)).take(MAX_RECENT), _recentApps)
    }

    private inline fun <reified T : Enum<T>> enumOf(key: String, default: T): T =
        prefs.getString(key, null)?.let { name -> enumValues<T>().firstOrNull { it.name == name } } ?: default

    private fun <T : Enum<T>> saveEnum(key: String, value: T, flow: MutableStateFlow<T>) {
        flow.value = value
        prefs.edit { putString(key, value.name) }
    }

    private fun homeKey(shape: ScreenShape) = "home_${shape.name.lowercase()}"

    private fun homeAreaKey(shape: ScreenShape) = "home_area_${shape.name.lowercase()}"

    private fun loadHome(shape: ScreenShape): HomeArrangement =
        HomeArrangement.decode(prefs.getString(homeKey(shape), null))
            ?: ScreenShape.entries.filter { it != shape }.firstNotNullOfOrNull { HomeArrangement.decode(prefs.getString(homeKey(it), null)) }?.turned()
            ?: HomeArrangement.default(shape)

    private fun loadHomeArea(shape: ScreenShape): Pair<Float, Float> {
        val saved = prefs.getString(homeAreaKey(shape), null)?.split(",")?.mapNotNull { it.toFloatOrNull() }
        if (saved != null && saved.size == 2 && saved.all { it > 0f }) return saved[0] to saved[1]
        // A usual car screen's home beside the app bar, under the status bar
        return if (shape == ScreenShape.PORTRAIT) 680f to 1080f else 1100f to 600f
    }

    private fun loadList(key: String, separator: String = ","): List<String> =
        prefs.getString(key, null)?.split(separator)?.filter { it.isNotBlank() } ?: emptyList()

    private fun saveList(key: String, value: List<String>, flow: MutableStateFlow<List<String>>, separator: String = ",") {
        flow.value = value
        prefs.edit { putString(key, value.joinToString(separator)) }
    }

    companion object {
        private const val KEY_THEME = "theme_mode"
        private const val KEY_BAR = "bar_position"
        private const val KEY_DRIVER_SIDE = "driver_side"
        private const val KEY_UI_SIZE = "ui_size"
        private const val KEY_HOME_SHAPE = "home_shape"
        private val OLD_HOME_KEYS = listOf("home_layout", "home_split", "home_split_side", "home_stacks", "home_widgets", "widgets")
        private const val KEY_SECTION = "section"
        private const val KEY_START_HOME = "start_on_home"
        private const val KEY_DEBUG = "debug_overlay"
        private const val KEY_AUTO_PLAY = "auto_play"
        private const val KEY_UNKNOWN_AUDIO = "unknown_audio"
        private const val KEY_CAR_AUDIO_MODE = "car_audio_mode"
        private const val KEY_VOICE = "voice_enabled"
        private const val KEY_VOICE_MIC = "voice_microphone"
        private const val KEY_VOICE_REPLIES = "voice_replies"
        private const val KEY_SHOW_MIC = "show_mic_button"
        private const val KEY_MUSIC_PANEL = "music_panel"
        private const val KEY_MUSIC_TAB = "music_tab"
        private const val KEY_NAME_ORDER = "name_order"
        private const val KEY_QUIET = "quiet_mode"
        /** The earlier on/off privacy setting, read only to keep an explicit choice. */
        private const val KEY_NOTIFICATION_PRIVACY = "notification_privacy"
        private const val KEY_NOTIFICATION_PRIVACY_MODE = "notification_privacy_mode"
        private const val KEY_RAIL = "rail_layout"
        private const val KEY_CLOCK = "clock_style"
        private const val KEY_DATE = "date_style"
        private const val KEY_MAP_ORIENTATION = "map_orientation"
        private const val KEY_CAR_ICON = "car_icon"
        private const val KEY_PAGE_CAR = "page_car"
        private const val KEY_MAP_ZOOM = "map_zoom"
        private const val KEY_MAP_AUTO_ZOOM = "map_auto_zoom"
        private const val KEY_MAP_3D_BUILDINGS = "map_3d_buildings"
        private const val KEY_MAP_NAV_TILT = "map_nav_tilt"
        private const val KEY_SHOW_SPEED_LIMIT = "show_speed_limit"
        private const val KEY_UNKNOWN_LIMIT = "unknown_limit"
        private const val KEY_FIXED_LIMIT = "fixed_limit"
        private const val KEY_MAP_SHOW_SPEED = "map_show_speed"
        private const val KEY_JUNCTION_VIEW = "junction_view"
        private const val KEY_ROUTE_STRIP = "route_strip"
        private const val KEY_ARRIVAL_PARKING = "arrival_parking"
        private const val KEY_GUIDANCE_VOICE = "guidance_voice"
        private const val KEY_PRAYER_METHOD = "prayer_method"
        private const val KEY_ASR_JURISTIC = "asr_juristic"
        private const val KEY_PRAYER_CITY = "prayer_city"
        private const val KEY_AMBIENT_THEME = "ambient_theme"
        private const val KEY_RAMADAN_OFFSET = "ramadan_offset"
        private const val KEY_AZAN_SOUND = "azan_sound"
        private const val KEY_ROUTE_SERVER = "route_server"
        private const val KEY_UNITS = "unit_system"
        private const val KEY_TEMPERATURE = "temperature_unit"
        private const val KEY_VOICE_LANGUAGE = "voice_language"
        private const val KEY_SPOKEN_VOICE = "spoken_voice"
        private const val KEY_VOICE_BRAIN = "voice_brain"
        private const val KEY_DRIVER_NAME = "driver_name"
        private const val KEY_NICKNAMES = "driver_nicknames"
        private const val KEY_CLAUDE_MODEL = "claude_model"
        private const val KEY_STT_MODEL = "stt_model"
        private const val KEY_GEMINI_VOICE = "gemini_voice"
        private const val KEY_WAKE_PHRASE = "wake_phrase"
        private const val KEY_WAKE_SENSITIVITY = "wake_sensitivity"
        private const val KEY_FORMAT_REGION = "format_region"
        private const val KEY_SHOW_ENGINE = "show_engine_light"

        private const val KEY_SHOW_BELL = "show_bell"
        private const val KEY_ASSIST_BRIEF = "assist_brief"
        private const val KEY_ASSIST_REST = "assist_rest"
        private const val KEY_ASSIST_DROWSY = "assist_drowsy"
        private const val KEY_ASSIST_NEWS_BRIEF = "assist_news_brief"
        private const val KEY_ASSIST_SPEED = "assist_speed"
        private const val KEY_ASSIST_CAMERAS = "assist_cameras"
        private const val KEY_TOUR_GUIDE = "tour_guide"
        private const val KEY_HAZARD_REPORTS = "hazard_reports"
        private const val KEY_HAZARD_WARNINGS = "hazard_warnings"
        private const val KEY_LANE_GUIDANCE = "lane_guidance"
        private const val KEY_ROUTE_TRAFFIC = "route_traffic"
        private const val KEY_ASSIST_FUEL = "assist_fuel"
        private const val KEY_AUTO_CLIMATE = "auto_climate"
        private const val KEY_KEEP_CABIN = "keep_cabin"
        const val KEEP_CABIN_SMART = -1
        const val KEEP_CABIN_DEFAULT = KEEP_CABIN_SMART
        private const val KEY_FUEL_RESERVE = "assist_fuel_reserve"
        private const val KEY_ASSIST_PARKED = "assist_parked"
        private const val KEY_ASSIST_PARKED_NOTIFY = "assist_parked_notify"
        private const val KEY_TRAFFIC_REROUTE = "traffic_reroute"
        private const val KEY_TRAFFIC_FASTER_BY = "traffic_faster_by"
        private const val KEY_ASSIST_RAIN = "assist_rain"
        private const val KEY_ETA_UPDATES = "eta_updates"
        private const val KEY_VIDEO_ON_CAR = "video_on_car"
        private const val KEY_CARE_TIRES = "care_tires"
        private const val KEY_TIRE_THRESHOLD = "care_tire_threshold"
        private const val KEY_CARE_SERVICE = "care_service"
        private const val KEY_CARE_TRIPS = "care_trips"
        private const val KEY_CARE_SCORE_VOICE = "care_score_voice"
        private const val KEY_HISTORY_KEEP = "history_keep"
        private const val KEY_SHOW_SIGNAL = "show_signal"
        private const val KEY_SHOW_BATTERY = "show_battery"

        private const val KEY_NOTIF_GROUPS = "notification_groups"
        private const val KEY_NOTIF_APPS = "notification_apps"
        private const val KEY_NOTIF_HIDDEN = "notification_hidden_apps"
        private const val KEY_HIDDEN_CALENDARS = "hidden_calendars"
        private const val KEY_READ_MESSAGES = "read_messages"
        private const val KEY_READ_APPS = "read_aloud_apps"
        private const val KEY_ANNOUNCE_CALLS = "announce_calls"
        private const val KEY_AUTO_REPLY = "auto_reply"
        private const val KEY_AUTO_REPLY_TEXT = "auto_reply_text"
        private const val KEY_MUTED_CHATS = "muted_chats"
        private const val MAX_NOTIF_APPS = 40
        private const val KEY_PHONE_TAB = "phone_tab"
        private const val KEY_PINNED = "pinned_apps"
        private const val KEY_RECENT = "recent_apps"
        private const val MAX_RECENT = 4

        @Volatile
        private var instance: LauncherSettings? = null

        fun get(context: Context): LauncherSettings = instance ?: synchronized(this) {
            instance ?: LauncherSettings(
                context.applicationContext.getSharedPreferences("launcher", Context.MODE_PRIVATE)
            ).also { instance = it }
        }
    }
}
