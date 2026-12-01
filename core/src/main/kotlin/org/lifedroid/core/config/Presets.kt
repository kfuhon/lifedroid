package org.lifedroid.core.config

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/** A named set of values for one component (a section of the configuration). */
data class Preset(
    val id: String,
    val name: String,
    val description: String,
    val values: JsonObject,
)

/** A named whole-configuration starting point that picks one preset per component. */
data class Profile(
    val id: String,
    val name: String,
    val description: String,
    /** Component section (for example `collectors.location`) to preset id. */
    val presets: Map<String, String>,
)

object Presets {

    private fun values(vararg pairs: Pair<String, Any>): JsonObject = buildJsonObject {
        for ((key, value) in pairs) {
            val element: JsonElement = when (value) {
                is Boolean -> JsonPrimitive(value)
                is Number -> JsonPrimitive(value)
                is String -> JsonPrimitive(value)
                else -> error("Unsupported preset value type: ${value::class}")
            }
            put(key, element)
        }
    }

    private val OFF = Preset("off", "Off", "Do not record.", values("enabled" to false))

    /** Presets by component section. The first entry after "off" is not implied to be the default. */
    val bySection: Map<String, List<Preset>> = mapOf(
        "collectors.location" to listOf(
            OFF.copy(values = values("enabled" to false, "motionBasedIntervals" to false)),
            Preset(
                "coarse", "Coarse", "Network location every 30 minutes while moving or 3 hours while stationary, rounded to ~1 km. Minimal battery use; city-level history.",
                values("enabled" to true, "motionBasedIntervals" to true, "intervalSeconds" to 1800, "stationaryIntervalSeconds" to 10800, "motionTimeoutSeconds" to 180, "accuracy" to "low_power", "minDistanceMeters" to 0, "coordinateDecimals" to 2, "includeAltitude" to false, "includeSpeed" to false, "includeBearing" to false),
            ),
            Preset(
                "low_power", "Low power", "Network location every 15 minutes while moving or 90 minutes while stationary. Neighbourhood-level history.",
                values("enabled" to true, "motionBasedIntervals" to true, "intervalSeconds" to 900, "stationaryIntervalSeconds" to 5400, "motionTimeoutSeconds" to 180, "accuracy" to "low_power", "minDistanceMeters" to 0, "coordinateDecimals" to 4, "includeAltitude" to false, "includeSpeed" to false, "includeBearing" to false),
            ),
            Preset(
                "balanced", "Balanced", "Every 2 minutes, balanced accuracy. Good for places visited and commutes.",
                values("enabled" to true, "motionBasedIntervals" to false, "intervalSeconds" to 120, "stationaryIntervalSeconds" to 1800, "motionTimeoutSeconds" to 180, "accuracy" to "balanced", "minDistanceMeters" to 0, "coordinateDecimals" to 5, "includeAltitude" to true, "includeSpeed" to true, "includeBearing" to false),
            ),
            Preset(
                "precise", "Precise", "Every 50 seconds using GPS. Detailed routes; noticeably higher battery use.",
                values("enabled" to true, "motionBasedIntervals" to false, "intervalSeconds" to 50, "stationaryIntervalSeconds" to 360, "motionTimeoutSeconds" to 180, "accuracy" to "high", "minDistanceMeters" to 0, "coordinateDecimals" to 6, "includeAltitude" to true, "includeSpeed" to true, "includeBearing" to true),
            ),
            Preset(
                "track", "Track", "Every 5 seconds using GPS. For recording runs, rides or trips; high battery use.",
                values("enabled" to true, "motionBasedIntervals" to false, "intervalSeconds" to 5, "stationaryIntervalSeconds" to 300, "motionTimeoutSeconds" to 180, "accuracy" to "high", "minDistanceMeters" to 0, "coordinateDecimals" to 6, "includeAltitude" to true, "includeSpeed" to true, "includeBearing" to true),
            ),
            Preset(
                "passive", "Passive", "Only record fixes other apps already requested. No extra battery use; irregular coverage.",
                values("enabled" to true, "motionBasedIntervals" to false, "intervalSeconds" to 60, "stationaryIntervalSeconds" to 360, "motionTimeoutSeconds" to 180, "accuracy" to "passive", "minDistanceMeters" to 0, "coordinateDecimals" to 5, "includeAltitude" to true, "includeSpeed" to true, "includeBearing" to false),
            ),
        ),
        "collectors.battery" to listOf(
            OFF,
            Preset("changes", "Changes only", "Check every 5 minutes, record only changes in level or charging.", values("enabled" to true, "intervalSeconds" to 300, "onlyOnChange" to true, "includeTemperature" to false, "includeVoltage" to false, "includeCurrent" to false, "includeHealth" to false)),
            Preset("hourly", "Hourly", "One sample per hour.", values("enabled" to true, "intervalSeconds" to 3600, "onlyOnChange" to false, "includeTemperature" to true, "includeVoltage" to false, "includeCurrent" to false, "includeHealth" to false)),
            Preset("standard", "Standard", "Every 15 minutes with temperature.", values("enabled" to true, "intervalSeconds" to 900, "onlyOnChange" to false, "includeTemperature" to true, "includeVoltage" to false, "includeCurrent" to false, "includeHealth" to false)),
            Preset("detailed", "Detailed", "Every minute with all electrical details.", values("enabled" to true, "intervalSeconds" to 60, "onlyOnChange" to false, "includeTemperature" to true, "includeVoltage" to true, "includeCurrent" to true, "includeHealth" to true)),
        ),
        "collectors.appUsage" to listOf(
            OFF,
            Preset("sessions", "Sessions", "One record per app session of 5 s or more. Best for screen-time analysis.", values("enabled" to true, "intervalSeconds" to 900, "mode" to "sessions", "minSessionSeconds" to 5, "includeAppLabel" to true, "excludeLaunchers" to true)),
            Preset("long_sessions", "Long sessions", "Only sessions of a minute or more. Compact logs.", values("enabled" to true, "intervalSeconds" to 1800, "mode" to "sessions", "minSessionSeconds" to 60, "includeAppLabel" to true, "excludeLaunchers" to true)),
            Preset("events", "Raw events", "Every foreground/background transition. Largest logs.", values("enabled" to true, "intervalSeconds" to 300, "mode" to "events", "minSessionSeconds" to 0, "includeAppLabel" to true, "excludeLaunchers" to false)),
        ),
        "collectors.screen" to listOf(
            OFF,
            Preset("on_off", "On/off", "Screen on and off only.", values("enabled" to true, "includeUnlocks" to false)),
            Preset("full", "With unlocks", "Screen on, off and unlocks.", values("enabled" to true, "includeUnlocks" to true)),
        ),
        "collectors.network" to listOf(
            OFF,
            Preset("changes", "Changes only", "Record when the connection type changes.", values("enabled" to true, "intervalSeconds" to 300, "onlyOnChange" to true, "includeWifiName" to false, "includeSignal" to false, "includeTraffic" to false)),
            Preset("places", "With Wi-Fi names", "Record Wi-Fi network names, which often identify places.", values("enabled" to true, "intervalSeconds" to 300, "onlyOnChange" to true, "includeWifiName" to true, "includeSignal" to false, "includeTraffic" to false)),
            Preset("detailed", "Detailed", "Every 15 minutes with Wi-Fi name, signal and traffic.", values("enabled" to true, "intervalSeconds" to 900, "onlyOnChange" to false, "includeWifiName" to true, "includeSignal" to true, "includeTraffic" to true)),
        ),
        "collectors.steps" to listOf(
            OFF,
            Preset("hourly", "Hourly", "Steps per hour.", values("enabled" to true, "intervalSeconds" to 3600, "skipZero" to true)),
            Preset("standard", "Standard", "Steps per 15 minutes.", values("enabled" to true, "intervalSeconds" to 900, "skipZero" to true)),
            Preset("detailed", "Detailed", "Steps per minute.", values("enabled" to true, "intervalSeconds" to 60, "skipZero" to true)),
        ),
        "collectors.device" to listOf(
            OFF,
            Preset("changes", "Changes only", "Record when ringer, do-not-disturb, power saver, airplane mode or audio output change.", values("enabled" to true, "intervalSeconds" to 300, "onlyOnChange" to true, "includeRinger" to true, "includeDoNotDisturb" to true, "includePowerSave" to true, "includeAirplaneMode" to true, "includeAudioOutput" to true, "includeBrightness" to false)),
            Preset("full", "Everything", "All device state every 15 minutes.", values("enabled" to true, "intervalSeconds" to 900, "onlyOnChange" to false, "includeRinger" to true, "includeDoNotDisturb" to true, "includePowerSave" to true, "includeAirplaneMode" to true, "includeAudioOutput" to true, "includeBrightness" to true)),
        ),
        "collectors.system" to listOf(
            OFF,
            Preset("daily", "Daily", "Storage and memory once a day.", values("enabled" to true, "intervalSeconds" to 86_400, "includeStorage" to true, "includeMemory" to true)),
            Preset("standard", "Every 6 hours", "Storage and memory four times a day.", values("enabled" to true, "intervalSeconds" to 21_600, "includeStorage" to true, "includeMemory" to true)),
            Preset("hourly", "Hourly", "Storage and memory every hour.", values("enabled" to true, "intervalSeconds" to 3600, "includeStorage" to true, "includeMemory" to true)),
        ),
        "collectors.notifications" to listOf(
            OFF,
            Preset("metadata", "Metadata only", "Which app notified and when. No content.", values("enabled" to true, "includeTitle" to false, "includeText" to false, "includeRemovals" to false, "skipOngoing" to true)),
            Preset("titles", "With titles", "Also the notification title (often the sender's name).", values("enabled" to true, "includeTitle" to true, "includeText" to false, "includeRemovals" to false, "skipOngoing" to true)),
            Preset("full", "Full content", "Title and text of every notification.", values("enabled" to true, "includeTitle" to true, "includeText" to true, "includeRemovals" to true, "skipOngoing" to true)),
        ),
        "upload" to listOf(
            Preset("hourly", "Hourly", "Upload every hour on any network.", values("intervalMinutes" to 60, "requireUnmetered" to false, "requireCharging" to false, "requireBatteryNotLow" to true, "requireDeviceIdle" to false)),
            Preset("frequent", "Every 15 minutes", "Near-real-time uploads on any network.", values("intervalMinutes" to 15, "requireUnmetered" to false, "requireCharging" to false, "requireBatteryNotLow" to true, "requireDeviceIdle" to false)),
            Preset("wifi", "Wi-Fi, every 3 hours", "Save mobile data.", values("intervalMinutes" to 180, "requireUnmetered" to true, "requireCharging" to false, "requireBatteryNotLow" to true, "requireDeviceIdle" to false)),
            Preset("nightly", "Nightly", "Once a day, while charging on Wi-Fi.", values("intervalMinutes" to 1440, "requireUnmetered" to true, "requireCharging" to true, "requireBatteryNotLow" to false, "requireDeviceIdle" to false)),
        ),
    )

