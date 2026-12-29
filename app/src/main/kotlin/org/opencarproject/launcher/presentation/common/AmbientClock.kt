package org.opencarproject.launcher.presentation.common

import android.os.SystemClock
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import org.opencarproject.launcher.core.pure.AmbientRest
import org.opencarproject.launcher.core.pure.LoopPhase

/** ~12 fps: light, and smooth enough for slow decorative motion. */
private const val AMBIENT_TICK_MS = 80L

private val ambientMillis = mutableLongStateOf(0L)
private val lastUse = mutableLongStateOf(0L)

/** The user touched the screen or came back to it: the decorative loops move again for a while. */
fun wakeAmbientClock() {
    lastUse.longValue = SystemClock.uptimeMillis()
}

/** False while the clock is stopped, for effects that must not freeze halfway (a lightning flash). */
var ambientMoving by mutableStateOf(false)
    private set

/**
 * Drives the shared clock of decorative loops (backgrounds, glows, idle icons). Any animation
 * redraws the whole launcher window, which head-unit GPUs struggle with at 60 fps, so these
 * loops tick together at a low rate instead of every frame, unless [smooth] asks for every frame.
 * With nobody using the screen and no music [playing] they stop (see [AmbientRest]) and later go
 * on from where they were. Call once from the home screen.
 */
@Composable
fun AmbientClockEffect(smooth: Boolean = false, playing: Boolean = false) {
    LaunchedEffect(smooth, playing) {
        wakeAmbientClock()
        var last = 0L
        try {
            while (true) {
                if (AmbientRest.rests(SystemClock.uptimeMillis(), lastUse.longValue, playing, smooth)) {
                    ambientMoving = false
                    val before = lastUse.longValue
                    snapshotFlow { lastUse.longValue }.first { it != before }
                    last = 0L
                }
                ambientMoving = true
                withFrameMillis { now ->
                    if (last != 0L) ambientMillis.longValue += now - last
                    last = now
                }
                if (!smooth) delay(AMBIENT_TICK_MS)
            }
        } finally {
            ambientMoving = false
        }
    }
}

/**
 * Low-rate stand-in for an infinite tween: goes from [from] to [to] every [periodMs], and back
 * again when [reverse]. Read it in the draw phase so a tick only redraws. It only moves while
 * [AmbientClockEffect] runs (the home screen): elsewhere it stays at [from].
 */
@Composable
fun rememberAmbientFloat(
    from: Float,
    to: Float,
    periodMs: Int,
    easing: Easing = LinearEasing,
    reverse: Boolean = false,
): State<Float> = remember(from, to, periodMs, easing, reverse) {
    derivedStateOf {
        from + (to - from) * easing.transform(LoopPhase.fraction(ambientMillis.longValue, periodMs, reverse))
    }
}
