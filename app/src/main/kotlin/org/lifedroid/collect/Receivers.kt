package org.lifedroid.collect

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.lifedroid.Notifications
import org.lifedroid.graph

/** Fired by the alarm that [CollectionEngine] schedules for the next due sample. */
class TickReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val graph = context.graph
        if (!graph.config.value.collection.enabled) return
        if (!graph.engine.status.value.running) {
            // The process was killed and the service not yet restarted by the system.
            if (!CollectionService.start(context)) Notifications.collectionStopped(context, null)
            return
        }
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                withTimeoutOrNull(9_000) { graph.engine.tick() }
            } finally {
                pending.finish()
            }
        }
    }
}

/** Restarts collection after a reboot or an app update. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val graph = context.graph
        if (!graph.config.value.collection.enabled) return
        if (!graph.consented.value) {
            // Installs from before the recording disclosure existed: ask once in the app.
            Notifications.collectionStopped(context, "Open LifeDroid and confirm what it records to resume recording.")
            return
        }
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                if (intent.action == Intent.ACTION_BOOT_COMPLETED) graph.engine.meta("boot")
                if (!CollectionService.start(context)) Notifications.collectionStopped(context, null)
            } finally {
                pending.finish()
            }
        }
    }
}
