package org.lifedroid.core.log

/** Documentation of one field of a log record. */
data class FieldDoc(
    val name: String,
    /** JSON type: string, number, integer, boolean. */
    val type: String,
    val description: String,
    val unit: String? = null,
    /** Fields that are not always present (disabled in the configuration or unavailable on the device). */
    val optional: Boolean = false,
    /** Allowed values for enumerated string fields. */
    val values: List<String> = emptyList(),
)

/**
 * A log stream: one JSONL file per day, one JSON object per line.
 *
 * This registry is the single source of truth for the on-disk format. The README and
 * `schema.json` uploaded next to the logs are generated from it.
 */
data class Stream(
    val id: String,
    val title: String,
    val description: String,
    val fields: List<FieldDoc>,
) {
    val fileName: String get() = "$id.jsonl"
}

object Streams {

    /** Present in every record of every stream. */
    val TIME = FieldDoc(
        "t", "string",
        "Time of the observation in ISO 8601 with the device's UTC offset at that moment, e.g. 2026-12-01T08:15:30.123+09:00. Records in a file are in the order they were written, which is almost always chronological.",
    )

    val LOCATION = Stream(
        "location", "Location",
        "Location fixes of the device.",
        listOf(
            FieldDoc("lat", "number", "Latitude, WGS84.", "degrees"),
            FieldDoc("lon", "number", "Longitude, WGS84.", "degrees"),
            FieldDoc("acc", "number", "Horizontal accuracy radius (68% confidence).", "m", optional = true),
            FieldDoc("alt", "number", "Altitude above the WGS84 ellipsoid.", "m", optional = true),
            FieldDoc("speed", "number", "Ground speed.", "m/s", optional = true),
            FieldDoc("bearing", "number", "Direction of travel, clockwise from true north.", "degrees", optional = true),
            FieldDoc("provider", "string", "Location source.", values = listOf("gps", "network", "fused", "passive")),
        ),
    )

    val BATTERY = Stream(
        "battery", "Battery",
        "Battery level and charging state samples.",
        listOf(
            FieldDoc("level", "integer", "Charge level.", "%"),
            FieldDoc("status", "string", "Charging status.", values = listOf("charging", "discharging", "full", "not_charging", "unknown")),
            FieldDoc("plug", "string", "Power source.", values = listOf("none", "ac", "usb", "wireless", "dock")),
            FieldDoc("temp", "number", "Battery temperature.", "°C", optional = true),
            FieldDoc("voltage", "integer", "Battery voltage.", "mV", optional = true),
            FieldDoc("current", "integer", "Instantaneous current; sign convention varies by device.", "µA", optional = true),
            FieldDoc("health", "string", "Battery health.", optional = true, values = listOf("good", "overheat", "dead", "over_voltage", "cold", "failure", "unknown")),
        ),
    )

    val APP_USAGE = Stream(
        "app_usage", "App usage",
        "Which apps were in the foreground. In sessions mode each record is one continuous foreground period, with `t` as its start; a session that spans midnight is stored in the file of the day it started. In events mode each record is one transition.",
        listOf(
            FieldDoc("pkg", "string", "Android package name, e.g. com.android.chrome."),
            FieldDoc("app", "string", "Human-readable app name at the time of recording.", optional = true),
            FieldDoc("end", "string", "Sessions mode: end of the session, ISO 8601.", optional = true),
            FieldDoc("dur", "integer", "Sessions mode: duration of the session.", "s", optional = true),
            FieldDoc("event", "string", "Events mode: the transition.", optional = true, values = listOf("foreground", "background")),
        ),
    )

    val SCREEN = Stream(
        "screen", "Screen",
        "Screen and lock state changes. A screen_on without an unlock usually means the user glanced at the lock screen.",
        listOf(
            FieldDoc("event", "string", "What happened.", values = listOf("screen_on", "screen_off", "unlock")),
        ),
    )

