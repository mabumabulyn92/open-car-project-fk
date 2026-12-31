package org.opencarproject.launcher.presentation.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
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
import org.opencarproject.launcher.core.model.GearStyle
import org.opencarproject.launcher.core.pure.GearLever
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

/** Position of the gear lever, in the [style] chosen. */
@Composable
fun GearIndicator(lever: GearLever, style: GearStyle, modifier: Modifier = Modifier) {
    val description = stringResource(R.string.lever_reading, stringResource(lever.label))
    if (style != GearStyle.ALL_GEARS) return GearBadge(stringResource(lever.label), description, modifier, style)
    Row(modifier.clearAndSetSemantics { contentDescription = description }, Arrangement.spacedBy(2.dp), Alignment.CenterVertically) {
        GearLever.entries.forEach { GearBadge(stringResource(it.label), "", style = if (it == lever) GearStyle.PLATE else GearStyle.ALL_GEARS) }
    }
}

/** One gear; [GearStyle.ALL_GEARS] is one that isn't in use. */
@Composable
private fun GearBadge(gear: String, description: String, modifier: Modifier = Modifier, style: GearStyle = GearStyle.PLATE) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier
            .height(36.dp)
            .widthIn(min = 36.dp)
            .then(
                when (style) {
                    GearStyle.PLATE -> Modifier.background(colors.primary, shape)
                    GearStyle.OUTLINE -> Modifier.border(2.dp, colors.primary, shape)
                    GearStyle.LETTER, GearStyle.ALL_GEARS -> Modifier
                },
            )
            .padding(horizontal = 8.dp)
            .clearAndSetSemantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            gear,
            color = when (style) {
                GearStyle.PLATE -> colors.onPrimary
                GearStyle.OUTLINE -> colors.primary
                GearStyle.LETTER -> colors.onSurface
                GearStyle.ALL_GEARS -> colors.onSurfaceVariant.copy(alpha = 0.6f)
            },
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

internal val TELLTALE_GREEN = Color(0xFF2EB84B)
