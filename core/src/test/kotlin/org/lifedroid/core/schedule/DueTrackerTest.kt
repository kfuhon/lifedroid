package org.lifedroid.core.schedule

import kotlin.test.Test
import kotlin.test.assertEquals

class DueTrackerTest {
    @Test
    fun `tasks are due initially, then after their interval`() {
        val t = DueTracker()
        t.configure(mapOf("a" to 60_000L, "b" to 600_000L))
        assertEquals(listOf("a", "b"), t.due(0))
        t.markRun("a", 0); t.markRun("b", 0)
        assertEquals(emptyList(), t.due(30_000))
        assertEquals(listOf("a"), t.due(59_000)) // within tolerance
        assertEquals(54_000L, t.nextDueAt(1_000))
    }

    @Test
    fun `reconfiguring keeps history for remaining tasks`() {
        val t = DueTracker()
        t.configure(mapOf("a" to 60_000L))
        t.markRun("a", 0)
        t.configure(mapOf("a" to 60_000L, "c" to 1_000L))
        assertEquals(listOf("c"), t.due(1))
        t.configure(emptyMap())
        assertEquals(null, t.nextDueAt(0))
    }
}
