package org.lifedroid.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import org.lifedroid.collect.Collectors
import org.lifedroid.core.config.UploadProvider
import org.lifedroid.core.log.LogLayout
import org.lifedroid.graph
import org.lifedroid.permissions.Requirement

@Composable
fun HomeScreen(nav: Navigator) {
    val context = LocalContext.current
    val graph = context.graph
    val scope = rememberCoroutineScope()
    val config by graph.config.collectAsStateWithLifecycle()
    val status by graph.engine.status.collectAsStateWithLifecycle()
    var startRefused by remember { mutableStateOf(false) }
    val missingPermissions = permissionProblems(config)
    val missingGlobal = missingPermissions.size
    // Device settings can already be enabled before any app access has been granted.
    val accessRequirements = relevantRequirements(config).map { it.first }.filter {
        it.actionable && it != Requirement.LOCATION_ENABLED && it != Requirement.BATTERY_OPTIMIZATION
    }
    val noneGranted = accessRequirements.isNotEmpty() && accessRequirements.all { it in missingPermissions }

    val consented by graph.consented.collectAsStateWithLifecycle()
    var askConsent by remember { mutableStateOf(false) }
    // Recording only starts after the user has agreed to what it records.
    fun setRecording(on: Boolean) {
        if (on && !consented) askConsent = true else scope.launch { startRefused = !graph.setCollectionEnabled(on) }
    }

    Screen("LifeDroid", onBack = null) {
        val enabled = config.collection.enabled && consented
        val state = when {
            enabled && status.running -> "Since ${Format.time(status.since)}"
            enabled -> "Starting…"
            else -> "Stopped"
        }
        MenuItem(
            Icons.Rounded.FiberManualRecord, if (enabled) Hue.red else Hue.gray, "Recording", state,
            onClick = { setRecording(!enabled) },
        ) {
            Switch(checked = enabled, onCheckedChange = ::setRecording)
        }
        if (startRefused) ErrorText("Android did not allow recording to start. Try again with the app open.")
        graph.configRepository.loadError?.let { ErrorText("The saved configuration was invalid and has been reset: $it") }

        DropboxPanel(onOpen = { nav.go("upload") })
        if (missingGlobal > 0) {
            PermissionsPanel(
                missingCount = missingGlobal,
                noneGranted = noneGranted,
                highlight = noneGranted && enabled && status.running,
                onOpen = { nav.go("permissions") },
            )
        }

        SectionHeader("Streams")
        for (collector in Collectors.all()) {
            val id = collector.stream.id
            val s = status.streams[id]
            val on = collector.isEnabled(config)
            val problem = on && status.running && (s?.missing?.isNotEmpty() == true || s?.lastError != null)
            val subtitle = when {
                !on -> null
                s == null || !status.running -> "Not running"
                s.missing.isNotEmpty() -> "Needs " + s.missing.joinToString { it.title }
                s.lastError != null -> "Error: ${s.lastError}"
                else -> "Last record ${Format.time(s.lastRecord)}"
            }
            val (badge, kind) = when {
                !on -> "Off" to BadgeKind.OFF
                problem -> "!" to BadgeKind.PROBLEM
                s != null && status.running -> s.records.toString() to BadgeKind.COUNT
                else -> null to BadgeKind.COUNT
            }
            MenuItem(
                StreamLook.icon(id), if (on) StreamLook.color(id) else Hue.gray, collector.stream.title, subtitle,
                badge = badge, badgeKind = kind, subtitleIsError = problem, onClick = { nav.go("collector/$id") },
            )
        }

        SectionHeader("More")
        MenuItem(
            Icons.Rounded.Tune, Hue.pink, "Permissions", "What LifeDroid is allowed to do",
            badge = if (missingGlobal > 0) missingGlobal.toString() else "OK",
            badgeKind = if (missingGlobal > 0) BadgeKind.PROBLEM else BadgeKind.OK,
            onClick = { nav.go("permissions") },
        )
        MenuItem(Icons.Rounded.Settings, Hue.gray, "Configuration", "Profiles, import, export", onClick = { nav.go("config") })
        MenuItem(Icons.Rounded.AutoAwesome, Hue.violet, "Prompts for AI agents", "Instructions to give your assistant", onClick = { nav.go("prompts") })
        MenuItem(Icons.Rounded.Folder, Hue.amber, "Data on this device", "Browse, export or delete local logs", onClick = { nav.go("data") })
        MenuItem(Icons.Rounded.Info, Hue.blue, "About", onClick = { nav.go("about") })
    }
    if (askConsent) {
        ConsentDialog(
            config,
            onAgree = {
                graph.giveConsent()
                scope.launch { startRefused = !graph.setCollectionEnabled(true) }
            },
            onDismiss = { askConsent = false },
        )
    }
}

