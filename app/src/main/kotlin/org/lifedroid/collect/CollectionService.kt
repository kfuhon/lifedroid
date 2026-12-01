package org.lifedroid.collect

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.lifedroid.Notifications
import org.lifedroid.graph
import org.lifedroid.permissions.Requirement

/**
 * Foreground service that keeps the process alive while collecting. It owns no logic itself; it
 * hosts the [CollectionEngine].
 */
class CollectionService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var timeZoneReceiver: BroadcastReceiver? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (!enterForeground()) {
            stopSelf()
            return
        }
        val graph = graph
        graph.engine.start(scope)
        // Re-enter the foreground with the right type when location collection is switched on or off,
        // and keep the notification text current.
        scope.launch {
            graph.config.map { it.collectors.location.enabled to Notifications.streamSummary(it) }.distinctUntilChanged().collect {
                withContext(Dispatchers.Main) { enterForeground() }
            }
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                scope.launch { graph.engine.meta("time_zone_changed", detail = intent.getStringExtra("time-zone")) }
            }
        }
        ContextCompat.registerReceiver(this, receiver, IntentFilter(Intent.ACTION_TIMEZONE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
        timeZoneReceiver = receiver
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Each start must be answered with startForeground. Repeated starts (e.g. when the app
        // returns to the foreground) also update the service type: location access while in the
        // background requires the location type, which is only possible once permission is granted.
        if (graph.engine.status.value.running) enterForeground()
        return START_STICKY
    }

    override fun onDestroy() {
        timeZoneReceiver?.let { unregisterReceiver(it) }
        // Finish writing the stop event before the process may be killed.
        runBlocking { withContext(NonCancellable) { withTimeoutOrNull(2_000) { graph.engine.stop() } } }
        scope.cancel()
        super.onDestroy()
    }

    private fun enterForeground(): Boolean {
        val config = graph.config.value
        val location = config.collectors.location.enabled && Requirement.LOCATION.isSatisfied(this)
        val type = when {
            Build.VERSION.SDK_INT < 29 -> 0
            location -> ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            Build.VERSION.SDK_INT >= 34 -> ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            else -> 0
        }
        val notification = Notifications.collection(this, config)
        return try {
            try {
                ServiceCompat.startForeground(this, Notifications.COLLECTION_ID, notification, type)
            } catch (e: SecurityException) {
                // A location service started from the background (e.g. after boot) needs "allow all
                // the time". Record everything else rather than nothing; the location collector
                // reports its own problem.
                if (Build.VERSION.SDK_INT < 34 || type != ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION) throw e
                Log.w(TAG, "Location foreground service not allowed, continuing without it", e)
                ServiceCompat.startForeground(this, Notifications.COLLECTION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            }
            // Recording runs again, so an earlier "Recording stopped" alert is out of date.
            Notifications.clearCollectionStopped(this)
            true
        } catch (e: Exception) {
            // Typically ForegroundServiceStartNotAllowedException when started from the background,
            // or a SecurityException when a permission for the type was revoked.
            Log.e(TAG, "Could not enter the foreground", e)
            Notifications.collectionStopped(this, e.message ?: e.toString())
            false
        }
    }

    companion object {
        private const val TAG = "CollectionService"

        /**
         * Starts collection. Returns false if Android did not allow it right now. Does nothing
         * until the user has agreed to the recording disclosure.
         */
        fun start(context: Context): Boolean {
            if (!context.graph.consented.value) {
                Log.i(TAG, "Not starting: the user has not agreed to recording yet")
                return true
            }
            return try {
                ContextCompat.startForegroundService(context, Intent(context, CollectionService::class.java))
                true
            } catch (e: IllegalStateException) {
                if (Build.VERSION.SDK_INT >= 31 && e is ForegroundServiceStartNotAllowedException) {
                    Log.w(TAG, "Not allowed to start the service now", e)
                    false
                } else {
                    throw e
                }
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, CollectionService::class.java))
        }
    }
}
