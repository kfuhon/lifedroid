package org.lifedroid.core.config

import java.time.ZoneId

/** Semantic validation that the type system cannot express. Returns human-readable errors. */
object ConfigValidator {

    private val PACKAGE_NAME = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")
    private val FORBIDDEN_PATH_CHARS = Regex("[\\\\:*?\"<>|\\u0000-\\u001f]")

    fun validate(config: LifeDroidConfig): List<String> = buildList {
        val c = config.collectors

        fun interval(name: String, value: Int) {
            val spec = Settings.byPath["collectors.$name.intervalSeconds"]
            val min = spec?.min ?: 1
            val max = spec?.max ?: Int.MAX_VALUE
            if (value !in min..max) add("collectors.$name.intervalSeconds must be between $min and $max (was $value).")
        }
        interval("location", c.location.intervalSeconds)
        interval("battery", c.battery.intervalSeconds)
        interval("appUsage", c.appUsage.intervalSeconds)
        interval("network", c.network.intervalSeconds)
        interval("steps", c.steps.intervalSeconds)
        interval("device", c.device.intervalSeconds)
        interval("system", c.system.intervalSeconds)

        // Every other numeric setting with declared bounds.
        val tree = ConfigCodec.toJsonObject(config)
        for (spec in Settings.all) {
            if (spec.type != SettingType.INT || spec.path.endsWith(".intervalSeconds")) continue
            val value = ConfigCodec.get(tree, spec.path)?.toString()?.toIntOrNull() ?: continue
            val min = spec.min ?: Int.MIN_VALUE
            val max = spec.max ?: Int.MAX_VALUE
            if (value !in min..max) add("${spec.path} must be between $min and $max (was $value).")
        }

        if (config.deviceName.isNotEmpty() && sanitizePathSegment(config.deviceName) != config.deviceName) {
            add("deviceName may only contain letters, digits, '-', '_' and '.' (was \"${config.deviceName}\").")
        }

        val root = config.upload.rootFolder
        when {
            root.isBlank() -> add("upload.rootFolder must not be empty.")
            FORBIDDEN_PATH_CHARS.containsMatchIn(root) -> add("upload.rootFolder contains characters that are not allowed in folder names.")
            root.split('/').any { it == "." || it == ".." } -> add("upload.rootFolder must not contain '.' or '..' segments.")
        }

        val zone = config.storage.timeZone
        if (zone != "device" && runCatching { ZoneId.of(zone) }.isFailure) {
            add("storage.timeZone must be \"device\" or an IANA time zone such as \"Europe/Berlin\" (was \"$zone\").")
        }

        (c.appUsage.excludedPackages + c.notifications.excludedPackages)
            .filterNot { PACKAGE_NAME.matches(it) }
            .forEach { add("\"$it\" is not a valid Android package name.") }

        if (config.upload.dropboxAppKey.isNotEmpty() && !config.upload.dropboxAppKey.all { it.isLetterOrDigit() }) {
            add("upload.dropboxAppKey may only contain letters and digits.")
        }
    }

    /** Turns an arbitrary string (such as a device model) into a safe single path segment. */
    fun sanitizePathSegment(raw: String): String {
        val cleaned = raw.trim()
            .replace(Regex("\\s+"), "-")
            .replace(Regex("[^A-Za-z0-9._-]"), "")
            .trim('.', '-')
        return cleaned.take(64)
    }
}
