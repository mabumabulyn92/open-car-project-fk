package org.opencarproject.launcher.presentation.settings

import android.Manifest
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import org.opencarproject.launcher.R
import org.opencarproject.launcher.core.model.AssistAlert
import org.opencarproject.launcher.core.model.DriverAssist
import org.opencarproject.launcher.core.model.LauncherSettings
import org.opencarproject.launcher.data.source.DriveReader
import org.opencarproject.launcher.data.source.SpeedReader
import org.opencarproject.launcher.presentation.assist.DriverAssists

/** Name and description of each driver assist, simplest first. */
private val ASSIST_LABELS = listOf(
    Triple(DriverAssist.SPEED, R.string.settings_assist_speed, R.string.settings_assist_speed_desc),
    Triple(DriverAssist.BREAK, R.string.settings_assist_break, R.string.settings_assist_break_desc),
    Triple(DriverAssist.BUMP, R.string.settings_assist_bump, R.string.settings_assist_bump_desc),
    Triple(DriverAssist.CURVE, R.string.settings_assist_curve, R.string.settings_assist_curve_desc),
    Triple(DriverAssist.HEADLIGHTS, R.string.settings_assist_headlights, R.string.settings_assist_headlights_desc),
)

/** Driver assists: a switch each, the speed limit, the sound, what they need to work and a test. */
@Composable
internal fun AssistSettings(settings: LauncherSettings, onChange: ((LauncherSettings) -> LauncherSettings) -> Unit) {
    val context = LocalContext.current
    val hasAccelerometer = remember { DriveReader.hasAccelerometer(context) }
    val anyOn = settings.driverAssists.isNotEmpty()
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column {
            Text(stringResource(R.string.settings_assists), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.settings_assists_desc), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        for ((assist, title, description) in ASSIST_LABELS) {
            // Without an accelerometer there is nothing to feel the bumps with.
            if (assist == DriverAssist.BUMP && !hasAccelerometer) continue
            SwitchRow(stringResource(title), stringResource(description), assist in settings.driverAssists) { on ->
                onChange { it.copy(driverAssists = if (on) it.driverAssists + assist else it.driverAssists - assist) }
            }
            if (assist == DriverAssist.SPEED) {
                AnimatedVisibility(assist in settings.driverAssists) {
                    SpeedThreshold(R.string.settings_assist_speed_limit, settings.assistSpeedLimitKmh, settings.speedUnit) { v ->
                        onChange { it.copy(assistSpeedLimitKmh = v) }
                    }
                }
            }
        }
        LocationPermissionButton(anyOn)
        OverlayPermissionButton(anyOn)
        AnimatedVisibility(anyOn) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                SwitchRow(stringResource(R.string.settings_assist_sound), stringResource(R.string.settings_assist_sound_desc), settings.assistSound) { v ->
                    onChange { it.copy(assistSound = v) }
                }
                FilledTonalButton(
                    onClick = {
                        val assist = settings.driverAssists.minOrNull() ?: return@FilledTonalButton
                        val sample = AssistAlert(assist, kmh = if (assist == DriverAssist.SPEED) settings.assistSpeedLimitKmh else 60, minutes = 120)
                        if (!DriverAssists.speak(context, sample)) context.toast(R.string.settings_assist_needs_overlay)
                    },
                    modifier = Modifier.height(48.dp),
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.settings_motion_glow_test))
                }
            }
        }
        // Always there: whoever turned the assists off must still be able to erase the places.
        FilledTonalButton(
            onClick = {
                DriverAssists.forgetPlaces(context)
                context.toast(R.string.settings_assist_forgotten)
            },
            modifier = Modifier.height(48.dp),
        ) { Text(stringResource(R.string.settings_assist_forget)) }
    }
}

private fun Context.toast(@StringRes text: Int) = Toast.makeText(this, getString(text), Toast.LENGTH_LONG).show()

/** Asks for the location while [needed] and missing. */
@Composable
private fun LocationPermissionButton(needed: Boolean) {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(SpeedReader.hasGpsPermission(context)) }
    LifecycleResumeEffect(Unit) {
        granted = SpeedReader.hasGpsPermission(context)
        onPauseOrDispose { }
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        granted = SpeedReader.hasGpsPermission(context)
        // Home never stopped, so nothing else would notice.
        if (granted) DriverAssists.startIfPossible(context)
    }
    AnimatedVisibility(needed && !granted) {
        FilledTonalButton(
            // Android 12+ ignores a request for the precise location alone.
            onClick = { request.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) },
            modifier = Modifier.height(48.dp),
        ) {
            Text(stringResource(R.string.settings_assist_location))
        }
    }
}
