package org.lifedroid

import android.app.Application
import android.content.Context
import android.os.Build
import java.io.File
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.serializer
import org.lifedroid.collect.CollectionEngine
import org.lifedroid.collect.CollectionService
import org.lifedroid.core.config.ConfigValidator
import org.lifedroid.core.config.LifeDroidConfig
import org.lifedroid.data.ConfigRepository
import org.lifedroid.data.LogStore
import org.lifedroid.data.SecretStore
import org.lifedroid.data.StateStore
import org.lifedroid.upload.Uploads

/** Application-wide singletons. Created once per process by [LifeDroidApp]. */
class AppGraph(val context: Context) {

    /** For work that must outlive a screen or a service start. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val configRepository = ConfigRepository(File(context.filesDir, "config.json"))
    val config: StateFlow<LifeDroidConfig> get() = configRepository.config

    val logs = LogStore(File(context.filesDir, "logs").apply { mkdirs() })
    val state = StateStore(File(context.filesDir, "state"))
    val secrets = SecretStore(File(context.filesDir, "secrets.bin"))
    val engine = CollectionEngine(this)
    val uploads = Uploads(this)

    private val _consented = MutableStateFlow(state.read(CONSENT, Boolean.serializer()) == true)

    /**
     * Whether the user has agreed to the disclosure of what LifeDroid records. Nothing is
     * recorded before that, even if an imported configuration turns recording on.
     */
    val consented: StateFlow<Boolean> = _consented.asStateFlow()

    fun giveConsent() {
        state.write(CONSENT, Boolean.serializer(), true)
        _consented.value = true
    }

    init {
        // Keep the periodic upload job in line with the upload policy.
        scope.launch { config.map { it.upload }.distinctUntilChanged().collect(uploads::schedule) }
        // Follow changes of the master switch from anywhere (switch, import, JSON editor). The
        // initial value is skipped: at process start the service is started by its own triggers.
        scope.launch {
            config.map { it.collection.enabled }.distinctUntilChanged().drop(1).collect { enabled ->
                if (enabled) CollectionService.start(context) else CollectionService.stop(context)
            }
        }
    }

    /** The device folder name: the configured name, or one derived from the device model. */
    fun deviceName(config: LifeDroidConfig = this.config.value): String =
        config.deviceName.ifEmpty {
            ConfigValidator.sanitizePathSegment("${Build.MANUFACTURER}-${Build.MODEL}").ifEmpty { "android" }
        }

    fun zone(config: LifeDroidConfig = this.config.value): ZoneId =
        if (config.storage.timeZone == "device") ZoneId.systemDefault() else ZoneId.of(config.storage.timeZone)

    /** Starts or stops collection and remembers the choice. Returns false if Android refused to start now. */
    suspend fun setCollectionEnabled(enabled: Boolean): Boolean {
        configRepository.update { it.copy(collection = it.collection.copy(enabled = enabled)) }
        // The config observer starts the service too; starting twice is harmless and this call reports refusal.
        return if (enabled) CollectionService.start(context) else true
    }

    /** Called when the UI comes to the foreground, where starting the service is always allowed. */
    fun ensureRunning() {
        if (config.value.collection.enabled) CollectionService.start(context)
        engine.refresh()
    }

    private companion object {
        const val CONSENT = "consent"
    }
}

class LifeDroidApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        Notifications.createChannels(this)
    }
}

val Context.graph: AppGraph get() = (applicationContext as LifeDroidApp).graph
