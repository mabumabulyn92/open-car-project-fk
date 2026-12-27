package org.opencarproject.launcher.core.pure

import org.opencarproject.launcher.core.model.Weather
import org.opencarproject.launcher.core.model.WeatherCondition
import org.opencarproject.launcher.core.model.WeatherWarning
import org.opencarproject.launcher.core.model.WeatherWarningKind
import kotlin.math.abs

/**
 * What the forecast says is worth knowing before it happens. It stays quiet when the forecast is
 * old, and having no warning never means the road is clear.
 */
object WeatherWarnings {

    /** An older forecast warns of nothing: the car may have moved and the weather too. */
    const val MAX_AGE_MS = 3 * 60 * 60 * 1000L

    /** How far ahead it looks. */
    private const val AHEAD_SECONDS = 3 * 3600L

    /** Air this cold with moisture around can leave ice on the road, which is often colder. */
    private const val ICE_CELSIUS = 1.0
    private const val MOISTURE_SECONDS = 6 * 3600L

    private const val MIN_CHANCE_PERCENT = 50
    private const val MIN_RAIN_MM = 0.2

    private val WET = setOf(WeatherCondition.DRIZZLE, WeatherCondition.RAIN, WeatherCondition.SNOW, WeatherCondition.THUNDERSTORM)

    /** The warning to show now: ice goes before rain. */
    fun next(weather: Weather, nowMs: Long): WeatherWarning? {
        if (nowMs - weather.fetchedAtMs !in 0..MAX_AGE_MS) return null
        val now = nowMs / 1000
        return ice(weather, now) ?: falling(weather, now)
    }

    /** The forecast shifts a little with every update: the same event isn't announced twice. */
    fun isSameEvent(a: WeatherWarning, b: WeatherWarning): Boolean =
        a.kind == b.kind && abs(a.atSeconds - b.atSeconds) <= AHEAD_SECONDS

    private fun ice(weather: Weather, now: Long): WeatherWarning? = weather.hours
        // From the hour in progress on.
        .filter { it.timeSeconds > now - 3600 && it.timeSeconds <= now + AHEAD_SECONDS }
        .firstOrNull { hour ->
            hour.freezing || hour.celsius <= ICE_CELSIUS && weather.hours.any {
                it.precipitationMm > 0 && it.timeSeconds in hour.timeSeconds - MOISTURE_SECONDS..hour.timeSeconds
            }
        }
        ?.let { warning(WeatherWarningKind.ICE, it.timeSeconds, now) }

    /** Each hour's amount fell during the hour before its time, so that is when it starts. */
    private fun falling(weather: Weather, now: Long): WeatherWarning? {
        if (weather.condition in WET) return null // It can be seen through the windshield.
        val hour = weather.hours.firstOrNull {
            it.timeSeconds > now && it.timeSeconds - 3600 <= now + AHEAD_SECONDS &&
                (it.chancePercent ?: 100) >= MIN_CHANCE_PERCENT &&
                (it.precipitationMm >= MIN_RAIN_MM || it.condition in WET)
        } ?: return null
        val kind = when (hour.condition) {
            WeatherCondition.SNOW -> WeatherWarningKind.SNOW
            WeatherCondition.THUNDERSTORM -> WeatherWarningKind.STORM
            else -> WeatherWarningKind.RAIN
        }
        return warning(kind, hour.timeSeconds - 3600, now)
    }

    private fun warning(kind: WeatherWarningKind, startsAt: Long, now: Long): WeatherWarning {
        val at = maxOf(startsAt, now)
        // Rounded to whole hours: the forecast is no finer than that.
        return WeatherWarning(kind, at, inHours = ((at - now + 1800) / 3600).toInt())
    }
}
