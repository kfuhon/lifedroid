package org.lifedroid.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import org.lifedroid.collect.Collectors
import org.lifedroid.core.config.LifeDroidConfig
import org.lifedroid.permissions.Requirement

/** Where recorded data goes. Part of every disclosure. */
private const val DESTINATION =
    "The data is stored on this phone. If you connect Dropbox, it is uploaded to your own Dropbox, " +
        "where AI agents you give access can read it. LifeDroid sends it nowhere else."

private fun what(streamId: String, config: LifeDroidConfig): String? = when (streamId) {
    "location" -> "your location"
    "app_usage" -> "which apps you use and for how long"
    "screen" -> "when the screen turns on and off and when you unlock"
    "battery" -> "battery level and charging"
    "network" -> if (config.collectors.network.includeWifiName) "the network connection and Wi-Fi network names" else "the network connection"
    "steps" -> "your step count"
    "device" -> "ringer, do-not-disturb and other device modes"
    "system" -> "free storage and memory"
    "notifications" -> "notifications you receive (which app and when" +
        (if (config.collectors.notifications.includeTitle || config.collectors.notifications.includeText) ", with title or text)" else ")")
    else -> null
}

/** Shown before recording starts for the first time. Recording needs an explicit agreement. */
@Composable
fun ConsentDialog(config: LifeDroidConfig, onAgree: () -> Unit, onDismiss: () -> Unit) {
    val items = Collectors.all().filter { it.isEnabled(config) }.mapNotNull { what(it.stream.id, config) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Before recording starts") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "LifeDroid records data about this phone and how you use it, continuously in the background, " +
                        "also when the app is closed or not in use. With the current settings, it records:",
                )
                Text(items.joinToString("\n") { "• $it" })
                Text("\n$DESTINATION")
                Text("\nUse LifeDroid only on your own phone. You can stop recording at any time and delete the data in \"Data on this device\".")
            }
        },
        confirmButton = { TextButton(onClick = { onDismiss(); onAgree() }) { Text("Agree and start") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Not now") } },
    )
}

/** Shown before a permission or special access that gives LifeDroid personal data is requested. */
@Composable
fun PermissionDisclosureDialog(
    requirement: Requirement,
    onContinue: () -> Unit,
    onDismiss: () -> Unit,
    instructions: String? = null,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(requirement.title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (instructions != null) {
                    Text(instructions)
                    Text("\nMenu names may differ on your phone.")
                }
                requirement.disclosure?.let {
                    Text((if (instructions != null) "\n" else "") + it + "\n\n" + DESTINATION)
                }
            }
        },
        confirmButton = { TextButton(onClick = { onDismiss(); onContinue() }) { Text(if (instructions != null) "Open settings" else "Continue") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Not now") } },
    )
}
