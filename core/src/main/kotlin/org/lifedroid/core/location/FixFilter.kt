package org.lifedroid.core.location

import org.lifedroid.core.summary.DailySummary

/**
 * Decides whether a location fix is recorded.
 *
 * Fixes within [minDistanceMeters] of the last recorded fix are dropped to suppress jitter, except
 * when the last recorded fix is older than [heartbeatMillis]: a device that stays put still gets
 * a record about once per heartbeat, so "stayed here" can be told apart from "no data".
 */
class FixFilter(private val minDistanceMeters: Int, private val heartbeatMillis: Long) {

    data class Fix(val lat: Double, val lon: Double, val timeMillis: Long)

    fun shouldRecord(last: Fix?, fix: Fix): Boolean {
        if (last == null) return true
        if (fix.timeMillis <= last.timeMillis) return false // duplicate or stale
        if (minDistanceMeters <= 0) return true
        if (fix.timeMillis - last.timeMillis >= heartbeatMillis * 9 / 10) return true // tolerate delivery jitter
        return DailySummary.haversine(last.lat, last.lon, fix.lat, fix.lon) >= minDistanceMeters
    }
}
