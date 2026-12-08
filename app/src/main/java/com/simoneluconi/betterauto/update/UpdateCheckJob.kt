package com.simoneluconi.betterauto.update

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import com.simoneluconi.betterauto.EventLog
import kotlin.concurrent.thread

/**
 * The daily update check, on Wi-Fi only (an unmetered network: the APK is large): finds a newer build, downloads and
 * checks it, and says "Update ready" in a notification. It never installs: that waits for the driver's tap.
 */
class UpdateCheckJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        thread(name = "update-check") {
            runCatching { Updater.checkInBackground(applicationContext) }
                .onFailure { EventLog.log("Updates: daily check failed, ${it.javaClass.simpleName}") }
            jobFinished(params, false)
        }
        return true
    }

    // Stopped (Wi-Fi gone): tried again at the next period
    override fun onStopJob(params: JobParameters) = false

    companion object {
        private const val JOB_ID = 4202
        private const val PERIOD_MS = 24 * 60 * 60 * 1000L

        /** Schedules the check when the setting is on (once: a pending job is left as it is), cancels it when off. */
        fun schedule(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
            if (!Updater.autoCheck(context)) {
                scheduler.cancel(JOB_ID)
                return
            }
            if (scheduler.getPendingJob(JOB_ID) != null) return
            val job = JobInfo.Builder(JOB_ID, ComponentName(context, UpdateCheckJob::class.java))
                .setPeriodic(PERIOD_MS)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
                .setPersisted(true)
                .build()
            scheduler.schedule(job)
        }
    }
}
