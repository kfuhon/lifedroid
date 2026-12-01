package org.lifedroid.core.config

enum class SettingType { BOOL, INT, ENUM, STRING, STRING_LIST }

/**
 * Metadata for one editable setting, addressed by its dotted JSON path in [LifeDroidConfig].
 *
 * The app renders its settings screens from these specs, and the validator uses their bounds,
 * so the UI, validation and documentation cannot drift apart.
 */
data class SettingSpec(
    val path: String,
    val label: String,
    val description: String,
    val type: SettingType,
    val unit: String? = null,
    val min: Int? = null,
    val max: Int? = null,
    /** Serialized enum values, for [SettingType.ENUM]. */
    val options: List<String> = emptyList(),
) {
    /** The section this setting belongs to, for example `collectors.location`. */
    val section: String get() = path.substringBeforeLast('.')
}

object Settings {

    private fun bool(path: String, label: String, description: String) =
        SettingSpec(path, label, description, SettingType.BOOL)

    private fun int(path: String, label: String, description: String, unit: String?, min: Int, max: Int) =
        SettingSpec(path, label, description, SettingType.INT, unit, min, max)

    private fun enum(path: String, label: String, description: String, options: List<String>) =
        SettingSpec(path, label, description, SettingType.ENUM, options = options)

    private fun interval(component: String, min: Int, description: String = "Time between samples.") =
        int("collectors.$component.intervalSeconds", "Interval", description, "s", min, 86_400)

    private fun enabled(component: String) = bool("collectors.$component.enabled", "Enabled", "Record this stream.")

