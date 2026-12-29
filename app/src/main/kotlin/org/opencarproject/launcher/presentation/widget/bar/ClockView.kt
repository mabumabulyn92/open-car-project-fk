package org.opencarproject.launcher.presentation.widget.bar

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.opencarproject.launcher.core.model.TimeFormat
import org.opencarproject.launcher.presentation.common.rememberClock

/** The time, with the short date next to it. */
@Composable
internal fun ClockView(timeFormat: TimeFormat) {
    val clock = rememberClock(timeFormat)
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            clock.time,
            Modifier.alignByBaseline(),
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
        Text(
            clock.date,
            Modifier.alignByBaseline(),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}
