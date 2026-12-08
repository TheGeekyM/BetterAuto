package com.simoneluconi.betterauto.map.hazards

import android.content.Context
import com.simoneluconi.betterauto.EventLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.IOException

/**
 * The road hazards the driver reported, kept on the phone only (`files/hazards/hazards.json`; the app is not backed
 * up): personal driving data, never sent anywhere, never logged with a place. Changes are applied at once to
 * [hazards] and written in the background, one at a time.
 */
object HazardStore {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private val _hazards = MutableStateFlow<List<RoadHazard>>(emptyList())

    /** Every hazard kept (empty until the file is read). */
    val hazards: StateFlow<List<RoadHazard>> = _hazards

    @Volatile private var app: Context? = null
    @Volatile private var loaded = false

    /** Reads the file once. Any thread; cheap when called again. */
    fun init(context: Context) {
        if (app != null) return
        val ctx = context.applicationContext
        app = ctx
        scope.launch {
            lock.withLock {
                val file = file(ctx)
                val list = if (file.exists()) runCatching { HazardJson.decode(file.readText()) }.getOrDefault(emptyList()) else emptyList()
                // A report made while the file was being read is kept too, and written now
                val early = _hazards.value
                if (list.isNotEmpty()) _hazards.value = early.fold(list) { all, h -> HazardRules.add(all, h).first }
                loaded = true
                if (list.isNotEmpty()) EventLog.log("Hazards: ${list.size} kept")
                if (early.isNotEmpty()) write(ctx)
            }
        }
    }

    /** Adds a report (merged into a known hazard when it is one, [HazardRules.add]); true when merged. Main thread. */
    fun add(context: Context, report: RoadHazard): Boolean {
        init(context)
        val current = _hazards.value
        val withId = report.copy(id = (current.maxOfOrNull { it.id } ?: 0L).coerceAtLeast(System.currentTimeMillis()) + 1)
        val (next, merged) = HazardRules.add(current, withId)
        _hazards.value = next
        save()
        return merged
    }

    fun remove(context: Context, id: Long) {
        init(context)
        _hazards.value = HazardRules.remove(_hazards.value, id)
        save()
    }

    fun clear(context: Context) {
        init(context)
        _hazards.value = emptyList()
        save()
        EventLog.log("Hazards: all cleared")
    }

    private fun save() {
        val ctx = app ?: return
        scope.launch {
            lock.withLock {
                // Never over the file before it was read: what it held would be lost (written once it is)
                if (loaded) write(ctx)
            }
        }
    }

    /** Under [lock]. */
    private fun write(ctx: Context) {
        val file = file(ctx)
        try {
            file.parentFile?.mkdirs()
            val partial = File(file.parentFile, file.name + ".part")
            partial.writeText(HazardJson.encode(_hazards.value))
            if (!partial.renameTo(file)) throw IOException("not saved")
        } catch (e: Exception) {
            EventLog.log("Hazards: not saved (${e.message})")
        }
    }

    private fun file(context: Context) = File(context.filesDir, "hazards/hazards.json")
}