    val profiles: List<Profile> = listOf(
        Profile(
            "minimal", "Minimal", "Coarse location, battery changes, screen and app sessions. Very low battery use.",
            mapOf(
                "collectors.location" to "coarse", "collectors.battery" to "changes", "collectors.appUsage" to "long_sessions",
                "collectors.screen" to "on_off", "collectors.network" to "off", "collectors.steps" to "off",
                "collectors.device" to "off", "collectors.system" to "daily", "collectors.notifications" to "off", "upload" to "wifi",
            ),
        ),
        Profile(
            "balanced", "Balanced", "A useful picture of your day at modest battery cost. The default.",
            mapOf(
                "collectors.location" to "balanced", "collectors.battery" to "standard", "collectors.appUsage" to "sessions",
                "collectors.screen" to "full", "collectors.network" to "changes", "collectors.steps" to "standard",
                "collectors.device" to "changes", "collectors.system" to "standard", "collectors.notifications" to "full", "upload" to "hourly",
            ),
        ),
        Profile(
            "detailed", "Detailed", "Precise location and everything except notification content.",
            mapOf(
                "collectors.location" to "precise", "collectors.battery" to "detailed", "collectors.appUsage" to "sessions",
                "collectors.screen" to "full", "collectors.network" to "places", "collectors.steps" to "detailed",
                "collectors.device" to "full", "collectors.system" to "hourly", "collectors.notifications" to "metadata", "upload" to "hourly",
            ),
        ),
        Profile(
            "location_only", "Location only", "Only a location history.",
            mapOf(
                "collectors.location" to "balanced", "collectors.battery" to "off", "collectors.appUsage" to "off",
                "collectors.screen" to "off", "collectors.network" to "off", "collectors.steps" to "off",
                "collectors.device" to "off", "collectors.system" to "off", "collectors.notifications" to "off", "upload" to "hourly",
            ),
        ),
        Profile(
            "digital_wellbeing", "Screen time", "Phone use only: app sessions, screen, unlocks and notifications. No location.",
            mapOf(
                "collectors.location" to "off", "collectors.battery" to "changes", "collectors.appUsage" to "sessions",
                "collectors.screen" to "full", "collectors.network" to "off", "collectors.steps" to "off",
                "collectors.device" to "changes", "collectors.system" to "off", "collectors.notifications" to "metadata", "upload" to "hourly",
            ),
        ),
    )

