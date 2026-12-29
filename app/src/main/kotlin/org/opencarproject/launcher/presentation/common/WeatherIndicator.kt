package org.opencarproject.launcher.presentation.common

import org.opencarproject.launcher.R
import androidx.compose.ui.res.stringResource
import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import org.opencarproject.launcher.core.model.TemperatureUnit
import org.opencarproject.launcher.core.model.Weather
import org.opencarproject.launcher.core.model.WeatherCondition
import org.opencarproject.launcher.core.model.WeatherWarning
import org.opencarproject.launcher.core.model.WeatherWarningKind
import org.opencarproject.launcher.core.pure.Temperature
import org.opencarproject.launcher.core.pure.WeatherSchedule
import org.opencarproject.launcher.core.pure.WeatherWarnings
import org.opencarproject.launcher.data.source.WeatherSource
import org.opencarproject.launcher.data.source.WeatherStore
import org.opencarproject.launcher.presentation.widget.rememberOnResume
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * Top-bar weather: animated condition icon, temperature and city. Refreshes every 15 min, on
 * returning to the launcher, as soon as the internet is back after a failure, and when the car
 * has driven to another area (see [WeatherStore]); tapping it forces a refresh. Day or night follows
 * the clock and the local sunrise/sunset, not the last fetch. With [showWarnings], rain or possible
 * ice coming shows under the city. Without location permission, prompts for it.
 */
