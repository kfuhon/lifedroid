package org.lifedroid.core.config

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The complete, user-editable LifeDroid configuration.
 *
 * This is the document that is imported and exported. It never contains credentials:
 * OAuth tokens are stored separately by the app.
 *
 * Every field has a default so that partial documents (for example a hand-written file that
 * only sets a few values) are valid.
 */
@Serializable
data class LifeDroidConfig(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    /** Name of the device folder in the log tree. Empty means "derive from the device model". */
    val deviceName: String = "",
    val collection: CollectionConfig = CollectionConfig(),
    val collectors: CollectorsConfig = CollectorsConfig(),
    val storage: StorageConfig = StorageConfig(),
    val upload: UploadConfig = UploadConfig(),
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION: Int = 2
    }
}

@Serializable
data class CollectionConfig(
    /** Master switch. When false the background service does not run. */
    val enabled: Boolean = false,
    /**
     * Use exact alarms to wake the device for scheduled samples while it is idle.
     * Without this, samples may be delayed while the device is in Doze.
     */
    val exactAlarms: Boolean = false,
    /** Record app-internal events (service start/stop, errors, gaps) to the `lifedroid` stream. */
    val recordMetaEvents: Boolean = true,
)

@Serializable
data class CollectorsConfig(
    val location: LocationConfig = LocationConfig(),
    val battery: BatteryConfig = BatteryConfig(),
    val appUsage: AppUsageConfig = AppUsageConfig(),
    val screen: ScreenConfig = ScreenConfig(),
    val network: NetworkConfig = NetworkConfig(),
    val steps: StepsConfig = StepsConfig(),
    val device: DeviceStateConfig = DeviceStateConfig(),
    val system: SystemConfig = SystemConfig(),
    val notifications: NotificationsConfig = NotificationsConfig(),
)

@Serializable
enum class LocationAccuracy {
    @SerialName("high") HIGH,
    @SerialName("balanced") BALANCED,
    @SerialName("low_power") LOW_POWER,
    @SerialName("passive") PASSIVE,
}

@Serializable
data class LocationConfig(
    val enabled: Boolean = true,
    /** Desired time between location fixes, or the moving interval when motion-based intervals are enabled. */
    val intervalSeconds: Int = 120,
    /** Switch to a separate stationary interval after a quiet period. Off by default. */
    val motionBasedIntervals: Boolean = false,
    val stationaryIntervalSeconds: Int = 1800,
    /** Quiet period after the last motion before using the stationary interval. */
    val motionTimeoutSeconds: Int = 180,
    val accuracy: LocationAccuracy = LocationAccuracy.BALANCED,
    /**
     * Fixes closer than this to the previous recorded fix are dropped, except once per
     * stationary interval (or normal interval when motion-based intervals are off), so staying
     * in place leaves records. 0 records every fix.
     */
    val minDistanceMeters: Int = 0,
    /** Coordinates are rounded to this many decimal places (6 ≈ 0.1 m, 3 ≈ 110 m). */
    val coordinateDecimals: Int = 5,
    val includeAltitude: Boolean = true,
    val includeSpeed: Boolean = true,
    val includeBearing: Boolean = false,
) {
    fun intervalForMotion(moving: Boolean): Int =
        if (motionBasedIntervals && !moving) stationaryIntervalSeconds else intervalSeconds
}

@Serializable
data class BatteryConfig(
    val enabled: Boolean = true,
    val intervalSeconds: Int = 900,
    /** Skip a sample when level, status and plug are unchanged since the last recorded sample. */
    val onlyOnChange: Boolean = false,
    val includeTemperature: Boolean = true,
    val includeVoltage: Boolean = false,
    val includeCurrent: Boolean = false,
    val includeHealth: Boolean = false,
)

@Serializable
enum class AppUsageMode {
    /** One record per continuous foreground period of an app (start, end, duration). */
    @SerialName("sessions") SESSIONS,
    /** One record per raw foreground/background transition reported by the system. */
    @SerialName("events") EVENTS,
}

