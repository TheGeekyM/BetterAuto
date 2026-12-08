package com.simoneluconi.betterauto.update

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.SigningInfo
import android.os.Build
import androidx.core.content.edit
import com.simoneluconi.betterauto.BuildConfig
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.MainActivity
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.smarthome.SecretStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** Where the updater is: shown by the phone settings' "Updates" section. */
sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val versionName: String) : UpdateState
    data class Available(val update: Update) : UpdateState
    data class Downloading(val update: Update, val percent: Int) : UpdateState
    data class Ready(val update: Update, val file: File) : UpdateState
    data class Failed(val problem: UpdateProblem) : UpdateState
}

enum class UpdateProblem { BAD_REPO, NO_RELEASE, NO_APK, UNAUTHORIZED, RATE_LIMITED, NETWORK, DOWNLOAD, OTHER_APP, NOT_NEWER, SIGNATURE }

private class UpdateFailure(val problem: UpdateProblem, message: String) : Exception(message)

/**
 * The in-app updater, for builds put on GitHub releases (the driver otherwise installs them by cable): reads the
 * repository's latest release, downloads its APK into the app's own cache, and installs it only when it is a higher
 * version of this very app signed with the same certificate (the system's install prompt still asks the driver).
 * A daily check on Wi-Fi ([UpdateCheckJob]) says so in a notification. The GitHub token (private repositories) is
 * kept in [SecretStore], sent only to api.github.com and never logged.
 */
object Updater {
    private const val PREFS = "updates"
    private const val KEY_REPO = "repo"
    private const val KEY_AUTO = "auto_check"
    private const val KEY_NOTIFIED = "notified_code"
    private const val SECRET_TOKEN = "github_token"
    private const val CHANNEL_ID = "updates"
    private const val NOTIFICATION_ID = 4310

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val busy = Mutex()
    // Redirects followed: a private asset goes on to GitHub's file host, and OkHttp drops the token on another host
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun secrets(context: Context) = SecretStore(context, PREFS)

    fun repo(context: Context): String = prefs(context).getString(KEY_REPO, null) ?: UpdateRules.DEFAULT_REPO

    /** False when [input] is not "owner/name" (or a github.com link to one). */
    fun setRepo(context: Context, input: String): Boolean {
        val repo = UpdateRules.repo(input) ?: return false
        prefs(context).edit { putString(KEY_REPO, repo) }
        EventLog.log("Updates: repository set to $repo")
        return true
    }

    fun autoCheck(context: Context): Boolean = prefs(context).getBoolean(KEY_AUTO, true)

    fun setAutoCheck(context: Context, on: Boolean) {
        prefs(context).edit { putBoolean(KEY_AUTO, on) }
        EventLog.log("Updates: daily check ${if (on) "on" else "off"}")
        UpdateCheckJob.schedule(context)
    }

    fun hasToken(context: Context): Boolean = secrets(context).get(SECRET_TOKEN) != null

    /** Blank removes it; false for what can't be a token (an HTTP header takes printable ASCII only). Never logged. */
    fun setToken(context: Context, token: String): Boolean {
        val t = token.trim()
        if (!UpdateRules.tokenLooksValid(t) && t.isNotEmpty()) return false
        secrets(context).put(SECRET_TOKEN, t.takeIf { it.isNotEmpty() })
        EventLog.log("Updates: GitHub token ${if (t.isEmpty()) "removed" else "saved"}")
        return true
    }

    /** "Check now", and the download when [download] and there is something newer. */
    fun checkNow(context: Context, download: Boolean = false) {
        val app = context.applicationContext
        scope.launch { busy.withLock { run(app, download, background = false) } }
    }

    /** Downloads (and checks) what the last check found. */
    fun download(context: Context) = checkNow(context, download = true)

    /** The daily check, on the job's own thread. */
    internal fun checkInBackground(context: Context) {
        kotlinx.coroutines.runBlocking { busy.withLock { run(context.applicationContext, download = true, background = true) } }
    }

    /** Always ends in a state with a way on (never stuck on Checking or Downloading). */
    private fun run(context: Context, download: Boolean, background: Boolean) {
        try {
            check(context, download, background)
        } catch (e: Exception) {
            // Not the message: it could carry a header
            EventLog.log("Updates: failed, ${e.javaClass.simpleName}")
            _state.value = UpdateState.Failed(UpdateProblem.NETWORK)
        }
    }

