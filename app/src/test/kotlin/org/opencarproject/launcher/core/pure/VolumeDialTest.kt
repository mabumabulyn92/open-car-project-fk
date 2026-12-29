package org.opencarproject.launcher.core.pure

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VolumeDialTest {

    private val dial = VolumeDial(max = 15).apply { read(5, 0) }

    @Test
    fun `rapid presses add up and only the last level is sent, once`() {
        repeat(3) { dial.press(1, 10_000L + it) }
        assertEquals(8, dial.level)
        assertEquals(8, dial.takeUnsent())
        assertNull(dial.takeUnsent())
    }

    @Test
    fun `an old level read after a press doesn't bring the figure back`() {
        dial.press(1, 10_000)
        assertEquals(900L, dial.read(5, 10_100))
        assertEquals(6, dial.level)
        dial.press(1, 10_200)
        assertEquals(7, dial.level)
        // Settled: whatever the stereo says is the truth, also if it didn't obey.
        assertNull(dial.read(5, 11_200))
        assertEquals(5, dial.level)
    }

    @Test
    fun `a press while the one before is being sent is sent next`() {
        dial.press(1, 10_000)
        assertEquals(6, dial.takeUnsent())
        dial.press(1, 10_050)
        dial.read(6, 10_060)
        assertEquals(7, dial.level)
        assertEquals(7, dial.takeUnsent())
    }

    @Test
    fun `stays between 0 and the maximum`() {
        repeat(20) { dial.press(1, 10_000) }
        assertEquals(15, dial.level)
        dial.press(-1, 10_000)
        assertEquals(14, dial.level)
        repeat(20) { dial.press(-1, 10_000) }
        assertEquals(0, dial.level)
        dial.read(40, 20_000)
        assertEquals(15, dial.level)
    }

    @Test
    fun `follows the steering wheel`() {
        assertNull(dial.read(9, 10_000))
        assertEquals(9, dial.level)
        assertNull(dial.takeUnsent())
    }

    @Test
    fun `without an answer there is no level and nothing to press`() {
        dial.read(null, 10_000)
        assertNull(dial.level)
        dial.press(1, 10_100)
        assertNull(dial.level)
        assertNull(dial.takeUnsent())
    }
}
