package org.lifedroid.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.lifedroid.core.config.UploadProvider
import org.lifedroid.core.prompts.PromptContext
import org.lifedroid.core.prompts.Prompts
import org.lifedroid.graph

@Composable
fun PromptsScreen(nav: Navigator, onBack: () -> Unit) {
    val graph = LocalContext.current.graph
    val config by graph.config.collectAsStateWithLifecycle()
    Screen("Prompts for AI agents", onBack) {
        Note("Give these to an AI assistant that can read your ${if (config.upload.provider == UploadProvider.NONE) "LifeDroid folder" else "cloud storage"}. They are filled in with your folder, device and enabled streams.")
        for (prompt in Prompts.all) Item(prompt.title, prompt.description, onClick = { nav.go("prompt/${prompt.id}") })
    }
}

@Composable
fun PromptScreen(id: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val graph = context.graph
    val config by graph.config.collectAsStateWithLifecycle()
    val prompt = Prompts.byId[id] ?: return onBack()
    val text = prompt.render(PromptContext.from(config, graph.deviceName(config), graph.zone(config).id))
    Screen(prompt.title, onBack) {
        Note(prompt.usage)
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(prompt.title, text))
            }) { Text("Copy") }
            OutlinedButton(onClick = {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                context.startActivity(Intent.createChooser(send, prompt.title))
            }) { Text("Share") }
        }
        SelectionContainer {
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(16.dp))
        }
    }
}
