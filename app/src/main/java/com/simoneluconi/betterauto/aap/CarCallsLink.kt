package com.simoneluconi.betterauto.aap

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.simoneluconi.betterauto.AapService
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.audio.CarAudio
import com.simoneluconi.betterauto.audio.ShizukuAudio
import java.io.Closeable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Keeps the phone connected to the car for calls (the hands-free profile) for a session: after a moment for the
 * car to do it, connects it if still not (through Shizuku), and again whenever the car drops it. [BluetoothChannel]
 * starts it once paired on both sides; [AapSession] on its own when the head unit offers no Bluetooth channel but
 * the session came wirelessly through the car's Bluetooth ([WirelessCar]): Open Headunit leaves the channel out when
 * it cannot read its own address, and the phone then stayed off the car's calls.
 */
@SuppressLint("MissingPermission") // BLUETOOTH_CONNECT: asked for on the Wireless page, a refused call only fails
class CarCallsLink(private val context: Context, private val carAddress: String) : Closeable {
    private val adapter get() = context.getSystemService(BluetoothManager::class.java)?.adapter
    private val connecting = AtomicBoolean(false)
    private val started = AtomicBoolean(false)

    @Volatile
    private var closed = false

    @Volatile
    private var callsWatcher: BroadcastReceiver? = null

    fun start() {
        if (closed || !started.compareAndSet(false, true)) return
        watchCalls()
        connectIfIdle()
    }

    /**
     * After a moment for the car to do it, connects the phone for calls if it is still not (through Shizuku).
     * An Audi MMX2 does not answer for the first minute or two after starting (each try times out after ~6 s,
     * a manual one 90 s in worked): tried again until it does, for a few minutes.
     */
    private fun connectIfIdle() {
        // One run at a time: a drop while the first one still tries only keeps it going
        if (!connecting.compareAndSet(false, true)) return
        thread(name = "car-calls-connect", isDaemon = true) {
            try {
                connectLoop()
            } catch (_: InterruptedException) {
            } finally {
                connecting.set(false)
            }
        }
    }

    private fun connectLoop() {
        var wait = CONNECT_WAIT_MS
        for (attempt in 1..CONNECT_TRIES) {
            Thread.sleep(wait)
            wait = CONNECT_RETRY_MS
            if (closed) return
            val state = headsetState()
            if (state == null) {
                EventLog.log("Bluetooth: Android does not say whether the car is connected for calls, leaving it")
                return
            }
            // Only a done connection counts: one the car started may still fail, and is looked at again next time
            if (state == BluetoothProfile.STATE_CONNECTED) {
                AapService.cancelCallsNotConnected(context)
                return
            }
            if (state == BluetoothProfile.STATE_CONNECTING) continue
            if (attempt == 1) EventLog.log("Bluetooth: the car did not connect the phone for calls, connecting it")
            if (!ShizukuAudio.connectBluetooth(context, carAddress)) {
                EventLog.log("Bluetooth: the phone cannot connect the car by itself without Shizuku, the driver is told")
                AapService.showCallsNotConnected(context)
                return
            }
            EventLog.log("Bluetooth: connection to the car asked (try $attempt)")
        }
        EventLog.log("Bluetooth: the car never answered, the phone stays off its calls")
        AapService.showCallsNotConnected(context)
    }

    /**
     * Follows the car's calls connection for the whole session: a car switched off and on again quickly keeps the
     * wireless session but drops the phone's calls, and does not always bring them back by itself.
     */
    private fun watchCalls() {
        val watcher = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val about = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return
                if (!about.address.equals(carAddress, ignoreCase = true) || closed) return
                val state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
                val previous = intent.getIntExtra(BluetoothProfile.EXTRA_PREVIOUS_STATE, -1)
                when {
                    state == BluetoothProfile.STATE_CONNECTED -> {
                        EventLog.log("Bluetooth: connected to the car for calls")
                        AapService.cancelCallsNotConnected(context)
                        CarAudio.onCarCallsBack()
                    }
                    state == BluetoothProfile.STATE_DISCONNECTED && previous != BluetoothProfile.STATE_CONNECTING -> {
                        EventLog.log("Bluetooth: the car dropped the phone's calls connection")
                        CarAudio.onCarCallsDropped()
                        connectIfIdle()
                    }
                }
            }
        }
        // A system broadcast, protected: exporting the receiver lets nobody else in
        ContextCompat.registerReceiver(context, watcher, IntentFilter(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED), ContextCompat.RECEIVER_EXPORTED)
        callsWatcher = watcher
    }

    /** The car's calls connection (hands-free profile), a BluetoothProfile.STATE_*; null when Android does not say. */
    private fun headsetState(): Int? {
        val adapter = adapter ?: return null
        val device = runCatching { adapter.getRemoteDevice(carAddress) }.getOrNull() ?: return null
        val ready = CountDownLatch(1)
        var state: Int? = null
        val asked = runCatching {
            adapter.getProfileProxy(context, object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                    state = runCatching { proxy.getConnectionState(device) }.getOrNull()
                    adapter.closeProfileProxy(profile, proxy)
                    ready.countDown()
                }

                override fun onServiceDisconnected(profile: Int) = Unit
            }, BluetoothProfile.HEADSET)
        }.getOrDefault(false)
        if (!asked || !ready.await(3, TimeUnit.SECONDS)) return null
        return state
    }

    override fun close() {
        closed = true
        AapService.cancelCallsNotConnected(context)
        callsWatcher?.let { runCatching { context.unregisterReceiver(it) } }
        callsWatcher = null
    }

    companion object {
        /** How long the car gets to connect the phone for calls by itself. */
        private const val CONNECT_WAIT_MS = 10_000L
        /** Between tries while the car does not answer: longer than a try's own timeout (~6 s). */
        private const val CONNECT_RETRY_MS = 20_000L
        /** About four minutes of tries in all. */
        private const val CONNECT_TRIES = 12

        /** Only the last two bytes in the log: it is shared when debugging. */
        fun masked(address: String) = "XX:XX:XX:XX:" + address.takeLast(5)
    }
}

/** The car the current wireless session reached through its Bluetooth (its address), null otherwise. */
object WirelessCar {
    @Volatile
    var address: String? = null
}
