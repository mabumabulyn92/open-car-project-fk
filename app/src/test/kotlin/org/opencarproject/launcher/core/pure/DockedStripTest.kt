package org.opencarproject.launcher.core.pure

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DockedStripTest {

    private fun buttons(gap: Int) = DockedStrip.hasButtons(gap, height = 52, maxBar = 96)
    private fun twice(width: Int, height: Int, reserved: Int) =
        DockedStrip.takesTwice(width, height, panelA = 1920, panelB = 1200, reserved = reserved)

    @Test
    fun `half is reserved only where the area is taken twice`() {
        assertEquals(52, DockedStrip.reserve(52, takesTwice = false))
        assertEquals(26, DockedStrip.reserve(52, takesTwice = true))
    }

    @Test
    fun `both halves of an odd height leave no row under the bar`() = assertEquals(27, DockedStrip.reserve(53, takesTwice = true))

    @Test
    fun `a display that lost the reserved area takes it twice`() {
        assertTrue(twice(1920, 1200 - 89, reserved = 89))
        assertTrue(twice(1200, 1920 - 89, reserved = 89))
    }

    @Test
    fun `a whole display, or one of another size, does not`() {
        assertFalse(twice(1920, 1200, reserved = 89))
        assertFalse(twice(1920, 1200, reserved = 0))
        assertFalse(twice(1920, 1080, reserved = 89))
        assertFalse(twice(1280, 800 - 89, reserved = 89))
    }

    @Test
    fun `buttons are seen with and without a reservation`() {
        assertTrue(buttons(gap = 48))
        assertTrue(buttons(gap = 26 + 48))
        assertTrue(buttons(gap = 52 + 48))
    }

    @Test
    fun `a reservation alone or a keyboard are not buttons`() {
        assertFalse(buttons(gap = 0))
        assertFalse(buttons(gap = 26))
        assertFalse(buttons(gap = 52))
        assertFalse(buttons(gap = 376))
    }
}
