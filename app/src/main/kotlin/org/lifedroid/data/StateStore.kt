package org.lifedroid.data

import java.io.File
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json

/**
 * Small JSON documents that hold internal state (collector checkpoints, the upload manifest,
 * status). Not part of the user's configuration and never exported.
 */
class StateStore(private val dir: File) {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    init {
        dir.mkdirs()
    }

    @Synchronized
    fun <T> read(name: String, serializer: KSerializer<T>): T? {
        val file = File(dir, "$name.json")
        if (!file.isFile) return null
        return runCatching { json.decodeFromString(serializer, file.readText()) }.getOrNull()
    }

    @Synchronized
    fun <T> write(name: String, serializer: KSerializer<T>, value: T) {
        val file = File(dir, "$name.json")
        val tmp = File(dir, "$name.json.tmp")
        tmp.writeText(json.encodeToString(serializer, value))
        if (!tmp.renameTo(file)) tmp.delete()
    }

    @Synchronized
    fun delete(name: String) {
        File(dir, "$name.json").delete()
    }
}
