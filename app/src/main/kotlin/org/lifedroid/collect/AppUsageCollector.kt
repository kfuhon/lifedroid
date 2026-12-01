package org.lifedroid.collect

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import java.time.Instant
import kotlinx.serialization.Serializable
import org.lifedroid.core.config.AppUsageMode
import org.lifedroid.core.config.LifeDroidConfig
import org.lifedroid.core.log.LogFormat
import org.lifedroid.core.log.Streams
import org.lifedroid.core.usage.UsageEvent
import org.lifedroid.core.usage.UsageSessionizer
import org.lifedroid.permissions.Requirement

/**
 * Reads foreground transitions from [UsageStatsManager]. The system keeps these events for days,
 * so reading them periodically from a checkpoint loses nothing even if a poll is late.
 */
class AppUsageCollector : Collector(Streams.APP_USAGE) {

    @Serializable
    private data class State(
        val checkpointMillis: Long = 0,
        val sessionizer: UsageSessionizer.State = UsageSessionizer.State(),
    )

    private val labels = mutableMapOf<String, String?>()

    override fun isEnabled(config: LifeDroidConfig) = config.collectors.appUsage.enabled

    override fun requirements(config: LifeDroidConfig) = listOf(Requirement.USAGE_ACCESS)

    override fun intervalSeconds(config: LifeDroidConfig) = config.collectors.appUsage.intervalSeconds

    override suspend fun poll(scope: CollectorScope) {
        val cfg = scope.config.collectors.appUsage
        val manager = scope.context.getSystemService(UsageStatsManager::class.java)
        val now = System.currentTimeMillis()
        val saved = scope.state.read(STATE, State.serializer())
        // First run: start from now rather than importing history the user did not ask for.
        val from = saved?.checkpointMillis?.takeIf { it in 1..now } ?: now
        val events = readEvents(manager, from, now)
        val excluded = excludedPackages(scope.context, cfg.excludedPackages, cfg.excludeLaunchers)

        val sessionizerState = when (cfg.mode) {
            AppUsageMode.SESSIONS -> {
                val sessionizer = UsageSessionizer(saved?.sessionizer ?: UsageSessionizer.State())
                val sessions = sessionizer.feed(events) + sessionizer.flush(now)
                for (s in sessions) {
                    if (s.pkg in excluded || s.durationMillis < cfg.minSessionSeconds * 1000L) continue
                    scope.emit(
                        mapOf(
                            "pkg" to s.pkg,
                            "app" to if (cfg.includeAppLabel) label(scope.context, s.pkg) else null,
                            "end" to LogFormat.formatTime(Instant.ofEpochMilli(s.endMillis), scope.zone),
                            "dur" to (s.durationMillis + 500) / 1000,
                        ),
                        Instant.ofEpochMilli(s.startMillis),
                    )
                }
                sessionizer.state
            }
            AppUsageMode.EVENTS -> {
                for (e in events) {
                    if (e.type == UsageEvent.Type.SCREEN_OFF || e.pkg in excluded) continue
                    scope.emit(
                        mapOf(
                            "event" to if (e.type == UsageEvent.Type.RESUMED) "foreground" else "background",
                            "pkg" to e.pkg,
                            "app" to if (cfg.includeAppLabel) label(scope.context, e.pkg) else null,
                        ),
                        Instant.ofEpochMilli(e.timeMillis),
                    )
                }
                UsageSessionizer.State()
            }
        }
        // Events are read up to `now`; the next read starts just after the last one seen.
        val checkpoint = maxOf(from, (events.lastOrNull()?.timeMillis ?: (now - 1)) + 1)
        scope.state.write(STATE, State.serializer(), State(checkpoint, sessionizerState))
    }

    private fun readEvents(manager: UsageStatsManager, from: Long, to: Long): List<UsageEvent> {
        val result = mutableListOf<UsageEvent>()
        val events = manager.queryEvents(from, to) ?: return result
        val event = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val type = when (event.eventType) {
                RESUMED -> UsageEvent.Type.RESUMED
                PAUSED, STOPPED -> UsageEvent.Type.PAUSED
                SCREEN_NON_INTERACTIVE, KEYGUARD_SHOWN, DEVICE_SHUTDOWN -> UsageEvent.Type.SCREEN_OFF
                else -> null
            } ?: continue
            val pkg = if (type == UsageEvent.Type.SCREEN_OFF) "" else event.packageName ?: continue
            result += UsageEvent(event.timeStamp, type, pkg)
        }
        return result.sortedBy { it.timeMillis }
    }

    private fun label(context: Context, pkg: String): String? = labels.getOrPut(pkg) {
        try {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString().takeIf { it != pkg }
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
    }

    private fun excludedPackages(context: Context, configured: List<String>, launchers: Boolean): Set<String> {
        if (!launchers) return configured.toSet()
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        // Settings registers a fallback home activity for first boot; it is not a launcher.
        val homes = context.packageManager.queryIntentActivities(home, PackageManager.MATCH_DEFAULT_ONLY)
            .map { it.activityInfo.packageName }
            .filterNot { it == SETTINGS || it == "android" }
        return configured.toSet() + homes + SYSTEM_UI
    }

    private companion object {
        const val STATE = "collector-app-usage"
        const val SYSTEM_UI = "com.android.systemui"
        const val SETTINGS = "com.android.settings"

        // UsageEvents.Event constants; some were added after minSdk, so the values are spelled out.
        const val RESUMED = 1 // ACTIVITY_RESUMED (MOVE_TO_FOREGROUND before API 29)
        const val PAUSED = 2 // ACTIVITY_PAUSED (MOVE_TO_BACKGROUND before API 29)
        const val SCREEN_NON_INTERACTIVE = 16
        const val KEYGUARD_SHOWN = 17
        const val STOPPED = 23
        const val DEVICE_SHUTDOWN = 26
    }
}