    val all: List<SettingSpec> = listOf(
        SettingSpec("deviceName", "Device name", "Folder name for this device. Empty uses the device model.", SettingType.STRING),

        bool("collection.enabled", "Collection running", "Master switch for background collection."),
        bool("collection.exactAlarms", "Exact alarms", "Wake the device exactly on schedule while idle. Costs battery; requires the exact alarm permission on Android 12+."),
        bool("collection.recordMetaEvents", "Record app events", "Record service start/stop, permission problems and upload results to the lifedroid stream, so gaps in the data can be explained."),

        enabled("location"),
        bool("collectors.location.motionBasedIntervals", "Motion-based intervals", "Use a separate stationary interval when no significant motion is detected. Off uses one interval at all times."),
        int("collectors.location.intervalSeconds", "Interval", "Time between location fixes. With motion-based intervals on, this is the moving interval and the fallback when motion detection is unavailable.", "s", 5, 86_400),
        int("collectors.location.stationaryIntervalSeconds", "Stationary interval", "Time between location fixes when no significant motion is detected.", "s", 5, 86_400),
        int("collectors.location.motionTimeoutSeconds", "Motion quiet period", "Return to the stationary interval after this long without detected motion or location movement.", "s", 30, 3600),
        enum("collectors.location.accuracy", "Accuracy", "Trade-off between precision and battery use.", listOf("high", "balanced", "low_power", "passive")),
        int("collectors.location.minDistanceMeters", "Minimum distance", "Drop fixes closer than this to the previous recorded fix, to suppress jitter. A fix is still recorded once per stationary interval (or normal interval when motion-based intervals are off), so staying in place is visible. 0 records every fix.", "m", 0, 100_000),
        int("collectors.location.coordinateDecimals", "Coordinate decimals", "Round coordinates to this many decimals (6 ≈ 0.1 m, 4 ≈ 11 m, 3 ≈ 110 m, 2 ≈ 1.1 km).", null, 1, 7),
        bool("collectors.location.includeAltitude", "Altitude", "Record altitude when available."),
        bool("collectors.location.includeSpeed", "Speed", "Record speed when available."),
        bool("collectors.location.includeBearing", "Bearing", "Record direction of travel when available."),

        enabled("battery"),
        interval("battery", 30),
        bool("collectors.battery.onlyOnChange", "Only on change", "Skip samples where level, charging status and power source are unchanged."),
        bool("collectors.battery.includeTemperature", "Temperature", "Battery temperature."),
        bool("collectors.battery.includeVoltage", "Voltage", "Battery voltage."),
        bool("collectors.battery.includeCurrent", "Current", "Instantaneous battery current, where the hardware reports it."),
        bool("collectors.battery.includeHealth", "Health", "Battery health as reported by the system."),

        enabled("appUsage"),
        interval("appUsage", 60, "How often usage events are read. Events are not lost between reads."),
        enum("collectors.appUsage.mode", "Mode", "sessions: one record per foreground period. events: raw transitions.", listOf("sessions", "events")),
        int("collectors.appUsage.minSessionSeconds", "Minimum session", "Drop sessions shorter than this.", "s", 0, 3600),
        bool("collectors.appUsage.includeAppLabel", "App names", "Record the human-readable app name as well as the package name."),
        bool("collectors.appUsage.excludeLaunchers", "Exclude launchers", "Do not record home screen apps."),
        SettingSpec("collectors.appUsage.excludedPackages", "Excluded apps", "Package names that are never recorded.", SettingType.STRING_LIST),

        enabled("screen"),
        bool("collectors.screen.includeUnlocks", "Unlocks", "Record when the device is unlocked."),

        enabled("network"),
        interval("network", 30),
        bool("collectors.network.onlyOnChange", "Only on change", "Skip samples when the connection is unchanged."),
        bool("collectors.network.includeWifiName", "Wi-Fi name", "Record the Wi-Fi network name (SSID). Requires location permission."),
        bool("collectors.network.includeSignal", "Signal strength", "Record Wi-Fi signal strength."),
        bool("collectors.network.includeTraffic", "Traffic", "Bytes received and sent by the device since the previous sample."),

        enabled("steps"),
        interval("steps", 60),
        bool("collectors.steps.skipZero", "Skip zero", "Skip samples with no new steps."),

        enabled("device"),
        interval("device", 30),
        bool("collectors.device.onlyOnChange", "Only on change", "Skip samples when nothing changed."),
        bool("collectors.device.includeRinger", "Ringer mode", "Normal, vibrate or silent."),
        bool("collectors.device.includeDoNotDisturb", "Do not disturb", "Do-not-disturb state."),
        bool("collectors.device.includePowerSave", "Power saver", "Battery saver state."),
        bool("collectors.device.includeAirplaneMode", "Airplane mode", "Airplane mode state."),
        bool("collectors.device.includeAudioOutput", "Audio output", "Whether headphones or a Bluetooth audio device are connected, and whether audio is playing."),
        bool("collectors.device.includeBrightness", "Brightness", "Screen brightness setting."),

        enabled("system"),
        interval("system", 300),
        bool("collectors.system.includeStorage", "Storage", "Free and total internal storage."),
        bool("collectors.system.includeMemory", "Memory", "Available and total RAM."),

        enabled("notifications"),
        bool("collectors.notifications.includeTitle", "Title", "Record notification titles."),
        bool("collectors.notifications.includeText", "Text", "Record notification text."),
        bool("collectors.notifications.includeRemovals", "Removals", "Also record when notifications are dismissed."),
        bool("collectors.notifications.skipOngoing", "Skip ongoing", "Ignore ongoing notifications such as music players and downloads."),
        SettingSpec("collectors.notifications.excludedPackages", "Excluded apps", "Package names whose notifications are never recorded.", SettingType.STRING_LIST),

        int("storage.retentionDays", "Keep uploaded logs", "Delete local copies this many days after upload. 0 keeps them.", "days", 0, 3650),
        int("storage.maxUnuploadedDays", "Keep unuploaded logs", "Delete local logs that were never uploaded after this many days. 0 keeps them.", "days", 0, 3650),
        SettingSpec("storage.timeZone", "Time zone", "Time zone used to split logs into days: \"device\" or an IANA zone such as \"Asia/Tokyo\".", SettingType.STRING),
        bool("storage.dailySummary", "Daily summary", "Write a summary.md for each day."),

        enum("upload.provider", "Destination", "Where logs are uploaded.", listOf("none", "dropbox")),
        SettingSpec("upload.rootFolder", "Root folder", "Folder that holds all LifeDroid data at the destination.", SettingType.STRING),
        int("upload.intervalMinutes", "Upload interval", "Minimum time between automatic uploads.", "min", 15, 10_080),
        bool("upload.requireUnmetered", "Unmetered network only", "Only upload on Wi-Fi or other unmetered networks."),
        bool("upload.requireCharging", "While charging only", "Only upload while the device is charging."),
        bool("upload.requireBatteryNotLow", "Not on low battery", "Skip uploads while the battery is low."),
        bool("upload.requireDeviceIdle", "While idle only", "Only upload while the device is not in use."),
        bool("upload.uploadReadme", "Upload README", "Keep a README describing the folder layout and record formats in the root folder, for AI agents."),
        SettingSpec("upload.dropboxAppKey", "Dropbox app key", "Your own Dropbox app key. Empty uses the key built into this build.", SettingType.STRING),
    )

    val byPath: Map<String, SettingSpec> = all.associateBy { it.path }

    fun forSection(section: String): List<SettingSpec> = all.filter { it.section == section }
}
