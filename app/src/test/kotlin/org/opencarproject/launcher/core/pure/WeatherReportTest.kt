package org.opencarproject.launcher.core.pure

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.opencarproject.launcher.core.model.WeatherCondition

class WeatherReportTest {

    private fun report(response: String) = WeatherReport(response, 19.4, -99.1, "Ciudad de México", 1_000L)

    private val full = """{"utc_offset_seconds":-21600,
        "current":{"time":7200,"temperature_2m":12.4,"weather_code":2,"is_day":0},
        "daily":{"time":[0,86400],"sunrise":[25000,111400],"sunset":[64000,150400]},
        "hourly":{"time":[3600,7200,10800,14400],"temperature_2m":[1.0,null,0.5,2.0],
          "precipitation_probability":[10,20,null,80],"precipitation":[0.0,0.1,0.3,1.2],"weather_code":[0,3,66,61]}}"""

    @Test
    fun `reads the current weather and the hours`() {
        val weather = report(full).toWeather()!!
        assertEquals(12.4, weather.celsius, 0.0)
        assertEquals(WeatherCondition.PARTLY_CLOUDY, weather.condition)
        assertFalse(weather.isDay)
        assertEquals(25_000L, weather.sunriseSeconds)
        assertEquals(1_000L, weather.fetchedAtMs)
        // The hour without a temperature is skipped; the rest stay aligned with their times.
        assertEquals(listOf(3_600L, 10_800L, 14_400L), weather.hours.map { it.timeSeconds })
        assertTrue(weather.hours[1].freezing)
        assertNull(weather.hours[1].chancePercent)
        assertEquals(WeatherCondition.RAIN, weather.hours[2].condition)
        assertEquals(80, weather.hours[2].chancePercent)
        assertEquals(1.2, weather.hours[2].precipitationMm, 0.0)
    }

    @Test
    fun `an answer without hours or sun times still shows the current weather`() {
        val weather = report("""{"current":{"temperature_2m":20,"weather_code":0}}""").toWeather()!!
        assertTrue(weather.hours.isEmpty())
        assertNull(weather.sunriseSeconds)
        assertTrue(weather.isDay)
    }

    @Test
    fun `an error answer is no weather`() {
        assertNull(report("""{"error":true,"reason":"Daily API request limit exceeded"}""").toWeather())
        assertNull(report("<html>captive portal</html>").toWeather())
    }

    @Test
    fun `what is saved comes back the same, and damage is ignored`() {
        val saved = report(full)
        assertEquals(saved, WeatherReport.decode(saved.encode()))
        assertNull(WeatherReport.decode(saved.encode().dropLast(5)))
        assertNull(WeatherReport.decode(""))
    }
}
