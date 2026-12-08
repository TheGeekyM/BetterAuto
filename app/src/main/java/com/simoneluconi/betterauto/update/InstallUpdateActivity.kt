package com.simoneluconi.betterauto.update

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.car.VehicleData
import kotlin.concurrent.thread

/**
 * Installs the checked update through a PackageInstaller session, from the foreground (the settings' Install button or
 * the "Update ready" notification). Invisible: it stays up while the session runs and opens the system's install
 * prompt itself, from the foreground (the session's status comes to a receiver of its own, not to an activity
 * start the system might block), then closes. Never during a car session: installing ends it.
 */
class InstallUpdateActivity : Activity() {
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = status(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Recreated (rotation, process back): the session that was running is not ours any more
        if (savedInstanceState != null) return finish()
        ContextCompat.registerReceiver(this, receiver, IntentFilter(ACTION_STATUS), ContextCompat.RECEIVER_NOT_EXPORTED)
        start()
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(receiver) }
        super.onDestroy()
    }

    private fun start() {
        if (VehicleData.snapshot.value.connected) return done(R.string.update_not_in_car)
        if (!packageManager.canRequestPackageInstalls()) {
            // Android's own switch, "Install unknown apps", for BetterAuto; then Install again
            Toast.makeText(this, R.string.update_allow_installs, Toast.LENGTH_LONG).show()
            runCatching {
                startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            }
            finish()
            return
        }
        thread(name = "update-install") {
            val file = Updater.ready(this)
            if (file == null) {
                runOnUiThread { done(R.string.update_nothing_ready) }
                return@thread
            }
            val ok = runCatching { commit(file) }
                .onFailure { EventLog.log("Updates: install session failed, ${it.javaClass.simpleName}") }
                .isSuccess
            if (!ok) runOnUiThread { done(R.string.update_install_failed) }
        }
    }

    /** The same file that was checked goes into the session. */
    private fun commit(file: java.io.File) {
        val installer = packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(packageName)
            setSize(file.length())
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("base.apk", 0, file.length()).use { out ->
                file.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            // Mutable (the installer adds the status and its prompt), to our own package only
            val status = Intent(ACTION_STATUS).setPackage(packageName)
            val pending = PendingIntent.getBroadcast(this, id, status, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
            EventLog.log("Updates: installing ${file.name}")
            session.commit(pending.intentSender)
        }
    }

    private fun status(intent: Intent) {
        when (val code = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val prompt = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                if (prompt == null) done(R.string.update_install_failed) else startActivity(prompt)
            }
            PackageInstaller.STATUS_SUCCESS -> {
                Updater.cancelNotification(this)
                finish()
            }
            else -> {
                EventLog.log("Updates: not installed (status $code, ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)})")
                done(if (code == PackageInstaller.STATUS_FAILURE_ABORTED) R.string.update_install_cancelled else R.string.update_install_failed)
            }
        }
    }

    private fun done(message: Int) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        finish()
    }

    private companion object {
        const val ACTION_STATUS = "com.simoneluconi.betterauto.update.INSTALL_STATUS"
    }
}