@Serializable
data class AppUsageConfig(
    val enabled: Boolean = true,
    /** How often usage events are read from the system. Events are never lost between reads. */
    val intervalSeconds: Int = 900,
    val mode: AppUsageMode = AppUsageMode.SESSIONS,
    /** Sessions shorter than this are dropped (sessions mode only). */
    val minSessionSeconds: Int = 5,
    val includeAppLabel: Boolean = true,
    /** Package names that are never recorded. */
    val excludedPackages: List<String> = emptyList(),
    /** Launchers and the system UI are usually noise. */
    val excludeLaunchers: Boolean = true,
)

@Serializable
data class ScreenConfig(
    val enabled: Boolean = true,
    val includeUnlocks: Boolean = true,
)

@Serializable
data class NetworkConfig(
    val enabled: Boolean = true,
    val intervalSeconds: Int = 300,
    val onlyOnChange: Boolean = true,
    /** Requires location permission on modern Android. */
    val includeWifiName: Boolean = false,
    val includeSignal: Boolean = false,
    /** Total bytes received/sent by the device since the previous sample. */
    val includeTraffic: Boolean = false,
)

@Serializable
data class StepsConfig(
    val enabled: Boolean = true,
    val intervalSeconds: Int = 900,
    /** Skip samples with zero new steps. */
    val skipZero: Boolean = true,
)

@Serializable
data class DeviceStateConfig(
    val enabled: Boolean = true,
    val intervalSeconds: Int = 300,
    val onlyOnChange: Boolean = true,
    val includeRinger: Boolean = true,
    val includeDoNotDisturb: Boolean = true,
    val includePowerSave: Boolean = true,
    val includeAirplaneMode: Boolean = true,
    val includeAudioOutput: Boolean = true,
    val includeBrightness: Boolean = false,
)

@Serializable
data class SystemConfig(
    val enabled: Boolean = true,
    val intervalSeconds: Int = 21600,
    val includeStorage: Boolean = true,
    val includeMemory: Boolean = true,
)

@Serializable
data class NotificationsConfig(
    val enabled: Boolean = true,
    val includeTitle: Boolean = true,
    val includeText: Boolean = true,
    /** Record removal (dismissal) events in addition to posted notifications. */
    val includeRemovals: Boolean = true,
    val skipOngoing: Boolean = true,
    val excludedPackages: List<String> = emptyList(),
)

@Serializable
data class StorageConfig(
    /** Local copies older than this many days are deleted once they are uploaded. 0 keeps them forever. */
    val retentionDays: Int = 30,
    /**
     * Local logs that were never uploaded are deleted after this many days. 0 keeps them forever.
     * Only relevant when no upload destination is configured or uploads keep failing.
     */
    val maxUnuploadedDays: Int = 0,
    /** IANA time zone used to split logs into days, or "device" for the device's current zone. */
    val timeZone: String = "device",
    /** Generate a human/AI readable `summary.md` next to each day's logs. */
    val dailySummary: Boolean = true,
)

@Serializable
enum class UploadProvider {
    @SerialName("none") NONE,
    @SerialName("dropbox") DROPBOX,
}

@Serializable
data class UploadConfig(
    val provider: UploadProvider = UploadProvider.NONE,
    /** Folder at the root of the destination that holds all LifeDroid data. */
    val rootFolder: String = "LifeDroid",
    /** Minimum time between automatic uploads. Android enforces at least 15 minutes. */
    val intervalMinutes: Int = 60,
    val requireUnmetered: Boolean = false,
    val requireCharging: Boolean = false,
    val requireBatteryNotLow: Boolean = true,
    val requireDeviceIdle: Boolean = false,
    /** Upload a README describing the folder layout and record schemas, intended for AI agents. */
    val uploadReadme: Boolean = true,
    /**
     * Dropbox app key used for authorization. Empty uses the key built into this build, if any.
     * Not a secret: Dropbox PKCE authorization does not use an app secret.
     */
    val dropboxAppKey: String = "",
)
