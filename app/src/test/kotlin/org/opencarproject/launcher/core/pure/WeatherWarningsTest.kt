package org.opencarproject.launcher.core.pure

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.opencarproject.launcher.core.model.HourForecast
import org.opencarproject.launcher.core.model.Weather
import org.opencarproject.launcher.core.model.WeatherCondition
import org.opencarproject.launcher.core.model.WeatherWarning
import org.opencarproject.launcher.core.model.WeatherWarningKind

class WeatherWarningsTest {

    private val hour = 3_600L

    /** 10 minutes past an hour. */
    private val now = 100 * hour + 600

    /** Forecast for `100 + inHours` o'clock. */
    private fun at(inHours: Int, celsius: Double = 15.0, condition: WeatherCondition = WeatherCondition.CLOUDY, chance: Int? = 0, mm: Double = 0.0, freezing: Boolean = false) =
        HourForecast((100 + inHours) * hour, celsius, condition, freezing, chance, mm)

    private fun weather(vararg hours: HourForecast, condition: WeatherCondition = WeatherCondition.CLOUDY, ageMs: Long = 0) =
        Weather(15.0, condition, isDay = true, city = null, fetchedAtMs = now * 1000 - ageMs, hours = hours.toList())

    private fun next(weather: Weather) = WeatherWarnings.next(weather, now * 1000)

    private fun rain(inHours: Int, chance: Int? = 80) = at(inHours, condition = WeatherCondition.RAIN, chance = chance, mm = 1.0)

    @Test
    fun `dry hours warn of nothing`() {
        assertNull(next(weather(at(0), at(1), at(2), at(3))))
        assertNull(next(weather()))
    }

    @Test
    fun `rain is announced for when it starts, an hour before its reading`() {
        // Fell between 101 and 102 o'clock; it is 100:10, so in about an hour.
        val warning = next(weather(at(0), at(1), rain(2)))!!
        assertEquals(WeatherWarningKind.RAIN, warning.kind)
        assertEquals(1, warning.inHours)
    }

    @Test
    fun `rain within the hour in progress is soon`() {
        assertEquals(0, next(weather(at(0), rain(1)))!!.inHours)
    }

    @Test
    fun `unlikely, tiny or far away rain isn't announced`() {
        assertNull(next(weather(rain(2, chance = 30))))
        assertNull(next(weather(at(2, chance = 90, mm = 0.1))))
        assertNull(next(weather(rain(5))))
    }

    @Test
    fun `an unknown chance counts as likely`() {
        assertEquals(WeatherWarningKind.RAIN, next(weather(rain(2, chance = null)))?.kind)
    }

    @Test
    fun `nothing to announce when it is already raining`() {
        assertNull(next(weather(rain(1), rain(2), condition = WeatherCondition.RAIN)))
    }

    @Test
    fun `snow and storms have their own name`() {
        assertEquals(WeatherWarningKind.SNOW, next(weather(at(2, celsius = 3.0, condition = WeatherCondition.SNOW, chance = 70, mm = 0.5)))?.kind)
        assertEquals(WeatherWarningKind.STORM, next(weather(at(2, condition = WeatherCondition.THUNDERSTORM, chance = 70, mm = 5.0)))?.kind)
    }

    @Test
    fun `cold after rain is possible ice, cold and dry isn't`() {
        assertEquals(WeatherWarningKind.ICE, next(weather(at(-3, mm = 0.4), at(0, celsius = 2.0), at(1, celsius = 0.5)))?.kind)
        assertNull(next(weather(at(-3), at(0, celsius = -4.0), at(1, celsius = -5.0))))
        // The rain was yesterday.
        assertNull(next(weather(at(-20, mm = 4.0), at(0, celsius = -4.0))))
    }

    @Test
    fun `possible ice starts at 1 degree`() {
        assertEquals(WeatherWarningKind.ICE, next(weather(at(0, celsius = 1.0, mm = 0.1)))?.kind)
        assertNull(next(weather(at(0, celsius = 1.1, mm = 0.1))))
    }

    @Test
    fun `freezing rain is ice and goes before rain, even while it rains`() {
        val hours = arrayOf(rain(1), at(2, celsius = 1.8, condition = WeatherCondition.RAIN, chance = 90, mm = 1.0, freezing = true))
        assertEquals(WeatherWarningKind.ICE, next(weather(*hours))?.kind)
        assertEquals(WeatherWarningKind.ICE, next(weather(*hours, condition = WeatherCondition.RAIN))?.kind)
    }

    @Test
    fun `an old forecast is silent`() {
        assertNull(next(weather(rain(2), ageMs = WeatherWarnings.MAX_AGE_MS + 1)))
        // Clock set back since: its age is unknown.
        assertNull(next(weather(rain(2), ageMs = -60_000)))
    }

    @Test
    fun `an update that moves the rain a little is the same event`() {
        val first = WeatherWarning(WeatherWarningKind.RAIN, now + hour, 1)
        assertTrue(WeatherWarnings.isSameEvent(first, first.copy(atSeconds = now + 2 * hour)))
        assertFalse(WeatherWarnings.isSameEvent(first, first.copy(kind = WeatherWarningKind.ICE)))
        assertFalse(WeatherWarnings.isSameEvent(first, first.copy(atSeconds = now + 9 * hour)))
    }
}
