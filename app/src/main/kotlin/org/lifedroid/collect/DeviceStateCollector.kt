package org.lifedroid.collect

import android.app.NotificationManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.lifedroid.core.config.LifeDroidConfig
import org.lifedroid.core.log.Streams

class DeviceStateCollector : Collector(Streams.DEVICE) {

    override fun isEnabled(config: LifeDroidConfig) = config.collectors.device.enabled

    override fun intervalSeconds(config: LifeDroidConfig) = config.collectors.device.intervalSeconds

    override suspend fun poll(scope: CollectorScope) {
        val cfg = scope.config.collectors.device
        val context = scope.context
        val audio = context.getSystemService(AudioManager::class.java)
        val resolver = context.contentResolver
        val data = buildMap<String, Any?> {
            if (cfg.includeRinger) {
                put(
                    "ringer",
                    when (audio.ringerMode) {
                        AudioManager.RINGER_MODE_SILENT -> "silent"
                        AudioManager.RINGER_MODE_VIBRATE -> "vibrate"
                        else -> "normal"
                    },
                )
            }
            if (cfg.includeDoNotDisturb) {
                put(
                    "dnd",
                    when (context.getSystemService(NotificationManager::class.java).currentInterruptionFilter) {
                        NotificationManager.INTERRUPTION_FILTER_ALL -> "off"
                        NotificationManager.INTERRUPTION_FILTER_PRIORITY -> "priority"
                        NotificationManager.INTERRUPTION_FILTER_ALARMS -> "alarms"
                        NotificationManager.INTERRUPTION_FILTER_NONE -> "total_silence"
                        else -> "unknown"
                    },
                )
            }
            if (cfg.includePowerSave) put("power_save", context.getSystemService(PowerManager::class.java).isPowerSaveMode)
            if (cfg.includeAirplaneMode) put("airplane", Settings.Global.getInt(resolver, Settings.Global.AIRPLANE_MODE_ON, 0) != 0)
            if (cfg.includeAudioOutput) {
                val outputs = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { it.type }.toSet()
                put("headphones", outputs.any { it in HEADPHONE_TYPES })
                put("music", audio.isMusicActive)
            }
            if (cfg.includeBrightness) {
                runCatching { Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS) }.getOrNull()?.let { put("brightness", it) }
                runCatching { Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE) }.getOrNull()?.let {
                    put("auto_brightness", it == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC)
                }
            }
        }
        if (cfg.onlyOnChange) {
            // Music playback flips constantly and brightness drifts with adaptive brightness; they do not count as changes.
            val key = JsonObject(data.filterKeys { it != "music" && it != "brightness" }.mapValues { JsonPrimitive(it.value?.toString()) })
            if (scope.state.read(STATE, JsonObject.serializer()) == key) return
            scope.state.write(STATE, JsonObject.serializer(), key)
        }
        scope.emit(data)
    }

    private companion object {
        const val STATE = "collector-device"
        val HEADPHONE_TYPES = buildSet {
            add(AudioDeviceInfo.TYPE_WIRED_HEADPHONES)
            add(AudioDeviceInfo.TYPE_WIRED_HEADSET)
            add(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
            add(AudioDeviceInfo.TYPE_USB_HEADSET)
            if (Build.VERSION.SDK_INT >= 31) {
                add(AudioDeviceInfo.TYPE_BLE_HEADSET)
                add(AudioDeviceInfo.TYPE_BLE_SPEAKER)
            }
        }
    }
}
