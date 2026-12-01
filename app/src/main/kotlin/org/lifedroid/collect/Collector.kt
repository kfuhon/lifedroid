package org.lifedroid.collect

import android.content.Context
import java.time.Instant
import java.time.ZoneId
import org.lifedroid.core.config.LifeDroidConfig
import org.lifedroid.core.log.Stream
import org.lifedroid.data.StateStore
import org.lifedroid.permissions.Requirement

/** What a collector can use while it runs. */
interface CollectorScope {
    val context: Context
    val config: LifeDroidConfig
    val zone: ZoneId
    val state: StateStore

    /** Writes one record of the collector's stream. */
    suspend fun emit(data: Map<String, Any?>, time: Instant = Instant.now())

    /** Asks for [Collector.poll] to run soon, for example because a listener saw a change. */
    fun requestPoll()

    /** Records an app event (to the `lifedroid` stream) attributed to this collector. */
    suspend fun meta(event: String, detail: String? = null)
}

/**
 * Records one stream.
 *
 * Collectors may poll ([intervalSeconds] non-null; [poll] is called at that interval), listen
 * ([start]/[stop] register and unregister callbacks), or both. A collector instance lives for one
 * configuration: when the configuration changes, all collectors are stopped and started again.
 * Anything that must survive that (checkpoints, previous values) is kept in [CollectorScope.state].
 */
abstract class Collector(val stream: Stream) {

    abstract fun isEnabled(config: LifeDroidConfig): Boolean

    /** Requirements without which the collector cannot work. */
    open fun requirements(config: LifeDroidConfig): List<Requirement> = emptyList()

    /** Requirements that limit some fields but do not stop the collector. */
    open fun optionalRequirements(config: LifeDroidConfig): List<Requirement> = emptyList()

    open fun intervalSeconds(config: LifeDroidConfig): Int? = null

    open fun start(scope: CollectorScope) {}

    open fun stop() {}

    open suspend fun poll(scope: CollectorScope) {}
}

object Collectors {
    /** Every collector, in display order. */
    fun all(): List<Collector> = listOf(
        LocationCollector(),
        BatteryCollector(),
        AppUsageCollector(),
        ScreenCollector(),
        NetworkCollector(),
        StepsCollector(),
        DeviceStateCollector(),
        SystemCollector(),
        NotificationCollector(),
    )

    /** Config section of each stream, for the settings UI. */
    val sections: Map<String, String> = mapOf(
        "location" to "collectors.location",
        "battery" to "collectors.battery",
        "app_usage" to "collectors.appUsage",
        "screen" to "collectors.screen",
        "network" to "collectors.network",
        "steps" to "collectors.steps",
        "device" to "collectors.device",
        "system" to "collectors.system",
        "notifications" to "collectors.notifications",
    )
}
