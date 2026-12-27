package org.opencarproject.launcher.presentation.widget

import android.Manifest
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import org.opencarproject.launcher.R
import org.opencarproject.launcher.core.model.HourForecast
import org.opencarproject.launcher.core.model.TemperatureUnit
import org.opencarproject.launcher.core.model.TimeFormat
import org.opencarproject.launcher.core.model.Weather
import org.opencarproject.launcher.core.model.WeatherWarning
import org.opencarproject.launcher.core.pure.Temperature
import org.opencarproject.launcher.core.pure.WeatherSchedule
import org.opencarproject.launcher.data.source.WeatherStore
import org.opencarproject.launcher.presentation.common.AnimatedWeatherIcon
import org.opencarproject.launcher.presentation.common.rememberWeatherAccess
import org.opencarproject.launcher.presentation.common.gradient
import org.opencarproject.launcher.presentation.common.isDayNow
import org.opencarproject.launcher.presentation.common.labelRes
import org.opencarproject.launcher.presentation.common.rememberWeatherWarning
import org.opencarproject.launcher.presentation.common.text
import java.util.Date

/** Narrowest an hour gets and still reads at a glance. */
private val HourWidth = 64.dp

/**
 * Weather module: what it is like now and the next hours, as many as fit. It always says how old
 * the forecast is. Tapping it fetches again, or asks for the location permission if it is missing.
 */
@Composable
fun WeatherCard(unit: TemperatureUnit, timeFormat: TimeFormat, modifier: Modifier = Modifier) {
    val hasPermission = rememberWeatherAccess()
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val weather by WeatherStore.current.collectAsStateWithLifecycle()
    val now by produceState(System.currentTimeMillis(), weather) {
        while (true) {
            value = System.currentTimeMillis()
            delay(60_000)
        }
    }
    val tap = Modifier.clickable {
        if (hasPermission) WeatherStore.refresh() else permission.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
    }
    // The card is about the forecast: its warning doesn't depend on the setting for the top bar.
    val warning = rememberWeatherWarning()
    val known = weather
    if (known == null) {
        Box(modifier.fillMaxSize().then(tap).padding(16.dp), contentAlignment = Alignment.Center) {
            Text(
                stringResource(if (hasPermission) R.string.weather_loading else R.string.weather_enable),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        return
    }
    val (from, to) = known.gradient(known.isDayNow(now))
    // The hour in progress first.
    val hours = known.hours.filter { it.timeSeconds > now / 1000 - 3600 }
    BoxWithConstraints(modifier.fillMaxSize().background(Brush.linearGradient(listOf(from, to))).then(tap).padding(12.dp)) {
        val tall = maxHeight >= 200.dp
        val columns = (maxWidth / HourWidth).toInt().coerceAtLeast(1)
        // A one-row card only has room for one of the two: a warning matters more than the hours.
        val showHours = hours.isNotEmpty() && (maxHeight >= 170.dp || columns >= 3 && warning == null)
        val showNow = maxHeight >= 170.dp || !showHours
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceEvenly) {
            if (showNow) NowRow(known, warning, unit, now)
            if (showHours) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    hours.take(columns).forEach { HourColumn(it, known, unit, timeFormat, Modifier.weight(1f)) }
                }
            }
            if (tall) {
                Text(known.updatedText(now), style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Now: icon, temperature, city and, if there is one, the warning. */
@Composable
private fun NowRow(weather: Weather, warning: WeatherWarning?, unit: TemperatureUnit, now: Long) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        AnimatedWeatherIcon(weather.condition, weather.isDayNow(now), Modifier.size(52.dp), cloudColor = Color.White)
        Text(temperature(weather.celsius, unit), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1)
        Column(Modifier.weight(1f)) {
            val condition = stringResource(weather.condition.labelRes())
            Text(
                listOfNotNull(weather.city, condition).joinToString(stringResource(R.string.separator)),
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (warning != null) {
                Text(warning.text(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun HourColumn(hour: HourForecast, weather: Weather, unit: TemperatureUnit, timeFormat: TimeFormat, modifier: Modifier) {
    val context = LocalContext.current
    val use24h = when (timeFormat) {
        TimeFormat.SYSTEM -> DateFormat.is24HourFormat(context)
        TimeFormat.H12 -> false
        TimeFormat.H24 -> true
    }
    val locale = Locale.current
    val pattern = remember(use24h, locale) { DateFormat.getBestDateTimePattern(locale.platformLocale, if (use24h) "Hm" else "ha") }
    val condition = stringResource(hour.condition.labelRes())
    Column(
        // Read as one: "3 PM, Rain, 18°, 70 %".
        modifier.semantics(mergeDescendants = true) { },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(DateFormat.format(pattern, Date(hour.timeSeconds * 1000)).toString(), style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = 0.85f), maxLines = 1)
        AnimatedWeatherIcon(
            hour.condition,
            WeatherSchedule.isDay(hour.timeSeconds, weather.sunriseSeconds, weather.sunsetSeconds, fallback = weather.isDay),
            Modifier.size(36.dp).semantics { contentDescription = condition },
            cloudColor = Color.White,
        )
        Text(temperature(hour.celsius, unit), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1)
        // Low chances are noise at a glance; the empty line keeps the columns even.
        Text(
            hour.chancePercent?.takeIf { it >= 10 }?.let { stringResource(R.string.weather_chance, it) }.orEmpty(),
            style = MaterialTheme.typography.labelLarge,
            color = Color.White,
            maxLines = 1,
        )
    }
}

@Composable
private fun temperature(celsius: Double, unit: TemperatureUnit): String {
    val fahrenheit = Temperature.usesFahrenheit(unit, Locale.current.region)
    return stringResource(if (fahrenheit) R.string.temperature_value_f else R.string.temperature_value_c, Temperature.display(celsius, fahrenheit))
}

/** "12 minutes ago · Open-Meteo": the forecast's age and, as its license asks, its source. */
@Composable
fun Weather.updatedText(now: Long = System.currentTimeMillis()): String =
    stringResource(R.string.weather_updated, DateUtils.getRelativeTimeSpanString(fetchedAtMs, now, DateUtils.MINUTE_IN_MILLIS).toString())
