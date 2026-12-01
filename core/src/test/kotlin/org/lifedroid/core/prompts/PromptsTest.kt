package org.lifedroid.core.prompts

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.lifedroid.core.config.LifeDroidConfig
import org.lifedroid.core.config.UploadConfig
import org.lifedroid.core.config.UploadProvider

class PromptsTest {
    private val context = PromptContext.from(
        LifeDroidConfig(upload = UploadConfig(provider = UploadProvider.DROPBOX, rootFolder = "LifeDroid")),
        "pixel-9", "Asia/Tokyo",
    )

    @Test
    fun `ids are unique`() {
        assertEquals(Prompts.all.size, Prompts.byId.size)
    }

    @Test
    fun `prompts mention the actual folder and contain no unresolved templates`() {
        for (prompt in Prompts.all) {
            val text = prompt.render(context)
            assertTrue("/LifeDroid" in text, prompt.id)
            assertTrue("pixel-9" in text, prompt.id)
            assertFalse("\${" in text, prompt.id)
        }
    }

    @Test
    fun `enabled streams follow the configuration`() {
        val c = LifeDroidConfig()
        assertTrue("notifications" in PromptContext.from(c, "d", "UTC").enabledStreams)
        assertTrue("location" in PromptContext.from(c, "d", "UTC").enabledStreams)
        val off = c.copy(collectors = c.collectors.copy(notifications = c.collectors.notifications.copy(enabled = false)))
        assertFalse("notifications" in PromptContext.from(off, "d", "UTC").enabledStreams)
    }
}
