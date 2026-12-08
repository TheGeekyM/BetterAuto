package com.simoneluconi.betterauto.projection

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.TextView
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.R

/**
 * Touch on the car while it shows the phone's screen ([Projection.showPhone]): the car's touches become gestures on
 * the phone, the car's Back key the phone's Back. Also the "back to BetterAuto" button over the phone's screen
 * (so on the car too). An accessibility service because it
 * is the one way an app can touch other apps without root or Shizuku, and Shizuku stops whenever the phone connects
 * to the car by USB. It also tells which app is in front ([frontApp]), for the log. It reads nothing else on the screen.
 */
class MirrorTouchService : AccessibilityService() {
    private val main = Handler(Looper.getMainLooper())
    private var button: View? = null

    /** Where the "back to BetterAuto" button is on the phone's screen, while it is shown and laid out (any thread). */
    @Volatile
    var buttonBounds: Rect? = null
        private set

    override fun onServiceConnected() {
        instance = this
        EventLog.log("Phone screen on the car: touch ready")
        if (Projection.active?.showingPhone == true) showButton(true)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    /**
     * The app in front now: the package of the active window, asked when needed rather than followed through events
     * (an app already open when the service started, or opening a link in itself, sends none). Our button never takes
     * the focus, so it is never the answer. Only the package name is read.
     */
    fun frontApp(): String? = runCatching { rootInActiveWindow?.packageName?.toString() }.getOrNull()

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        showButton(false)
        if (instance === this) instance = null
        super.onDestroy()
    }

    /** One finger's whole touch, sent when it lifts: a tap, a long press or a swipe, at the speed it went. */
    fun gesture(points: List<Pair<Float, Float>>, durationMs: Long): Boolean = main.post {
        if (points.isEmpty()) return@post
        val path = Path().apply {
            moveTo(points[0].first, points[0].second)
            for (p in points.drop(1)) lineTo(p.first, p.second)
        }
        val duration = durationMs.coerceIn(1L, GestureDescription.getMaxGestureDuration())
        val sent = dispatchGesture(
            GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, duration)).build(),
            null, null,
        )
        if (!sent) EventLog.log("Phone screen on the car: the phone refused a touch")
    }

    fun back(): Boolean = main.post { performGlobalAction(GLOBAL_ACTION_BACK) }

    /** The button back to the launcher, over every app while the car shows the phone's screen. */
    fun showButton(show: Boolean): Boolean = main.post {
        val windows = getSystemService(WindowManager::class.java)
        if (!show) {
            button?.let { runCatching { windows.removeView(it) } }
            button = null
            buttonBounds = null
            return@post
        }
        if (button != null) return@post
        val dp = resources.displayMetrics.density
        val view = TextView(this).apply {
            text = getString(R.string.mirror_back_to_launcher)
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setPadding((18 * dp).toInt(), (9 * dp).toInt(), (18 * dp).toInt(), (9 * dp).toInt())
            // A fixed dark pill: it sits over any app's picture, light or dark
            background = GradientDrawable().apply {
                cornerRadius = 100 * dp
                setColor(Color.argb(170, 0, 0, 0))
            }
            setOnClickListener { Projection.active?.showPhone(false) }
            addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                val at = IntArray(2).also(v::getLocationOnScreen)
                buttonBounds = Rect(at[0], at[1], at[0] + v.width, at[1] + v.height)
            }
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            // Top middle: free in YouTube's full screen (title at the left, buttons at the right, the bar below)
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (10 * dp).toInt()
        }
        runCatching { windows.addView(view, params) }
            .onSuccess { button = view }
            .onFailure { EventLog.log("Phone screen on the car: no button over the phone's screen: $it") }
    }

    companion object {
        /** The service while the driver has it on (Settings → Accessibility → BetterAuto), else null. */
        @Volatile
        var instance: MirrorTouchService? = null
            private set
    }
}
