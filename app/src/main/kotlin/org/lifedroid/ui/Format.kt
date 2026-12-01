package org.lifedroid.ui

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object Format {
    private val TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
    private val DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT)

    /** "14:05" today, "2026-11-30 14:05" otherwise. */
    fun time(instant: Instant?, zone: ZoneId = ZoneId.systemDefault()): String {
        if (instant == null) return "never"
        val t = instant.atZone(zone)
        return if (t.toLocalDate() == LocalDate.now(zone)) t.format(TIME) else t.format(DATE_TIME)
    }

    fun time(millis: Long?): String = time(millis?.let(Instant::ofEpochMilli))

    fun bytes(n: Long): String = when {
        n >= 1_000_000_000 -> "%.1f GB".format(Locale.ROOT, n / 1e9)
        n >= 1_000_000 -> "%.1f MB".format(Locale.ROOT, n / 1e6)
        n >= 1_000 -> "%.1f kB".format(Locale.ROOT, n / 1e3)
        else -> "$n B"
    }

    fun interval(seconds: Int): String = when {
        seconds % 86_400 == 0 -> "${seconds / 86_400} d"
        seconds % 3600 == 0 -> "${seconds / 3600} h"
        seconds % 60 == 0 -> "${seconds / 60} min"
        else -> "$seconds s"
    }
}
