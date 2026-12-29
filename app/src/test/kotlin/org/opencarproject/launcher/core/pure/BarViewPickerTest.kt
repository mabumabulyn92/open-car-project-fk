package org.opencarproject.launcher.core.pure

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.opencarproject.launcher.core.model.BarView
import org.opencarproject.launcher.core.model.BarView.CLIMATE
import org.opencarproject.launcher.core.model.BarView.CLOCK
import org.opencarproject.launcher.core.model.BarView.PLAYER
import org.opencarproject.launcher.core.model.BarView.ROUTE
import org.opencarproject.launcher.core.model.BarView.SPEED
import org.opencarproject.launcher.core.model.BarView.VOLUME
import org.opencarproject.launcher.core.model.BarView.WEATHER
import org.opencarproject.launcher.core.pure.BarViewPicker.Pick

class BarViewPickerTest {

    private val picker = BarViewPicker()
    private val both = setOf(CLIMATE, CLOCK)
    private val all = setOf(CLIMATE, CLOCK, PLAYER)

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
    fun `a turn and a climate change take each other's place, then the chosen view is back`() {
        val views = setOf(CLIMATE, ROUTE, SPEED)
        pick(0, views)
        picker.next(views, 1_000)
        picker.next(views, 2_000)
        assertEquals(SPEED, pick(2_000, views).view)
        picker.notice(CLIMATE, BarViewPicker.CLIMATE_NOTICE_MS, 10_000)
        assertEquals(Pick(CLIMATE, 15_000), pick(10_000, views))
        picker.notice(ROUTE, BarViewPicker.TURN_NOTICE_MS, 12_000)
        assertEquals(Pick(ROUTE, 20_000), pick(12_000, views))
        assertEquals(Pick(SPEED, null), pick(20_000, views))
    }

    @Test
    fun `the speed gives way without a measurement and is back with the next one`() {
        val views = setOf(CLIMATE, SPEED)
        pick(0, views)
        picker.next(views, 1_000)
        assertEquals(SPEED, pick(1_000, views).view)
        assertEquals(CLIMATE, pick(5_000, setOf(CLIMATE)).view)
        assertEquals(SPEED, pick(9_000, views).view)
    }

