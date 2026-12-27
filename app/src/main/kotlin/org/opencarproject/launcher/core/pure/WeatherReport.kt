package org.opencarproject.launcher.core.pure

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import org.opencarproject.launcher.core.model.HourForecast
import org.opencarproject.launcher.core.model.Weather

/**
 * An Open-Meteo answer with where and when it was fetched. It is saved as it came, so what is read
 * back after the car restarts goes through the same parser as a fresh one.
 */
@Serializable
data class WeatherReport(
    val response: String,
    val latitude: Double,
    val longitude: Double,
    val city: String? = null,
    val fetchedAtMs: Long,
) {
    fun encode(): String = Json.encodeToString(this)

    /** Null if the answer has no current conditions; without its hours it is still worth showing. */
    fun toWeather(): Weather? = runCatching {
        val json = Json.parseToJsonElement(response).jsonObject
        val current = json.getValue("current").jsonObject
        val daily = json["daily"] as? JsonObject
        Weather(
            celsius = current.number("temperature_2m")!!,
            condition = WeatherCodes.condition(current.number("weather_code")!!.toInt()),
            isDay = (current.number("is_day") ?: 1.0) == 1.0,
            city = city,
            sunriseSeconds = daily.numbers("sunrise").firstOrNull()?.toLong()?.takeIf { it > 0 },
            sunsetSeconds = daily.numbers("sunset").firstOrNull()?.toLong()?.takeIf { it > 0 },
            latitude = latitude,
            longitude = longitude,
            fetchedAtMs = fetchedAtMs,
            hours = hours(json["hourly"] as? JsonObject),
        )
    }.getOrNull()

    private fun hours(hourly: JsonObject?): List<HourForecast> {
        val temperatures = hourly.numbers("temperature_2m")
        val codes = hourly.numbers("weather_code")
        val chances = hourly.numbers("precipitation_probability")
        val amounts = hourly.numbers("precipitation")
        return hourly.numbers("time").mapIndexedNotNull { i, time ->
            val code = codes.getOrNull(i)?.toInt() ?: return@mapIndexedNotNull null
            HourForecast(
                timeSeconds = time?.toLong() ?: return@mapIndexedNotNull null,
                celsius = temperatures.getOrNull(i) ?: return@mapIndexedNotNull null,
                condition = WeatherCodes.condition(code),
                freezing = WeatherCodes.isFreezing(code),
                chancePercent = chances.getOrNull(i)?.toInt(),
                precipitationMm = amounts.getOrNull(i) ?: 0.0,
            )
        }
    }

    private fun JsonObject.number(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull

    /** Keeps the nulls Open-Meteo leaves in a series, so every series stays aligned with the times. */
    private fun JsonObject?.numbers(key: String): List<Double?> =
        (this?.get(key) as? JsonArray)?.map { (it as? JsonPrimitive)?.doubleOrNull }.orEmpty()

    companion object {
        private val lenient = Json { ignoreUnknownKeys = true }

        fun decode(saved: String): WeatherReport? = runCatching { lenient.decodeFromString<WeatherReport>(saved) }.getOrNull()
    }
}
