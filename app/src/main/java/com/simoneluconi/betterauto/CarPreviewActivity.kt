package com.simoneluconi.betterauto

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.simoneluconi.betterauto.map.MapLocation
import com.simoneluconi.betterauto.map.nav.Navigation
import com.simoneluconi.betterauto.media.NowPlaying
import com.simoneluconi.betterauto.notifications.CarNotifications
import com.simoneluconi.betterauto.ui.launcher.LauncherRoot

/** Development aid: the car launcher full screen on the phone, to iterate on the UI without a head unit. */
class CarPreviewActivity : ComponentActivity() {
    private var releaseLocation: (() -> Unit)? = null
    private var warnings: kotlinx.coroutines.Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContent { LauncherRoot() }
    }

    override fun onStart() {
        super.onStart()
        NowPlaying.acquire(this)
        CarNotifications.acquire()
        // The trip is guided here too while the preview is in front (the launcher guides only on the car's screen):
        // a route to try on the phone, its line, prompts and following
        Navigation.screenShown(this)
        releaseLocation = MapLocation.request(this)
        // "hi batata" too, to try it on the phone (in the car it starts with the projection)
        com.simoneluconi.betterauto.voice.wake.WakeListener.start(this)
        // The spoken warnings for marked bumps, potholes and cameras ahead: in the car they come with its session,
        // here with the preview (not both: a car connected has its own)
        if (!com.simoneluconi.betterauto.car.VehicleData.snapshot.value.connected) {
            warnings = lifecycleScope.launch {
                launch { com.simoneluconi.betterauto.map.hazards.HazardWatch.watch(this@CarPreviewActivity) }
                launch { com.simoneluconi.betterauto.map.cameras.CameraWatch.watch(this@CarPreviewActivity) }
            }
        }
    }

    override fun onStop() {
        warnings?.cancel()
        warnings = null
        com.simoneluconi.betterauto.voice.wake.WakeListener.stop()
        releaseLocation?.invoke()
        releaseLocation = null
        Navigation.screenGone()
        NowPlaying.release()
        CarNotifications.release()
        super.onStop()
    }
}
