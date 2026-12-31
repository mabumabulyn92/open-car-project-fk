package org.opencarproject.launcher.presentation.widget.bar

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import org.opencarproject.launcher.R
import org.opencarproject.launcher.core.pure.GearLever
import org.opencarproject.launcher.data.source.DriveReader
import org.opencarproject.launcher.presentation.common.label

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

/** The gear lever and its position. */
@Composable
internal fun GearLeverView(lever: GearLever, modifier: Modifier = Modifier) {
    val position = stringResource(lever.label)
    val description = stringResource(R.string.lever_reading, position)
    Row(
        modifier.clearAndSetSemantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_gear_lever), null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(position, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
    }
}
