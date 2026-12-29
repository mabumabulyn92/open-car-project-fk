package org.opencarproject.launcher.presentation.widget.bar

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.opencarproject.launcher.R
import org.opencarproject.launcher.core.model.ClimateState
import org.opencarproject.launcher.core.model.ClimateToggle
import org.opencarproject.launcher.presentation.widget.AirModeIcon
import org.opencarproject.launcher.presentation.widget.FanBars
import org.opencarproject.launcher.presentation.widget.label

/** Kept for the state, which is also the free part to tap for the next view. */
private val STATE_WIDTH = 120.dp
internal val BUTTON_WIDTH = 60.dp

/**
 * [ClimateView] and, at the right, a button for each of [commands] that fits, whether the climate is on
 * or off, so none of them moves. A button is lit only when the car says so, never by the press itself.
 */
@Composable
internal fun ClimateControls(state: ClimateState, commands: Set<String>, onPress: (String) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val fitting = ((maxWidth - STATE_WIDTH) / BUTTON_WIDTH).toInt().coerceAtLeast(0)
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { ClimateView(state) }
            ClimateToggle.entries.filter { it.command in commands }.take(fitting).forEach { toggle ->
                ToggleButton(toggle, toggle.isOn(state)) { onPress(toggle.command) }
            }
        }
    }
}

/** As tall as the bar, for the finger; the lit part leaves a gap to the next one. */
@Composable
private fun ToggleButton(toggle: ClimateToggle, on: Boolean, onPress: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val tint = if (on) colors.onPrimary else colors.onSurface
    val label = stringResource(toggle.label)
    Box(
        Modifier
            .width(BUTTON_WIDTH)
            .fillMaxHeight()
            .toggleable(on, role = Role.Switch) { onPress() }
            .padding(4.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (on) colors.primary else Color.Transparent),
        contentAlignment = Alignment.Center,
    ) {
        val size = Modifier.size(32.dp)
        when (toggle) {
            ClimateToggle.FRONT_DEFROST -> Icon(painterResource(R.drawable.ic_defrost_front), label, size, tint)
            ClimateToggle.REAR_DEFROST -> Icon(painterResource(R.drawable.ic_defrost_rear), label, size, tint)
            ClimateToggle.AC -> Icon(Icons.Rounded.AcUnit, label, size, tint)
            ClimateToggle.AUTO -> Text(label, color = tint, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
            ClimateToggle.RECIRCULATION -> Icon(painterResource(R.drawable.ic_recirculation), label, size, tint)
        }
    }
}

/** Air mode and fan while the climate is on, otherwise a dimmed "Off". */
@Composable
internal fun ClimateView(state: ClimateState) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (state.power) {
            AirModeIcon(state, size = 32.dp)
            Spacer(Modifier.width(12.dp))
            FanBars(state)
        } else {
            Icon(Icons.Rounded.PowerSettingsNew, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.climate_off), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
