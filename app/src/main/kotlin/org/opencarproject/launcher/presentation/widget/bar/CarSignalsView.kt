package org.opencarproject.launcher.presentation.widget.bar

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import org.opencarproject.launcher.data.source.DriveReader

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
