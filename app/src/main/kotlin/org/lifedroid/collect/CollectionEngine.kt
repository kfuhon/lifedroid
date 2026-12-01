package org.lifedroid.collect

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.lifedroid.AppGraph
import org.lifedroid.core.config.LifeDroidConfig
import org.lifedroid.core.log.LogRecord
import org.lifedroid.core.log.Stream
import org.lifedroid.core.log.Streams
import org.lifedroid.core.schedule.DueTracker
import org.lifedroid.permissions.Requirement

/** Status of one stream, for display. */
data class StreamStatus(
    val enabled: Boolean = false,
    val active: Boolean = false,
    val missing: List<Requirement> = emptyList(),
    val lastRecord: Instant? = null,
    val records: Int = 0,
    val lastError: String? = null,
)

data class EngineStatus(
    val running: Boolean = false,
    val since: Instant? = null,
    val streams: Map<String, StreamStatus> = emptyMap(),
)

/**
 * Runs the collectors while [CollectionService] is alive.
 *
 * Polling collectors are driven by a [DueTracker]. Ticks come from a coroutine timer while the
 * process is awake, and from an alarm ([TickReceiver]) so that the device is woken while idle.
 * Both paths call [tick], which only runs what is due.
 */
class CollectionEngine(private val graph: AppGraph) {

    private val context: Context get() = graph.context
    private val _status = MutableStateFlow(EngineStatus())
    val status: StateFlow<EngineStatus> = _status.asStateFlow()

    private var scope: CoroutineScope? = null
    private var job: Job? = null
    private val tickMutex = Mutex()
    private val tracker = DueTracker()
    private var active: List<Collector> = emptyList()
    private val config: LifeDroidConfig get() = graph.config.value
    private val pollLocks = mutableMapOf<String, Mutex>()

    fun start(scope: CoroutineScope) {
        if (job != null) return
        this.scope = scope
        _status.update { it.copy(running = true, since = Instant.now()) }
        job = scope.launch {
            meta("start")
            var first = true
            // Only settings that affect collection restart the collectors.
            graph.config.map { it.collectors to it.collection }.distinctUntilChanged().collectLatest {
                val cfg = graph.config.value
                if (!first) meta("config_changed")
                first = false
                restartCollectors(cfg)
                while (true) {
                    tick()
                    val next = tickMutex.withLock { tracker.nextDueAt(SystemClock.elapsedRealtime()) } ?: break
                    scheduleAlarm(next, cfg)
                    delay((next - SystemClock.elapsedRealtime()).coerceAtLeast(1_000))
                }
            }
        }
    }

    /** Stops all collectors. Called when the service is destroyed. */
    suspend fun stop() {
        job?.cancel()
        job = null
        cancelAlarm()
        tickMutex.withLock {
            active.forEach { runCatching { it.stop() } }
            active = emptyList()
        }
        meta("stop")
        scope = null
        _status.update { it.copy(running = false, since = null, streams = it.streams.mapValues { (_, s) -> s.copy(active = false) }) }
    }

    /**
     * Re-evaluates requirements, for example after the user granted a permission in the settings
     * app, and restarts the collectors if that changes which of them can run.
     */
    fun refresh() {
        val s = scope ?: return
        s.launch {
            val cfg = config
            val changed = Collectors.all().filter { it.isEnabled(cfg) }.any { collector ->
                val missing = collector.requirements(cfg).filterNot { it.isSatisfied(context) }
                missing != (_status.value.streams[collector.stream.id]?.missing ?: emptyList<Requirement>())
            }
            if (changed) restartCollectors(cfg)
        }
    }

    /** Runs every due poll. Safe to call at any time and from several sources. */
    suspend fun tick() {
        val wakeLock = context.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LifeDroid:collect")
            .apply { acquire(60_000) }
        try {
            val due = tickMutex.withLock {
                val now = SystemClock.elapsedRealtime()
                tracker.due(now).also { ids -> ids.forEach { tracker.markRun(it, now) } }
            }
            val byId = active.associateBy { it.stream.id }
            for (id in due) byId[id]?.let { poll(it) }
        } finally {
            if (wakeLock.isHeld) wakeLock.release()
        }
    }

