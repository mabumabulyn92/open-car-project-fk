package org.opencarproject.launcher.core.pure

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FreshSpeedTest {

    private val speed = FreshSpeed()

    @Test
    fun `unknown until measured`() = assertNull(speed.at(0))

    @Test
    fun `the first measurement shows whole and the next ones smoothed`() {
        speed.measured(80f, 1_000)
        assertEquals(80f, speed.at(1_000))
        speed.measured(90f, 2_000)
        assertEquals(85f, speed.at(2_000))
    }

    @Test
    fun `without news it is unknown, never frozen nor zero`() {
        speed.measured(80f, 1_000)
        assertEquals(80f, speed.at(4_999))
        assertNull(speed.at(5_000))
        assertNull(speed.at(60_000))
    }

    @Test
    fun `after a gap the old speed doesn't count`() {
        speed.measured(100f, 1_000)
        speed.measured(40f, 30_000)
        assertEquals(40f, speed.at(30_000))
    }

    @Test
    fun `stopped is zero, not unknown`() {
        speed.measured(1.2f, 1_000)
        assertEquals(0f, speed.at(1_000))
    }
}
