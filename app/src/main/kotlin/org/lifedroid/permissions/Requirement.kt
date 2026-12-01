package org.lifedroid.permissions

import android.Manifest
import android.app.AlarmManager
import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.location.LocationManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.net.toUri
import org.lifedroid.collect.NotificationCollectorService

/** Something the system must allow before a collector (or the app) can work. */
enum class Requirement(val title: String, val explanation: String) {
    NOTIFICATIONS(
        "Notifications",
        "Android shows a permanent notification while LifeDroid records in the background. Without this permission it is hidden, and you will not be told about problems.",
    ),
    LOCATION(
        "Location",
        "Needed to record your location, and by Android to read the Wi-Fi network name.",
    ),
    BACKGROUND_LOCATION(
        "Location all the time",
        "Needed to keep recording location after a reboot or when LifeDroid was started in the background. Choose \"Allow all the time\".",
    ),
    LOCATION_ENABLED(
        "Location turned on",
        "Location services must be turned on in the system settings.",
    ),
    USAGE_ACCESS(
        "Usage access",
        "Needed to know which app is in the foreground. Grant it to LifeDroid in the special access settings.",
    ),
    ACTIVITY_RECOGNITION(
        "Physical activity",
        "Needed to read the step counter.",
    ),
    STEP_SENSOR(
        "Step counter sensor",
        "Steps need a hardware step counter, which some devices do not have.",
    ),
    NOTIFICATION_ACCESS(
        "Notification access",
        "Needed to record notifications. Grant it to LifeDroid in the notification access settings.",
    ),
    BATTERY_OPTIMIZATION(
        "Unrestricted battery use",
        "Recommended. Battery optimisation can stop or delay background recording and uploads. In App info, open the battery setting and choose Unrestricted.",
    ),
    EXACT_ALARMS(
        "Alarms & reminders",
        "Needed for exact wake-ups, which you enabled in the collection settings.",
    ),
    ;

    /**
     * What is collected with this access, how it is used and where it goes, shown before the
     * system dialog or settings screen. Null for requirements that do not give access to personal data.
     */
    val disclosure: String? get() = when (this) {
        LOCATION -> "LifeDroid collects your location to record where you go in your location log, " +
            "also when the app is closed or not in use. It is used for nothing else."
        BACKGROUND_LOCATION -> "LifeDroid collects your location to record where you go in your location log, " +
            "even when the app is closed or not in use. To allow this, choose \"Allow all the time\" on the next screen."
        USAGE_ACCESS -> "LifeDroid collects which apps you use, when and for how long, to record your app usage log, " +
            "also when the app is closed or not in use."
        NOTIFICATION_ACCESS -> "LifeDroid collects the notifications posted on this phone to record your notification log: " +
            "which app posted them and when, and their title and text only if you turned that on. " +
            "This continues when the app is closed or not in use."
        ACTIVITY_RECOGNITION -> "LifeDroid reads the step counter and the motion sensor to record your steps " +
            "and to notice when you start moving, also when the app is closed or not in use."
        else -> null
    }

    /** Steps for the destination opened by settingsIntent, including runtime-denial fallbacks. */
    val settingsInstructions: String get() = when (this) {
        NOTIFICATIONS -> "1. Turn on Allow notifications for LifeDroid.\n2. Return to LifeDroid."
        LOCATION -> "1. In App info, open Permissions → Location.\n2. Choose Allow only while using the app (or Allow all the time, if available).\n3. Return to LifeDroid."
        BACKGROUND_LOCATION -> "1. In App info, open Permissions → Location.\n2. Choose Allow all the time.\n3. Return to LifeDroid.\n\nIf that option is missing, first grant Location while using the app from LifeDroid's Permissions screen, then try again."
        LOCATION_ENABLED -> "1. Turn on Use location (or Location).\n2. Return to LifeDroid."
        USAGE_ACCESS -> "1. Select LifeDroid if a list of apps appears.\n2. Turn on Permit usage access (or Allow usage access).\n3. Return to LifeDroid."
        ACTIVITY_RECOGNITION -> "1. In App info, open Permissions → Physical activity.\n2. Choose Allow.\n3. Return to LifeDroid."
        NOTIFICATION_ACCESS -> "1. Select LifeDroid if a list of apps appears.\n2. Turn on Allow notification access and approve Android's confirmation if you agree.\n3. Return to LifeDroid."
        BATTERY_OPTIMIZATION -> "1. In App info, open App battery usage (or Battery).\n2. Open Allow background usage by tapping its label, not just the switch. On some phones, Unrestricted is shown directly.\n3. Choose Unrestricted and allow background usage.\n4. Return to LifeDroid."
        EXACT_ALARMS -> "1. Select LifeDroid if a list of apps appears.\n2. Turn on Allow setting alarms and reminders.\n3. Return to LifeDroid."
        STEP_SENSOR -> "This phone needs a hardware step counter; it cannot be enabled in Settings."
    }

