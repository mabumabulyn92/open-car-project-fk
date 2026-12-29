package org.opencarproject.launcher.core.pure

import org.junit.Assert.assertEquals
import org.junit.Test
import org.opencarproject.launcher.core.model.BarView
import org.opencarproject.launcher.core.model.BarView.CLIMATE
import org.opencarproject.launcher.core.model.BarView.CLOCK
import org.opencarproject.launcher.core.pure.BarViewPicker.Pick

class BarViewPickerTest {

    private val picker = BarViewPicker()
    private val both = setOf(CLIMATE, CLOCK)

    private fun pick(nowMs: Long, views: Set<BarView> = both, climateOn: Boolean = true) = picker.pick(views, climateOn, nowMs)

    @Test
    fun `only the climate never changes`() {
        val only = setOf(CLIMATE)
        assertEquals(Pick(CLIMATE, null), pick(0, only, climateOn = false))
        assertEquals(Pick(CLIMATE, null), pick(5_000, only, climateOn = true))
        picker.next(only, 6_000)
        assertEquals(Pick(CLIMATE, null), pick(6_000, only))
    }

    @Test
    fun `at rest the clock is there only while the climate is off`() {
        assertEquals(CLOCK, pick(0, climateOn = false).view)
        assertEquals(CLIMATE, pick(10, climateOn = true).view)
        assertEquals(CLOCK, pick(20, climateOn = false).view)
    }

    @Test
    fun `without anything to show there is still a clock`() {
        assertEquals(Pick(CLOCK, null), pick(0, emptySet()))
        picker.next(emptySet(), 1_000)
        assertEquals(CLOCK, pick(1_000, emptySet()).view)
    }

    @Test
    fun `a notice shows for its time and says when it ends`() {
        pick(0, climateOn = false)
        picker.notice(CLIMATE, 5_000, nowMs = 1_000)
        assertEquals(Pick(CLIMATE, 6_000), pick(1_000, climateOn = false))
        assertEquals(Pick(CLIMATE, 6_000), pick(5_999, climateOn = false))
        assertEquals(Pick(CLOCK, null), pick(6_000, climateOn = false))
    }

    @Test
    fun `the newest notice replaces the other, which doesn't come back`() {
        pick(0, climateOn = false)
        picker.notice(CLIMATE, 8_000, nowMs = 0)
        picker.notice(CLOCK, 5_000, nowMs = 1_000)
        assertEquals(Pick(CLOCK, 6_000), pick(1_000))
        assertEquals(Pick(CLOCK, null), pick(6_000, climateOn = false))
    }

    @Test
    fun `a tap goes through the views and wins over the rest`() {
        pick(0)
        picker.next(both, 1_000)
        assertEquals(Pick(CLOCK, null), pick(1_000))
        assertEquals(CLOCK, pick(60_000).view)
        picker.next(both, 61_000)
        assertEquals(CLIMATE, pick(61_000).view)
        assertEquals(CLIMATE, pick(90_000, climateOn = false).view)
    }

    @Test
    fun `a tap closes a notice`() {
        pick(0, climateOn = false)
        picker.notice(CLIMATE, 5_000, nowMs = 1_000)
        pick(1_000, climateOn = false)
        picker.next(both, 2_000)
        assertEquals(Pick(CLOCK, null), pick(2_000, climateOn = false))
    }

    @Test
    fun `the chosen view gives way to a notice and comes back`() {
        pick(0)
        picker.choose(CLOCK)
        assertEquals(CLOCK, pick(100).view)
        picker.notice(CLIMATE, 5_000, nowMs = 1_000)
        assertEquals(CLIMATE, pick(1_000).view)
        assertEquals(CLOCK, pick(6_000).view)
    }

    @Test
    fun `nothing changes by itself right after a touch`() {
        pick(0, climateOn = false)
        picker.touched(1_000)
        picker.notice(CLIMATE, 5_000, nowMs = 1_100)
        assertEquals(Pick(CLOCK, 2_000), pick(1_100, climateOn = false))
        picker.touched(1_900)
        assertEquals(Pick(CLOCK, 2_900), pick(2_000, climateOn = false))
        assertEquals(Pick(CLIMATE, 6_100), pick(2_900, climateOn = false))
    }

    @Test
    fun `a notice that ends under the finger is never shown`() {
        pick(0, climateOn = false)
        picker.touched(1_000)
        picker.notice(CLIMATE, 500, nowMs = 1_000)
        assertEquals(CLOCK, pick(1_000, climateOn = false).view)
        assertEquals(Pick(CLOCK, null), pick(2_000, climateOn = false))
    }

    @Test
    fun `a view without data leaves at once, even under the finger`() {
        pick(0)
        picker.touched(1_000)
        assertEquals(CLOCK, pick(1_100, setOf(CLOCK)).view)
    }

    @Test
    fun `a chosen view comes back with its data`() {
        pick(0)
        picker.choose(CLIMATE)
        assertEquals(CLOCK, pick(1_000, setOf(CLOCK)).view)
        assertEquals(CLIMATE, pick(2_000, climateOn = false).view)
    }

    @Test
    fun `a tap right after a change is ignored`() {
        pick(0, climateOn = false)
        picker.notice(CLIMATE, 5_000, nowMs = 1_000)
        pick(1_000, climateOn = false)
        picker.next(both, 1_399)
        assertEquals(CLIMATE, pick(1_399, climateOn = false).view)
        picker.next(both, 1_400)
        assertEquals(CLOCK, pick(1_400, climateOn = false).view)
    }

    @Test
    fun `the saved choice survives unknown names and is never empty`() {
        assertEquals(setOf(CLIMATE), BarViewPicker.fromNames(null))
        assertEquals(setOf(CLIMATE), BarViewPicker.fromNames(emptySet()))
        assertEquals(setOf(CLIMATE), BarViewPicker.fromNames(setOf("LYRICS")))
        assertEquals(setOf(CLOCK), BarViewPicker.fromNames(setOf("LYRICS", "CLOCK")))
    }

    @Test
    fun `only chosen views with data can be shown`() {
        assertEquals(setOf(CLIMATE), BarViewPicker.showable(emptySet()) { true })
        assertEquals(setOf(CLOCK), BarViewPicker.showable(both) { it != CLIMATE })
        assertEquals(emptySet<BarView>(), BarViewPicker.showable(setOf(CLIMATE)) { it != CLIMATE })
    }
}
