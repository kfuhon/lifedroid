package org.lifedroid.upload

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import org.lifedroid.AppGraph
import org.lifedroid.BuildConfig
import org.lifedroid.Notifications
import org.lifedroid.core.config.LifeDroidConfig
import org.lifedroid.core.config.UploadConfig
import org.lifedroid.core.config.UploadProvider
import org.lifedroid.core.log.FolderDocs
import org.lifedroid.core.log.LogFormat
import org.lifedroid.core.log.LogLayout
import org.lifedroid.core.log.Streams
import org.lifedroid.core.summary.DailySummary
import org.lifedroid.core.upload.LocalFile
import org.lifedroid.core.upload.UploadManifest
import org.lifedroid.core.upload.UploadPlanner
import org.lifedroid.graph

@Serializable
data class UploadStatus(
    val lastAttemptMillis: Long? = null,
    val lastSuccessMillis: Long? = null,
    val lastError: String? = null,
    val lastUploadedFiles: Int = 0,
    val pendingFiles: Int = 0,
)

/**
 * Prepares derived files (daily summaries, device info), uploads everything that changed, and
 * applies local retention. Runs from [UploadWorker]; also does the local housekeeping when no
 * destination is configured.
 */
class Uploads(private val graph: AppGraph) {

    enum class Outcome { SUCCESS, RETRY, FAILED }

    val dropbox = DropboxAccount(graph.secrets)

    private val mutex = Mutex()
    private val _status = MutableStateFlow(graph.state.read(STATUS, UploadStatus.serializer()) ?: UploadStatus())
    val status: StateFlow<UploadStatus> = _status.asStateFlow()

    private fun setStatus(status: UploadStatus) {
        _status.value = status
        graph.state.write(STATUS, UploadStatus.serializer(), status)
    }

    suspend fun run(): Outcome = mutex.withLock {
        val config = graph.config.value
        val started = System.currentTimeMillis()
        try {
            prepareDerivedFiles(config)
            val uploaded = if (config.upload.provider == UploadProvider.NONE) 0 else upload(config)
            applyRetention(config)
            val pending = pendingCount(config)
            setStatus(_status.value.copy(lastAttemptMillis = started, lastSuccessMillis = started, lastError = null, lastUploadedFiles = uploaded, pendingFiles = pending))
            if (uploaded > 0) graph.engine.meta("upload_ok", detail = "$uploaded files")
            Notifications.clearUploadProblem(graph.context)
            Outcome.SUCCESS
        } catch (e: AuthorizationRequiredException) {
            fail(started, e, "upload_failed")
            Notifications.uploadProblem(graph.context, "Sign in to ${providerName(config.upload.provider)} again in LifeDroid. ${e.message}")
            Outcome.FAILED
        } catch (e: TransientUploadException) {
            fail(started, e, null)
            Outcome.RETRY
        } catch (e: Exception) {
            Log.e(TAG, "Upload failed", e)
            fail(started, e, "upload_failed")
            Outcome.FAILED
        }
    }

    private suspend fun fail(started: Long, e: Exception, metaEvent: String?) {
        setStatus(_status.value.copy(lastAttemptMillis = started, lastError = e.message ?: e.toString(), pendingFiles = pendingCount(graph.config.value)))
        if (metaEvent != null) graph.engine.meta(metaEvent, detail = e.message)
    }

    /** Regenerates summaries for days whose logs changed since the summary was written, and device.json. */
    private suspend fun prepareDerivedFiles(config: LifeDroidConfig) {
        val files = graph.logs.files()
        if (config.storage.dailySummary) {
            val byDay = files.groupBy { LogLayout.dayOf(it.path) }.filterKeys { it != null }
            for ((day, dayFiles) in byDay) {
                val summary = dayFiles.firstOrNull { it.path.endsWith("/${LogLayout.SUMMARY}") }
                val newestLog = dayFiles.filter { LogLayout.streamOf(it.path) != null }.maxOfOrNull { it.modifiedMillis } ?: continue
                if (summary != null && summary.modifiedMillis >= newestLog) continue
                val records = graph.logs.read(day!!, Streams.all)
                graph.logs.writeDerived(LogLayout.summaryFile(day), DailySummary.render(day, graph.deviceName(config), records))
            }
        }
        val info = FolderDocs.deviceInfo(
            device = graph.deviceName(config),
            model = "${Build.MANUFACTURER} ${Build.MODEL}",
            androidVersion = Build.VERSION.RELEASE,
            appVersion = BuildConfig.VERSION_NAME,
            timeZone = graph.zone(config).id,
            config = config,
            generatedAt = LogFormat.formatTime(Instant.now(), graph.zone(config)),
        )
        val existing = graph.logs.readDerived(LogLayout.DEVICE_INFO)
        if (existing == null || withoutTimestamp(existing) != withoutTimestamp(info)) graph.logs.writeDerived(LogLayout.DEVICE_INFO, info)
    }

    private fun withoutTimestamp(json: String) = json.lineSequence().filterNot { it.trimStart().startsWith("\"updated\"") }.joinToString("\n")

    private fun destination(config: LifeDroidConfig) = "${config.upload.provider.name.lowercase()}:${LogLayout.remoteDeviceDir(config.upload.rootFolder, graph.deviceName(config))}"

