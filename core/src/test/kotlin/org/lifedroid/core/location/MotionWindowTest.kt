package org.lifedroid.core.location

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MotionWindowTest {
    @Test
    fun `quiet period expires and new motion extends it`() {
        val window = MotionWindow(180_000)
        assertFalse(window.isMoving(0))
        window.detected(1_000)
        assertTrue(window.isMoving(180_999))
        window.detected(180_999)
        assertTrue(window.isMoving(181_000))
        assertFalse(window.isMoving(360_999))
        window.detected(400_000)
        assertTrue(window.isMoving(400_000))
    }
}
