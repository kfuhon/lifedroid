package org.lifedroid.collect

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener2
import android.hardware.SensorManager
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import org.lifedroid.core.config.LifeDroidConfig
import org.lifedroid.core.log.LogFormat
import org.lifedroid.core.log.Streams
import org.lifedroid.permissions.Requirement

/**
 * Samples the hardware step counter, which counts steps since boot even while the CPU sleeps.
 * The sensor is registered in batching mode so that it costs almost no power.
 */
class StepsCollector : Collector(Streams.STEPS) {

    @Serializable
    private data class Last(val count: Long, val timeMillis: Long)

    @Volatile
    private var latest: Long? = null
    private var sensorManager: SensorManager? = null

    @Volatile
    private var flushed: CompletableDeferred<Unit>? = null

    private val listener = object : SensorEventListener2 {
        override fun onSensorChanged(event: SensorEvent) {
            latest = event.values[0].toLong()
        }

        override fun onFlushCompleted(sensor: Sensor?) {
            flushed?.complete(Unit)
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    override fun isEnabled(config: LifeDroidConfig) = config.collectors.steps.enabled

    override fun requirements(config: LifeDroidConfig) = listOf(Requirement.ACTIVITY_RECOGNITION, Requirement.STEP_SENSOR)

    override fun intervalSeconds(config: LifeDroidConfig) = config.collectors.steps.intervalSeconds

    override fun start(scope: CollectorScope) {
        val sm = scope.context.getSystemService(SensorManager::class.java)
        val sensor = sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) ?: return
        val latencyMicros = (scope.config.collectors.steps.intervalSeconds * 1_000_000L / 2).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL, latencyMicros)
        sensorManager = sm
    }

    override fun stop() {
        sensorManager?.unregisterListener(listener)
        sensorManager = null
    }

    override suspend fun poll(scope: CollectorScope) {
        // Batched readings are only delivered on flush; wait for them so the sample is current.
        val sm = sensorManager
        if (sm != null) {
            val done = CompletableDeferred<Unit>().also { flushed = it }
            if (sm.flush(listener)) withTimeoutOrNull(FLUSH_TIMEOUT_MILLIS) { done.await() }
            flushed = null
        }
        val count = latest ?: return
        val now = System.currentTimeMillis()
        val last = scope.state.read(STATE, Last.serializer())
        scope.state.write(STATE, Last.serializer(), Last(count, now))
        if (last == null) return // first reading is the baseline
        // The counter resets on reboot.
        val steps = if (count >= last.count) count - last.count else count
        if (steps == 0L && scope.config.collectors.steps.skipZero) return
        scope.emit(
            mapOf("steps" to steps, "since" to LogFormat.formatTime(Instant.ofEpochMilli(last.timeMillis), scope.zone)),
            Instant.ofEpochMilli(now),
        )
    }

    private companion object {
        const val STATE = "collector-steps"
        const val FLUSH_TIMEOUT_MILLIS = 2_000L
    }
}
