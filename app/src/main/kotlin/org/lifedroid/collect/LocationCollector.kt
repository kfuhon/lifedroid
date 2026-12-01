package org.lifedroid.collect

import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.TriggerEvent
import android.hardware.TriggerEventListener
import android.os.SystemClock
import android.Manifest
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Looper
import androidx.core.location.LocationListenerCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.location.LocationRequestCompat
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable
import org.lifedroid.core.location.FixFilter
import org.lifedroid.core.location.MotionWindow
import org.lifedroid.core.config.LifeDroidConfig
import org.lifedroid.core.config.LocationAccuracy
import org.lifedroid.core.log.LogFormat
import org.lifedroid.core.log.Streams
import org.lifedroid.permissions.Requirement

/** Listens for location updates from the platform [LocationManager] (no Google Play services needed). */
class LocationCollector : Collector(Streams.LOCATION) {

    @Serializable
    private data class Last(val lat: Double, val lon: Double, val timeMillis: Long)

    private var manager: LocationManager? = null
    private var listener: LocationListenerCompat? = null
    private var job: CoroutineScope? = null

    private var sensors: SensorManager? = null
    private var motionSensor: Sensor? = null
    private var motionListener: TriggerEventListener? = null
    private var quietJob: Job? = null
    private var moving = true
    private var motionWindow = MotionWindow(180_000)
    private var updateInterval: ((Boolean) -> Unit)? = null
    private var previousFix: Location? = null

    override fun isEnabled(config: LifeDroidConfig) = config.collectors.location.enabled

    override fun requirements(config: LifeDroidConfig) = listOf(Requirement.LOCATION, Requirement.LOCATION_ENABLED)

    override fun optionalRequirements(config: LifeDroidConfig) = buildList {
        add(Requirement.BACKGROUND_LOCATION)
        if (config.collectors.location.motionBasedIntervals) add(Requirement.ACTIVITY_RECOGNITION)
    }

