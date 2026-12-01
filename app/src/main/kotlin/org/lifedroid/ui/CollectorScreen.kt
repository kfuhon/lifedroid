package org.lifedroid.ui

import androidx.compose.material3.RadioButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.lifedroid.collect.Collectors
import org.lifedroid.core.config.ConfigValidator
import org.lifedroid.core.config.Presets
import org.lifedroid.core.config.Settings
import org.lifedroid.core.log.Streams
import org.lifedroid.graph

@Composable
fun CollectorScreen(streamId: String, onBack: () -> Unit, date: String? = null) {
    val graph = LocalContext.current.graph
    val stream = Streams.byId[streamId] ?: return onBack()
    val section = Collectors.sections[streamId]
    val collector = Collectors.all().firstOrNull { it.stream.id == streamId }
    val config by graph.config.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }

    Screen(stream.title, onBack) {
        StreamHistory(streamId, date)
        // The app's own event stream has data but no collector settings.
        if (section == null || collector == null) return@Screen
        val requirements = (collector.requirements(config) + collector.optionalRequirements(config)).distinct()
        if (requirements.isNotEmpty()) Note("Needs: " + requirements.joinToString { it.title } + ".")

        SectionHeader("Preset")
        val selected = Presets.matching(config, section)
        for (preset in Presets.bySection[section].orEmpty()) {
            Item(preset.name, preset.description, onClick = {
                scope.launch {
                    val updated = Presets.apply(config, section, preset.id)
                    val errors = ConfigValidator.validate(updated)
                    if (errors.isEmpty()) graph.configRepository.replace(updated) else error = errors.joinToString("\n")
                }
            }) {
                RadioButton(selected = preset.id == selected, onClick = null)
            }
        }
        if (selected == null) Note("Custom settings (no preset matches exactly).")

        SectionHeader("Settings")
        val motionIntervals = config.collectors.location.motionBasedIntervals
        val settings = Settings.forSection(section).filter {
            motionIntervals || it.path !in setOf(
                "collectors.location.stationaryIntervalSeconds", "collectors.location.motionTimeoutSeconds",
            )
        }.map {
            if (motionIntervals && it.path == "collectors.location.intervalSeconds") it.copy(label = "Moving interval") else it
        }
        SettingsList(graph, config, settings)

        SectionHeader("Record format")
        Note("File: <day>/${stream.fileName}. Fields: " + stream.fields.joinToString { it.name + (it.unit?.let { u -> " ($u)" } ?: "") } + ".")
    }
    error?.let { MessageDialog("Not applied", it) { error = null } }
}
