package org.lifedroid.core.log

import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/** One observation, before it is written. */
data class LogRecord(
    val stream: Stream,
    val time: Instant,
    /** Stream-specific fields. Null values are omitted from the output. */
    val data: Map<String, Any?>,
)

/** Encodes records as JSON lines. */
object LogFormat {

    private val json = Json { encodeDefaults = false }

    private val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSXXX")

    fun formatTime(instant: Instant, zone: ZoneId): String =
        OffsetDateTime.ofInstant(instant.truncatedTo(ChronoUnit.MILLIS), zone).format(TIME_FORMAT)

    fun parseTime(text: String): OffsetDateTime? = try {
        OffsetDateTime.parse(text)
    } catch (_: DateTimeParseException) {
        null
    }

    /** The day file a record belongs to. */
    fun dayOf(instant: Instant, zone: ZoneId): LocalDate = instant.atZone(zone).toLocalDate()

    fun encode(record: LogRecord, zone: ZoneId): String {
        val obj = buildJsonObject {
            put(Streams.TIME.name, JsonPrimitive(formatTime(record.time, zone)))
            for ((key, value) in record.data) {
                val element = toJson(value) ?: continue
                put(key, element)
            }
        }
        return json.encodeToString(JsonObject.serializer(), obj)
    }

    private fun toJson(value: Any?): JsonElement? = when (value) {
        null -> null
        is JsonElement -> if (value is JsonNull) null else value
        is String -> JsonPrimitive(value)
        is Boolean -> JsonPrimitive(value)
        is Double -> if (value.isFinite()) JsonPrimitive(value) else null
        is Float -> if (value.isFinite()) JsonPrimitive(value) else null
        is Number -> JsonPrimitive(value)
        is Instant -> throw IllegalArgumentException("Format instants with formatTime() so the zone is explicit.")
        else -> JsonPrimitive(value.toString())
    }

    /** Rounds to a fixed number of decimal places, avoiding binary noise like 0.30000000000000004. */
    fun round(value: Double, decimals: Int): Double =
        java.math.BigDecimal(value).setScale(decimals, java.math.RoundingMode.HALF_UP).toDouble()

    /** Parses one JSONL line. Returns null for blank or malformed lines (for example a torn final write). */
    fun parseLine(line: String): JsonObject? {
        if (line.isBlank()) return null
        return try {
            json.parseToJsonElement(line) as? JsonObject
        } catch (_: Exception) {
            null
        }
    }
}

/**
 * Where files live, relative to the device folder (locally) or to `<root>/<device>/` (remotely).
 *
 * ```
 * <root>/README.md
 * <root>/schema.json
 * <root>/<device>/device.json
 * <root>/<device>/<yyyy>/<yyyy-MM-dd>/<stream>.jsonl
 * <root>/<device>/<yyyy>/<yyyy-MM-dd>/summary.md
 * ```
 */
object LogLayout {
    const val README = "README.md"
    const val SCHEMA = "schema.json"
    const val DEVICE_INFO = "device.json"
    const val SUMMARY = "summary.md"

    private val DAY_DIR = Regex("^(\\d{4})/(\\d{4}-\\d{2}-\\d{2})/([^/]+)$")

    fun dayDir(day: LocalDate): String = "%04d/%s".format(day.year, day)

    fun streamFile(day: LocalDate, stream: Stream): String = "${dayDir(day)}/${stream.fileName}"

    fun summaryFile(day: LocalDate): String = "${dayDir(day)}/$SUMMARY"

    /** The day a relative path belongs to, or null if it is not inside a day folder. */
    fun dayOf(relativePath: String): LocalDate? {
        val match = DAY_DIR.matchEntire(relativePath) ?: return null
        return runCatching { LocalDate.parse(match.groupValues[2]) }.getOrNull()
            ?.takeIf { it.year.toString().padStart(4, '0') == match.groupValues[1] }
    }

    /** The stream of a relative path, or null for non-stream files such as summaries. */
    fun streamOf(relativePath: String): Stream? {
        if (dayOf(relativePath) == null) return null
        val name = relativePath.substringAfterLast('/')
        return Streams.all.firstOrNull { it.fileName == name }
    }

    fun remoteDeviceDir(rootFolder: String, device: String): String = "/${rootFolder.trim('/')}/$device"

    fun remotePath(rootFolder: String, device: String, relativePath: String): String =
        "${remoteDeviceDir(rootFolder, device)}/$relativePath"

    fun remoteRootFile(rootFolder: String, name: String): String = "/${rootFolder.trim('/')}/$name"
}
