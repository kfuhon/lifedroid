package org.lifedroid.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import org.lifedroid.core.config.ConfigCodec
import org.lifedroid.core.config.LifeDroidConfig
import org.lifedroid.core.log.FolderDocs

/**
 * Some files under docs/ are generated from code so they cannot drift. This test fails when they
 * are out of date. Regenerate them with:
 *
 *     ./gradlew :core:test -Plifedroid.updateDocs=true
 */
class GeneratedDocsTest {
    private val docs = File(System.getProperty("lifedroid.docsDir") ?: "../docs")
    private val update = System.getProperty("lifedroid.updateDocs") == "true"

    private fun check(name: String, expected: String) {
        val file = File(docs, name)
        if (update) file.writeText(expected)
        assertEquals(expected, file.takeIf { it.exists() }?.readText(), "docs/$name is out of date; regenerate it (see GeneratedDocsTest).")
    }

    @Test
    fun `default configuration example`() = check("default-config.json", ConfigCodec.encode(LifeDroidConfig()) + "\n")

    @Test
    fun `data format reference`() = check("DATA_FORMAT.md", FolderDocs.readme("LifeDroid"))

    @Test
    fun `json schema`() = check("schema.json", FolderDocs.schema())
}