@Composable
fun WeatherIndicator(unit: TemperatureUnit, modifier: Modifier = Modifier, showWarnings: Boolean = false) {
    val hasPermission = rememberWeatherAccess()
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val current by WeatherStore.current.collectAsStateWithLifecycle()
    val warning = rememberWeatherWarning(showWarnings)
    // Day or night by the clock and the local sun times, rechecked every minute.
    val isDay by produceState(current?.isDayNow() ?: true, current) {
        while (true) {
            value = current?.isDayNow() ?: true
            delay(60_000)
        }
    }
    val (from, to) = current?.gradient(isDay) ?: (Color.Transparent to Color.Transparent)
    // Animated values are read only in drawBehind: they redraw the pill, never recompose it.
    val c1 = animateColorAsState(from, tween(1200), label = "c1")
    val c2 = animateColorAsState(to, tween(1200), label = "c2")
    // Slowly sliding gradient; during storms, a brief flash now and then.
    val drift = rememberAmbientFloat(0f, 1f, 7000, reverse = true)
    val flashPhase = rememberAmbientFloat(0f, 1f, 4200)
    val storm = current?.condition == WeatherCondition.THUNDERSTORM
    // Text turns white at the same pace as the gradient fades in: switching at once left white
    // text on the still-light pill for a moment.
    val onColor by animateColorAsState(if (current != null) Color.White else MaterialTheme.colorScheme.onSurface, tween(1200), label = "on")
    val onColorDim by animateColorAsState(
        if (current != null) Color.White.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant,
        tween(1200),
        label = "onDim",
    )
    val shape = RoundedCornerShape(50)

    Row(
        modifier
            .clip(shape)
            .drawBehind {
                if (current == null) return@drawBehind
                val d = drift.value
                drawRect(
                    Brush.linearGradient(
                        listOf(c1.value, c2.value, c1.value),
                        start = Offset(-size.width * d, 0f),
                        end = Offset(size.width * (2f - d), size.height),
                    ),
                )
                if (storm && ambientMoving && flashPhase.value in 0.02f..0.06f) drawRect(Color.White.copy(alpha = 0.25f))
            }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                if (hasPermission) WeatherStore.refresh() else permissionLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
            }
            .height(SceneHeight)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        // All on one line: icon · temperature · city.
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Animated condition icon; crossfades to the new one when the weather changes.
        Crossfade(targetState = current?.let { it.condition to isDay }, label = "weatherIcon") { state ->
            if (state == null) {
                Icon(
                    imageVector = Icons.Rounded.Thermostat,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(36.dp),
                )
            } else {
                AnimatedWeatherIcon(condition = state.first, isDay = state.second, modifier = Modifier.size(46.dp), cloudColor = Color.White)
            }
        }
        // Crossfades when updated.
        AnimatedContent(
            targetState = current?.let {
                val fahrenheit = Temperature.usesFahrenheit(unit, Locale.getDefault().country)
                val degrees = Temperature.display(it.celsius, fahrenheit)
                stringResource(if (fahrenheit) R.string.temperature_value_f else R.string.temperature_value_c, degrees)
            } ?: stringResource(R.string.temperature_value_unknown),
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "temperature",
        ) {
            Text(
                text = it,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = onColor,
            )
        }
        Column(Modifier.widthIn(max = 320.dp)) {
            Text(
                text = when {
                    !hasPermission -> stringResource(R.string.weather_enable)
                    current == null -> stringResource(R.string.weather_loading)
                    else -> current?.city ?: stringResource((current?.condition ?: WeatherCondition.UNKNOWN).labelRes())
                },
                style = MaterialTheme.typography.titleMedium,
                color = onColorDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (warning != null) {
                Text(
                    text = warning.text(),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = onColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Keeps [WeatherStore] up to date while the caller is on screen; returns whether it may read the location. */
@Composable
fun rememberWeatherAccess(): Boolean {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val hasPermission = rememberOnResume { WeatherSource.hasPermission(this) }
    LaunchedEffect(hasPermission, lifecycleOwner) {
        if (hasPermission) lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) { WeatherStore.follow(context) }
    }
    return hasPermission
}

/** What the forecast warns about now, rechecked every minute (null: nothing, or [enabled] is off). */
@Composable
fun rememberWeatherWarning(enabled: Boolean = true): WeatherWarning? {
    val weather by WeatherStore.current.collectAsStateWithLifecycle()
    val warning by produceState<WeatherWarning?>(null, weather, enabled) {
        while (true) {
            value = weather?.takeIf { enabled }?.let { WeatherWarnings.next(it, System.currentTimeMillis()) }
            delay(60_000)
        }
    }
    return warning
}

/** "Rain in about 2 h", "Snow soon", "Possible ice". */
@Composable
fun WeatherWarning.text(): String {
    val what = stringResource(
        when (kind) {
            WeatherWarningKind.RAIN -> R.string.weather_rain
            WeatherWarningKind.STORM -> R.string.weather_thunderstorm
            WeatherWarningKind.SNOW -> R.string.weather_snow
            WeatherWarningKind.ICE -> R.string.weather_possible_ice
        },
    )
    return when {
        inHours > 0 -> stringResource(R.string.weather_warning_in, what, inHours)
        kind == WeatherWarningKind.ICE -> what
        else -> stringResource(R.string.weather_warning_soon, what)
    }
}

/** Whether it is day now where the weather was fetched (falls back to the fetch-time flag). */
fun Weather.isDayNow(nowMs: Long = System.currentTimeMillis()): Boolean =
    WeatherSchedule.isDay(nowMs / 1000, sunriseSeconds, sunsetSeconds, fallback = isDay)

/** Two-tone gradient based on weather and daytime; dark so white text stays readable. */
internal fun Weather.gradient(isDay: Boolean): Pair<Color, Color> = when (condition) {
    WeatherCondition.CLEAR -> if (isDay) Color(0xFF1976D2) to Color(0xFFBF360C) else Color(0xFF1A237E) to Color(0xFF4A148C)
    WeatherCondition.PARTLY_CLOUDY -> if (isDay) Color(0xFF1976D2) to Color(0xFF607D8B) else Color(0xFF283593) to Color(0xFF37474F)
    WeatherCondition.CLOUDY, WeatherCondition.UNKNOWN -> Color(0xFF455A64) to Color(0xFF78909C)
    WeatherCondition.FOG -> Color(0xFF546E7A) to Color(0xFF8D9DA6)
    WeatherCondition.DRIZZLE -> Color(0xFF0277BD) to Color(0xFF4F7A99)
    WeatherCondition.RAIN -> Color(0xFF0D47A1) to Color(0xFF01579B)
    WeatherCondition.SNOW -> Color(0xFF3F7CAC) to Color(0xFF6A9FC9)
    WeatherCondition.THUNDERSTORM -> Color(0xFF311B92) to Color(0xFF37474F)
}

/** Short name to show when the city is unknown. */
internal fun WeatherCondition.labelRes(): Int = when (this) {
    WeatherCondition.CLEAR -> R.string.weather_clear
    WeatherCondition.PARTLY_CLOUDY -> R.string.weather_partly_cloudy
    WeatherCondition.CLOUDY -> R.string.weather_cloudy
    WeatherCondition.FOG -> R.string.weather_fog
    WeatherCondition.DRIZZLE -> R.string.weather_drizzle
    WeatherCondition.RAIN -> R.string.weather_rain
    WeatherCondition.SNOW -> R.string.weather_snow
    WeatherCondition.THUNDERSTORM -> R.string.weather_thunderstorm
    WeatherCondition.UNKNOWN -> R.string.weather_unknown
}
