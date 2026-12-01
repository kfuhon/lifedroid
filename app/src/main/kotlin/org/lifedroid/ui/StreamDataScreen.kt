package org.lifedroid.ui

import android.app.DatePickerDialog
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.lifedroid.core.log.Stream
import org.lifedroid.core.log.Streams
import org.lifedroid.core.summary.DailySummary
import org.lifedroid.core.viewer.HistoryCategory
import org.lifedroid.core.viewer.HistoryData
import org.lifedroid.core.viewer.HistoryPeriod
import org.lifedroid.core.viewer.HistoryPoint
import org.lifedroid.core.viewer.HistoryRecord
import org.lifedroid.graph

/** Local data of one stream for a day, week or month, shown inside the stream's page. */
@Composable
fun ColumnScope.StreamHistory(streamId: String, date: String?) {
    val context = LocalContext.current
    val graph = context.graph
    val stream = Streams.byId[streamId] ?: return
    val zone = graph.zone()
    var endText by rememberSaveable(streamId, date) { mutableStateOf(date ?: LocalDate.now(zone).toString()) }
    val end = runCatching { LocalDate.parse(endText) }.getOrDefault(LocalDate.now(zone))
    var period by rememberSaveable(streamId) { mutableStateOf(HistoryPeriod.DAY) }
    val start = period.start(end)
    var reload by remember { mutableIntStateOf(0) }
    var data by remember { mutableStateOf<HistoryData?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(streamId, start, end, reload, zone) {
        data = null; error = null
        try { data = graph.logs.history(start, end, stream, zone) }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = e.message ?: "Could not read local logs." }
    }
    val panelHeight = (LocalConfiguration.current.screenHeightDp * 0.6f).dp
    var records by rememberSaveable(streamId) { mutableStateOf(false) }
    val today = LocalDate.now(zone)
    // One compact bar: range, date navigation and, for location, map or records.
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        HistoryPeriod.entries.forEach { choice -> BarButton(choice.label, selected = choice == period) { period = choice } }
        Spacer(Modifier.weight(1f))
        BarIcon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous") { endText = period.shift(end, -1).toString() }
        BarButton(rangeLabel(start, end)) {
            DatePickerDialog(context, { _, year, month, day -> endText = LocalDate.of(year, month + 1, day).toString() }, end.year, end.monthValue - 1, end.dayOfMonth).show()
        }
        BarIcon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next", enabled = end < today) { endText = minOf(period.shift(end, 1), today).toString() }
        if (streamId == "location") {
            BarIcon(if (records) Icons.Rounded.Map else Icons.AutoMirrored.Rounded.List, if (records) "Show map" else "Show records") { records = !records }
        }
    }
    Box(Modifier.padding(horizontal = 12.dp).fillMaxWidth().height(panelHeight).background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(12.dp))) {
        when {
            error != null -> Column(Modifier.padding(20.dp)) {
                Text(error!!, color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = { reload++ }) { Text("Retry") }
            }
            data == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
            data!!.records == 0L -> Text("No local records in this range.", Modifier.align(Alignment.Center).padding(24.dp))
            streamId == "location" -> LocationHistory(data!!, zone, records)
            else -> StreamHistoryPanel(stream, data!!, zone, period)
        }
    }
}

private val SHORT_DATE = DateTimeFormatter.ofPattern("MMM d", Locale.getDefault())

private fun rangeLabel(start: LocalDate, end: LocalDate): String =
    if (start == end) end.format(SHORT_DATE) else "${start.format(SHORT_DATE)} – ${end.format(SHORT_DATE)}"

@Composable
private fun BarButton(text: String, selected: Boolean = false, onClick: () -> Unit) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.primary,
        maxLines = 1,
        modifier = Modifier
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    )
}

@Composable
private fun BarIcon(icon: ImageVector, description: String, enabled: Boolean = true, onClick: () -> Unit) {
    Icon(
        icon, contentDescription = description,
        tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        modifier = Modifier.clickable(enabled = enabled, onClick = onClick).padding(4.dp).size(24.dp),
    )
}

