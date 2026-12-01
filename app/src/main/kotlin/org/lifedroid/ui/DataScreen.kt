package org.lifedroid.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import kotlinx.coroutines.launch
import org.lifedroid.core.log.LogLayout
import org.lifedroid.core.log.Streams
import org.lifedroid.core.summary.DailySummary
import org.lifedroid.core.upload.LocalFile
import org.lifedroid.export.ZipExport
import org.lifedroid.graph

@Composable
fun DataScreen(nav: Navigator, onBack: () -> Unit) {
    val context = LocalContext.current
    val graph = context.graph
    val scope = rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
    var files by remember { mutableStateOf<List<LocalFile>?>(null) }
    var message by remember { mutableStateOf<Pair<String, String>?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    LaunchedEffect(reload) { files = graph.logs.files() }

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            message = try {
                val count = context.contentResolver.openOutputStream(uri, "wt")!!.use { ZipExport.write(graph, it) }
                "Exported" to "$count files written."
            } catch (e: Exception) {
                "Export failed" to (e.message ?: e.toString())
            }
        }
    }

    Screen("Data on this device", onBack) {
        val all = files
        if (all == null) {
            Note("Loading…")
        } else {
            Note("${all.size} files, ${Format.bytes(all.sumOf { it.size })}. Uploaded logs are deleted locally according to the storage settings.")
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { exporter.launch("lifedroid-${LocalDate.now()}.zip") }) { Text("Export ZIP") }
                OutlinedButton(onClick = { confirmDelete = true }) { Text("Delete all") }
            }
            SectionHeader("Streams")
            for (stream in Streams.all) {
                val streamFiles = all.filter { LogLayout.streamOf(it.path)?.id == stream.id }
                val latest = streamFiles.mapNotNull { LogLayout.dayOf(it.path) }.maxOrNull()
                Item(stream.title, "${streamFiles.size} local day files", onClick = { nav.go("collector/${stream.id}/${latest ?: LocalDate.now(graph.zone())}") })
            }
            SectionHeader("Days")
            val byDay = all.filter { LogLayout.dayOf(it.path) != null }.groupBy { LogLayout.dayOf(it.path)!! }.toSortedMap(reverseOrder())
            if (byDay.isEmpty()) Note("Nothing recorded yet.")
            for ((day, dayFiles) in byDay) {
                val streams = dayFiles.mapNotNull { LogLayout.streamOf(it.path)?.id }.sorted()
                Item(day.toString(), "${Format.bytes(dayFiles.sumOf { it.size })} · ${streams.joinToString(", ")}", onClick = { nav.go("day/$day") })
            }
        }
    }
    if (confirmDelete) {
        ConfirmDialog(
            "Delete all local data?",
            "All logs on this device are deleted, including any that have not been uploaded yet. Files already uploaded stay in your cloud folder.",
            "Delete",
            onConfirm = { scope.launch { graph.logs.deleteAll(); graph.uploads.resetManifest(); reload++ } },
            onDismiss = { confirmDelete = false },
        )
    }
    message?.let { (title, text) -> MessageDialog(title, text) { message = null } }
}

@Composable
fun DayScreen(date: String, nav: Navigator, onBack: () -> Unit) {
    val graph = LocalContext.current.graph
    val day = runCatching { LocalDate.parse(date) }.getOrNull() ?: return onBack()
    var summary by remember { mutableStateOf<String?>(null) }
    var counts by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    LaunchedEffect(day) {
        val records = graph.logs.read(day, Streams.all)
        counts = records.mapValues { it.value.size }.filterValues { it > 0 }
        summary = DailySummary.render(day, graph.deviceName(), records)
    }
    Screen(day.toString(), onBack) {
        SectionHeader("Records")
        if (counts.isEmpty()) Note("No records.")
        for ((stream, count) in counts) Item(Streams.byId[stream]?.title ?: stream, "$count records · ${LogLayout.streamFile(day, Streams.byId.getValue(stream))}", onClick = { nav.go("collector/$stream/$day") })
        SectionHeader("Summary")
        Note("This is the summary.md that is uploaded with the day's logs.")
        summary?.let {
            SelectionContainer {
                Text(
                    it,
                    style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                    softWrap = false,
                    modifier = Modifier.horizontalScroll(rememberScrollState()).padding(16.dp),
                )
            }
        }
    }
}
