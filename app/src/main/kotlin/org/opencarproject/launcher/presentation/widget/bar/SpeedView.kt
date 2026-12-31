package org.opencarproject.launcher.presentation.widget.bar

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import org.opencarproject.launcher.core.model.BarView
import org.opencarproject.launcher.core.model.LauncherSettings
import org.opencarproject.launcher.core.model.SpeedUnit
import org.opencarproject.launcher.core.pure.SpeedUnits
import org.opencarproject.launcher.data.source.DriveReader
import org.opencarproject.launcher.data.source.SpeedReader
import org.opencarproject.launcher.presentation.assist.DriverAssists
import org.opencarproject.launcher.presentation.common.VehicleSpeed
import org.opencarproject.launcher.presentation.common.rememberSpeedAlert
import org.opencarproject.launcher.presentation.common.speedAlert
import org.opencarproject.launcher.presentation.widget.FloatingIsland

/** The speed now ([kmh] null: unknown) and whether it is over the one the driver chose. */
internal class BarSpeed(kmh: State<Float?>, over: State<Boolean>) {
    val kmh by kmh
    val over by over
    /** Changes far less often than [kmh]. */
    val known by derivedStateOf { kmh.value != null }
}

/** Uses the GPS only while the view is chosen and the screen is on. */
@OptIn(ExperimentalCoroutinesApi::class)
@Composable
internal fun rememberBarSpeed(settings: LauncherSettings): BarSpeed {
    val context = LocalContext.current
    val chosen = BarView.SPEED in settings.barViews
    val kmh = produceState<Float?>(null, chosen, settings.speedSource) {
        value = null
        if (!chosen) return@produceState
        // Nothing tells when the permission is granted: it is looked at again when Home comes or goes, or the service starts.
        combine(DriveReader.screenOn(context), FloatingIsland.launcherVisible, DriverAssists.gpsReady) { on, _, _ -> on && SpeedReader.hasGpsPermission(context) }
            .distinctUntilChanged()
            .flatMapLatest { if (it) SpeedReader.freshKmh(context, settings.speedSource) else flowOf(null) }
            .collect { value = it }
    }
    val measured = remember(kmh) { derivedStateOf { kmh.value ?: 0f } }
    val over = rememberSpeedAlert(
        remember(measured) { VehicleSpeed(measured, measured, needsGps = false) },
        settings.assistSpeedLimitKmh.takeIf { chosen && settings.speedAlert },
    )
    return remember(kmh, over) { BarSpeed(kmh, over) }
}

/** Large figure and unit, on a red plate while over the driver's own limit. Empty without a recent measurement. */
@Composable
internal fun SpeedView(speed: BarSpeed, unit: SpeedUnit) {
    val mph = SpeedUnits.usesMph(unit, Locale.current.region)
    val shown by remember(speed, mph) { derivedStateOf { speed.kmh?.let { SpeedUnits.display(it, mph).roundToInt() } } }
    Row(
        Modifier.speedAlert(speed.over, corner = 16.dp).padding(horizontal = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        shown?.let {
            Text(
                "$it",
                Modifier.alignByBaseline(),
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
            Text(
                SpeedUnits.label(mph),
                Modifier.alignByBaseline(),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
        }
    }
}
