package org.lifedroid.core.upload

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import org.lifedroid.core.config.StorageConfig

class UploadPlannerTest {
    private val today = LocalDate.of(2026, 12, 10)
    private fun file(day: String, name: String = "location.jsonl", size: Long = 10, mod: Long = 1) = LocalFile("${day.take(4)}/$day/$name", size, mod)

    @Test
    fun `pending excludes unchanged files and orders by day`() {
        val a = file("2026-12-09")
        val b = file("2026-12-08")
        val c = file("2026-12-10")
        val manifest = UploadManifest().with(a, null)
        assertEquals(listOf(b, c), UploadPlanner.pending(listOf(a, b, c), manifest))
        assertEquals(listOf(b, a.copy(size = 20), c), UploadPlanner.pending(listOf(a.copy(size = 20), b, c), manifest))
    }

    @Test
    fun `changing destination resets the manifest`() {
        val m = UploadManifest("dropbox:/A").with(file("2026-12-09"), null)
        assertEquals(m, m.forDestination("dropbox:/A"))
        assertEquals(UploadManifest("drive:/A"), m.forDestination("drive:/A"))
    }

    @Test
    fun `retention deletes old uploaded files only`() {
        val old = file("2026-11-01")
        val oldNotUploaded = file("2026-11-01", "battery.jsonl")
        val recent = file("2026-12-05")
        val manifest = UploadManifest().with(old, null).with(recent, null)
        val storage = StorageConfig(retentionDays = 7, maxUnuploadedDays = 0)
        assertEquals(listOf(old), UploadPlanner.expired(listOf(old, oldNotUploaded, recent), manifest, storage, true, today))
    }

    @Test
    fun `unuploaded retention and protection of recent days`() {
        val old = file("2026-11-01")
        val yesterday = file("2026-12-09")
        val storage = StorageConfig(retentionDays = 0, maxUnuploadedDays = 1)
        assertEquals(listOf(old), UploadPlanner.expired(listOf(old, yesterday), UploadManifest(), storage, false, today))
    }

    @Test
    fun `non day files are never deleted`() {
        val info = LocalFile("device.json", 1, 1)
        assertEquals(emptyList(), UploadPlanner.expired(listOf(info), UploadManifest(), StorageConfig(1, 1), false, today))
    }
}
