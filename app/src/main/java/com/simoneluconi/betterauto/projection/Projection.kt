package com.simoneluconi.betterauto.projection

import aap_protobuf.service.inputsource.message.PointerActionOuterClass.PointerAction
import aap_protobuf.service.inputsource.message.TouchEventOuterClass.TouchEvent
import android.content.Context
import android.content.Intent
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Display
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.audio.CarAudio
import com.simoneluconi.betterauto.car.CarState
import com.simoneluconi.betterauto.media.KeyScrub
import com.simoneluconi.betterauto.media.NowPlaying
import com.simoneluconi.betterauto.notifications.CarNotifications
import com.simoneluconi.betterauto.phone.CallPhase
import com.simoneluconi.betterauto.phone.Calls
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.voice.VoiceAssistant

/**
 * The car screen: a private virtual display rendering into the encoder surface,
 * with the launcher shown on it as a Presentation. All UI work runs on the main thread.
 * While the driver shows the phone's screen ([showPhone], the bar's button) the encoder surface goes to a mirror of it instead.
 */
class Projection(val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private var virtualDisplay: VirtualDisplay? = null
    private var presentation: LauncherPresentation? = null
    private var width = 0
    private var height = 0
    private var densityDpi = 0
    private var surface: Surface? = null
    private var touchDownTime = 0L
    private val keyDownTimes = HashMap<Int, Long>()
    private var screenLock: PowerManager.WakeLock? = null
    private val phoneStroke = ArrayList<Pair<Float, Float>>()
    private var phoneStrokeStart = 0L

    /** True while the car shows the phone's own screen instead of the launcher (set on the main thread). */
    @Volatile
    var showingPhone = false
        private set

    fun start(surface: Surface, width: Int, height: Int, densityDpi: Int) = main.post {
        active = this
        this.width = width
        this.height = height
        this.densityDpi = densityDpi
        this.surface = surface
        try {
            val display = context.getSystemService(DisplayManager::class.java)
                .createVirtualDisplay("BetterAuto", width, height, densityDpi, surface, 0)
            virtualDisplay = display
            presentation = LauncherPresentation(context, display.display).also { it.show() }
            LauncherSettings.get(context).onSessionStart()
            NowPlaying.acquire(context) // released by stop(), which checks for a presentation
            CarNotifications.acquire()
            // Messages read aloud and callers announced, while this car screen is up
            com.simoneluconi.betterauto.voice.MessageReader.start(context)
            com.simoneluconi.betterauto.voice.CallAnnouncer.start(context)
            // "hi batata", while the setting is on
            com.simoneluconi.betterauto.voice.wake.WakeListener.start(context)
            EventLog.log("Projection started: ${width}x$height @ $densityDpi dpi")
            prepareMirror()
            // The head unit started over while the car showed the phone's screen: it comes back, not the launcher
            if (SystemClock.uptimeMillis() - phoneLeftAt < PHONE_BACK_WITHIN_MS && CarAudio.mediaProjection != null) showPhone(true)
        } catch (e: Exception) {
            EventLog.log("Projection failed: $e")
        }
    }

    /** Draws the screen again although nothing changed: a live pipeline then hands out a frame. */
    fun redraw() = main.post {
        presentation?.window?.decorView?.invalidate()
    }

    /** False while the car shows its own screen: the launcher stops drawing; true brings it back up to date. */
    fun setActive(active: Boolean) = main.post {
        val target = presentation ?: return@post
        target.setActive(active)
        if (active) target.window?.decorView?.invalidate()
    }

    fun stop() = main.post {
        if (active === this) active = null
        if (showingPhone) {
            leavePhone()
            phoneLeftAt = SystemClock.uptimeMillis()
        }
        surface = null
        if (presentation != null) {
            NowPlaying.release()
            CarNotifications.release()
            com.simoneluconi.betterauto.voice.MessageReader.stop()
            com.simoneluconi.betterauto.voice.CallAnnouncer.stop()
            com.simoneluconi.betterauto.voice.wake.WakeListener.stop()
        }
        presentation?.dismiss()
        presentation = null
        virtualDisplay?.release()
        virtualDisplay = null
    }

    /** Converts a head unit touch report into a MotionEvent for the launcher UI. */
    fun dispatchTouch(touch: TouchEvent, touchWidth: Int, touchHeight: Int) = main.post {
        val target = presentation ?: return@post
        val pointers = touch.pointerDataList
        if (pointers.isEmpty()) return@post // MotionEvent needs at least one pointer
        val viewport = CarState.viewportFor(width, height)
        val pointerIndex = touch.actionIndex.coerceIn(0, pointers.lastIndex) shl MotionEvent.ACTION_POINTER_INDEX_SHIFT
        val action = when (touch.action) {
            PointerAction.ACTION_DOWN -> MotionEvent.ACTION_DOWN
            PointerAction.ACTION_UP -> MotionEvent.ACTION_UP
            PointerAction.ACTION_POINTER_DOWN -> MotionEvent.ACTION_POINTER_DOWN or pointerIndex
            PointerAction.ACTION_POINTER_UP -> MotionEvent.ACTION_POINTER_UP or pointerIndex
            else -> MotionEvent.ACTION_MOVE
        }
        val now = SystemClock.uptimeMillis()
        if (showingPhone) {
            // One finger on the phone's screen: the first pointer's whole touch
            if (touch.actionIndex == 0 || action == MotionEvent.ACTION_MOVE) {
                val (frameX, frameY) = viewport.touchToFrame(pointers[0].x.toFloat(), pointers[0].y.toFloat(), touchWidth, touchHeight)
                touchPhone(action, frameX, frameY, now)
            }
            return@post
        }
        if (action == MotionEvent.ACTION_DOWN) touchDownTime = now

        val properties = Array(pointers.size) { i ->
            MotionEvent.PointerProperties().apply {
                id = pointers[i].pointerId
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
        }
        val coords = Array(pointers.size) { i ->
            val (frameX, frameY) = viewport.touchToFrame(pointers[i].x.toFloat(), pointers[i].y.toFloat(), touchWidth, touchHeight)
            MotionEvent.PointerCoords().apply {
                x = frameX
                y = frameY
                pressure = 1f
                size = 1f
            }
        }
        val event = MotionEvent.obtain(
            touchDownTime, now, action, pointers.size, properties, coords,
            0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
        )
        target.dispatchTouch(event)
        event.recycle()
    }

    /** A key from the car (d-pad, knob press, back, media keys); AA keycodes below 65536 are Android's. */
    fun dispatchKey(keyCode: Int, down: Boolean, longPress: Boolean) = main.post {
        val target = presentation ?: return@post
        // Media keys (steering wheel) act on the player directly, whatever has focus
        when (keyCode) {
            // Play and pause as their own keys mean exactly that (some cars send them besides play/pause);
            // play with no player around starts the last music app, as the screen's play button does
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                if (down) if (NowPlaying.isPlaying) NowPlaying.pause() else NowPlaying.resume()
                return@post
            }
            KeyEvent.KEYCODE_MEDIA_PLAY -> {
                if (down) NowPlaying.resume()
                return@post
            }
            KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                if (down) {
                    CarAudio.onCarPause()
                    NowPlaying.pause()
                }
                return@post
            }
            // A short press changes track, holding runs through it (decided on release)
            KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                if (down) KeyScrub.press(forward = keyCode == KeyEvent.KEYCODE_MEDIA_NEXT) else KeyScrub.release()
                return@post
            }
            // Steering wheel voice button
            KeyEvent.KEYCODE_SEARCH, KeyEvent.KEYCODE_VOICE_ASSIST, KeyEvent.KEYCODE_ASSIST -> {
                if (down) VoiceAssistant.toggle(context)
                return@post
            }
            // Steering wheel phone buttons: answer a ringing call, hang up or decline
            KeyEvent.KEYCODE_CALL -> if (Calls.current.value?.phase == CallPhase.RINGING) {
                if (down) Calls.answer()
                return@post
            }
            KeyEvent.KEYCODE_ENDCALL -> if (Calls.current.value != null) {
                if (down) Calls.end()
                return@post
            }
        }
        if (showingPhone) when (keyCode) {
            // The car's Back is the phone's (YouTube leaves its full screen); Home brings the launcher back
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> {
                if (down) MirrorTouchService.instance?.back()
                return@post
            }
            KeyEvent.KEYCODE_HOME -> {
                if (down) showPhone(false)
                return@post
            }
        }
        val now = SystemClock.uptimeMillis()
        if (down) keyDownTimes[keyCode] = now
        val downTime = keyDownTimes[keyCode] ?: now
        val flags = if (longPress) KeyEvent.FLAG_LONG_PRESS else 0
        target.dispatchKey(
            KeyEvent(downTime, now, if (down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, keyCode, 0, 0, -1, 0, flags, InputDevice.SOURCE_DPAD)
        )
        if (!down) keyDownTimes.remove(keyCode)
    }

    /** The phone's own screen on the whole car screen ([on], the bar's button), or the launcher back. */
    fun showPhone(on: Boolean): Boolean = main.post {
        if (on == showingPhone) return@post
        val encoderSurface = surface ?: return@post
        if (!on) {
            leavePhone()
            virtualDisplay?.surface = encoderSurface
            presentation?.window?.decorView?.invalidate()
            EventLog.log("Phone screen on the car: back to the launcher")
            return@post
        }
        // The same consent that copies the sound: the whole screen, given at each connection
        val mirror = consentedMirror() ?: return@post
        virtualDisplay?.surface = null
        mirror.surface = encoderSurface
        showingPhone = true
        keepPhoneScreenOn(true)
        val touch = MirrorTouchService.instance
        touch?.showButton(true)
        EventLog.log(
            "Phone screen on the car" + ((touch?.frontApp() ?: NowPlaying.track.value?.packageName)?.let { ": $it" } ?: "") +
                if (touch == null) "; no touch: BetterAuto is off in the phone's Settings → Accessibility" else ""
        )
    }

    /** The mirror lets go of the encoder surface; the caller gives it back to the launcher. */
    private fun leavePhone() {
        mirrorDisplay?.surface = null
        showingPhone = false
        phoneStroke.clear()
        keepPhoneScreenOn(false)
        MirrorTouchService.instance?.showButton(false)
    }

    /** The mirror of the phone's screen, if the driver gave the screen capture consent (it also copies the sound). */
    private fun consentedMirror(): VirtualDisplay? {
        val capture = CarAudio.mediaProjection
        if (capture == null) {
            EventLog.log("Phone screen on the car: no screen capture consent (Enable car audio), asked on the phone")
            // Said on the car (a tap that does nothing looks broken), and Android's own question put up on the phone
            com.simoneluconi.betterauto.assist.AssistVoice.say(context, context.getString(R.string.mirror_no_consent), show = true)
            runCatching {
                context.startActivity(
                    Intent(context, com.simoneluconi.betterauto.AudioConsentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
            // The start above is dropped without a word from the background: a notification to tap always works
            com.simoneluconi.betterauto.AapService.showScreenConsent(context)
            showOnceConsented(CONSENT_WAIT_S)
            return null
        }
        return mirrorFor(capture)
    }

    /** The phone's screen as asked, once the consent comes (checked each second for [seconds]): no second tap needed. */
    private fun showOnceConsented(seconds: Int) {
        main.postDelayed({
            when {
                active !== this || showingPhone -> Unit
                CarAudio.mediaProjection != null -> showPhone(true)
                seconds > 1 -> showOnceConsented(seconds - 1)
            }
        }, 1000)
    }

    /**
     * The mirror made as soon as there is a consent, idle (no surface) until the phone's screen is asked for:
     * Android stops a capture that made no display within 5 minutes of its consent ("a token that has timed out"),
     * which took the car's sound with it when the phone's screen was asked for later.
     */
    fun prepareMirror() = main.post {
        if (width > 0) CarAudio.mediaProjection?.let { mirrorFor(it) }
    }

    /** One mirror of the phone's screen per consent: Android lets a capture make a single display. */
    private fun mirrorFor(capture: MediaProjection): VirtualDisplay? {
        if (mirrorOwner === capture) mirrorDisplay?.let {
            it.resize(width, height, densityDpi)
            return it
        }
        mirrorDisplay?.release()
        mirrorDisplay = null
        mirrorOwner = null
        return try {
            capture.createVirtualDisplay(
                "BetterAuto phone", width, height, densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, null, null, null,
            ).also {
                mirrorDisplay = it
                mirrorOwner = capture
            }
        } catch (e: Exception) {
            EventLog.log("Phone screen on the car: no mirror of the phone's screen: $e")
            null
        }
    }

    /** The car shows what the phone shows: its screen stays on (and wakes) while it does. */
    @Suppress("DEPRECATION") // the one wake lock that turns the screen on for an app; capped by its timeout
    private fun keepPhoneScreenOn(on: Boolean) {
        if (!on) {
            screenLock?.let { if (it.isHeld) it.release() }
            screenLock = null
            return
        }
        if (screenLock != null) return
        screenLock = context.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "BetterAuto:phoneScreen")
            .apply {
                setReferenceCounted(false)
                acquire(SCREEN_ON_MAX_MS)
            }
    }

    /** A finger on the car while it shows the phone's screen: sent to the phone as one gesture when it lifts. */
    private fun touchPhone(action: Int, frameX: Float, frameY: Float, now: Long) {
        val service = MirrorTouchService.instance
        if (service == null) {
            // No touch on the phone (the accessibility service is off): a tap brings the launcher back, never stuck
            if (action and MotionEvent.ACTION_MASK == MotionEvent.ACTION_UP) showPhone(false)
            return
        }
        val phone = Point()
        @Suppress("DEPRECATION") // the size as the screen is turned now, which is what the mirror shows
        context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)?.getRealSize(phone)
        val point = PhoneMirror.toPhone(frameX, frameY, width, height, phone.x, phone.y)
        when (action and MotionEvent.ACTION_MASK) {
            MotionEvent.ACTION_DOWN -> {
                phoneStroke.clear()
                phoneStrokeStart = now
                point?.let(phoneStroke::add)
            }
            MotionEvent.ACTION_MOVE -> if (point != null && phoneStroke.size < MAX_STROKE_POINTS) phoneStroke.add(point)
            MotionEvent.ACTION_UP -> {
                point?.let(phoneStroke::add)
                val button = service.buttonBounds
                val first = phoneStroke.firstOrNull()
                if (button != null && first != null && point != null &&
                    button.contains(first.first.toInt(), first.second.toInt()) && button.contains(point.first.toInt(), point.second.toInt())
                ) {
                    // Our own button: handled here rather than trusting a gesture to reach the service's own window
                    showPhone(false)
                } else if (phoneStroke.isNotEmpty()) {
                    service.gesture(phoneStroke.toList(), now - phoneStrokeStart)
                }
                phoneStroke.clear()
            }
        }
    }

    companion object {
        /** The projection currently on the car screen, if any (used by debug tools). */
        @Volatile
        var active: Projection? = null
            private set

        // The mirror lives as long as the consent it came from, across sessions (a head unit starting over)
        private var mirrorDisplay: VirtualDisplay? = null
        private var mirrorOwner: MediaProjection? = null

        /** When a session ended while the car showed the phone's screen, for the next one (a head unit starting over). */
        private var phoneLeftAt = Long.MIN_VALUE / 2
        private const val PHONE_BACK_WITHIN_MS = 10_000L

        private const val SCREEN_ON_MAX_MS = 4 * 60 * 60 * 1000L
        private const val MAX_STROKE_POINTS = 200
        private const val CONSENT_WAIT_S = 60
    }

    /** Rotary knob: each detent moves focus to the next (clockwise) or previous control, like Tab / Shift+Tab. */
    fun dispatchRotary(delta: Int) = main.post {
        val target = presentation ?: return@post
        val meta = if (delta < 0) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0
        repeat(kotlin.math.abs(delta)) {
            val now = SystemClock.uptimeMillis()
            for (action in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
                target.dispatchKey(KeyEvent(now, now, action, KeyEvent.KEYCODE_TAB, 0, meta))
            }
        }
    }
}