    private fun check(context: Context, download: Boolean, background: Boolean) {
        val update = try {
            _state.value = UpdateState.Checking
            latest(context)
        } catch (e: UpdateFailure) {
            EventLog.log("Updates: check failed, ${e.message}")
            _state.value = UpdateState.Failed(e.problem)
            return
        }
        if (update == null || !UpdateRules.isNewer(update, BuildConfig.VERSION_CODE.toLong())) {
            EventLog.log("Updates: up to date (${BuildConfig.VERSION_NAME}, ${BuildConfig.VERSION_CODE}; latest ${update?.versionCode})")
            _state.value = UpdateState.UpToDate(BuildConfig.VERSION_NAME)
            return
        }
        EventLog.log("Updates: ${update.versionName} (${update.versionCode}) available")
        _state.value = UpdateState.Available(update)
        // Downloaded and checked before: ready as it is
        cached(context, update)?.let { file ->
            _state.value = UpdateState.Ready(update, file)
            if (background) notify(context, update, ready = true)
            return
        }
        if (!download) return
        val file = try {
            fetch(context, update)
        } catch (e: UpdateFailure) {
            EventLog.log("Updates: download refused, ${e.message}")
            _state.value = UpdateState.Failed(e.problem)
            if (background) notify(context, update, ready = false)
            return
        }
        _state.value = UpdateState.Ready(update, file)
        if (background) notify(context, update, ready = true)
    }

