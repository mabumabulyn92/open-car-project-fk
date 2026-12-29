package org.opencarproject.launcher.presentation.widget.bar

import android.content.Context
import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.opencarproject.launcher.R
import org.opencarproject.launcher.core.pure.VolumeDial
import org.opencarproject.launcher.data.source.MusicVolume
import org.opencarproject.launcher.presentation.common.volumeIcon

/** The volume for the bar: its calls to the stereo are made one after the other, off the main thread. */
internal class BarVolume {

    private var dial = VolumeDial(1)
    private var max = 1
    private val wake = Channel<Unit>(Channel.CONFLATED)

    /** Null while it isn't known. */
    var percent by mutableStateOf<Int?>(null)
        private set

    /** One step up or down, shown at once. */
    fun press(steps: Int) {
        dial.press(steps, SystemClock.elapsedRealtime())
        publish()
        wake.trySend(Unit)
    }

    /** Keeps [percent] up to date, and sets what was pressed, until cancelled. */
    suspend fun follow(context: Context) {
        val volume = withContext(Dispatchers.IO) { MusicVolume(context) }
        max = volume.max
        dial = VolumeDial(max)
        val stop = volume.listen { wake.trySend(Unit) }
        try {
            while (true) {
                val pressed = dial.takeUnsent()
                val level = withContext(Dispatchers.IO) {
                    if (pressed != null) volume.set(pressed)
                    volume.get()
                }
                val again = dial.read(level, SystemClock.elapsedRealtime())
                publish()
                if (again != null) withTimeoutOrNull(again) { wake.receive() } else wake.receive()
            }
        } finally {
            stop()
            percent = null
        }
    }

    private fun publish() {
        percent = dial.level?.let { (it * 100f / max).roundToInt() }
    }
}

/** Listens for changes only while the view is [chosen]. */
@Composable
internal fun rememberBarVolume(chosen: Boolean): BarVolume {
    val context = LocalContext.current
    val volume = remember { BarVolume() }
    LaunchedEffect(chosen) { if (chosen) volume.follow(context) }
    return volume
}

/** − and + at the sides; the level between them is left free for the tap that changes the view. */
@Composable
internal fun VolumeView(percent: Int, onPress: (steps: Int) -> Unit) {
    Row(Modifier.widthIn(max = 480.dp).fillMaxHeight(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        ControlButton(Icons.Rounded.Remove, R.string.volume_down, BUTTON_WIDTH) { onPress(-1) }
        Icon(volumeIcon(percent), stringResource(R.string.element_volume), Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onSurface)
        LinearProgressIndicator(
            progress = { percent / 100f },
            Modifier.weight(1f).height(8.dp).clip(CircleShape),
            // Without the gap and the round ends, which on a short track hide what is left of it.
            strokeCap = StrokeCap.Butt,
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
        Text(
            stringResource(R.string.percent, percent),
            // Fits 100 %: nothing moves as the level changes.
            Modifier.width(72.dp),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
            maxLines = 1,
            softWrap = false,
        )
        ControlButton(Icons.Rounded.Add, R.string.volume_up, BUTTON_WIDTH) { onPress(1) }
    }
}