    override fun start(scope: CollectorScope) {
        if (ContextCompat.checkSelfPermission(scope.context, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(scope.context, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED
        ) {
            throw IllegalStateException("Location permission not granted")
        }
        val cfg = scope.config.collectors.location
        motionWindow = MotionWindow(cfg.motionTimeoutSeconds * 1000L)
        val lm = scope.context.getSystemService(LocationManager::class.java)
        val provider = provider(lm, cfg.accuracy)
        val quality = when (cfg.accuracy) {
            LocationAccuracy.HIGH -> LocationRequestCompat.QUALITY_HIGH_ACCURACY
            LocationAccuracy.BALANCED -> LocationRequestCompat.QUALITY_BALANCED_POWER_ACCURACY
            LocationAccuracy.LOW_POWER, LocationAccuracy.PASSIVE -> LocationRequestCompat.QUALITY_LOW_POWER
        }
        val coroutines = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        job = coroutines
        val l = LocationListenerCompat { location ->
            val previous = previousFix
            if (motionListener != null && previous != null && location.elapsedRealtimeNanos > previous.elapsedRealtimeNanos) {
                val distance = previous.distanceTo(location)
                val uncertainty = previous.accuracy + location.accuracy
                if (distance > maxOf(25f, uncertainty) ||
                    (location.hasSpeed() && location.speed > 1f && location.hasSpeedAccuracy() && location.speed - location.speedAccuracyMetersPerSecond > 0.5f)) {
                    onMotion(scope)
                }
            }
            previousFix = location
            coroutines.launch { record(scope, location, provider) }
        }
        manager = lm
        listener = l
        updateInterval = { active ->
            val seconds = cfg.intervalForMotion(active)
            val request = LocationRequestCompat.Builder(seconds * 1000L)
                .setQuality(quality)
                .setMinUpdateIntervalMillis(seconds * 1000L)
                .build()
            LocationManagerCompat.removeUpdates(lm, l)
            LocationManagerCompat.requestLocationUpdates(lm, provider, request, l, Looper.getMainLooper())
            moving = active
        }
        try {
            updateInterval?.invoke(true)
            if (!cfg.motionBasedIntervals) return
            val sm = scope.context.getSystemService(SensorManager::class.java)
            val sensor = sm.getDefaultSensor(Sensor.TYPE_SIGNIFICANT_MOTION)
            val allowed = Build.VERSION.SDK_INT < 29 || ContextCompat.checkSelfPermission(
                scope.context, Manifest.permission.ACTIVITY_RECOGNITION,
            ) == PackageManager.PERMISSION_GRANTED
            if (sensor != null && allowed) {
                val trigger = object : TriggerEventListener() {
                    override fun onTrigger(event: TriggerEvent) {
                        val triggerListener = this
                        coroutines.launch {
                            if (motionListener !== triggerListener) return@launch
                            onMotion(scope)
                            if (!sm.requestTriggerSensor(triggerListener, sensor)) motionUnavailable(scope)
                        }
                    }
                }
                sensors = sm
                motionSensor = sensor
                motionListener = trigger
                if (sm.requestTriggerSensor(trigger, sensor)) onMotion(scope) else motionUnavailable(scope)
            } else {
                coroutines.launch { scope.meta("motion_unavailable", "Using moving interval: significant-motion sensor or physical activity permission unavailable.") }
            }
        } catch (e: Exception) {
            stop()
            throw e
        }
    }

    private fun onMotion(scope: CollectorScope) {
        motionWindow.detected(SystemClock.elapsedRealtime())
        if (!moving) updateInterval?.invoke(true)
        quietJob?.cancel()
        quietJob = job?.launch {
            delay(scope.config.collectors.location.motionTimeoutSeconds * 1000L)
            if (!motionWindow.isMoving(SystemClock.elapsedRealtime())) {
                try {
                    updateInterval?.invoke(false)
                } catch (_: SecurityException) {
                    scope.meta("motion_error", "Location permission was revoked.")
                }
            }
        }
    }

    private fun motionUnavailable(scope: CollectorScope) {
        quietJob?.cancel()
        motionListener = null
        updateInterval?.invoke(true)
        job?.launch { scope.meta("motion_unavailable", "Using moving interval: motion sensor registration failed.") }
    }

    override fun stop() {
        motionListener?.let { sensors?.cancelTriggerSensor(it, motionSensor) }
        motionListener = null
        sensors = null
        motionSensor = null
        quietJob?.cancel()
        quietJob = null
        updateInterval = null
        previousFix = null
        val lm = manager
        val l = listener
        if (lm != null && l != null) {
            // Throws if the permission was revoked meanwhile; the system has then already dropped the request.
            try {
                @Suppress("MissingPermission")
                LocationManagerCompat.removeUpdates(lm, l)
            } catch (_: SecurityException) {
            }
        }
        job?.cancel()
        manager = null
        listener = null
        job = null
    }

    private suspend fun record(scope: CollectorScope, location: Location, provider: String) {
        val cfg = scope.config.collectors.location
        val last = scope.state.read(STATE, Last.serializer())
        val fixTime = location.time.takeIf { it > 0 } ?: System.currentTimeMillis()
        val filter = FixFilter(cfg.minDistanceMeters, cfg.intervalForMotion(moving = false) * 1000L)
        val fix = FixFilter.Fix(location.latitude, location.longitude, fixTime)
        if (!filter.shouldRecord(last?.let { FixFilter.Fix(it.lat, it.lon, it.timeMillis) }, fix)) return
        val d = cfg.coordinateDecimals
        scope.emit(
            buildMap {
                put("lat", LogFormat.round(location.latitude, d))
                put("lon", LogFormat.round(location.longitude, d))
                if (location.hasAccuracy()) put("acc", LogFormat.round(location.accuracy.toDouble(), 1))
                if (cfg.includeAltitude && location.hasAltitude()) put("alt", LogFormat.round(location.altitude, 1))
                if (cfg.includeSpeed && location.hasSpeed()) put("speed", LogFormat.round(location.speed.toDouble(), 2))
                if (cfg.includeBearing && location.hasBearing()) put("bearing", LogFormat.round(location.bearing.toDouble(), 1))
                put("provider", location.provider?.takeIf { it in KNOWN_PROVIDERS } ?: provider)
            },
            Instant.ofEpochMilli(fixTime),
        )
        scope.state.write(STATE, Last.serializer(), Last(location.latitude, location.longitude, fixTime))
    }

    private fun provider(lm: LocationManager, accuracy: LocationAccuracy): String {
        if (accuracy == LocationAccuracy.PASSIVE) return LocationManager.PASSIVE_PROVIDER
        if (Build.VERSION.SDK_INT >= 31 && lm.hasProvider(LocationManager.FUSED_PROVIDER)) return LocationManager.FUSED_PROVIDER
        val enabled = lm.getProviders(true)
        return when {
            accuracy == LocationAccuracy.HIGH && LocationManager.GPS_PROVIDER in enabled -> LocationManager.GPS_PROVIDER
            LocationManager.NETWORK_PROVIDER in enabled -> LocationManager.NETWORK_PROVIDER
            else -> LocationManager.GPS_PROVIDER
        }
    }

    private companion object {
        const val STATE = "collector-location"
        val KNOWN_PROVIDERS = setOf("gps", "network", "fused", "passive")
    }
}
