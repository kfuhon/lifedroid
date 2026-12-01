package org.lifedroid

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import org.lifedroid.collect.Collectors
import org.lifedroid.core.config.LifeDroidConfig
import org.lifedroid.ui.MainActivity

object Notifications {
    const val COLLECTION_ID = 1
    private const val STOPPED_ID = 2
    private const val UPLOAD_ID = 3
    private const val CHANNEL_COLLECTION = "collection"
    private const val CHANNEL_ALERTS = "alerts"

    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannels(
            listOf(
                NotificationChannel(CHANNEL_COLLECTION, "Recording", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Shown while LifeDroid records in the background."
                    setShowBadge(false)
                },
                NotificationChannel(CHANNEL_ALERTS, "Problems", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Recording stopped, uploads need you to sign in again."
                },
            ),
        )
    }

    private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** "location, battery, …" for the enabled streams. */
    fun streamSummary(config: LifeDroidConfig): String =
        Collectors.all().filter { it.isEnabled(config) }.joinToString(", ") { it.stream.title.lowercase() }.ifEmpty { "nothing" }

    fun collection(context: Context, config: LifeDroidConfig) = NotificationCompat.Builder(context, CHANNEL_COLLECTION)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle("Recording")
        .setContentText(streamSummary(config))
        .setContentIntent(openApp(context))
        .setOngoing(true)
        .setSilent(true)
        .setCategory(NotificationCompat.CATEGORY_SERVICE)
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        .build()

    fun collectionStopped(context: Context, detail: String?) = alert(
        context, STOPPED_ID, "Recording stopped",
        detail ?: "Android did not allow LifeDroid to restart in the background. Open the app to resume.",
    )

    fun uploadProblem(context: Context, detail: String) = alert(context, UPLOAD_ID, "Upload needs attention", detail)

    fun clearUploadProblem(context: Context) = NotificationManagerCompat.from(context).cancel(UPLOAD_ID)

    fun clearCollectionStopped(context: Context) = NotificationManagerCompat.from(context).cancel(STOPPED_ID)

    private fun alert(context: Context, id: Int, title: String, text: String) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            android.os.Build.VERSION.SDK_INT >= 33
        ) {
            return
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(id, notification)
    }
}