    fun find(section: String, id: String): Preset? = bySection[section]?.firstOrNull { it.id == id }

    /** Applies a component preset. The result is not validated; callers decode it with [ConfigCodec]. */
    fun apply(config: LifeDroidConfig, section: String, presetId: String): LifeDroidConfig {
        val preset = find(section, presetId) ?: throw IllegalArgumentException("Unknown preset $section/$presetId")
        val tree = ConfigCodec.toJsonObject(config)
        val current = ConfigCodec.get(tree, section) as? JsonObject ?: JsonObject(emptyMap())
        val updated = ConfigCodec.set(tree, section, ConfigCodec.merge(current, preset.values))
        return ConfigCodec.json.decodeFromJsonElement(LifeDroidConfig.serializer(), updated)
    }

    /** Applies every preset of a profile. Settings outside the profile (destination, device name, ...) are kept. */
    fun applyProfile(config: LifeDroidConfig, profileId: String): LifeDroidConfig {
        val profile = profiles.firstOrNull { it.id == profileId } ?: throw IllegalArgumentException("Unknown profile $profileId")
        return profile.presets.entries.fold(config) { acc, (section, presetId) -> apply(acc, section, presetId) }
    }

    /** Returns the id of the preset whose values all match the current configuration, if any. */
    fun matching(config: LifeDroidConfig, section: String): String? {
        val current = ConfigCodec.get(ConfigCodec.toJsonObject(config), section) as? JsonObject ?: return null
        val enabled = current["enabled"]
        return bySection[section]?.firstOrNull { preset ->
            if (preset.id == "off") enabled == JsonPrimitive(false)
            else preset.values.all { (key, value) -> current[key] == value }
        }?.id
    }
}
