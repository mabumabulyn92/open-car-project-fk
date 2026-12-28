package org.opencarproject.launcher.presentation.widget.bar

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.opencarproject.launcher.R
import org.opencarproject.launcher.core.model.ClimateState
import org.opencarproject.launcher.presentation.widget.AirModeIcon
import org.opencarproject.launcher.presentation.widget.FanBars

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