@Composable
private fun LocationHistory(data: HistoryData, zone: ZoneId, records: Boolean) {
    when {
        records -> RawHistory(data.recent, zone, Modifier.fillMaxSize())
        data.locations.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("No valid coordinates in these records.", Modifier.padding(20.dp)) }
        else -> HistoryMap(data.locations, zone, Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)))
    }
}

private data class HistoryView(val id: String, val label: String)

@Composable
private fun StreamHistoryPanel(stream: Stream, data: HistoryData, zone: ZoneId, period: HistoryPeriod) {
    val options = remember(stream, data) { buildList {
        if (stream.id == "steps" && data.stepBuckets.isNotEmpty()) add(HistoryView("steps", "Step totals"))
        if (data.apps.values.any { it > 0 }) add(HistoryView("apps", if (stream.id == "notifications") "By app" else "Time by app"))
        if (data.appOpens.isNotEmpty()) add(HistoryView("opens", "Opens by app"))
        for (field in stream.fields) {
            if (field.name in data.numeric && stream.id != "steps") add(HistoryView("number/${field.name}", fieldLabel(field.name)))
            if (field.name in data.categoricalPoints) add(HistoryView("category/${field.name}", fieldLabel(field.name)))
        }
        add(HistoryView("records", "Records"))
    } }
    var selected by rememberSaveable(stream.id) { mutableStateOf<String?>(null) }
    val view = options.firstOrNull { it.id == selected } ?: options.first()
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { option -> FilterChip(selected = option == view, onClick = { selected = option.id }, label = { Text(option.label) }) }
        }
        when {
            view.id == "records" -> RawHistory(data.recent, zone, Modifier.weight(1f))
            view.id == "apps" || view.id == "opens" -> {
                val opens = view.id == "opens"
                AppRanking(if (opens) data.appOpens else data.apps, data.appLabels, stream.id == "app_usage" && !opens, Modifier.weight(1f))
            }
            view.id == "steps" -> NumericHistory(data.stepBuckets, "steps", zone, period, true, Modifier.weight(1f))
            view.id.startsWith("number/") -> {
                val field = view.id.substringAfter('/')
                NumericHistory(data.numeric.getValue(field), stream.fields.first { it.name == field }.unit, zone, period, false, Modifier.weight(1f), field == "level")
            }
            else -> {
                val field = view.id.substringAfter('/')
                CategoryHistory(data.categoricalPoints.getValue(field), data.categories.getValue(field), zone, period, Modifier.weight(1f))
            }
        }
    }
}

private fun fieldLabel(name: String) = when (name) {
    "ram_avail" -> "Available memory"; "ram_total" -> "Total memory"
    "storage_free" -> "Free storage"; "storage_total" -> "Total storage"
    "rx" -> "Received"; "tx" -> "Sent"; "temp" -> "Temperature"; "dur" -> "Session length"
    else -> name.replace('_', ' ').replaceFirstChar { it.uppercase() }
}

private fun valueLabel(value: Double, unit: String?): String = when (unit) {
    "bytes" -> Format.bytes(value.toLong())
    "s" -> DailySummary.duration(Duration.ofSeconds(value.toLong()))
    else -> "${if (value == value.toLong().toDouble()) value.toLong().toString() else "%.2f".format(Locale.ROOT, value)}${unit?.let { " $it" } ?: ""}"
}

private fun timeLabel(time: Instant, zone: ZoneId, period: HistoryPeriod) =
    time.atZone(zone).format(DateTimeFormatter.ofPattern(if (period == HistoryPeriod.DAY) "HH:mm" else "MM-dd HH:mm"))

