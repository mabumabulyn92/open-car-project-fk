package org.opencarproject.launcher.core.pure

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedAlertTest {

    @Test
    fun `needs two seconds above the margin`() {
        val alert = SpeedAlert()
        assertFalse(alert.update(125f, 120, 0))
        assertFalse(alert.update(125f, 120, 1_900))
        assertTrue(alert.update(125f, 120, 2_000))
    }

    @Test
    fun `driving at the speed or a little over never warns`() {
        val alert = SpeedAlert()
        for (t in 0L..20_000L step 1_000) assertFalse(alert.update(if (t % 2_000 == 0L) 120f else 123f, 120, t))
    }

    @Test
    fun `a dip inside the margin starts the wait over`() {
        val alert = SpeedAlert()
        assertFalse(alert.update(125f, 120, 0))
        assertFalse(alert.update(122f, 120, 1_000))
        assertFalse(alert.update(125f, 120, 2_000))
        assertFalse(alert.update(125f, 120, 3_000))
        assertTrue(alert.update(125f, 120, 4_000))
    }

    @Test
    fun `stays on inside the margin and goes off at the speed`() {
        val alert = SpeedAlert()
        alert.update(130f, 120, 0)
        assertTrue(alert.update(130f, 120, 2_500))
        assertTrue(alert.update(122f, 120, 3_000))
        assertFalse(alert.update(120f, 120, 3_500))
        assertFalse(alert.update(122f, 120, 4_000))
    }

    @Test
    fun `losing the signal clears it`() {
        val alert = SpeedAlert()
        alert.update(130f, 120, 0)
        assertTrue(alert.update(130f, 120, 2_000))
        assertFalse(alert.update(0f, 120, 7_000))
    }
}
