package org.lifedroid.core.upload

import java.time.LocalDate
import kotlinx.serialization.Serializable
import org.lifedroid.core.config.StorageConfig
import org.lifedroid.core.log.LogLayout

/** A file in the local device folder. */
data class LocalFile(val path: String, val size: Long, val modifiedMillis: Long)

/**
 * What has been uploaded. Keyed by path relative to the local device folder.
 *
 * Log files grow during their day and are re-uploaded (overwritten) whenever they changed.
 * Comparing size and modification time is enough because files are only ever appended to.
 */
@Serializable
data class UploadManifest(
    /** Destination the entries refer to, for example "dropbox:/LifeDroid/pixel". A change invalidates them. */
    val destination: String = "",
    val entries: Map<String, Entry> = emptyMap(),
) {
    @Serializable
    data class Entry(
        val size: Long,
        val modifiedMillis: Long,
        /** Provider-specific id of the remote file, if the provider needs one to update it. */
        val remoteId: String? = null,
    )

    fun isUploaded(file: LocalFile): Boolean =
        entries[file.path]?.let { it.size == file.size && it.modifiedMillis == file.modifiedMillis } == true

    fun with(file: LocalFile, remoteId: String?): UploadManifest =
        copy(entries = entries + (file.path to Entry(file.size, file.modifiedMillis, remoteId)))

    fun without(paths: Collection<String>): UploadManifest = copy(entries = entries - paths.toSet())

    /** Returns a manifest for [destination], discarding entries if it changed. */
    fun forDestination(destination: String): UploadManifest =
        if (this.destination == destination) this else UploadManifest(destination)
}

object UploadPlanner {

    /** Files that need to be uploaded, oldest day first so that complete days land first. */
    fun pending(files: List<LocalFile>, manifest: UploadManifest): List<LocalFile> =
        files.filterNot(manifest::isUploaded).sortedWith(compareBy({ LogLayout.dayOf(it.path) ?: LocalDate.MAX }, { it.path }))

    /**
     * Local files that may be deleted under the retention policy.
     *
     * Files of [today] and the day before are never deleted, so late writes and time-zone changes
     * cannot lose data. Files outside day folders (device info) are never deleted.
     */
    fun expired(
        files: List<LocalFile>,
        manifest: UploadManifest,
        storage: StorageConfig,
        uploadsEnabled: Boolean,
        today: LocalDate,
    ): List<LocalFile> {
        val protectedFrom = today.minusDays(1)
        return files.filter { file ->
            val day = LogLayout.dayOf(file.path) ?: return@filter false
            if (!day.isBefore(protectedFrom)) return@filter false
            val uploaded = uploadsEnabled && manifest.isUploaded(file)
            val age = java.time.temporal.ChronoUnit.DAYS.between(day, today)
            when {
                uploaded -> storage.retentionDays > 0 && age > storage.retentionDays
                else -> storage.maxUnuploadedDays > 0 && age > storage.maxUnuploadedDays
            }
        }
    }
}
