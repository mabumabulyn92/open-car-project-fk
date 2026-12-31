package org.opencarproject.launcher.presentation.widget.bar

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import org.opencarproject.launcher.core.model.LauncherSettings
import org.opencarproject.launcher.core.pure.GearLever
import org.opencarproject.launcher.data.source.DriveReader
import org.opencarproject.launcher.data.source.ObdSource
import org.opencarproject.launcher.presentation.common.GearIndicator
import org.opencarproject.launcher.presentation.common.TurnSignal
import org.opencarproject.launcher.presentation.common.rememberVehicleSignals

/** [values] while they are [chosen] and the screen is on: the bar is always there, and what it collects the car is asked for. */
@OptIn(ExperimentalCoroutinesApi::class)
@Composable
internal fun <T> rememberCarValue(chosen: Boolean, values: () -> Flow<T?>): State<T?> {
    val context = LocalContext.current
    return produceState<T?>(null, chosen) {
        value = null
        if (chosen) DriveReader.screenOn(context).flatMapLatest { on -> if (on) values() else flowOf(null) }.collect { value = it }
    }
}

/** Turn signals with the gear lever between them, for Home's top bar. The car is only asked while Home shows. */
@Composable
fun CarSignalsGroup(settings: LauncherSettings, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val signals by remember(settings.barTurnSignals) {
        if (settings.barTurnSignals) ObdSource.signals(context) else flowOf(null)
    }.collectAsStateWithLifecycle(null)
    val lever by remember(settings.barGearLever) {
        if (settings.barGearLever) ObdSource.lever(context) else flowOf(null)
    }.collectAsStateWithLifecycle(null)
    val reverse = rememberVehicleSignals().reverse
    val idle = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
    Row(modifier, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        if (settings.barTurnSignals) TurnSignal(signals, right = false, idle = idle)
        shownLever(settings, reverse, lever)?.let { GearIndicator(it, settings.gearStyle) }
        if (settings.barTurnSignals) TurnSignal(signals, right = true, idle = idle)
    }
}

/** The reverse wire tells at once; the adapter, a few seconds later. */
internal fun shownLever(settings: LauncherSettings, reverse: Boolean, fromCar: GearLever?): GearLever? =
    if (settings.barGearLever && reverse) GearLever.REVERSE else fromCar
