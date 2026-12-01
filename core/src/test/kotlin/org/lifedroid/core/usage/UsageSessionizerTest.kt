package org.lifedroid.core.usage

import kotlin.test.Test
import kotlin.test.assertEquals
import org.lifedroid.core.usage.UsageEvent.Type.PAUSED
import org.lifedroid.core.usage.UsageEvent.Type.RESUMED
import org.lifedroid.core.usage.UsageEvent.Type.SCREEN_OFF

class UsageSessionizerTest {

    @Test
    fun `switching apps closes the previous session at the pause`() {
        val s = UsageSessionizer()
        val out = s.feed(listOf(UsageEvent(1000, RESUMED, "a"), UsageEvent(5000, PAUSED, "a"), UsageEvent(5050, RESUMED, "b")))
        assertEquals(listOf(UsageSession("a", 1000, 5000)), out)
        assertEquals("b", s.state.pkg)
    }

    @Test
    fun `activity changes within one app do not split the session`() {
        val s = UsageSessionizer()
        val out = s.feed(
            listOf(UsageEvent(0, RESUMED, "a"), UsageEvent(100, PAUSED, "a"), UsageEvent(150, RESUMED, "a"), UsageEvent(900, SCREEN_OFF)),
        )
        assertEquals(listOf(UsageSession("a", 0, 900)), out)
    }

    @Test
    fun `screen off ends the session`() {
        val s = UsageSessionizer()
        assertEquals(listOf(UsageSession("a", 0, 700)), s.feed(listOf(UsageEvent(0, RESUMED, "a"), UsageEvent(700, SCREEN_OFF))))
    }

    @Test
    fun `sessions continue across batches through persisted state`() {
        val first = UsageSessionizer()
        assertEquals(emptyList(), first.feed(listOf(UsageEvent(0, RESUMED, "a"))))
        val second = UsageSessionizer(first.state)
        assertEquals(listOf(UsageSession("a", 0, 10_000)), second.feed(listOf(UsageEvent(0, RESUMED, "a"), UsageEvent(10_000, SCREEN_OFF))))
    }

    @Test
    fun `a pause without resume is closed by flush after the grace period`() {
        val s = UsageSessionizer(graceMillis = 2000)
        s.feed(listOf(UsageEvent(0, RESUMED, "a"), UsageEvent(4000, PAUSED, "a")))
        assertEquals(emptyList(), s.flush(5000))
        assertEquals(listOf(UsageSession("a", 0, 4000)), s.flush(7000))
    }

    @Test
    fun `old events are ignored when re-read`() {
        val s = UsageSessionizer()
        s.feed(listOf(UsageEvent(0, RESUMED, "a"), UsageEvent(500, RESUMED, "b")))
        assertEquals(emptyList(), s.feed(listOf(UsageEvent(100, RESUMED, "c"))))
        assertEquals("b", s.state.pkg)
    }
}
