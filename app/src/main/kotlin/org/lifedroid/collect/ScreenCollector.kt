package org.lifedroid.collect

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.lifedroid.core.config.LifeDroidConfig
import org.lifedroid.core.log.Streams

/** Records screen on/off and unlock broadcasts as they happen. */
class ScreenCollector : Collector(Streams.SCREEN) {

    private var receiver: BroadcastReceiver? = null
    private var context: Context? = null
    private var coroutines: CoroutineScope? = null

    override fun isEnabled(config: LifeDroidConfig) = config.collectors.screen.enabled

    override fun start(scope: CollectorScope) {
        val includeUnlocks = scope.config.collectors.screen.includeUnlocks
        val c = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val r = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val event = when (intent.action) {
                    Intent.ACTION_SCREEN_ON -> "screen_on"
                    Intent.ACTION_SCREEN_OFF -> "screen_off"
                    Intent.ACTION_USER_PRESENT -> if (includeUnlocks) "unlock" else null
                    else -> null
                } ?: return
                val time = Instant.now()
                c.launch { scope.emit(mapOf("event" to event), time) }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(scope.context, r, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        receiver = r
        context = scope.context
        coroutines = c
    }

    override fun stop() {
        receiver?.let { context?.unregisterReceiver(it) }
        coroutines?.cancel()
        receiver = null
        context = null
        coroutines = null
    }
}
