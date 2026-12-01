package org.lifedroid.core.schedule

/**
 * Decides which periodic tasks are due, on a monotonic clock.
 *
 * Ticks may arrive early, late or more than once (from a timer while the device is awake and from
 * alarms while it is idle); this class makes running due tasks idempotent. A task is due slightly
 * before its exact time (by [tolerance]) so that ticks scheduled for the same moment are not
 * pushed to the next period by a few milliseconds of jitter.
 */
class DueTracker {
    private val intervals = mutableMapOf<String, Long>()
    private val lastRun = mutableMapOf<String, Long>()

    /** Sets the tasks and their intervals. Tasks no longer present are forgotten. */
    fun configure(tasks: Map<String, Long>) {
        require(tasks.values.all { it > 0 }) { "Intervals must be positive" }
        intervals.clear()
        intervals.putAll(tasks)
        lastRun.keys.retainAll(tasks.keys)
    }

    private fun tolerance(interval: Long) = minOf(interval / 10, 30_000L)

    fun due(nowMillis: Long): List<String> = intervals.filter { (id, interval) ->
        val last = lastRun[id] ?: return@filter true
        nowMillis - last >= interval - tolerance(interval)
    }.keys.sorted()

    fun markRun(id: String, nowMillis: Long) {
        lastRun[id] = nowMillis
    }

    /** The earliest time at which some task becomes due, or null if there are no tasks. */
    fun nextDueAt(nowMillis: Long): Long? = intervals.minOfOrNull { (id, interval) ->
        val last = lastRun[id] ?: return@minOfOrNull nowMillis
        maxOf(nowMillis, last + interval - tolerance(interval))
    }
}
