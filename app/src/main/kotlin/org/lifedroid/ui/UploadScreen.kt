package org.lifedroid.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import org.lifedroid.core.config.LifeDroidConfig
import org.lifedroid.core.config.Presets
import org.lifedroid.core.config.Settings
import org.lifedroid.core.config.UploadProvider
import org.lifedroid.core.log.LogLayout
import org.lifedroid.graph
import org.lifedroid.upload.Uploads

@Composable
fun UploadScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val graph = context.graph
    val config by graph.config.collectAsStateWithLifecycle()
    val status by graph.uploads.status.collectAsStateWithLifecycle()
    val dropboxVersion by graph.uploads.dropbox.changes.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    // Account state lives in the secret store; bump to re-read it after connecting or disconnecting.
    var accounts by remember { mutableIntStateOf(0) }

    Screen("Upload", onBack) {
        SectionHeader("Destination")
        for (provider in UploadProvider.entries) {
            Item(Uploads.providerName(provider).replaceFirstChar { it.uppercase() }, onClick = {
                scope.launch { error = graph.applySetting("upload.provider", JsonPrimitive(provider.name.lowercase())) }
            }) {
                RadioButton(selected = config.upload.provider == provider, onClick = null)
            }
        }
        val remote = LogLayout.remoteDeviceDir(config.upload.rootFolder, graph.deviceName(config))
        when (config.upload.provider) {
            UploadProvider.NONE -> Note("Logs stay on this device. You can still export them from \"Data on this device\".")
            UploadProvider.DROPBOX -> {
                Note("Files go to $remote in your Dropbox (inside the app's folder if the Dropbox app has \"App folder\" access).")
                key(accounts, dropboxVersion) { DropboxConnection(onChanged = { accounts++ }, onError = { error = it }) }
            }
        }

        if (config.upload.provider != UploadProvider.NONE) {
            SectionHeader("Status")
            Item(
                "Last upload",
                "Succeeded ${Format.time(status.lastSuccessMillis)} · ${status.lastUploadedFiles} files · ${status.pendingFiles} pending" +
                    (status.lastError?.let { "\nLast attempt ${Format.time(status.lastAttemptMillis)} failed: $it" } ?: ""),
                subtitleIsError = status.lastError != null,
            )
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { graph.uploads.uploadNow() }) { Text("Upload now") }
                OutlinedButton(onClick = { graph.uploads.resetManifest(); graph.uploads.uploadNow() }) { Text("Upload everything again") }
            }
        }

        SectionHeader("Policy")
        val selected = Presets.matching(config, "upload")
        for (preset in Presets.bySection["upload"].orEmpty()) {
            Item(preset.name, preset.description, onClick = {
                scope.launch { graph.configRepository.replace(Presets.apply(config, "upload", preset.id)) }
            }) { RadioButton(selected = preset.id == selected, onClick = null) }
        }
        SettingsList(graph, config, Settings.forSection("upload").filter { it.path != "upload.provider" && it.path != "upload.dropboxAppKey" })

        SectionHeader("Storage on this device")
        SettingsList(graph, config, Settings.forSection("storage"))
    }
    error?.let { MessageDialog("Problem", it) { error = null } }
}

@Composable
private fun DropboxConnection(onChanged: () -> Unit, onError: (String) -> Unit) {
    val context = LocalContext.current
    val graph = context.graph
    val config by graph.config.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val account = graph.uploads.dropbox
    val appKey = account.appKey(config)

    if (account.isConnected) {
        Item("Connected", account.accountName ?: "Dropbox") {
            OutlinedButton(onClick = { scope.launch { account.disconnect(); onChanged() } }) { Text("Disconnect") }
        }
        return
    }
    if (appKey.isEmpty()) {
        ErrorText("Dropbox sign-in is unavailable in this build. Install a build with Dropbox configured by the app developer.")
    }
    Row(Modifier.padding(horizontal = 16.dp)) {
        OutlinedButton(enabled = appKey.isNotBlank(), onClick = {
            startDropboxSignIn(context, config)?.let(onError)
        }) { Text("Sign in to Dropbox") }
    }
}

/** Opens the Dropbox consent page in the browser. Returns an error message if that is not possible. */
fun startDropboxSignIn(context: Context, config: LifeDroidConfig): String? = try {
    val url = context.graph.uploads.dropbox.beginSignIn(config)
    context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
    null
} catch (_: ActivityNotFoundException) {
    "Install a browser to sign in to Dropbox."
} catch (e: Exception) {
    e.message ?: "Could not start Dropbox sign-in."
}