/** Highlight missing initial access only while recording is actually running. */
@Composable
private fun PermissionsPanel(missingCount: Int, noneGranted: Boolean, highlight: Boolean, onOpen: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Card(
        onClick = onOpen,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (highlight) colors.errorContainer else colors.surfaceContainer,
            contentColor = if (highlight) colors.onErrorContainer else colors.onSurface,
        ),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(32.dp))
                Text("Permissions", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            }
            Text(
                when {
                    noneGranted -> "No permissions granted yet. Tap to set up access."
                    missingCount == 1 -> "1 permission or setting needs attention. Tap to review."
                    else -> "$missingCount permissions or settings need attention. Tap to review."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (highlight) colors.onErrorContainer else colors.onSurfaceVariant,
            )
            OutlinedButton(
                onClick = onOpen,
                border = BorderStroke(1.5.dp, if (highlight) colors.onErrorContainer else colors.onSurface),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = if (highlight) colors.onErrorContainer else colors.onSurface,
                ),
            ) { Text("Review permissions") }
        }
    }
}

/** The upload destination, large and in Dropbox blue: whether logs leave the phone is what matters most. */
@Composable
private fun DropboxPanel(onOpen: () -> Unit) {
    val context = LocalContext.current
    val graph = context.graph
    val scope = rememberCoroutineScope()
    val config by graph.config.collectAsStateWithLifecycle()
    val upload by graph.uploads.status.collectAsStateWithLifecycle()
    val account = graph.uploads.dropbox
    // The connection lives in the secret store; re-read it whenever it changes.
    val accountVersion by account.changes.collectAsStateWithLifecycle()
    val active = config.upload.provider == UploadProvider.DROPBOX
    val connected = active && remember(accountVersion) { account.isConnected }
    var error by remember { mutableStateOf<String?>(null) }
    val onBlue = Color.White

    Column(
        Modifier
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .fillMaxWidth()
            .background(Hue.dropbox, RoundedCornerShape(20.dp))
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Rounded.CloudUpload, contentDescription = null, tint = onBlue, modifier = Modifier.size(32.dp))
            Text("Dropbox", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, color = onBlue, modifier = Modifier.weight(1f))
            if (connected) {
                if (upload.lastError != null) PanelBadge("Failing", BadgeKind.PROBLEM) else PanelBadge("Connected", BadgeKind.OK)
            }
        }

        if (connected) {
            Column {
                Text("Last upload", style = MaterialTheme.typography.labelLarge, color = onBlue.copy(alpha = 0.8f))
                Text(Format.time(upload.lastSuccessMillis), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold, color = onBlue)
                Text(
                    "${upload.pendingFiles} files waiting · " + LogLayout.remoteDeviceDir(config.upload.rootFolder, graph.deviceName(config)),
                    style = MaterialTheme.typography.bodyMedium, color = onBlue.copy(alpha = 0.8f),
                )
            }
            upload.lastError?.let {
                Text("Last attempt failed: $it", style = MaterialTheme.typography.bodyMedium, color = onBlue)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { graph.uploads.uploadNow() },
                    colors = ButtonDefaults.buttonColors(containerColor = onBlue, contentColor = Hue.dropbox),
                ) { Text("Upload now") }
                PanelOutlinedButton("Settings", onOpen)
            }
        } else {
            Text(
                "Logs are only on this phone. Connect your Dropbox to have them uploaded to a LifeDroid folder that your AI assistant can read.",
                style = MaterialTheme.typography.bodyLarge, color = onBlue,
            )
            val appKey = account.appKey(config)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = appKey.isNotBlank(),
                    onClick = {
                        scope.launch {
                            if (!active) graph.applySetting("upload.provider", JsonPrimitive("dropbox"))?.let { error = it; return@launch }
                            error = startDropboxSignIn(context, graph.config.value)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = onBlue, contentColor = Hue.dropbox),
                ) { Text("Connect Dropbox") }
                PanelOutlinedButton("Settings", onOpen)
            }
            if (appKey.isBlank()) {
                Text("Dropbox sign-in is unavailable in this build.", style = MaterialTheme.typography.bodyMedium, color = onBlue)
            }
        }
    }
    error?.let { MessageDialog("Problem", it) { error = null } }
}

@Composable
private fun PanelBadge(text: String, kind: BadgeKind) {
    val (background, foreground) = when (kind) {
        BadgeKind.PROBLEM -> MaterialTheme.colorScheme.error to MaterialTheme.colorScheme.onError
        else -> Color.White.copy(alpha = 0.22f) to Color.White
    }
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = foreground,
        modifier = Modifier.background(background, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
private fun PanelOutlinedButton(text: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.6f)),
    ) { Text(text) }
}
