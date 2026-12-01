package org.lifedroid.core.location

/** Motion expires against a monotonic clock, independently of wall-clock changes. */
class MotionWindow(private val timeoutMillis: Long) {
    private var lastMotionMillis: Long? = null

    fun detected(nowMillis: Long) { lastMotionMillis = nowMillis }

    fun isMoving(nowMillis: Long): Boolean = lastMotionMillis?.let { nowMillis - it < timeoutMillis } ?: false
}