    private fun manifest(config: LifeDroidConfig): UploadManifest =
        (graph.state.read(MANIFEST, UploadManifest.serializer()) ?: UploadManifest()).forDestination(destination(config))

    private fun storage(provider: UploadProvider): CloudStorage = when (provider) {
        UploadProvider.DROPBOX -> DropboxStorage(dropbox::accessToken)
        UploadProvider.NONE -> error("No destination")
    }

    private suspend fun upload(config: LifeDroidConfig): Int {
        val storage = storage(config.upload.provider)
        val root = config.upload.rootFolder
        val device = graph.deviceName(config)
        var manifest = manifest(config)
        var count = 0

        if (config.upload.uploadReadme) {
            for ((name, content, mime) in listOf(
                Triple(LogLayout.README, FolderDocs.readme(root.trim('/')), "text/markdown"),
                Triple(LogLayout.SCHEMA, FolderDocs.schema(), "application/json"),
            )) {
                val bytes = content.toByteArray()
                val key = LocalFile("$ROOT_PREFIX$name", bytes.size.toLong(), contentHash(bytes))
                if (manifest.isUploaded(key)) continue
                val id = storage.put(LogLayout.remoteRootFile(root, name), bytes, mime, manifest.entries[key.path]?.remoteId)
                manifest = manifest.with(key, id)
                saveManifest(manifest)
                count++
            }
        }

        for (file in UploadPlanner.pending(graph.logs.files(), manifest).filterNot { it.path.startsWith(ROOT_PREFIX) }) {
            val local = graph.logs.file(file.path)
            if (!local.isFile) continue
            val bytes = local.readBytes()
            val id = storage.put(LogLayout.remotePath(root, device, file.path), bytes, mimeType(file.path), manifest.entries[file.path]?.remoteId)
            // Record what was actually sent; if the file grew meanwhile, the next run uploads it again.
            manifest = manifest.with(file.copy(size = bytes.size.toLong()), id)
            saveManifest(manifest)
            count++
        }
        return count
    }

    private suspend fun applyRetention(config: LifeDroidConfig) {
        val uploadsEnabled = config.upload.provider != UploadProvider.NONE
        val manifest = if (uploadsEnabled) manifest(config) else UploadManifest()
        val expired = UploadPlanner.expired(graph.logs.files(), manifest, config.storage, uploadsEnabled, LocalDate.now(graph.zone(config)))
        if (expired.isEmpty()) return
        graph.logs.delete(expired.map { it.path })
        if (uploadsEnabled) saveManifest(manifest.without(expired.map { it.path }))
    }

    private suspend fun pendingCount(config: LifeDroidConfig): Int =
        if (config.upload.provider == UploadProvider.NONE) 0 else UploadPlanner.pending(graph.logs.files(), manifest(config)).size

    private fun saveManifest(manifest: UploadManifest) = graph.state.write(MANIFEST, UploadManifest.serializer(), manifest)

    /** Forgets what was uploaded, so that everything is uploaded again on the next run. */
    fun resetManifest() = graph.state.delete(MANIFEST)

    // ---- Scheduling ----

    fun schedule(upload: UploadConfig) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(
                when {
                    upload.provider == UploadProvider.NONE -> NetworkType.NOT_REQUIRED
                    upload.requireUnmetered -> NetworkType.UNMETERED
                    else -> NetworkType.CONNECTED
                },
            )
            .setRequiresCharging(upload.requireCharging)
            .setRequiresBatteryNotLow(upload.requireBatteryNotLow)
            .setRequiresDeviceIdle(upload.requireDeviceIdle)
            .build()
        val request = PeriodicWorkRequestBuilder<UploadWorker>(upload.intervalMinutes.toLong().coerceAtLeast(15), TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(graph.context).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    /** Runs once as soon as there is a network, ignoring the other policy constraints. */
    fun uploadNow() {
        val request = OneTimeWorkRequestBuilder<UploadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(graph.context).enqueueUniqueWork(NOW, ExistingWorkPolicy.REPLACE, request)
    }

    companion object {
        private const val TAG = "Uploads"
        private const val STATUS = "upload-status"
        private const val MANIFEST = "upload-manifest"
        private const val PERIODIC = "upload-periodic"
        private const val NOW = "upload-now"
        private const val ROOT_PREFIX = "@root/"

        fun providerName(provider: UploadProvider) = when (provider) {
            UploadProvider.NONE -> "no destination"
            UploadProvider.DROPBOX -> "Dropbox"
        }

        fun mimeType(path: String) = when {
            path.endsWith(".md") -> "text/markdown"
            path.endsWith(".json") -> "application/json"
            else -> "text/plain" // JSONL: plain text previews and indexes best in Dropbox.
        }

        /** Root documents are generated, not files; their content hash stands in for a modification time. */
        private fun contentHash(bytes: ByteArray): Long =
            MessageDigest.getInstance("SHA-256").digest(bytes).take(8).fold(0L) { acc, b -> (acc shl 8) or (b.toLong() and 0xff) }
    }
}

class UploadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = when (applicationContext.graph.uploads.run()) {
        Uploads.Outcome.SUCCESS -> Result.success()
        Uploads.Outcome.RETRY -> if (runAttemptCount < 5) Result.retry() else Result.failure()
        Uploads.Outcome.FAILED -> Result.failure()
    }
}
