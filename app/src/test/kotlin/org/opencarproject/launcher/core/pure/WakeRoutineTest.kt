package org.opencarproject.launcher.core.pure

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.opencarproject.launcher.core.pure.WakeRoutine.Sleep
import org.opencarproject.launcher.core.pure.WakeRoutine.Wake

class WakeRoutineTest {

    private val hour = 3_600_000L

    private fun on(sleep: Sleep, now: Long, playing: Boolean = false) = WakeRoutine.onScreenOn(sleep, bootCount = 4, nowMs = now, playing = playing)

    private fun start(sleep: Sleep, now: Long, screenOn: Boolean = true) =
        WakeRoutine.onProcessStart(sleep, bootCount = 4, nowMs = now, screenOn = screenOn, playing = false)

    @Test
    fun `the car starts when the screen comes on after a while`() {
        assertEquals(Wake.STARTED, on(Sleep(4, 10 * hour), 18 * hour))
        assertEquals(Wake.STARTED, on(Sleep(4, 0), WakeRoutine.MIN_SLEEP_MS))
    }

    @Test
    fun `turning the screen off for a moment isn't a start`() {
        assertEquals(Wake.SHORT_SLEEP, on(Sleep(4, 0), WakeRoutine.MIN_SLEEP_MS - 1))
    }

    @Test
    fun `music playing with the screen off means that the car was in use`() {
        assertEquals(Wake.ALREADY_PLAYING, on(Sleep(4, 0), 2 * hour, playing = true))
    }

    @Test
    fun `a screen that wasn't off wakes nothing`() {
        assertNull(on(Sleep(4, null), 2 * hour))
        assertNull(on(Sleep(null, null), 2 * hour))
    }

    @Test
    fun `times from another boot say nothing about now`() {
        assertNull(on(Sleep(3, 1 * hour), 2 * hour))
        assertNull(on(Sleep(4, 5 * hour), 2 * hour))
    }

    @Test
    fun `a boot is a start, once`() {
        assertEquals(Wake.STARTED, start(Sleep(3, 9 * hour), 40_000))
        assertEquals("first use ever", Wake.STARTED, start(Sleep(null, null), 40_000))
        assertNull("restarted right after the boot", start(Sleep(4, null), 60_000))
    }

    @Test
    fun `an update or a crash isn't a start`() {
        assertNull(start(Sleep(4, null), 5 * hour))
        assertNull("first run after installing", start(Sleep(null, null), 5 * hour))
    }

    @Test
    fun `a process closed while asleep still sees the start`() {
        assertEquals(Wake.STARTED, start(Sleep(4, 1 * hour), 9 * hour))
        assertNull("still asleep", start(Sleep(4, 1 * hour), 9 * hour, screenOn = false))
    }

    @Test
    fun `the volume is only ever lowered`() {
        assertEquals(9, WakeRoutine.lowerTo(30, current = 25, max = 32))
        assertNull(WakeRoutine.lowerTo(30, current = 9, max = 32))
        assertNull(WakeRoutine.lowerTo(30, current = 0, max = 32))
        assertEquals("never silent", 1, WakeRoutine.lowerTo(5, current = 10, max = 15))
    }
}
