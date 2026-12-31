package org.opencarproject.launcher.presentation.common

import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import org.opencarproject.launcher.R
import org.opencarproject.launcher.core.model.LauncherSettings
import org.opencarproject.launcher.core.model.SpeedSource
import org.opencarproject.launcher.core.pure.SpeedAlert
import org.opencarproject.launcher.data.source.ObdSource
import org.opencarproject.launcher.data.source.SpeedReader
import org.opencarproject.launcher.presentation.widget.rememberOnResume

/**
 * Vehicle speed (km/h, smoothed) and whether the GPS permission to read it is missing.
 * Backed by state: read [kmh] inside draw lambdas so the animation only redraws, not recomposes.
 */
class VehicleSpeed(private val smooth: State<Float>, private val raw: State<Float>, val needsGps: Boolean) {
    val kmh: Float get() = smooth.value
    val rawKmh: Float get() = raw.value
}

/** Reads the speed from the chosen source; the scene and the bar's speedometer share it. */
@Composable
fun rememberVehicleSpeed(source: SpeedSource): VehicleSpeed {
    val context = LocalContext.current
    val hasGps = rememberOnResume { SpeedReader.hasGpsPermission(this) }
    // Lifecycle-aware: GPS / accelerometer stop while the launcher is in the background.
    val raw = remember(source, hasGps) { SpeedReader.speedKmh(context, source) }
        .collectAsStateWithLifecycle(0f)
    // The car answers several times a second and the GPS once: a longer glide would only lag behind.
    val smooth = animateFloatAsState(raw.value, tween(if (source == SpeedSource.OBD) 300 else 900), label = "speed")
    val reading = remember(source) { if (source == SpeedSource.OBD) ObdSource.readings(context) else flowOf(null) }
        .collectAsStateWithLifecycle(null)
    val fromCar by remember(reading) { derivedStateOf { reading.value != null } }
    val needsGps = source != SpeedSource.SENSORS && !hasGps && !fromCar
    // Remembered: callers key effects on it, so it must not be a new object every recomposition.
    return remember(smooth, raw, needsGps) { VehicleSpeed(smooth, raw, needsGps) }
}

/**
 * The speed to warn over, or null when there is no alert: it needs a measured speed, and the
 * sensors only tell slow from fast.
 */
val LauncherSettings.activeSpeedAlertKmh: Int?
    get() = assistSpeedLimitKmh.takeIf { speedAlert && speedSource != SpeedSource.SENSORS }

/** Whether the driver is over [limitKmh] (see [SpeedAlert]); it watches nothing while slower or hidden. */
@Composable
internal fun rememberSpeedAlert(speed: VehicleSpeed, limitKmh: Int?): State<Boolean> {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    return produceState(false, speed, limitKmh, lifecycle) {
        value = false
        if (limitKmh == null) return@produceState
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            // A fresh one each time: the last speed read before leaving says nothing about now.
            val alert = SpeedAlert()
            value = false
            while (true) {
                snapshotFlow { speed.rawKmh > limitKmh }.first { it }
                do {
                    value = alert.update(speed.rawKmh, limitKmh, SystemClock.elapsedRealtime())
                    delay(500)
                } while (speed.rawKmh > limitKmh)
                value = alert.update(speed.rawKmh, limitKmh, SystemClock.elapsedRealtime())
            }
        }
    }
}

/**
 * Turns any speedometer red: its dark plate (or a new one, for styles without it) becomes red while
 * the light numbers stay as they are, plus a thick outline, which also shows it to people who can't
 * tell the color.
 */
@Composable
internal fun Modifier.speedAlert(on: Boolean, corner: Dp, plate: Boolean = true): Modifier {
    if (!on) return this
    val description = stringResource(R.string.speed_alert_over)
    return this
        .semantics {
            stateDescription = description
            liveRegion = LiveRegionMode.Polite
        }
        // Its own layer, so the blend mixes with the speedometer and not with what is behind it.
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            // Screen only adds light: black turns red, white stays white.
            if (plate) drawRoundRect(AlertPlate, cornerRadius = CornerRadius(corner.toPx()), blendMode = BlendMode.Screen)
            val stroke = 4.dp.toPx()
            drawRoundRect(
                AlertRed,
                topLeft = Offset(stroke / 2, stroke / 2),
                size = Size(size.width - stroke, size.height - stroke),
                cornerRadius = CornerRadius((corner.toPx() - stroke / 2).coerceAtLeast(0f)),
                style = Stroke(stroke),
            )
        }
}

/** Reads on both themes and over the scene. */
private val AlertRed = Color(0xFFFF1F1F)
private val AlertPlate = Color(0xFF7A0000)
