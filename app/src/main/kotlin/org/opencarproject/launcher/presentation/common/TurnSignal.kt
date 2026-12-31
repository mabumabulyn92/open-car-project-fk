package org.opencarproject.launcher.presentation.common

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.opencarproject.launcher.R
import org.opencarproject.launcher.core.pure.CarSignals

/** Half a blink: about 85 a minute, within the 60 to 120 of real ones. */
private const val BLINK_MS = 350L

/**
 * One arrow of the dashboard: green and blinking while [signals] has it on, both at once with the
 * hazard lights; [idle] otherwise. It keeps its own rhythm: the car is read too seldom to follow the lamps'.
 */
@Composable
fun TurnSignal(signals: CarSignals?, right: Boolean, modifier: Modifier = Modifier, size: Dp = 40.dp, idle: Color = Color.Transparent) {
    val on = signals != null && (signals.hazard || if (right) signals.right else signals.left)
    val lit by produceState(true, on) {
        value = true
        while (on) {
            delay(BLINK_MS)
            value = !value
        }
    }
    @StringRes val name = when {
        signals?.hazard == true -> R.string.car_status_hazard
        right -> R.string.car_status_right
        else -> R.string.car_status_left
    }
    Icon(
        painterResource(R.drawable.ic_turn_signal),
        if (on) stringResource(name) else null,
        // Read while drawing: a blink redraws the arrow, nothing else.
        modifier.size(size).graphicsLayer {
            alpha = if (lit) 1f else 0.15f
            if (right) scaleX = -1f
        },
        tint = if (on) TELLTALE_GREEN else idle,
    )
}
