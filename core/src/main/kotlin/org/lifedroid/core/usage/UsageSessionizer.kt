package org.lifedroid.core.usage

import kotlinx.serialization.Serializable

/** A platform usage event, reduced to what sessionization needs. */
data class UsageEvent(
    val timeMillis: Long,
    val type: Type,
    /** Package name. Empty for device-wide events. */
    val pkg: String = "",
) {
    enum class Type {
        /** An activity of [pkg] came to the foreground. */
        RESUMED,
        /** An activity of [pkg] left the foreground (paused or stopped). */
        PAUSED,
        /** The screen turned off, the device locked or shut down: nothing is in the foreground any more. */
        SCREEN_OFF,
    }
}

data class UsageSession(val pkg: String, val startMillis: Long, val endMillis: Long) {
    val durationMillis: Long get() = endMillis - startMillis
}

/**
 * Turns the stream of activity transitions reported by Android into continuous per-app
 * foreground sessions.
 *
 * Moving between two activities of the same app produces PAUSED followed by RESUMED for the
 * same package; that must not split the session. A PAUSED that is not followed by a RESUMED
 * of the same package within [graceMillis] ends the session at the time of the pause.
 *
 * The sessionizer is incremental: events can be fed in batches, and [state] can be persisted
 * between batches so that a session that is still open at the end of one batch continues.
 */
class UsageSessionizer(
    state: State = State(),
    private val graceMillis: Long = 2_000,
) {
    @Serializable
    data class State(
        val pkg: String? = null,
        val startMillis: Long = 0,
        val pausedAtMillis: Long? = null,
        /** Time of the last processed event. Events at or before this are ignored when re-read. */
        val lastEventMillis: Long = 0,
    )

    var state: State = state
        private set

    /** Processes events (which must be in chronological order) and returns completed sessions. */
    fun feed(events: List<UsageEvent>): List<UsageSession> {
        val out = mutableListOf<UsageSession>()
        for (event in events) {
            if (event.timeMillis < state.lastEventMillis) continue
            expirePause(event.timeMillis, out)
            when (event.type) {
                UsageEvent.Type.RESUMED -> {
                    if (state.pkg == event.pkg) {
                        state = state.copy(pausedAtMillis = null)
                    } else {
                        close(state.pausedAtMillis ?: event.timeMillis, out)
                        state = state.copy(pkg = event.pkg, startMillis = event.timeMillis, pausedAtMillis = null)
                    }
                }
                UsageEvent.Type.PAUSED -> {
                    if (state.pkg == event.pkg && state.pausedAtMillis == null) {
                        state = state.copy(pausedAtMillis = event.timeMillis)
                    }
                }
                UsageEvent.Type.SCREEN_OFF -> close(state.pausedAtMillis ?: event.timeMillis, out)
            }
            state = state.copy(lastEventMillis = event.timeMillis)
        }
        return out
    }

    /**
     * Closes a session whose app was paused more than [graceMillis] before [nowMillis] and not
     * resumed since. Call after feeding the events up to [nowMillis].
     */
    fun flush(nowMillis: Long): List<UsageSession> {
        val out = mutableListOf<UsageSession>()
        expirePause(nowMillis, out)
        return out
    }

    private fun expirePause(nowMillis: Long, out: MutableList<UsageSession>) {
        val paused = state.pausedAtMillis ?: return
        if (nowMillis - paused > graceMillis) close(paused, out)
    }

    private fun close(endMillis: Long, out: MutableList<UsageSession>) {
        val pkg = state.pkg
        if (pkg != null && endMillis > state.startMillis) out += UsageSession(pkg, state.startMillis, endMillis)
        state = state.copy(pkg = null, startMillis = 0, pausedAtMillis = null)
    }
}
