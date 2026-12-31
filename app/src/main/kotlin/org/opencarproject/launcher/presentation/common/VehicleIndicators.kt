package org.opencarproject.launcher.presentation.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.opencarproject.launcher.R
import org.opencarproject.launcher.data.source.VehicleSignals

@Composable
fun rememberVehicleSignals(): VehicleSignals.State {
    val state by remember { VehicleSignals.observe() }.collectAsStateWithLifecycle(VehicleSignals.State())
    return state
}

/** Dashboard-style tell-tales in the dock: headlights on, reverse gear. Nothing while both are off. */
@Composable
fun VehicleIndicators(modifier: Modifier = Modifier, state: VehicleSignals.State = rememberVehicleSignals()) {
    if (!state.headlights && !state.reverse) return
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (state.headlights) {
            Icon(
                painter = painterResource(R.drawable.ic_headlight),
                contentDescription = stringResource(R.string.vehicle_headlights_on),
                // Dashboard convention: the low-beam tell-tale is green, on light and dark themes.
                tint = TELLTALE_GREEN,
                modifier = Modifier.size(32.dp),
            )
        }
        if (state.headlights && state.reverse) Spacer(Modifier.width(12.dp))
        if (state.reverse) GearBadge(stringResource(R.string.vehicle_gear_reverse), stringResource(R.string.vehicle_reverse_gear))
    }
}

/** The gear on a plate of the accent color. */
@Composable
fun GearBadge(gear: String, description: String, modifier: Modifier = Modifier) {
    Box(
        modifier
            .height(36.dp)
            .widthIn(min = 36.dp)
            .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp)
            .clearAndSetSemantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            gear,
            color = MaterialTheme.colorScheme.onPrimary,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

internal val TELLTALE_GREEN = Color(0xFF2EB84B)