    @Test
    fun `a weather warning shows for 8 seconds, over the volume being changed too`() {
        val views = setOf(CLIMATE, WEATHER, VOLUME)
        pick(0, views)
        picker.next(views, 1_000)
        picker.next(views, 2_000)
        picker.touched(9_000)
        picker.notice(VOLUME, BarViewPicker.VOLUME_NOTICE_MS, 9_000)
        assertEquals(VOLUME, pick(9_000, views).view)
        picker.notice(WEATHER, BarViewPicker.WARNING_NOTICE_MS, 9_500)
        assertEquals(Pick(VOLUME, 10_000), pick(9_500, views))
        assertEquals(Pick(WEATHER, 17_500), pick(10_000, views))
        assertEquals(Pick(VOLUME, null), pick(17_500, views))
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
    fun `a button pressed as the notice ends keeps the view, and the next one works at once`() {
        pick(0, climateOn = false)
        picker.notice(CLIMATE, 5_000, nowMs = 1_000)
        pick(1_000, climateOn = false)
        picker.touched(5_900)
        picker.notice(CLIMATE, 5_000, nowMs = 5_900)
        assertEquals(Pick(CLIMATE, 10_900), pick(5_900, climateOn = false))
        assertFalse(picker.justChanged(5_900))
        // The car's answer.
        picker.notice(CLIMATE, 5_000, nowMs = 6_200)
        assertEquals(Pick(CLIMATE, 11_200), pick(6_200, climateOn = false))
        assertEquals(CLOCK, pick(11_200, climateOn = false).view)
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
        picker.next(both, 500)
        assertEquals(CLOCK, pick(500).view)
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
        pick(0, climateOn = false)
        picker.next(both, 500)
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
        assertEquals(setOf(CLIMATE), BarViewPicker.showable(setOf(CLIMATE, PLAYER)) { it != PLAYER })
        assertEquals(emptySet<BarView>(), BarViewPicker.showable(setOf(PLAYER)) { it != PLAYER })
    }

    @Test
    fun `the clock takes the place of a climate the car doesn't have`() {
        assertEquals(setOf(CLOCK), BarViewPicker.showable(setOf(CLIMATE)) { it != CLIMATE })
        assertEquals(setOf(CLOCK, PLAYER), BarViewPicker.showable(setOf(CLIMATE, PLAYER)) { it != CLIMATE })
    }

    @Test
    fun `music brings the player, which gives way a while after it stops`() {
        assertEquals(CLIMATE, pick(0, all).view)
        picker.musicStarted(10_000)
        assertEquals(Pick(PLAYER, null), pick(10_000, all))
        picker.musicStopped(20_000)
        assertEquals(Pick(PLAYER, 35_000), pick(20_000, all))
        assertEquals(Pick(PLAYER, 35_000), pick(34_999, all))
        assertEquals(Pick(CLIMATE, null), pick(35_000, all))
        picker.musicStarted(50_000)
        assertEquals(PLAYER, pick(50_000, all).view)
    }

    @Test
    fun `music that goes on in time keeps the player`() {
        pick(0, all)
        picker.musicStarted(0)
        picker.musicStopped(10_000)
        picker.musicStarted(20_000)
        assertEquals(Pick(PLAYER, null), pick(40_000, all))
    }

    @Test
    fun `the player gives way to what the driver had chosen before`() {
        pick(0, all)
        picker.next(all, 1_000)
        picker.musicStarted(10_000)
        assertEquals(PLAYER, pick(10_000, all).view)
        picker.musicStopped(20_000)
        assertEquals(CLOCK, pick(35_000, all).view)
    }

    @Test
    fun `a tap wins over the player until music starts again, not between two tracks`() {
        pick(0, all)
        picker.musicStarted(1_000)
        pick(1_000, all)
        picker.next(all, 2_000)
        assertEquals(CLIMATE, pick(2_000, all).view)
        picker.musicStopped(60_000)
        picker.musicStarted(60_500)
        assertEquals(CLIMATE, pick(60_500, all).view)
        picker.musicStopped(70_000)
        picker.musicStarted(73_000)
        assertEquals(PLAYER, pick(73_000, all).view)
    }

    @Test
    fun `a paused player chosen by a tap stays`() {
        pick(0, all)
        picker.musicStarted(0)
        pick(0, all)
        picker.musicStopped(10_000)
        // Away and back before the time is up.
        for (tap in 1..3) {
            picker.next(all, 10_000L + tap * 1_000)
            pick(10_000L + tap * 1_000, all)
        }
        assertEquals(Pick(PLAYER, null), pick(60_000, all))
    }

    @Test
    fun `music at start-up brings the player at once`() {
        picker.musicStopped(100)
        assertEquals(CLIMATE, pick(100, all).view)
        picker.musicStarted(200)
        assertEquals(PLAYER, pick(200, all).view)
    }

    @Test
    fun `a climate change never takes the player's place`() {
        pick(0, all)
        picker.musicStarted(1_000)
        pick(1_000, all)
        assertFalse(picker.climateChanged(all, 5_000))
        assertEquals(Pick(PLAYER, null), pick(5_000, all))
        // Paused, while it is still there.
        picker.musicStopped(6_000)
        assertFalse(picker.climateChanged(all, 7_000))
        assertEquals(PLAYER, pick(7_000, all).view)
        assertEquals(CLIMATE, pick(21_000, all).view)
    }

    @Test
    fun `music that starts during a climate change brings the player at once`() {
        pick(0, all, climateOn = false)
        assertTrue(picker.climateChanged(all, 1_000))
        assertEquals(CLIMATE, pick(1_000, all, climateOn = false).view)
        picker.musicStarted(2_000)
        assertEquals(Pick(PLAYER, null), pick(2_000, all, climateOn = false))
    }

    @Test
    fun `a climate change leaves the driver's choice and other notices alone`() {
        val views = setOf(CLIMATE, CLOCK, ROUTE)
        pick(0, views)
        picker.next(views, 1_000)
        assertFalse(picker.climateChanged(views, 5_000))
        assertEquals(Pick(CLOCK, null), pick(5_000, views))
        picker.notice(ROUTE, BarViewPicker.TURN_NOTICE_MS, 6_000)
        assertFalse(picker.climateChanged(views, 7_000))
        assertEquals(Pick(ROUTE, 14_000), pick(7_000, views))
    }

    @Test
    fun `at rest a climate change shows in the bar`() {
        pick(0, climateOn = false)
        assertTrue(picker.climateChanged(both, 1_000))
        assertEquals(Pick(CLIMATE, 6_000), pick(1_000, climateOn = false))
    }

    @Test
    fun `a player that is gone gives way at once`() {
        pick(0, all)
        picker.musicStarted(0)
        assertEquals(PLAYER, pick(0, all).view)
        assertEquals(CLIMATE, pick(1_000, both).view)
    }
}
