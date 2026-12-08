package com.simoneluconi.betterauto.car

import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import com.simoneluconi.betterauto.EventLog
import moe.shizuku.server.IShizukuService
import rikka.shizuku.Shizuku
import java.lang.reflect.Proxy
import java.util.concurrent.Executor
import java.util.function.Supplier
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/**
 * The phone's WiFi hotspot while the car is on USB, so the head unit (which remembers the hotspot) gets the
 * internet: USB tethering can't share the cable with the projection, which holds it in accessory mode.
 * Android lets no ordinary app start the hotspot; the shell user can (TETHER_PRIVILEGED), so [HotspotMain]
 * runs as the shell through Shizuku. Without Shizuku, or not allowed there, nothing happens. Turned off at the
 * end only when it was turned on here, never a hotspot the driver had on already.
 */
internal object CarHotspot {
    @Volatile private var ours = false

    fun on(context: Context) = thread(name = "car-hotspot", isDaemon = true) {
        // "ok already on": the driver's own hotspot, left on at the end
        run(context, "start")?.let { ours = it == "ok started" }
    }

    fun off(context: Context) {
        if (!ours) return
        ours = false
        thread(name = "car-hotspot", isDaemon = true) { run(context, "stop") }
    }

    /** What [HotspotMain] answered when it succeeded ("ok …"); null otherwise. */
    private fun run(context: Context, what: String): String? {
        val allowed = runCatching { Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }
            .getOrDefault(false)
        if (!allowed) {
            if (what == "start") EventLog.log("Car hotspot: Shizuku not running or not allowed, hotspot left as it is")
            return null
        }
        return runCatching {
            val shizuku = IShizukuService.Stub.asInterface(Shizuku.getBinder())
            val cmd = "CLASSPATH='${context.applicationInfo.sourceDir}' /system/bin/app_process /system/bin " +
                "${HotspotMain::class.java.name} $what"
            val process = shizuku.newProcess(arrayOf("/system/bin/sh", "-c", cmd), null, null)
            val out = ParcelFileDescriptor.AutoCloseInputStream(process.inputStream).bufferedReader().readText().trim()
            runCatching { process.waitFor() }
            EventLog.log("Car hotspot $what: ${out.ifEmpty { "no answer" }}")
            out.takeIf { it.startsWith("ok") }
        }.onFailure { EventLog.log("Car hotspot $what failed: $it") }.getOrNull()
    }
}

/**
 * Runs as the shell user (`app_process`, started by [CarHotspot]): starts or stops WiFi tethering with the
 * hotspot settings the phone has saved, and prints "ok …" or why not. TetheringManager is built by hand: the
 * system context here calls itself "android", which the tethering service refuses for the shell's uid.
 */
object HotspotMain {
    private const val TETHERING_WIFI = 0

    @JvmStatic
    fun main(args: Array<String>) {
        Looper.prepareMainLooper()
        try {
            val at = Class.forName("android.app.ActivityThread")
            val system = at.getMethod("getSystemContext").invoke(at.getMethod("systemMain").invoke(null)) as Context
            val shell = object : ContextWrapper(system.createPackageContext("com.android.shell", 0)) {
                override fun getOpPackageName() = "com.android.shell"
                override fun getAttributionTag(): String? = null
            }
            val service = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java)
                .invoke(null, "tethering") as IBinder
            val tmc = Class.forName("android.net.TetheringManager")
            val tm = tmc.getDeclaredConstructor(Context::class.java, Supplier::class.java)
                .apply { isAccessible = true }.newInstance(shell, Supplier { service })
            if (args.firstOrNull() == "stop") {
                tmc.getMethod("stopTethering", Int::class.java).invoke(tm, TETHERING_WIFI)
                println("ok stopped")
                exitProcess(0)
            }
            // WifiManager.WIFI_AP_STATE_ENABLED (13) / ENABLING (12): already on, not ours to turn off later
            val wifi = shell.getSystemService(Context.WIFI_SERVICE)
            val apState = runCatching { wifi.javaClass.getMethod("getWifiApState").invoke(wifi) as Int }.getOrNull()
            if (apState == 12 || apState == 13) {
                println("ok already on")
                exitProcess(0)
            }
            val bc = Class.forName("android.net.TetheringManager\$TetheringRequest\$Builder")
            val builder = bc.getConstructor(Int::class.java).newInstance(TETHERING_WIFI)
            bc.getMethod("setExemptFromEntitlementCheck", Boolean::class.java).invoke(builder, true)
            bc.getMethod("setShouldShowEntitlementUi", Boolean::class.java).invoke(builder, false)
            val request = bc.getMethod("build").invoke(builder)
            val cbc = Class.forName("android.net.TetheringManager\$StartTetheringCallback")
            val callback = Proxy.newProxyInstance(cbc.classLoader, arrayOf(cbc)) { _, m, a ->
                when (m.name) {
                    "onTetheringStarted" -> { println("ok started"); exitProcess(0) }
                    // 14: no permission; 13: entitlement; see TetheringManager.TETHER_ERROR_*
                    "onTetheringFailed" -> { println("failed, error ${a?.firstOrNull()}"); exitProcess(1) }
                }
                null
            }
            tmc.getMethod("startTethering", request.javaClass, Executor::class.java, cbc)
                .invoke(tm, request, Executor { it.run() }, callback)
            Handler(Looper.getMainLooper()).postDelayed({ println("no answer from tethering in 10 s"); exitProcess(2) }, 10_000)
            Looper.loop()
        } catch (e: Throwable) {
            println("failed: ${e.cause ?: e}")
            exitProcess(1)
        }
    }
}
