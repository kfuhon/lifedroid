package org.lifedroid.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.lifedroid.core.config.ConfigCodec
import org.lifedroid.core.config.LifeDroidConfig
import org.lifedroid.core.config.Presets
import org.lifedroid.core.config.Profile
import org.lifedroid.core.config.Settings
import org.lifedroid.graph

@Composable
fun ConfigScreen(nav: Navigator, onBack: () -> Unit) {
    val context = LocalContext.current
    val graph = context.graph
    val config by graph.config.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<Pair<String, String>?>(null) }
    var confirmProfile by remember { mutableStateOf<Profile?>(null) }
    var pendingImport by remember { mutableStateOf<Pair<LifeDroidConfig, List<String>>?>(null) }
    var confirmReset by remember { mutableStateOf(false) }

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            message = try {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(ConfigCodec.encode(graph.config.value).toByteArray()) }
                }
                "Exported" to "The configuration was saved. It contains no passwords or tokens."
            } catch (e: Exception) {
                "Export failed" to (e.message ?: e.toString())
            }
        }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val text = try {
                withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() } }
            } catch (e: Exception) {
                message = "Import failed" to (e.message ?: e.toString())
                return@launch
            }
            when (val result = ConfigCodec.decode(text)) {
                is ConfigCodec.DecodeResult.Success -> pendingImport = result.config to result.warnings
                is ConfigCodec.DecodeResult.Failure -> message = "Not a valid configuration" to result.errors.joinToString("\n")
            }
        }
    }

    Screen("Configuration", onBack) {
        SectionHeader("Profiles")
        Note("A profile sets every stream and the upload policy at once. Your destination, device name and storage settings are kept.")
        for (profile in Presets.profiles) {
            Item(profile.name, profile.description, onClick = { confirmProfile = profile })
        }

        SectionHeader("Import and export")
        Note("The configuration is a JSON file. Exports never contain account credentials.")
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { exporter.launch("lifedroid-config.json") }) { Text("Export") }
            OutlinedButton(onClick = { importer.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }) { Text("Import") }
        }
        Item("Edit as JSON", "View or change the whole configuration as text", onClick = { nav.go("config-json") })
        Item("Reset to defaults", "Restore the balanced profile and default settings", onClick = { confirmReset = true })

        SectionHeader("General")
        SettingsList(graph, config, listOf(Settings.byPath.getValue("deviceName")) + Settings.forSection("collection").filter { it.path != "collection.enabled" })
    }

    confirmProfile?.let { profile ->
        ConfirmDialog("Apply \"${profile.name}\"?", profile.description, "Apply", onConfirm = {
            scope.launch { graph.configRepository.replace(Presets.applyProfile(graph.config.value, profile.id)) }
        }, onDismiss = { confirmProfile = null })
    }
    pendingImport?.let { (imported, warnings) ->
        val text = "This replaces your current configuration." + if (warnings.isEmpty()) "" else "\n\n" + warnings.joinToString("\n")
        ConfirmDialog("Import configuration?", text, "Import", onConfirm = {
            scope.launch { graph.configRepository.replace(imported) }
        }, onDismiss = { pendingImport = null })
    }
    if (confirmReset) {
        ConfirmDialog("Reset configuration?", "All settings return to their defaults. Recording state, connected accounts and logs are kept.", "Reset", onConfirm = {
            scope.launch {
                val current = graph.config.value
                graph.configRepository.replace(
                    LifeDroidConfig().let { it.copy(collection = it.collection.copy(enabled = current.collection.enabled), upload = it.upload.copy(provider = current.upload.provider, dropboxAppKey = current.upload.dropboxAppKey)) },
                )
            }
        }, onDismiss = { confirmReset = false })
    }
    message?.let { (title, text) -> MessageDialog(title, text) { message = null } }
}

@Composable
fun ConfigJsonScreen(onBack: () -> Unit) {
    val graph = LocalContext.current.graph
    val scope = rememberCoroutineScope()
    var text by rememberSaveable { mutableStateOf(ConfigCodec.encode(graph.config.value)) }
    var errors by remember { mutableStateOf<List<String>>(emptyList()) }
    var saved by remember { mutableStateOf(false) }

    Screen("Edit as JSON", onBack) {
        Note("Unknown keys are ignored. Every setting is validated before it is applied.")
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                when (val result = ConfigCodec.decode(text)) {
                    is ConfigCodec.DecodeResult.Success -> scope.launch {
                        graph.configRepository.replace(result.config)
                        errors = result.warnings
                        saved = true
                    }
                    is ConfigCodec.DecodeResult.Failure -> { errors = result.errors; saved = false }
                }
            }) { Text("Apply") }
            OutlinedButton(onClick = { text = ConfigCodec.encode(graph.config.value); errors = emptyList(); saved = false }) { Text("Revert") }
        }
        if (saved) Note("Applied.")
        errors.forEach { if (saved) Note(it) else ErrorText(it) }
        OutlinedTextField(
            value = text,
            onValueChange = { text = it; saved = false },
            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        )
    }
}
