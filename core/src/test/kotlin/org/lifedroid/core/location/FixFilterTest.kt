package org.lifedroid.core.location

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FixFilterTest {
    private val filter = FixFilter(minDistanceMeters = 10, heartbeatMillis = 1_800_000)
    private val last = FixFilter.Fix(35.0, 139.0, 0)

    @Test
    fun `first fix is recorded`() = assertTrue(filter.shouldRecord(null, last))

    @Test
    fun `nearby fixes are dropped until the heartbeat is due`() {
        assertFalse(filter.shouldRecord(last, FixFilter.Fix(35.00001, 139.0, 600_000)))
        // Stationary fixes arrive about once per stationary interval, sometimes slightly early.
        assertTrue(filter.shouldRecord(last, FixFilter.Fix(35.00001, 139.0, 1_750_000)))
    }

    @Test
    fun `distant fixes are recorded`() = assertTrue(filter.shouldRecord(last, FixFilter.Fix(35.001, 139.0, 60_000)))

    @Test
    fun `stale or duplicate fixes are dropped`() = assertFalse(filter.shouldRecord(last, FixFilter.Fix(36.0, 139.0, 0)))

    @Test
    fun `zero distance records every new fix`() =
        assertTrue(FixFilter(0, 1_800_000).shouldRecord(last, FixFilter.Fix(35.0, 139.0, 1)))
}
