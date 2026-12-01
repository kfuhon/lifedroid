package org.lifedroid.core.viewer

import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.lifedroid.core.log.LogFormat
import org.lifedroid.core.log.Streams

class HistoryTest {
    private val day = LocalDate.of(2026, 12, 1)
    private val zone = ZoneId.of("Asia/Tokyo")
    private fun builder(stream: org.lifedroid.core.log.Stream, cap: Int = 4096) = HistoryBuilder(stream, day, day, zone, cap, 3)

    @Test fun `trailing ranges handle year boundaries and short months`() {
        assertEquals(LocalDate.of(2026, 11, 25), HistoryPeriod.WEEK.start(day))
        assertEquals(LocalDate.of(2026, 11, 2), HistoryPeriod.MONTH.start(day))
        assertEquals(LocalDate.of(2026, 3, 1), HistoryPeriod.MONTH.start(LocalDate.of(2026, 3, 31)))
        assertEquals(LocalDate.of(2027, 1, 1), HistoryPeriod.MONTH.shift(day, 1))
    }

    @Test fun `sampling bounds memory and retains endpoints without losing totals`() {
        val b = builder(Streams.LOCATION, 8)
        repeat(1000) { i -> b.add(LogFormat.parseLine("""{"t":"2026-12-01T00:${"%02d".format(i / 60)}:${"%02d".format(i % 60)}+09:00","lat":35,"lon":139}""")) }
        val data = b.build()
        assertEquals(1000L, data.records)
        assertEquals(1000L, data.locationCount)
        assertTrue(data.locations.size <= 9)
        assertEquals("2026-11-30T15:00:00Z", data.locations.first().time.toString())
        assertEquals("2026-11-30T15:16:39Z", data.locations.last().time.toString())
        assertEquals(3, data.recent.size)
    }

    @Test fun `malformed timestamps invalid coordinates and out of range records are handled`() {
        val b = builder(Streams.LOCATION)
        b.add(null)
        b.add(LogFormat.parseLine("""{"t":"bad","lat":35,"lon":139}"""))
        b.add(LogFormat.parseLine("""{"t":"2026-12-01T12:00:00+09:00","lat":999,"lon":139}"""))
        b.add(LogFormat.parseLine("""{"t":"2026-12-02T00:00:00+09:00","lat":35,"lon":139}"""))
        assertEquals(2L, b.build().invalid)
        assertEquals(1L, b.build().records)
        assertEquals(0L, b.build().locationCount)
    }

    @Test fun `route gaps create different segments`() {
        val b = builder(Streams.LOCATION)
        for (hour in listOf("01", "02", "05")) b.add(LogFormat.parseLine("""{"t":"2026-12-01T$hour:00:00+09:00","lat":35,"lon":139}"""))
        assertEquals(listOf(0, 0, 1), b.build().locations.map { it.segment })
    }

    @Test fun `app sessions crossing midnight are clipped to the chosen range`() {
        val b = builder(Streams.APP_USAGE)
        b.add(LogFormat.parseLine("""{"t":"2026-11-30T23:50:00+09:00","end":"2026-12-01T00:10:00+09:00","dur":1200,"pkg":"a","app":"App A"}"""))
        b.add(LogFormat.parseLine("""{"t":"2026-12-01T23:50:00+09:00","end":"2026-12-02T00:10:00+09:00","dur":1200,"pkg":"a"}"""))
        assertEquals(1200.0, b.build().apps["a"])
    }

    @Test fun `step totals and notification counts include records omitted from previews`() {
        val steps = builder(Streams.STEPS, 4)
        repeat(20) { steps.add(LogFormat.parseLine("""{"t":"2026-12-01T12:00:00+09:00","steps":10}""")) }
        assertEquals(200.0, steps.build().stepBuckets.sumOf { it.value })
        val notifications = builder(Streams.NOTIFICATIONS)
        for (event in listOf("posted", "posted", "removed")) notifications.add(LogFormat.parseLine("""{"t":"2026-12-01T12:00:00+09:00","event":"$event","pkg":"a"}"""))
        assertEquals(2.0, notifications.build().apps["a"])
    }
}
