package org.opencarproject.launcher.presentation.widget.bar

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.opencarproject.launcher.R
import org.opencarproject.launcher.core.model.TemperatureUnit
import org.opencarproject.launcher.core.model.Weather
import org.opencarproject.launcher.core.model.WeatherCondition
import org.opencarproject.launcher.core.model.WeatherWarning
import org.opencarproject.launcher.core.pure.Temperature
import org.opencarproject.launcher.core.pure.WarningNews
import org.opencarproject.launcher.core.pure.WeatherSchedule
import org.opencarproject.launcher.core.pure.WeatherWarnings
import org.opencarproject.launcher.data.source.DriveReader
import org.opencarproject.launcher.data.source.WeatherSource
import org.opencarproject.launcher.data.source.WeatherStore
import org.opencarproject.launcher.presentation.assist.DriverAssists
import org.opencarproject.launcher.presentation.common.AnimatedWeatherIcon
import org.opencarproject.launcher.presentation.common.isDayNow
import org.opencarproject.launcher.presentation.common.labelRes
import org.opencarproject.launcher.presentation.common.text
import org.opencarproject.launcher.presentation.widget.FloatingIsland

private const val RECHECK_MS = 60_000L

/** The weather now, and what the forecast warns about. */
internal data class BarWeather(val celsius: Double, val condition: WeatherCondition, val isDay: Boolean, val warning: WeatherWarning?)

/** Null while the view isn't [chosen], the screen is off, the location isn't allowed or the last report is old. */
@Composable
internal fun rememberBarWeather(chosen: Boolean): BarWeather? {
    val context = LocalContext.current
    val weather by produceState<BarWeather?>(null, chosen) {
        value = null
        if (!chosen) return@produceState
        // Again whenever Home comes or goes, or the service that allows the location over other apps starts:
        // the permission may have changed, and an old report is fetched again at once, which Home can't do
        // while this follower has the turn.
        combine(DriveReader.screenOn(context), FloatingIsland.launcherVisible, DriverAssists.gpsReady) { on, _, _ ->
            on && WeatherSource.hasPermission(context)
        }.collectLatest { active ->
            if (!active) value = null else coroutineScope {
                launch { WeatherStore.follow(context) }
                WeatherStore.current.collectLatest { report ->
                    while (true) {
                        value = report?.forBar(System.currentTimeMillis())
                        delay(RECHECK_MS)
                    }
                }
            }
        }
    }
    return weather
}

private fun Weather.forBar(nowMs: Long): BarWeather? =
    if (WeatherSchedule.isCurrent(fetchedAtMs, nowMs)) BarWeather(celsius, condition, isDayNow(nowMs), WeatherWarnings.next(this, nowMs)) else null

/** Calls [onNew] once per warning, also across restarts of the launcher. */
@Composable
internal fun NewWarningEffect(warning: WeatherWarning?, onNew: () -> Unit) {
    val context = LocalContext.current
    val announce by rememberUpdatedState(onNew)
    LaunchedEffect(warning) {
        if (warning == null) return@LaunchedEffect
        val new = withContext(Dispatchers.IO) {
            val prefs = context.getSharedPreferences("bar_weather", Context.MODE_PRIVATE)
            val saved = prefs.getString(ANNOUNCED, null)
            val news = WarningNews(saved)
            news.isNew(warning).also { if (news.encode() != saved) prefs.edit { putString(ANNOUNCED, news.encode()) } }
        }
        if (new) announce()
    }
}

private const val ANNOUNCED = "announced"

/** Narrower than this, no warning is sure to fit in one line in every language. */
private val ONE_LINE_WIDTH = 600.dp

/** Icon and temperature, and next to them the warning, or the condition when there is none. */
@Composable
internal fun WeatherView(weather: BarWeather, unit: TemperatureUnit) {
    val fahrenheit = Temperature.usesFahrenheit(unit, Locale.current.region)
    val colors = MaterialTheme.colorScheme
    val warning = weather.warning
    BoxWithConstraints(contentAlignment = Alignment.Center) {
        val oneLine = maxWidth >= ONE_LINE_WIDTH
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            // Without room for both icons, the warning's says more.
            if (warning == null || oneLine) AnimatedWeatherIcon(weather.condition, weather.isDay, Modifier.size(44.dp), animated = false)
            Text(
                stringResource(if (fahrenheit) R.string.temperature_value_f else R.string.temperature_value_c, Temperature.display(weather.celsius, fahrenheit)),
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.SemiBold,
                color = colors.onSurface,
                maxLines = 1,
            )
            if (warning != null) Icon(Icons.Rounded.Warning, contentDescription = null, Modifier.size(32.dp), tint = colors.onSurface)
            Text(
                warning?.text() ?: stringResource(weather.condition.labelRes()),
                Modifier.weight(1f, fill = false),
                style = if (warning != null && oneLine) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                fontWeight = if (warning != null) FontWeight.SemiBold else null,
                color = if (warning != null) colors.onSurface else colors.onSurfaceVariant,
                maxLines = if (oneLine) 1 else 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
