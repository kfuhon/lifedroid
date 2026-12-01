package org.lifedroid.data

import android.util.Log
import java.io.File
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.lifedroid.core.config.ConfigCodec
import org.lifedroid.core.config.LifeDroidConfig

/** Holds the current configuration and persists it to `config.json` in app-private storage. */
class ConfigRepository(private val file: File) {

    private val mutex = Mutex()

    /** Set when the stored file could not be read and defaults were used instead. */
    var loadError: String? = null
        private set

    private val _config = MutableStateFlow(load())
    val config: StateFlow<LifeDroidConfig> = _config.asStateFlow()

    private fun load(): LifeDroidConfig {
        if (!file.exists()) return LifeDroidConfig()
        return when (val result = ConfigCodec.decode(file.readText())) {
            is ConfigCodec.DecodeResult.Success -> result.config
            is ConfigCodec.DecodeResult.Failure -> {
                loadError = result.errors.joinToString("\n")
                Log.e(TAG, "Stored configuration is invalid, using defaults: $loadError")
                file.copyTo(File(file.parentFile, "${file.name}.invalid"), overwrite = true)
                LifeDroidConfig()
            }
        }
    }

    /** Replaces the configuration. The caller is responsible for having validated it. */
    suspend fun replace(config: LifeDroidConfig) = mutex.withLock {
        write(config)
        _config.value = config
    }

    suspend fun update(transform: (LifeDroidConfig) -> LifeDroidConfig) = mutex.withLock {
        val updated = transform(_config.value)
        if (updated != _config.value) {
            write(updated)
            _config.value = updated
        }
    }

    private fun write(config: LifeDroidConfig) {
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(ConfigCodec.encode(config))
        if (!tmp.renameTo(file)) {
            tmp.delete()
            throw IOException("Could not write ${file.name}")
        }
    }

    private companion object {
        const val TAG = "ConfigRepository"
    }
}