    /** The latest release's APK, or null when it has none by our naming. */
    private fun latest(context: Context): Update? {
        val repo = UpdateRules.repo(repo(context)) ?: throw UpdateFailure(UpdateProblem.BAD_REPO, "repository not valid")
        val request = Request.Builder().url(UpdateRules.latestUrl(repo))
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "BetterAuto")
            .withToken(context)
            .build()
        val body = try {
            client.newCall(request).execute().use { response ->
                when (response.code) {
                    200 -> response.body!!.string()
                    // GitHub says 404 for a private repository without (the right) token
                    404 -> throw UpdateFailure(UpdateProblem.NO_RELEASE, "no release (HTTP 404)")
                    401 -> throw UpdateFailure(UpdateProblem.UNAUTHORIZED, "token refused (HTTP 401)")
                    403, 429 -> throw UpdateFailure(
                        if (response.header("X-RateLimit-Remaining") == "0" || response.code == 429) UpdateProblem.RATE_LIMITED else UpdateProblem.UNAUTHORIZED,
                        "HTTP ${response.code}",
                    )
                    else -> throw UpdateFailure(UpdateProblem.NETWORK, "HTTP ${response.code}")
                }
            }
        } catch (e: IOException) {
            throw UpdateFailure(UpdateProblem.NETWORK, e.javaClass.simpleName)
        }
        val release = runCatching { UpdateRules.parseRelease(body) }.getOrElse { throw UpdateFailure(UpdateProblem.NO_RELEASE, "not a release") }
        return UpdateRules.pick(release) ?: throw UpdateFailure(UpdateProblem.NO_APK, "release ${release.tag} has no BetterAuto APK")
    }

    /** The token goes only to GitHub's API. */
    private fun Request.Builder.withToken(context: Context): Request.Builder {
        val token = secrets(context).get(SECRET_TOKEN) ?: return this
        return header("Authorization", "Bearer $token")
    }

    private fun dir(context: Context) = File(context.cacheDir, "updates").apply { mkdirs() }

    private fun fileFor(context: Context, update: Update) = File(dir(context), "BetterAuto-${update.versionName}-${update.versionCode}.apk")

    /** [update] already downloaded and still good. */
    private fun cached(context: Context, update: Update): File? =
        fileFor(context, update).takeIf { it.exists() && verify(context, it, update) == null }

    /** Downloads [update] into the app's cache and checks it. */
    private fun fetch(context: Context, update: Update): File {
        val file = fileFor(context, update)
        // Older downloads are dead weight
        dir(context).listFiles()?.filter { it.name != file.name }?.forEach { it.delete() }
        val (url, api) = UpdateRules.downloadUrl(update.asset) ?: throw UpdateFailure(UpdateProblem.DOWNLOAD, "no download address")
        val request = Request.Builder().url(url)
            .header("Accept", "application/octet-stream")
            .header("User-Agent", "BetterAuto")
            .apply { if (api) withToken(context) }
            .build()
        val part = File(file.path + ".part")
        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw UpdateFailure(UpdateProblem.DOWNLOAD, "HTTP ${response.code}")
                val body = response.body!!
                val total = body.contentLength().takeIf { it > 0 } ?: update.asset.size
                body.byteStream().use { input ->
                    part.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var done = 0L
                        var shown = -1
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            output.write(buffer, 0, n)
                            done += n
                            val percent = if (total > 0) (done * 100 / total).toInt().coerceIn(0, 100) else 0
                            if (percent != shown) {
                                shown = percent
                                _state.value = UpdateState.Downloading(update, percent)
                            }
                        }
                    }
                }
            }
        } catch (e: IOException) {
            part.delete()
            throw UpdateFailure(UpdateProblem.DOWNLOAD, e.javaClass.simpleName)
        }
        if (!part.renameTo(file)) throw UpdateFailure(UpdateProblem.DOWNLOAD, "file not kept")
        verify(context, file, update)?.let { problem ->
            file.delete()
            throw UpdateFailure(problem, "the APK is not this app's newer build ($problem)")
        }
        EventLog.log("Updates: ${update.versionName} (${update.versionCode}) downloaded and checked")
        return file
    }

    /**
     * Null when [file] is this app (same package), newer than the one installed, and signed with the very same
     * certificate; otherwise why not. Nothing to compare (no signing information) refuses too.
     */
    internal fun verify(context: Context, file: File, update: Update? = null): UpdateProblem? {
        val pm = context.packageManager
        @Suppress("DEPRECATION")
        val apk = pm.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNING_CERTIFICATES) ?: return UpdateProblem.OTHER_APP
        if (apk.packageName != context.packageName) return UpdateProblem.OTHER_APP
        if (apk.longVersionCode <= BuildConfig.VERSION_CODE) return UpdateProblem.NOT_NEWER
        if (update != null && apk.longVersionCode != update.versionCode.toLong()) return UpdateProblem.OTHER_APP
        val own = runCatching { pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo }.getOrNull()
        val ownSigners = own?.let(::signers).orEmpty()
        val apkSigners = apk.signingInfo?.let(::signers).orEmpty()
        return if (UpdateRules.sameSigner(ownSigners, apkSigners)) null else UpdateProblem.SIGNATURE
    }

    /** SHA-256 of each certificate that signed the contents. */
    private fun signers(info: SigningInfo): List<String> =
        info.apkContentsSigners.orEmpty().map { s -> MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) } }

    /** The checked APK waiting to be installed, if any (also after the app was restarted). */
    fun ready(context: Context): File? {
        (_state.value as? UpdateState.Ready)?.file?.takeIf { it.exists() }?.let { return it }
        return dir(context).listFiles()?.firstOrNull { it.name.endsWith(".apk") && verify(context, it) == null }
    }

    /** Opens the system's install prompt for the checked APK (from the settings or the notification). */
    fun startInstall(context: Context) {
        context.startActivity(Intent(context, InstallUpdateActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** "Update ready" (or only "available" when the download failed), once per version. */
    private fun notify(context: Context, update: Update, ready: Boolean) {
        val prefs = prefs(context)
        val key = update.versionCode * 2 + if (ready) 1 else 0
        if (prefs.getInt(KEY_NOTIFIED, 0) >= key) return
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, context.getString(R.string.update_channel), NotificationManager.IMPORTANCE_DEFAULT),
        )
        // Ready: a tap opens the install prompt; otherwise the app, whose settings download it
        val tap = if (ready) {
            PendingIntent.getActivity(context, 7, Intent(context, InstallUpdateActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        } else {
            PendingIntent.getActivity(context, 8, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        }
        val text = context.getString(if (ready) R.string.update_ready_text else R.string.update_available_text, update.versionName)
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(if (ready) R.string.update_ready_title else R.string.update_available_title))
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(tap)
            .build()
        manager.notify(NOTIFICATION_ID, notification)
        prefs.edit { putInt(KEY_NOTIFIED, key) }
    }

    fun cancelNotification(context: Context) {
        context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
    }
}
