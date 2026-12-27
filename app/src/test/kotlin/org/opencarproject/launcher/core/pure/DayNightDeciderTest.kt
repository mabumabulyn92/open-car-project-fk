package org.opencarproject.launcher.core.pure

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DayNightDeciderTest {

    @Test
    fun `the first reading applies at once`() {
        assertTrue(DayNightDecider().update(wantsNight = true, nowMs = 5_000))
        assertFalse(DayNightDecider().update(wantsNight = false, nowMs = 5_000))
    }

    @Test
    fun `a short tunnel doesn't change the theme`() {
        val decider = DayNightDecider()
        assertFalse(decider.update(false, 0))
        for (t in 2_000L..12_000L step 2_000) assertFalse(decider.update(true, t))
        assertFalse(decider.update(false, 14_000))
        // The wait starts over: the earlier tunnel doesn't count.
        assertFalse(decider.update(true, 16_000))
        assertFalse(decider.update(true, 30_000))
        assertTrue(decider.update(true, 31_000))
    }

    @Test
    fun `waking up after being parked applies at once`() {
        val decider = DayNightDecider()
        assertFalse(decider.update(false, 1_000))
        assertTrue(decider.update(true, 3_600_000))
    }

    @Test
    fun `headlights win, then the sun, then the clock`() {
        assertTrue(DayNightDecider.wantsNight(headlightsOn = true, sunUp = true, hour = 12))
        assertFalse(DayNightDecider.wantsNight(headlightsOn = false, sunUp = true, hour = 23))
        assertTrue(DayNightDecider.wantsNight(headlightsOn = false, sunUp = false, hour = 12))
        assertTrue(DayNightDecider.wantsNight(headlightsOn = false, sunUp = null, hour = 6))
        assertFalse(DayNightDecider.wantsNight(headlightsOn = false, sunUp = null, hour = 7))
        assertTrue(DayNightDecider.wantsNight(headlightsOn = false, sunUp = null, hour = 19))
    }
}
