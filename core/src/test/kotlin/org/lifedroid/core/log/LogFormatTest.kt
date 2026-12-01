package org.lifedroid.core.log

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

class LogFormatTest {
    private val tokyo = ZoneId.of("Asia/Tokyo")

    @Test
    fun `encodes time with offset first and omits nulls`() {
        val record = LogRecord(Streams.BATTERY, Instant.parse("2026-12-01T00:00:00.123456Z"), mapOf("level" to 80, "temp" to null, "status" to "charging"))
        assertEquals("""{"t":"2026-12-01T09:00:00.123+09:00","level":80,"status":"charging"}""", LogFormat.encode(record, tokyo))
    }

    @Test
    fun `drops non finite numbers`() {
        val record = LogRecord(Streams.LOCATION, Instant.EPOCH, mapOf("lat" to 1.5, "alt" to Double.NaN))
        assertEquals("""{"t":"1970-01-01T00:00:00.000Z","lat":1.5}""", LogFormat.encode(record, ZoneId.of("UTC")))
    }

    @Test
    fun `day follows the configured zone`() {
        val instant = Instant.parse("2026-12-01T16:00:00Z")
        assertEquals(LocalDate.of(2026, 12, 2), LogFormat.dayOf(instant, tokyo))
        assertEquals(LocalDate.of(2026, 12, 1), LogFormat.dayOf(instant, ZoneId.of("UTC")))
    }

    @Test
    fun `parses lines and tolerates torn writes`() {
        assertEquals(80, LogFormat.parseLine("""{"t":"x","level":80}""")!!["level"].toString().toInt())
        assertNull(LogFormat.parseLine("""{"t":"x","lev"""))
        assertNull(LogFormat.parseLine(""))
    }

    @Test
    fun `rounds coordinates`() {
        assertEquals(35.68124, LogFormat.round(35.681236789, 5))
    }

    @Test
    fun `layout paths`() {
        val day = LocalDate.of(2026, 3, 9)
        assertEquals("2026/2026-03-09/location.jsonl", LogLayout.streamFile(day, Streams.LOCATION))
        assertEquals(day, LogLayout.dayOf("2026/2026-03-09/summary.md"))
        assertEquals(Streams.LOCATION, LogLayout.streamOf("2026/2026-03-09/location.jsonl"))
        assertNull(LogLayout.streamOf("2026/2026-03-09/summary.md"))
        assertNull(LogLayout.dayOf("device.json"))
        assertNull(LogLayout.dayOf("2025/2026-03-09/location.jsonl"))
        assertEquals("/LifeDroid/pixel/2026/2026-03-09/location.jsonl", LogLayout.remotePath("/LifeDroid/", "pixel", "2026/2026-03-09/location.jsonl"))
    }
}

class StreamsTest {
    @Test
    fun `stream ids and field names are unique and well formed`() {
        assertEquals(Streams.all.size, Streams.all.map { it.id }.toSet().size)
        for (stream in Streams.all) {
            assertTrue(stream.id.matches(Regex("[a-z_]+")), stream.id)
            val names = stream.fields.map { it.name }
            assertEquals(names.size, names.toSet().size, stream.id)
            assertTrue(Streams.TIME.name !in names, stream.id)
        }
    }

    @Test
    fun `schema json is valid and covers every stream`() {
        val schema = Json.parseToJsonElement(FolderDocs.schema()).jsonObject
        assertEquals(Streams.all.map { it.id }.toSet(), schema["streams"]!!.jsonObject.keys)
    }

    @Test
    fun `readme documents every field`() {
        val readme = FolderDocs.readme("LifeDroid")
        for (stream in Streams.all) {
            assertTrue(stream.fileName in readme)
            stream.fields.forEach { assertTrue("`${it.name}`" in readme, "${stream.id}.${it.name}") }
        }
    }

    @Test
    fun `device info is valid json`() {
        val text = FolderDocs.deviceInfo("pixel", "Pixel 9", "16", "0.1.0", "Asia/Tokyo", org.lifedroid.core.config.LifeDroidConfig(), "2026-12-01T00:00:00Z")
        assertTrue(Json.parseToJsonElement(text) is JsonObject)
    }
}
