package com.simoneluconi.betterauto

import android.app.Application
import com.simoneluconi.betterauto.assist.DrivingAssist
import com.simoneluconi.betterauto.update.UpdateCheckJob

/** Starts what every entry point needs before anything logs: the service, the app, the listeners. */
class BetterAutoApp : Application() {
    override fun onCreate() {
        super.onCreate()
        EventLog.init(this)
        // Follows the car sessions from here: the end of a drive is seen even with no car screen left
        DrivingAssist.init(this)
        // The players' audio sessions, for the music page's ring (they announce them once, when a song starts)
        com.simoneluconi.betterauto.media.AudioLevels.watchSessions(this)
        // The daily update check (a pending one is left as it is)
        UpdateCheckJob.schedule(this)
    }
}
