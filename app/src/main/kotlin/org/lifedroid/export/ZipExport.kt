package org.lifedroid.export

import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.lifedroid.AppGraph
import org.lifedroid.core.log.FolderDocs
import org.lifedroid.core.log.LogLayout

/** Writes all local logs as a ZIP with the same layout as the cloud folder. */
object ZipExport {
    suspend fun write(graph: AppGraph, out: OutputStream): Int = withContext(Dispatchers.IO) {
        val config = graph.config.value
        val root = config.upload.rootFolder.trim('/')
        val device = graph.deviceName(config)
        var count = 0
        ZipOutputStream(out.buffered()).use { zip ->
            fun entry(name: String, bytes: ByteArray) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
                count++
            }
            entry("$root/${LogLayout.README}", FolderDocs.readme(root).toByteArray())
            entry("$root/${LogLayout.SCHEMA}", FolderDocs.schema().toByteArray())
            for (file in graph.logs.files().sortedBy { it.path }) {
                val local = graph.logs.file(file.path)
                if (local.isFile) entry("$root/$device/${file.path}", local.readBytes())
            }
        }
        count
    }
}
