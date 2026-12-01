package org.lifedroid.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import org.lifedroid.AppGraph
import org.lifedroid.core.config.ConfigCodec
import org.lifedroid.core.config.LifeDroidConfig
import org.lifedroid.core.config.SettingSpec
import org.lifedroid.core.config.SettingType

/** Sets one setting by path. Returns validation errors, or null on success. */
suspend fun AppGraph.applySetting(path: String, value: JsonElement): String? {
    val tree = ConfigCodec.set(ConfigCodec.toJsonObject(config.value), path, value)
    return when (val result = ConfigCodec.decode(tree)) {
        is ConfigCodec.DecodeResult.Success -> {
            configRepository.replace(result.config)
            null
        }
        is ConfigCodec.DecodeResult.Failure -> result.errors.joinToString("\n")
    }
}

private fun display(spec: SettingSpec, value: JsonElement?): String = when (spec.type) {
    SettingType.STRING_LIST -> (value as? JsonArray)?.joinToString(", ") { it.jsonPrimitive.content }?.ifEmpty { "none" } ?: "none"
    SettingType.INT -> {
        val n = value?.jsonPrimitive?.contentOrNull?.toIntOrNull()
        when {
            n == null -> ""
            spec.unit == "s" -> Format.interval(n)
            spec.unit != null -> "$n ${spec.unit}"
            else -> n.toString()
        }
    }
    else -> value?.jsonPrimitive?.contentOrNull?.ifEmpty { "(empty)" } ?: ""
}

/** Renders every setting in [specs], editing them in place in the configuration. */
@Composable
fun SettingsList(graph: AppGraph, config: LifeDroidConfig, specs: List<SettingSpec>) {
    val tree = ConfigCodec.toJsonObject(config)
    for (spec in specs) SettingRow(graph, spec, ConfigCodec.get(tree, spec.path))
}

@Composable
fun SettingRow(graph: AppGraph, spec: SettingSpec, value: JsonElement?) {
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    if (spec.type == SettingType.BOOL) {
        val checked = value?.jsonPrimitive?.booleanOrNull == true
        Item(spec.label, spec.description, onClick = { scope.launch { error = graph.applySetting(spec.path, JsonPrimitive(!checked)) } }) {
            Switch(checked = checked, onCheckedChange = { scope.launch { error = graph.applySetting(spec.path, JsonPrimitive(it)) } })
        }
    } else {
        Item(spec.label, display(spec, value) + "\n" + spec.description, onClick = { editing = true })
    }
    error?.let { MessageDialog("Not applied", it) { error = null } }
    if (editing) {
        when (spec.type) {
            SettingType.ENUM -> ChoiceDialog(spec, value?.jsonPrimitive?.contentOrNull, onDismiss = { editing = false }) { choice ->
                scope.launch { error = graph.applySetting(spec.path, JsonPrimitive(choice)) }
            }
            else -> TextDialog(spec, value, onDismiss = { editing = false }) { element ->
                graph.applySetting(spec.path, element)
            }
        }
    }
}

@Composable
private fun ChoiceDialog(spec: SettingSpec, current: String?, onDismiss: () -> Unit, onChoose: (String) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(spec.label) },
        text = {
            Column {
                Text(spec.description, style = MaterialTheme.typography.bodyMedium)
                for (option in spec.options) {
                    Row(
                        Modifier.fillMaxWidth().clickable { onDismiss(); onChoose(option) }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = option == current, onClick = { onDismiss(); onChoose(option) })
                        Text(option)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun TextDialog(spec: SettingSpec, value: JsonElement?, onDismiss: () -> Unit, onApply: suspend (JsonElement) -> String?) {
    val scope = rememberCoroutineScope()
    val initial = when (spec.type) {
        SettingType.STRING_LIST -> (value as? JsonArray)?.joinToString("\n") { it.jsonPrimitive.content } ?: ""
        else -> value?.jsonPrimitive?.contentOrNull ?: ""
    }
    var text by remember { mutableStateOf(initial) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(spec.label) },
        text = {
            Column {
                Text(spec.description, style = MaterialTheme.typography.bodyMedium)
                val range = if (spec.min != null && spec.max != null) " (${spec.min}–${spec.max}${spec.unit?.let { " $it" } ?: ""})" else ""
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it; error = null },
                    label = { Text(if (spec.type == SettingType.STRING_LIST) "One per line" else "Value$range") },
                    singleLine = spec.type != SettingType.STRING_LIST,
                    isError = error != null,
                    keyboardOptions = KeyboardOptions(keyboardType = if (spec.type == SettingType.INT) KeyboardType.Number else KeyboardType.Text),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val element: JsonElement? = when (spec.type) {
                    SettingType.INT -> text.trim().toIntOrNull()?.let(::JsonPrimitive)
                    SettingType.STRING_LIST -> JsonArray(text.lines().map { it.trim() }.filter { it.isNotEmpty() }.map(::JsonPrimitive))
                    else -> JsonPrimitive(text.trim())
                }
                if (element == null) {
                    error = "Enter a whole number."
                } else {
                    scope.launch {
                        val result = onApply(element)
                        if (result == null) onDismiss() else error = result
                    }
                }
            }) { Text("Apply") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
