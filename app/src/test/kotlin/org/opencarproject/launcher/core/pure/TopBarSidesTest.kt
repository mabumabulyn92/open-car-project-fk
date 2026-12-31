package org.opencarproject.launcher.core.pure

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.opencarproject.launcher.core.model.CarSignalsPosition
import org.opencarproject.launcher.core.model.LauncherSettings
import org.opencarproject.launcher.core.model.WeatherPosition
import org.opencarproject.launcher.core.model.WeatherPosition.CENTER
import org.opencarproject.launcher.core.model.WeatherPosition.LEFT
import org.opencarproject.launcher.core.model.WeatherPosition.RIGHT

class TopBarSidesTest {

    @Test
    fun withoutAChoice_goesOppositeTheWeather() {
        assertEquals(RIGHT, TopBarSides.speedometer(null, LEFT))
        assertEquals(RIGHT, TopBarSides.speedometer(null, CENTER))
        assertEquals(LEFT, TopBarSides.speedometer(null, RIGHT))
    }

    @Test
    fun neverSharesTheWeathersSpot() {
        for (weather in WeatherPosition.entries) for (chosen in WeatherPosition.entries + null) {
            assertNotEquals(weather, TopBarSides.speedometer(chosen, weather))
            for (target in WeatherPosition.entries) {
                val moved = TopBarSides.weatherAfterMovingSpeedometer(target, chosen, weather)
                assertEquals(target, TopBarSides.speedometer(target, moved))
                val dial = TopBarSides.speedometerAfterMovingWeather(target, chosen, weather)
                assertNotEquals(target, TopBarSides.speedometer(dial, target))
            }
        }
    }

    @Test
    fun movingOntoTheOther_swapsThem() {
        assertEquals(RIGHT, TopBarSides.weatherAfterMovingSpeedometer(LEFT, null, LEFT))
        assertEquals(LEFT, TopBarSides.weatherAfterMovingSpeedometer(CENTER, null, LEFT))
        assertEquals(LEFT, TopBarSides.speedometerAfterMovingWeather(CENTER, CENTER, LEFT))
        assertEquals(CENTER, TopBarSides.speedometerAfterMovingWeather(RIGHT, CENTER, LEFT))
        assertNull(TopBarSides.speedometerAfterMovingWeather(RIGHT, null, LEFT))
    }

    private val bar = 0f to 1000f

    @Test
    fun beside_goesNextToWhatIsOnItsSide() {
        assertEquals(0f, TopBarSides.beside(bar, listOf(0f to 0f), 100f, left = true, margin = 10f))
        assertEquals(900f, TopBarSides.beside(bar, emptyList(), 100f, left = false, margin = 10f))
        assertEquals(210f, TopBarSides.beside(bar, listOf(0f to 200f), 100f, left = true, margin = 10f))
        assertEquals(590f, TopBarSides.beside(bar, listOf(700f to 1000f), 100f, left = false, margin = 10f))
    }

    @Test
    fun beside_withoutRoom_goesToTheOtherSide() {
        val sides = listOf(0f to 400f, 440f to 560f)
        assertEquals(900f, TopBarSides.beside(bar, sides, 100f, left = true, margin = 10f))
        // No room at either side: the chosen one.
        assertEquals(410f, TopBarSides.beside(bar, sides + listOf(600f to 1000f), 100f, left = true, margin = 10f))
    }

    @Test
    fun carSignals_withoutTheDockedBar_goToTheTop() {
        val off = LauncherSettings(barGearLever = true, carSignalsPosition = CarSignalsPosition.BOTTOM_LEFT)
        assertEquals(CarSignalsPosition.TOP_LEFT, off.carSignalsPlace)
        val docked = off.copy(climateBar = true, climateBarEverywhere = true, climateBarDocked = true)
        assertEquals(CarSignalsPosition.BOTTOM_LEFT, docked.carSignalsPlace)
        assertEquals(false, docked.carSignalsOnTop)
        assertEquals(false, LauncherSettings().carSignalsOnTop)
    }
}
