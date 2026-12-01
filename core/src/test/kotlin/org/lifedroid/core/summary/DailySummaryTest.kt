package org.lifedroid.core.summary

import java.time.Duration
import java.time.LocalDate
import java.time.OffsetDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.lifedroid.core.log.LogFormat

class DailySummaryTest {
    private fun lines(vararg l: String) = l.mapNotNull(LogFormat::parseLine)

    @Test
    fun `renders sections from records`() {
        val md = DailySummary.render(
            LocalDate.of(2026, 12, 1), "pixel",
            mapOf(
                "screen" to lines(
                    """{"t":"2026-12-01T07:00:00.000+09:00","event":"screen_on"}""",
                    """{"t":"2026-12-01T07:00:05.000+09:00","event":"unlock"}""",
                    """{"t":"2026-12-01T07:30:00.000+09:00","event":"screen_off"}""",
                ),
                "app_usage" to lines(
                    """{"t":"2026-12-01T07:00:05.000+09:00","pkg":"com.a","app":"A","end":"2026-12-01T07:20:05.000+09:00","dur":1200}""",
                    """{"t":"2026-12-01T07:20:05.000+09:00","pkg":"com.b","dur":600}""",
                ),
                "steps" to lines("""{"t":"2026-12-01T08:00:00.000+09:00","steps":1200}""", """{"t":"2026-12-01T09:00:00.000+09:00","steps":300}"""),
                "battery" to lines(
                    """{"t":"2026-12-01T07:00:00.000+09:00","level":40,"status":"charging","plug":"ac"}""",
                    """{"t":"2026-12-01T08:00:00.000+09:00","level":90,"status":"discharging","plug":"none"}""",
                ),
            ),
        )
        assertTrue("# 2026-12-01 (Tuesday) — pixel" in md, md)
        assertTrue("- Unlocks: 1 (first 07:00, last 07:00)" in md, md)
        assertTrue("- Screen-on time (from on/off pairs): 30 min" in md, md)
        assertTrue("| A (`com.a`) | 20 min | 1 |" in md, md)
        assertTrue("- Total foreground time: 30 min" in md, md)
        assertTrue("- Total: 1500" in md, md)
        assertTrue("- Plugged in: 07:00–08:00" in md, md)
    }

    @Test
    fun `empty day`() {
        assertTrue("No records." in DailySummary.render(LocalDate.of(2026, 1, 1), "d", emptyMap()))
    }

    @Test
    fun `detects stays`() {
        val t0 = OffsetDateTime.parse("2026-12-01T08:00:00+09:00")
        val home = (0..6).map { Triple(t0.plusMinutes(it * 5L), 35.0 + it * 0.00001, 139.0) }
        val moving = (1..5).map { Triple(t0.plusMinutes(30L + it), 35.0 + it * 0.01, 139.0) }
        val stays = DailySummary.stays(home + moving)
        assertEquals(1, stays.size)
        assertEquals(Duration.ofMinutes(30), stays.single().duration)
    }

    @Test
    fun `haversine is sane`() {
        val d = DailySummary.haversine(35.0, 139.0, 35.0, 139.01)
        assertTrue(d in 900.0..920.0, d.toString())
    }
}
