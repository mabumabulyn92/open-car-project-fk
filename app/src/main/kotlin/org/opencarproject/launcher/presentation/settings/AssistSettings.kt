package org.opencarproject.launcher.presentation.settings

import android.Manifest
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import org.opencarproject.launcher.R
import org.opencarproject.launcher.core.model.AssistAlert
import org.opencarproject.launcher.core.model.DriverAssist
import org.opencarproject.launcher.core.model.LauncherSettings
import org.opencarproject.launcher.core.model.SpeedSource
import org.opencarproject.launcher.core.pure.SpeedUnits
import org.opencarproject.launcher.data.source.SpeedReader
import org.opencarproject.launcher.presentation.assist.DriverAssists
import org.opencarproject.launcher.presentation.common.activeSpeedAlertKmh
import java.util.Locale

/** Name and description of each driver assist, simplest first. */
private val ASSIST_LABELS = listOf(
    Triple(DriverAssist.SPEED, R.string.settings_assist_speed, R.string.settings_assist_speed_desc),
    Triple(DriverAssist.BREAK, R.string.settings_assist_break, R.string.settings_assist_break_desc),
    Triple(DriverAssist.BUMP, R.string.settings_assist_bump, R.string.settings_assist_bump_desc),
    Triple(DriverAssist.CURVE, R.string.settings_assist_curve, R.string.settings_assist_curve_desc),
    Triple(DriverAssist.HEADLIGHTS, R.string.settings_assist_headlights, R.string.settings_assist_headlights_desc),
)

/** Driver assists: a switch each, the speed limit, the sound, what they need to work and a test. */
internal fun SettingItems.driverAssists(settings: LauncherSettings, device: SettingsDevice, onChange: ((LauncherSettings) -> LauncherSettings) -> Unit) {
    val on = settings.driverAssists
    // Without an accelerometer there is nothing to feel the bumps with.
    val listed = ASSIST_LABELS.filter { (assist) -> assist != DriverAssist.BUMP || device.hasAccelerometer }
    val firstOn = listed.firstOrNull { (assist) -> assist in on }?.first
    item(R.string.settings_assists, about = listOf(R.string.settings_assists_desc)) {
        SettingBlock(stringResource(R.string.settings_assists), stringResource(R.string.settings_assists_desc), heading = true)
    }
    for ((assist, title, description) in listed) {
        switch(
            title, description, assist in on,
            // They all need the same: asked for once, next to the first one that is on.
            below = if (assist == firstOn) { { LocationPermission(); OverlayPermission(needed = true) } } else null,
        ) { v -> onChange { it.copy(driverAssists = if (v) it.driverAssists + assist else it.driverAssists - assist) } }
        if (assist == DriverAssist.SPEED) {
            // The same speed for both: the alert says it once, over any app; this one lasts while above it.
            val shown = settings.speedScene || settings.showSpeedDial
            val measured = settings.speedSource == SpeedSource.GPS
            switch(
                R.string.settings_speed_alert,
                if (measured) R.string.settings_speed_alert_desc else R.string.settings_speed_alert_needs_gps,
                settings.speedAlert && measured,
                visible = shown,
                enabled = measured,
            ) { v -> onChange { it.copy(speedAlert = v) } }
            item(
                R.string.settings_assist_speed_limit,
                titleArg = SpeedUnits.label(SpeedUnits.usesMph(settings.speedUnit, Locale.getDefault().country)),
                parent = title,
                visible = assist in on || settings.activeSpeedAlertKmh != null && shown,
            ) {
                SpeedThreshold(R.string.settings_assist_speed_limit, settings.assistSpeedLimitKmh, settings.speedUnit) { v -> onChange { it.copy(assistSpeedLimitKmh = v) } }
            }
        }
    }
    item(R.string.settings_assist_sound, about = listOf(R.string.settings_assist_sound_desc), parent = R.string.settings_assists, nested = false, visible = firstOn != null) {
        SwitchRow(stringResource(R.string.settings_assist_sound), stringResource(R.string.settings_assist_sound_desc), settings.assistSound) { v -> onChange { it.copy(assistSound = v) } }
    }
    // Always there: whoever turned the assists off must still be able to erase the places.
    item(R.string.settings_assist_forget) {
        val context = LocalContext.current
        Box(Modifier.padding(horizontal = RowPadding)) {
            ButtonRow {
                if (firstOn != null) {
                    TestButton(R.string.settings_motion_glow_test) {
                        val sample = AssistAlert(firstOn, kmh = if (firstOn == DriverAssist.SPEED) settings.assistSpeedLimitKmh else 60, minutes = 120)
                        if (!DriverAssists.speak(context, sample)) context.toast(R.string.settings_assist_needs_overlay)
                    }
                }
                SettingButton(
                    stringResource(R.string.settings_assist_forget),
                    {
                        DriverAssists.forgetPlaces(context)
                        context.toast(R.string.settings_assist_forgotten)
                    },
                )
            }
        }
    }
}

private fun Context.toast(@StringRes text: Int) = Toast.makeText(this, getString(text), Toast.LENGTH_LONG).show()

/** Asks for the location while it is missing. */
@Composable
internal fun LocationPermission() {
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
    if (!granted) {
        PermissionNeeded(stringResource(R.string.settings_assist_location)) {
            // Android 12+ ignores a request for the precise location alone.
            request.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }
}