    private suspend fun restartCollectors(cfg: LifeDroidConfig) = tickMutex.withLock {
        active.forEach { runCatching { it.stop() } }
        val started = mutableListOf<Collector>()
        val statuses = mutableMapOf<String, StreamStatus>()
        for (collector in Collectors.all()) {
            val id = collector.stream.id
            val previous = _status.value.streams[id] ?: StreamStatus()
            if (!collector.isEnabled(cfg)) {
                statuses[id] = previous.copy(enabled = false, active = false, missing = emptyList())
                continue
            }
            val missing = collector.requirements(cfg).filterNot { it.isSatisfied(context) }
            if (missing.isNotEmpty()) {
                if (previous.missing != missing) meta("permission_missing", collector.stream, missing.joinToString { it.name.lowercase() })
                statuses[id] = previous.copy(enabled = true, active = false, missing = missing)
                continue
            }
            try {
                collector.start(scopeFor(collector))
                started += collector
                statuses[id] = previous.copy(enabled = true, active = true, missing = emptyList(), lastError = null)
            } catch (e: Exception) {
                Log.e(TAG, "Could not start ${collector.stream.id}", e)
                meta("collector_error", collector.stream, e.toString())
                statuses[id] = previous.copy(enabled = true, active = false, missing = emptyList(), lastError = e.toString())
            }
        }
        active = started
        tracker.configure(started.mapNotNull { c -> c.intervalSeconds(cfg)?.let { c.stream.id to it * 1000L } }.toMap())
        _status.update { it.copy(streams = statuses) }
    }

    private suspend fun poll(collector: Collector) {
        val lock = synchronized(pollLocks) { pollLocks.getOrPut(collector.stream.id) { Mutex() } }
        if (!lock.tryLock()) return
        try {
            collector.poll(scopeFor(collector))
        } catch (e: Exception) {
            Log.e(TAG, "Poll of ${collector.stream.id} failed", e)
            updateStream(collector.stream.id) { it.copy(lastError = e.toString()) }
            meta("collector_error", collector.stream, e.toString())
        } finally {
            lock.unlock()
        }
    }

    private fun scopeFor(collector: Collector): CollectorScope = object : CollectorScope {
        override val context: Context get() = this@CollectionEngine.context
        override val config: LifeDroidConfig get() = this@CollectionEngine.config
        override val zone: ZoneId get() = graph.zone(config)
        override val state get() = graph.state

        override suspend fun emit(data: Map<String, Any?>, time: Instant) {
            graph.logs.append(listOf(LogRecord(collector.stream, time, data)), zone)
            updateStream(collector.stream.id) { it.copy(lastRecord = time, records = it.records + 1, lastError = null) }
        }

        override fun requestPoll() {
            scope?.launch { poll(collector) }
        }

        override suspend fun meta(event: String, detail: String?) = this@CollectionEngine.meta(event, collector.stream, detail)
    }

    private fun updateStream(id: String, transform: (StreamStatus) -> StreamStatus) {
        _status.update { s -> s.copy(streams = s.streams + (id to transform(s.streams[id] ?: StreamStatus()))) }
    }

    /** Writes an event to the `lifedroid` stream if enabled. */
    suspend fun meta(event: String, stream: Stream? = null, detail: String? = null) {
        val cfg = graph.config.value
        if (!cfg.collection.recordMetaEvents) return
        try {
            graph.logs.append(
                listOf(LogRecord(Streams.META, Instant.now(), mapOf("event" to event, "collector" to stream?.id, "detail" to detail?.take(500)))),
                graph.zone(cfg),
            )
        } catch (e: Exception) {
            Log.e(TAG, "Could not write meta event", e)
        }
    }

    private fun alarmIntent(): PendingIntent = PendingIntent.getBroadcast(
        context, 0, Intent(context, TickReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun scheduleAlarm(atElapsed: Long, cfg: LifeDroidConfig) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val exact = cfg.collection.exactAlarms && (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms())
        if (exact) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, atElapsed, alarmIntent())
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, atElapsed, alarmIntent())
        }
    }

    private fun cancelAlarm() {
        context.getSystemService(AlarmManager::class.java).cancel(alarmIntent())
    }

    private companion object {
        const val TAG = "CollectionEngine"
    }
}