    /** Runtime permissions to request with the permission dialog, if this requirement is one. */
    fun runtimePermissions(): List<String> = when (this) {
        NOTIFICATIONS -> if (Build.VERSION.SDK_INT >= 33) listOf(Manifest.permission.POST_NOTIFICATIONS) else emptyList()
        LOCATION -> listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        BACKGROUND_LOCATION -> if (Build.VERSION.SDK_INT >= 29) listOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION) else emptyList()
        ACTIVITY_RECOGNITION -> if (Build.VERSION.SDK_INT >= 29) listOf(Manifest.permission.ACTIVITY_RECOGNITION) else emptyList()
        else -> emptyList()
    }

    /** Whether the user can do anything about it. */
    val actionable: Boolean get() = this != STEP_SENSOR

    fun isSatisfied(context: Context): Boolean = when (this) {
        NOTIFICATIONS -> NotificationManagerCompat.from(context).areNotificationsEnabled()
        LOCATION -> granted(context, Manifest.permission.ACCESS_FINE_LOCATION) || granted(context, Manifest.permission.ACCESS_COARSE_LOCATION)
        BACKGROUND_LOCATION -> Build.VERSION.SDK_INT < 29 || granted(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        LOCATION_ENABLED -> LocationManagerCompat.isLocationEnabled(context.getSystemService(LocationManager::class.java))
        USAGE_ACCESS -> hasUsageAccess(context)
        ACTIVITY_RECOGNITION -> Build.VERSION.SDK_INT < 29 || granted(context, Manifest.permission.ACTIVITY_RECOGNITION)
        STEP_SENSOR -> context.getSystemService(SensorManager::class.java).getDefaultSensor(Sensor.TYPE_STEP_COUNTER) != null
        NOTIFICATION_ACCESS -> NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
        BATTERY_OPTIMIZATION -> context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
        EXACT_ALARMS -> Build.VERSION.SDK_INT < 31 || context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
    }

    /** A settings screen that lets the user satisfy this requirement, for those that are not runtime permissions. */
    fun settingsIntent(context: Context): Intent? {
        val pkg = "package:${context.packageName}".toUri()
        return when (this) {
            NOTIFICATIONS -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            LOCATION, BACKGROUND_LOCATION, ACTIVITY_RECOGNITION -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)
            LOCATION_ENABLED -> Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            USAGE_ACCESS -> Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply { if (Build.VERSION.SDK_INT >= 29) data = pkg }
            NOTIFICATION_ACCESS -> if (Build.VERSION.SDK_INT >= 30) {
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(context, NotificationCollectorService::class.java).flattenToString())
            } else {
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            }
            // App info rather than the direct request: Google Play restricts
            // REQUEST_IGNORE_BATTERY_OPTIMIZATIONS to a few kinds of apps.
            BATTERY_OPTIMIZATION -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)
            EXACT_ALARMS -> if (Build.VERSION.SDK_INT >= 31) Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkg) else null
            STEP_SENSOR -> null
        }
    }

    private companion object {
        fun granted(context: Context, permission: String) =
            ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

        @Suppress("DEPRECATION") // Both variants are deprecated on recent SDKs but remain the documented check.
        fun hasUsageAccess(context: Context): Boolean {
            val appOps = context.getSystemService(AppOpsManager::class.java)
            val mode = if (Build.VERSION.SDK_INT >= 29) {
                appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
            } else {
                appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
            }
            return mode == AppOpsManager.MODE_ALLOWED
        }
    }
}