    val NETWORK = Stream(
        "network", "Network",
        "Connectivity samples.",
        listOf(
            FieldDoc("type", "string", "Active connection.", values = listOf("wifi", "cellular", "ethernet", "vpn", "bluetooth", "other", "none")),
            FieldDoc("metered", "boolean", "Whether the connection is metered.", optional = true),
            FieldDoc("wifi", "string", "Wi-Fi network name (SSID).", optional = true),
            FieldDoc("rssi", "integer", "Wi-Fi signal strength.", "dBm", optional = true),
            FieldDoc("rx", "integer", "Bytes received by the whole device since the previous sample.", "bytes", optional = true),
            FieldDoc("tx", "integer", "Bytes sent by the whole device since the previous sample.", "bytes", optional = true),
        ),
    )

    val STEPS = Stream(
        "steps", "Steps",
        "Steps counted by the device's step sensor during the period ending at `t`.",
        listOf(
            FieldDoc("steps", "integer", "Steps since the previous record.", "steps"),
            FieldDoc("since", "string", "Start of the counting period, ISO 8601.", optional = true),
        ),
    )

    val DEVICE = Stream(
        "device", "Device state",
        "User-facing device modes.",
        listOf(
            FieldDoc("ringer", "string", "Ringer mode.", optional = true, values = listOf("normal", "vibrate", "silent")),
            FieldDoc("dnd", "string", "Do-not-disturb filter.", optional = true, values = listOf("off", "priority", "alarms", "total_silence", "unknown")),
            FieldDoc("power_save", "boolean", "Battery saver active.", optional = true),
            FieldDoc("airplane", "boolean", "Airplane mode on.", optional = true),
            FieldDoc("headphones", "boolean", "Wired or Bluetooth audio output connected.", optional = true),
            FieldDoc("music", "boolean", "Audio is playing.", optional = true),
            FieldDoc("brightness", "integer", "Screen brightness setting, 0–255.", optional = true),
            FieldDoc("auto_brightness", "boolean", "Adaptive brightness on.", optional = true),
        ),
    )

    val SYSTEM = Stream(
        "system", "System",
        "Slow-changing device resources.",
        listOf(
            FieldDoc("storage_free", "integer", "Free internal storage.", "bytes", optional = true),
            FieldDoc("storage_total", "integer", "Total internal storage.", "bytes", optional = true),
            FieldDoc("ram_avail", "integer", "Available memory.", "bytes", optional = true),
            FieldDoc("ram_total", "integer", "Total memory.", "bytes", optional = true),
            FieldDoc("uptime", "integer", "Time since boot.", "s"),
        ),
    )

    val NOTIFICATIONS = Stream(
        "notifications", "Notifications",
        "Notifications posted (and optionally removed) on the device. Content fields are only present if enabled.",
        listOf(
            FieldDoc("event", "string", "What happened.", values = listOf("posted", "removed")),
            FieldDoc("pkg", "string", "Package name of the app that posted the notification."),
            FieldDoc("app", "string", "Human-readable app name.", optional = true),
            FieldDoc("category", "string", "Android notification category, e.g. msg, email, call, event.", optional = true),
            FieldDoc("title", "string", "Notification title.", optional = true),
            FieldDoc("text", "string", "Notification text.", optional = true),
        ),
    )

    val META = Stream(
        "lifedroid", "LifeDroid events",
        "Events of the logging app itself. Use these to explain gaps: data is missing between a `stop` and the next `start`, or for a collector after a `permission_missing` until it is resolved. After `motion_unavailable`, location is recorded at the moving interval all the time, because motion cannot be detected. `motion_error` means the location interval could not be changed, usually because the permission was revoked.",
        listOf(
            FieldDoc(
                "event", "string", "What happened.",
                values = listOf("start", "stop", "config_changed", "permission_missing", "collector_error", "upload_ok", "upload_failed", "boot", "time_zone_changed", "motion_unavailable", "motion_error"),
            ),
            FieldDoc("collector", "string", "Affected stream id.", optional = true),
            FieldDoc("detail", "string", "Free-form detail, e.g. an error message.", optional = true),
        ),
    )

    val all: List<Stream> = listOf(LOCATION, BATTERY, APP_USAGE, SCREEN, NETWORK, STEPS, DEVICE, SYSTEM, NOTIFICATIONS, META)

    val byId: Map<String, Stream> = all.associateBy { it.id }
}