@Composable
private fun NumericHistory(
    points: List<HistoryPoint>, unit: String?, zone: ZoneId, period: HistoryPeriod, bars: Boolean,
    modifier: Modifier = Modifier, battery: Boolean = false,
) {
    var selected by remember(points) { mutableIntStateOf(points.lastIndex) }
    if (points.isEmpty()) return
    val chosen = points[selected.coerceIn(points.indices)]
    val min = if (battery || bars) minOf(0.0, points.minOf { it.value }) else points.minOf { it.value }
    val max = if (battery) maxOf(100.0, points.maxOf { it.value }) else points.maxOf { it.value }
    val span = (max - min).takeIf { it > 0 } ?: 1.0
    val start = points.first().time.toEpochMilli()
    val timeSpan = (points.last().time.toEpochMilli() - start).coerceAtLeast(1)
    val lineColor = MaterialTheme.colorScheme.primary
    val guideColor = MaterialTheme.colorScheme.outlineVariant
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("${timeLabel(chosen.time, zone, period)} · ${valueLabel(chosen.value, unit)}", style = MaterialTheme.typography.titleMedium)
        if (bars) Text("Total ${valueLabel(points.sumOf { it.value }, unit)} · ${if (period == HistoryPeriod.DAY) "hourly" else "daily"} buckets", style = MaterialTheme.typography.bodySmall)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(valueLabel(min, unit), style = MaterialTheme.typography.bodySmall)
            Text(valueLabel(max, unit), style = MaterialTheme.typography.bodySmall)
        }
        Canvas(Modifier.fillMaxWidth().weight(1f).semantics { contentDescription = "${points.size} plotted samples. Use the slider to inspect values and timestamps." }.pointerInput(points) {
            detectTapGestures { position ->
                val time = start + (position.x / size.width).coerceIn(0f, 1f) * timeSpan
                selected = points.indices.minByOrNull { abs(points[it].time.toEpochMilli() - time) } ?: 0
            }
        }) {
            val inset = 8.dp.toPx()
            val w = (size.width - 2 * inset).coerceAtLeast(1f)
            val h = (size.height - 2 * inset).coerceAtLeast(1f)
            fun position(index: Int): Offset {
                val x = if (points.size == 1) w / 2 else ((points[index].time.toEpochMilli() - start).toDouble() / timeSpan * w).toFloat()
                return Offset(inset + x, inset + h - ((points[index].value - min) / span * h).toFloat())
            }
            repeat(5) { index -> val y = inset + h * index / 4; drawLine(guideColor, Offset(inset, y), Offset(inset + w, y), 1.dp.toPx()) }
            if (bars) {
                val width = minOf(28.dp.toPx(), w / points.size * 0.65f)
                points.indices.forEach { index -> val p = position(index); drawLine(lineColor, Offset(p.x, inset + h), p, width) }
            } else {
                val path = Path()
                points.indices.forEach { index ->
                    val p = position(index)
                    if (index == 0 || Duration.between(points[index - 1].time, points[index].time).toHours() > 6) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
                }
                drawPath(path, lineColor, style = Stroke(2.dp.toPx()))
                points.indices.forEach { drawCircle(lineColor, 2.dp.toPx(), position(it)) }
            }
            val p = position(selected.coerceIn(points.indices))
            drawLine(lineColor.copy(alpha = 0.3f), Offset(p.x, inset), Offset(p.x, inset + h), 1.dp.toPx())
            drawCircle(lineColor, 5.dp.toPx(), p)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(timeLabel(points.first().time, zone, period), style = MaterialTheme.typography.bodySmall)
            Text(timeLabel(points.last().time, zone, period), style = MaterialTheme.typography.bodySmall)
        }
        if (points.size > 1) Slider(value = selected.toFloat(), onValueChange = { selected = it.roundToInt().coerceIn(points.indices) }, valueRange = 0f..points.lastIndex.toFloat(), modifier = Modifier.semantics { contentDescription = "Inspect timestamped samples" })
        Text("${points.size} plotted samples${if (bars) "; counts cover all recorded intervals ending in each bucket" else "; gaps over 6 hours are not connected"}.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun CategoryHistory(points: List<HistoryCategory>, counts: Map<String, Long>, zone: ZoneId, period: HistoryPeriod, modifier: Modifier) {
    var selected by remember(points) { mutableIntStateOf(points.lastIndex) }
    val categories = counts.keys.toList()
    val colors = listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.tertiary, MaterialTheme.colorScheme.secondary)
    val grid = MaterialTheme.colorScheme.outlineVariant
    val start = points.first().time.toEpochMilli()
    val span = (points.last().time.toEpochMilli() - start).coerceAtLeast(1)
    val point = points[selected.coerceIn(points.indices)]
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("${timeLabel(point.time, zone, period)} · ${point.value.replace('_', ' ')}", style = MaterialTheme.typography.titleMedium)
        Row(Modifier.weight(1f)) {
            Column(Modifier.width(100.dp).fillMaxSize(), verticalArrangement = Arrangement.SpaceAround) {
                categories.forEach { Text(it.replace('_', ' '), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall) }
            }
            Canvas(Modifier.weight(1f).fillMaxSize().semantics { contentDescription = "Event timeline. Use slider to inspect each plotted observation." }.pointerInput(points) {
                detectTapGestures { p ->
                    val time = start + p.x / size.width * span
                    selected = points.indices.minByOrNull { abs(points[it].time.toEpochMilli() - time) } ?: 0
                }
            }) {
                val inset = 8.dp.toPx(); val w = (size.width - inset * 2).coerceAtLeast(1f)
                categories.indices.forEach { index -> val y = size.height * (index + 0.5f) / categories.size; drawLine(grid, Offset(0f, y), Offset(size.width, y), 1.dp.toPx()) }
                points.forEachIndexed { index, event ->
                    val row = categories.indexOf(event.value).coerceAtLeast(0)
                    val x = inset + (event.time.toEpochMilli() - start).toDouble().div(span).toFloat() * w
                    val y = size.height * (row + 0.5f) / categories.size
                    drawCircle(colors[row % colors.size], if (index == selected) 6.dp.toPx() else 3.dp.toPx(), Offset(x, y))
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(timeLabel(points.first().time, zone, period), style = MaterialTheme.typography.bodySmall)
            Text(timeLabel(points.last().time, zone, period), style = MaterialTheme.typography.bodySmall)
        }
        if (points.size > 1) Slider(value = selected.toFloat(), onValueChange = { selected = it.roundToInt().coerceIn(points.indices) }, valueRange = 0f..points.lastIndex.toFloat(), modifier = Modifier.semantics { contentDescription = "Inspect timeline observations" })
        Text("${points.size} plotted observations of ${counts.values.sum()}. Dots show recorded events, not inferred durations.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun AppRanking(values: Map<String, Double>, labels: Map<String, String>, durations: Boolean, modifier: Modifier) {
    val sorted = remember(values) { values.entries.filter { it.value > 0 }.sortedByDescending { it.value } }
    val max = sorted.firstOrNull()?.value ?: 1.0
    val color = MaterialTheme.colorScheme.primary
    Column(modifier) {
        Text("Total ${if (durations) valueLabel(values.values.sum(), "s") else values.values.sum().toLong().toString()}", style = MaterialTheme.typography.titleMedium)
        LazyColumn(Modifier.weight(1f)) {
            itemsIndexed(sorted) { _, entry ->
                Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                    Text(labels[entry.key] ?: entry.key, style = MaterialTheme.typography.titleSmall)
                    Text(entry.key, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (durations) valueLabel(entry.value, "s") else "${entry.value.toLong()} events", style = MaterialTheme.typography.bodyMedium)
                    Box(Modifier.fillMaxWidth((entry.value / max).toFloat().coerceIn(0.01f, 1f)).height(8.dp).background(color, RoundedCornerShape(4.dp)))
                }
            }
        }
    }
}

@Composable
private fun RawHistory(records: List<HistoryRecord>, zone: ZoneId, modifier: Modifier) {
    var expanded by remember(records) { mutableStateOf<Int?>(null) }
    val json = remember { Json { prettyPrint = true } }
    Column(modifier) {
        Text("Most recent ${records.size} records · tap to inspect", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(8.dp))
        LazyColumn(Modifier.weight(1f)) {
            itemsIndexed(records) { index, record ->
                Column(Modifier.fillMaxWidth().clickable { expanded = if (expanded == index) null else index }.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(record.time.atZone(zone).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss XXX")), style = MaterialTheme.typography.labelLarge)
                    if (expanded == index) {
                        SelectionContainer { Text(json.encodeToString(JsonObject.serializer(), record.fields), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
                    } else {
                        Text(record.fields.entries.filter { it.key != "t" }.joinToString(" · ") { (key, value) -> "$key: ${(value as? JsonPrimitive)?.contentOrNull ?: value}" }, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}
