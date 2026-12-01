package org.lifedroid.collect

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.core.content.ContextCompat
import kotlinx.serialization.Serializable
import org.lifedroid.core.config.LifeDroidConfig
import org.lifedroid.core.log.Streams

class BatteryCollector : Collector(Streams.BATTERY) {

    @Serializable
    private data class Last(val level: Int, val status: String, val plug: String)

    private var receiver: BroadcastReceiver? = null
    private var context: Context? = null

    override fun isEnabled(config: LifeDroidConfig) = config.collectors.battery.enabled

    override fun intervalSeconds(config: LifeDroidConfig) = config.collectors.battery.intervalSeconds

    /** Plugging in or out is recorded immediately rather than at the next interval. */
    override fun start(scope: CollectorScope) {
        val r = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = scope.requestPoll()
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        ContextCompat.registerReceiver(scope.context, r, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        receiver = r
        context = scope.context
    }

    override fun stop() {
        receiver?.let { context?.unregisterReceiver(it) }
        receiver = null
        context = null
    }

    override suspend fun poll(scope: CollectorScope) {
        val cfg = scope.config.collectors.battery
        val intent = ContextCompat.registerReceiver(
            scope.context, null, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED,
        ) ?: return
        val rawLevel = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).takeIf { it > 0 } ?: 100
        if (rawLevel < 0) return
        val level = rawLevel * 100 / scale
        val status = when (intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "charging"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> "discharging"
            BatteryManager.BATTERY_STATUS_FULL -> "full"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "not_charging"
            else -> "unknown"
        }
        val plug = when (intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)) {
            BatteryManager.BATTERY_PLUGGED_AC -> "ac"
            BatteryManager.BATTERY_PLUGGED_USB -> "usb"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "wireless"
            BatteryManager.BATTERY_PLUGGED_DOCK -> "dock"
            else -> "none"
        }
        val current = Last(level, status, plug)
        if (cfg.onlyOnChange && scope.state.read(STATE, Last.serializer()) == current) return

        val manager = scope.context.getSystemService(BatteryManager::class.java)
        scope.emit(
            buildMap {
                put("level", level)
                put("status", status)
                put("plug", plug)
                if (cfg.includeTemperature) {
                    intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE).takeIf { it != Int.MIN_VALUE }?.let { put("temp", it / 10.0) }
                }
                if (cfg.includeVoltage) intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1).takeIf { it > 0 }?.let { put("voltage", it) }
                if (cfg.includeCurrent) {
                    manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW).takeIf { it != Int.MIN_VALUE && it != 0 }?.let { put("current", it) }
                }
                if (cfg.includeHealth) put("health", health(intent.getIntExtra(BatteryManager.EXTRA_HEALTH, -1)))
            },
        )
        scope.state.write(STATE, Last.serializer(), current)
    }

    private fun health(value: Int) = when (value) {
        BatteryManager.BATTERY_HEALTH_GOOD -> "good"
        BatteryManager.BATTERY_HEALTH_OVERHEAT -> "overheat"
        BatteryManager.BATTERY_HEALTH_DEAD -> "dead"
        BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "over_voltage"
        BatteryManager.BATTERY_HEALTH_COLD -> "cold"
        BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "failure"
        else -> "unknown"
    }

    private companion object {
        const val STATE = "collector-battery"
    }
}
