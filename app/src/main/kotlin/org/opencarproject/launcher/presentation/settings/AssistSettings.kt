package org.opencarproject.launcher.presentation.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.opencarproject.launcher.R
import org.opencarproject.launcher.core.model.AssistAlert
import org.opencarproject.launcher.core.model.AssistStatus
import org.opencarproject.launcher.core.model.DriverAssist
import org.opencarproject.launcher.core.model.LauncherSettings
import org.opencarproject.launcher.core.model.PlaceOutcome
import org.opencarproject.launcher.core.model.SpeedSource
import org.opencarproject.launcher.core.pure.SpeedUnits
import org.opencarproject.launcher.core.pure.assist.JoltDetector
import org.opencarproject.launcher.data.source.DriveReader
import org.opencarproject.launcher.data.source.RoadMapSource
import org.opencarproject.launcher.data.source.ObdSource
import org.opencarproject.launcher.data.source.SpeedReader
import org.opencarproject.launcher.presentation.assist.DriverAssists
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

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
            val shown = settings.speedScene || settings.showSpeedDial || settings.barHasSpeed
            val measured = settings.speedSource != SpeedSource.SENSORS || settings.barHasSpeed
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
                visible = assist in on || settings.speedAlert && measured && shown,
            ) {
                SpeedThreshold(R.string.settings_assist_speed_limit, settings.assistSpeedLimitKmh, settings.speedUnit) { v -> onChange { it.copy(assistSpeedLimitKmh = v) } }
            }
        }
    }
    item(R.string.settings_assist_sound, about = listOf(R.string.settings_assist_sound_desc), parent = R.string.settings_assists, nested = false, visible = firstOn != null) {
        SwitchRow(stringResource(R.string.settings_assist_sound), stringResource(R.string.settings_assist_sound_desc), settings.assistSound) { v -> onChange { it.copy(assistSound = v) } }
    }
    switch(
        R.string.settings_assist_always, R.string.settings_assist_always_desc, settings.assistAlways,
        parent = R.string.settings_assists, nested = false, visible = DriverAssist.BUMP in on || DriverAssist.CURVE in on,
    ) { v -> onChange { it.copy(assistAlways = v) } }
    switch(
        R.string.settings_assist_map, R.string.settings_assist_map_desc, settings.assistMap,
        parent = R.string.settings_assists, nested = false, visible = DriverAssist.BUMP in on || DriverAssist.CURVE in on,
        below = if (settings.assistMap) { { RoadMapStatus() } } else null,
    ) { v -> onChange { it.copy(assistMap = v) } }
    item(R.string.settings_assist_status, about = listOf(R.string.settings_assist_status_desc), parent = R.string.settings_assists, nested = false, visible = firstOn != null) {
        AssistStatusBlock(on)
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

/** Which map is in use, and the credit its license asks for. */
@Composable
private fun RoadMapStatus() {
    val context = LocalContext.current
    val state by RoadMapSource.state.collectAsStateWithLifecycle()
    val map = state.map
    Text(
        when {
            map != null -> stringResource(
                R.string.assist_map_ready,
                LocalDate.ofEpochDay(map.epochDay.toLong()).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)),
                Formatter.formatShortFileSize(context, state.sizeBytes),
            )
            state.downloading -> stringResource(R.string.assist_map_downloading)
            else -> stringResource(R.string.assist_map_waiting)
        },
        style = MaterialTheme.typography.bodyLarge,
    )
    // Many units have no browser.
    SettingButton(stringResource(R.string.assist_map_credit), {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, OSM_COPYRIGHT.toUri())) }
            .onFailure { Toast.makeText(context, OSM_COPYRIGHT, Toast.LENGTH_LONG).show() }
    })
}

private const val OSM_COPYRIGHT = "https://www.openstreetmap.org/copyright"

/** What the assists are receiving, once a second: a silent assist and a broken one look the same otherwise. */
@Composable
private fun AssistStatusBlock(on: Set<DriverAssist>) {
    val context = LocalContext.current
    val status by produceState(DriverAssists.status()) {
        while (true) {
            value = DriverAssists.status()
            delay(1_000)
        }
    }
    val lines = status?.let { statusLines(it, on) }
        ?: listOf(stringResource(if (DriverAssists.hasPermissions(context)) R.string.assist_status_starting else R.string.assist_status_permission))
    SettingBlock(stringResource(R.string.settings_assist_status), stringResource(R.string.settings_assist_status_desc)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            lines.forEach { Text(it, style = MaterialTheme.typography.bodyLarge) }
        }
    }
}

@Composable
private fun statusLines(status: AssistStatus, on: Set<DriverAssist>): List<String> = buildList {
    val age = status.fixAgeMs
    val accuracy = status.accuracyM?.roundToInt()
    add(
        when {
            age == null -> stringResource(R.string.assist_status_gps_none)
            age > STALE_FIX_MS -> stringResource(R.string.assist_status_gps_lost, (age / 1000).toInt())
            accuracy == null -> stringResource(R.string.assist_status_gps_ok)
            accuracy > DriveReader.MAX_ACCURACY_M -> stringResource(R.string.assist_status_gps_poor, accuracy)
            else -> stringResource(R.string.assist_status_gps, accuracy)
        },
    )
    if (DriverAssist.BUMP in on) {
        add(
            when {
                status.sensorHz == 0 -> stringResource(R.string.assist_status_sensor_off)
                status.sensorHz < JoltDetector.MIN_RATE_HZ -> stringResource(R.string.assist_status_sensor_slow, status.sensorHz)
                else -> stringResource(R.string.assist_status_sensor, status.sensorHz, status.strongestJolt)
            },
        )
        add(stringResource(R.string.assist_status_bumps, status.bumps, status.provenBumps))
    }
    if (DriverAssist.CURVE in on) {
        if (age != null) add(stringResource(if (status.turnsFromGps) R.string.assist_status_turns_gps else R.string.assist_status_turns_gyroscope))
        add(stringResource(R.string.assist_status_curves, status.curves, status.provenCurves))
    }
    when (status.lastPlace) {
        PlaceOutcome.WARNED -> add(stringResource(R.string.assist_status_warned))
        PlaceOutcome.IN_TIME -> add(stringResource(R.string.assist_status_in_time))
        PlaceOutcome.LEARNING -> add(stringResource(R.string.assist_status_learning))
        null -> Unit
    }
}

/** A fix comes every second: later than this, the signal is lost. */
private const val STALE_FIX_MS = 5_000L

private fun Context.toast(@StringRes text: Int) = Toast.makeText(this, getString(text), Toast.LENGTH_LONG).show()

/** Asks for what the search for the OBD adapter needs while it is missing. */
@Composable
internal fun ObdPermission() {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(ObdSource.hasPermission(context)) }
    LifecycleResumeEffect(Unit) {
        granted = ObdSource.hasPermission(context)
        onPauseOrDispose { }
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        granted = ObdSource.hasPermission(context)
    }
    if (!granted) PermissionNeeded(stringResource(R.string.speed_source_obd_permission)) { request.launch(ObdSource.permissions) }
}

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
