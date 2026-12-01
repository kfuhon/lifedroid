package org.lifedroid.data

import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.lifedroid.core.viewer.HistoryBuilder
import org.lifedroid.core.viewer.HistoryData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import org.lifedroid.core.log.LogFormat
import org.lifedroid.core.log.LogLayout
import org.lifedroid.core.log.LogRecord
import org.lifedroid.core.log.Stream
import org.lifedroid.core.upload.LocalFile

/**
 * Append-only local log files under [root], laid out as described by [LogLayout].
 *
 * All writes go through a single-threaded dispatcher, so lines from different collectors never
 * interleave and files are never written concurrently.
 */
class LogStore(val root: File) {

    @OptIn(ExperimentalCoroutinesApi::class)
    private val io = Dispatchers.IO.limitedParallelism(1)

    suspend fun append(records: List<LogRecord>, zone: ZoneId) {
        if (records.isEmpty()) return
        withContext(io) {
            records.groupBy { LogLayout.streamFile(LogFormat.dayOf(it.time, zone), it.stream) }.forEach { (path, group) ->
                val file = File(root, path)
                file.parentFile?.mkdirs()
                val text = group.joinToString(separator = "") { LogFormat.encode(it, zone) + "\n" }
                file.appendText(text)
            }
        }
    }

    /** Writes a derived file (summary, device info) atomically. Returns false if the content was unchanged. */
    suspend fun writeDerived(relativePath: String, content: String): Boolean = withContext(io) {
        val file = File(root, relativePath)
        if (file.exists() && file.readText() == content) return@withContext false
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(content)
        if (!tmp.renameTo(file)) {
            tmp.delete()
            error("Could not write $relativePath")
        }
        true
    }

    suspend fun readDerived(relativePath: String): String? = withContext(io) {
        File(root, relativePath).takeIf { it.isFile }?.readText()
    }

    suspend fun files(): List<LocalFile> = withContext(io) {
        root.walkTopDown()
            .filter { it.isFile && !it.name.endsWith(".tmp") }
            .map { LocalFile(it.relativeTo(root).invariantSeparatorsPath, it.length(), it.lastModified()) }
            .toList()
    }

    suspend fun days(): List<LocalDate> = files().mapNotNull { LogLayout.dayOf(it.path) }.distinct().sortedDescending()

    /** All records of a day, by stream id. Malformed lines are skipped. */
    suspend fun read(day: LocalDate, streams: List<Stream>): Map<String, List<JsonObject>> = withContext(io) {
        streams.associate { stream ->
            val file = File(root, LogLayout.streamFile(day, stream))
            stream.id to if (file.isFile) file.useLines { lines -> lines.mapNotNull(LogFormat::parseLine).toList() } else emptyList()
        }
    }

    /** Stream the selected files into bounded viewer projections; never load a month into memory. */
    suspend fun history(start: LocalDate, end: LocalDate, stream: Stream, zone: ZoneId): HistoryData = withContext(Dispatchers.IO) {
        val builder = HistoryBuilder(stream, start, end, zone)
        val coroutine = currentCoroutineContext()
        var day = if (stream.id == "app_usage") start.minusDays(1) else start
        while (day <= end) {
            coroutine.ensureActive()
            val file = File(root, LogLayout.streamFile(day, stream))
            if (file.isFile) file.useLines { lines ->
                lines.forEach { line ->
                    coroutine.ensureActive()
                    if (line.isNotBlank()) builder.add(LogFormat.parseLine(line))
                }
            }
            day = day.plusDays(1)
        }
        builder.build()
    }

    fun file(relativePath: String): File = File(root, relativePath)

    suspend fun delete(paths: Collection<String>) = withContext(io) {
        for (path in paths) File(root, path).delete()
        // Remove day and year folders that became empty.
        root.walkBottomUp().filter { it != root && it.isDirectory && it.list().isNullOrEmpty() }.forEach { it.delete() }
    }

    suspend fun deleteAll() = withContext(io) {
        root.deleteRecursively()
        root.mkdirs()
    }
}
