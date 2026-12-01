package org.lifedroid.core.viewer

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.PriorityQueue
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import org.lifedroid.core.log.LogFormat
import org.lifedroid.core.log.Stream

/** Inclusive trailing calendar ranges, anchored on the date selected in the viewer. */
enum class HistoryPeriod(val label: String) {
    DAY("Day"), WEEK("Week"), MONTH("Month");

    fun start(end: LocalDate): LocalDate = when (this) {
        DAY -> end
        WEEK -> end.minusDays(6)
        MONTH -> end.minusMonths(1).plusDays(1)
    }

    fun shift(end: LocalDate, direction: Long): LocalDate = when (this) {
        DAY -> end.plusDays(direction)
        WEEK -> end.plusWeeks(direction)
        MONTH -> end.plusMonths(direction)
    }
}

data class HistoryPoint(val time: Instant, val value: Double)
data class HistoryLocation(val time: Instant, val lat: Double, val lon: Double, val accuracy: Double?, val segment: Int)
data class HistoryRecord(val time: Instant, val fields: JsonObject)
data class HistoryCategory(val time: Instant, val value: String)
data class HistoryData(
    val records: Long,
    val invalid: Long,
    val locationCount: Long,
    val locations: List<HistoryLocation>,
    val numeric: Map<String, List<HistoryPoint>>,
    val categories: Map<String, Map<String, Long>>,
    val categoricalPoints: Map<String, List<HistoryCategory>>,
    val apps: Map<String, Double>,
    val appLabels: Map<String, String>,
    val appOpens: Map<String, Double>,
    val stepBuckets: List<HistoryPoint>,
    val recent: List<HistoryRecord>,
)

/** Uniformly thin an unbounded series while always retaining its most recent observation. */
private class Sample<T>(private val capacity: Int) {
    private var stride = 1L
    private var seen = 0L
    private var last: T? = null
    private var points = mutableListOf<T>()
    fun add(value: T) {
        last = value
        if (seen++ % stride != 0L) return
        if (points.size >= capacity) {
            points = points.filterIndexed { index, _ -> index % 2 == 0 }.toMutableList()
            stride *= 2
            if ((seen - 1) % stride != 0L) return
        }
        points.add(value)
    }
    fun values(): List<T> = points.toList().let { values -> last?.takeIf { it != values.lastOrNull() }?.let { values + it } ?: values }
}

/** Streaming projection: totals use all records, while charts and raw previews have bounded memory. */
class HistoryBuilder(
    private val stream: Stream,
    private val start: LocalDate,
    private val end: LocalDate,
    private val zone: ZoneId,
    private val pointLimit: Int = 4096,
    private val recentLimit: Int = 300,
) {
    init { require(pointLimit >= 2 && recentLimit >= 1 && start <= end) }
    private val from = start.atStartOfDay(zone).toInstant()
    private val until = end.plusDays(1).atStartOfDay(zone).toInstant()
    private var count = 0L
    private var invalid = 0L
    private var locationCount = 0L
    private val locations = Sample<HistoryLocation>(pointLimit)
    private val numeric = mutableMapOf<String, Sample<HistoryPoint>>()
    private val categories = mutableMapOf<String, MutableMap<String, Long>>()
    private val categoricalPoints = mutableMapOf<String, Sample<HistoryCategory>>()
    private val apps = mutableMapOf<String, Double>()
    private val labels = mutableMapOf<String, String>()
    private val appOpens = mutableMapOf<String, Double>()
    private val steps = sortedMapOf<Instant, Double>()
    private val recent = PriorityQueue<HistoryRecord>(compareBy { it.time })
    private var lastLocationTime: Instant? = null
    private var segment = 0
    private val numberFields = stream.fields.filter { it.type in setOf("number", "integer") }.map { it.name }.toSet()
    private val categoryFields = stream.fields.filter { it.values.isNotEmpty() || it.type == "boolean" }.map { it.name }.toSet()
    private fun JsonObject.text(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.number(key: String) = (get(key) as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() }

    fun add(record: JsonObject?) {
        if (record == null) { invalid++; return }
        val time = record.text("t")?.let(LogFormat::parseTime)?.toInstant()
        if (time == null) { invalid++; return }
        // Sessions are stored on their starting day, so also accept overlap from the previous file.
        val sessionEnd = record.text("end")?.let(LogFormat::parseTime)?.toInstant()
        val overlaps = stream.id == "app_usage" && sessionEnd != null && time < until && sessionEnd > from
        if ((time < from || time >= until) && !overlaps) return
        count++
        val observation = HistoryRecord(time, record)
        recent.add(observation)
        if (recent.size > recentLimit) recent.poll()
        for (key in numberFields) record.number(key)?.let { value ->
            numeric.getOrPut(key) { Sample(minOf(pointLimit, 512)) }.add(HistoryPoint(time, value))
        }
        for (key in categoryFields) record.text(key)?.let { value ->
            val group = categories.getOrPut(key) { mutableMapOf() }
            // Bound unexpected values in damaged/imported logs as well as valid enum values.
            val category = if (value in group || group.size < 100) value else "other"
            group[category] = (group[category] ?: 0) + 1
            categoricalPoints.getOrPut(key) { Sample(minOf(pointLimit, 512)) }.add(HistoryCategory(time, category))
        }
        if (stream.id == "location") {
            val lat = record.number("lat")
            val lon = record.number("lon")
            if (lat != null && lon != null && lat in -90.0..90.0 && lon in -180.0..180.0) {
                val previous = lastLocationTime
                if (previous != null && (time <= previous || Duration.between(previous, time).toMinutes() > 60 ||
                        previous.atZone(zone).toLocalDate() != time.atZone(zone).toLocalDate())) segment++
                locations.add(HistoryLocation(time, lat, lon, record.number("acc")?.takeIf { it >= 0 }, segment))
                locationCount++
                lastLocationTime = time
            }
        }
        if (stream.id == "steps") {
            val value = record.number("steps")?.takeIf { it >= 0 } ?: 0.0
            val local = time.atZone(zone)
            val bucket = if (start == end) local.withMinute(0).withSecond(0).withNano(0).toInstant()
                else local.toLocalDate().atStartOfDay(zone).toInstant()
            steps[bucket] = (steps[bucket] ?: 0.0) + value
        }
        if (stream.id == "app_usage" || (stream.id == "notifications" && record.text("event") == "posted")) {
            val pkg = record.text("pkg") ?: "unknown"
            val key = if (pkg in apps || apps.size < 1000) pkg else "other apps"
            labels[key] = record.text("app") ?: labels[key] ?: key
            if (stream.id == "app_usage" && record.text("event") == "foreground") appOpens[key] = (appOpens[key] ?: 0.0) + 1
            val value = if (stream.id == "notifications") 1.0 else if (sessionEnd != null && sessionEnd > time) {
                Duration.between(maxOf(from, time), minOf(until, sessionEnd)).toMillis().coerceAtLeast(0) / 1000.0
            } else record.number("dur")?.coerceAtLeast(0.0) ?: 0.0
            apps[key] = (apps[key] ?: 0.0) + value
        }
    }

    fun build() = HistoryData(
        count, invalid, locationCount, locations.values(),
        numeric.mapValues { (_, sample) -> sample.values().sortedBy { it.time } },
        categories.mapValues { (_, values) -> values.toMap() },
        categoricalPoints.mapValues { (_, sample) -> sample.values().sortedBy { it.time } },
        apps.toMap(), labels.toMap(), appOpens.toMap(),
        steps.map { (time, value) -> HistoryPoint(time, value) }, recent.toList().sortedByDescending { it.time },
    )
}
