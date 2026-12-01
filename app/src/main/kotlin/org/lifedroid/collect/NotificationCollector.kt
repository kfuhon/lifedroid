package org.lifedroid.collect

import android.app.Notification
import android.content.pm.PackageManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.lifedroid.core.config.LifeDroidConfig
import org.lifedroid.core.log.Streams
import org.lifedroid.permissions.Requirement

/**
 * Receives notifications from [NotificationCollectorService] while collection is running.
 *
 * The listener service is bound by the system whenever notification access is granted; it only
 * forwards to this collector, so nothing is recorded while the collector is stopped or disabled.
 */
class NotificationCollector : Collector(Streams.NOTIFICATIONS) {

    private var scope: CollectorScope? = null
    private var coroutines: CoroutineScope? = null

    /** Last recorded content per notification key, to skip repeated updates of the same notification. */
    private val lastContent = object : LinkedHashMap<String, Int>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Int>?) = size > 500
    }

    override fun isEnabled(config: LifeDroidConfig) = config.collectors.notifications.enabled

    override fun requirements(config: LifeDroidConfig) = listOf(Requirement.NOTIFICATION_ACCESS)

    override fun start(scope: CollectorScope) {
        this.scope = scope
        coroutines = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        active = this
    }

    override fun stop() {
        if (active === this) active = null
        coroutines?.cancel()
        coroutines = null
        scope = null
    }

    private fun onEvent(sbn: StatusBarNotification, posted: Boolean) {
        val scope = scope ?: return
        val cfg = scope.config.collectors.notifications
        val n = sbn.notification ?: return
        if (sbn.packageName == scope.context.packageName || sbn.packageName in cfg.excludedPackages) return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        if (cfg.skipOngoing && sbn.isOngoing) return
        if (!posted && !cfg.includeRemovals) return

        val title = if (cfg.includeTitle) n.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString() else null
        val text = if (cfg.includeText) {
            (n.extras?.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: n.extras?.getCharSequence(Notification.EXTRA_TEXT))?.toString()
        } else {
            null
        }
        if (posted) {
            val content = listOf(title, text, n.category).hashCode()
            synchronized(lastContent) {
                if (lastContent[sbn.key] == content) return
                lastContent[sbn.key] = content
            }
        } else {
            synchronized(lastContent) { lastContent.remove(sbn.key) }
        }
        val time = if (posted) Instant.ofEpochMilli(sbn.postTime) else Instant.now()
        val data = mapOf(
            "event" to if (posted) "posted" else "removed",
            "pkg" to sbn.packageName,
            "app" to label(scope, sbn.packageName),
            "category" to n.category,
            "title" to title?.take(MAX_LENGTH),
            "text" to text?.take(MAX_LENGTH),
        )
        coroutines?.launch { scope.emit(data, time) }
    }

    private fun label(scope: CollectorScope, pkg: String): String? = try {
        val pm = scope.context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    companion object {
        private const val MAX_LENGTH = 2000

        @Volatile
        private var active: NotificationCollector? = null

        internal fun posted(sbn: StatusBarNotification) = active?.onEvent(sbn, posted = true)

        internal fun removed(sbn: StatusBarNotification) = active?.onEvent(sbn, posted = false)
    }
}

/** Bound by the system when the user grants notification access. */
class NotificationCollectorService : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        NotificationCollector.posted(sbn)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        NotificationCollector.removed(sbn)
    }
}
