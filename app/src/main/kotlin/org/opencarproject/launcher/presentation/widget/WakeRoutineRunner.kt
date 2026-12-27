package org.opencarproject.launcher.presentation.widget

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.media.AudioManager
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.VolumeDown
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.opencarproject.launcher.R
import org.opencarproject.launcher.core.model.LauncherSettings
import org.opencarproject.launcher.core.pure.WakeRoutine
import org.opencarproject.launcher.core.pure.WakeRoutine.Sleep
import org.opencarproject.launcher.core.pure.WakeRoutine.Wake
import org.opencarproject.launcher.core.ui.theme.LauncherTheme
import org.opencarproject.launcher.data.source.MediaSessionSource
import org.opencarproject.launcher.data.source.StereoVolume
import org.opencarproject.launcher.data.source.VehicleSignals
import org.opencarproject.launcher.data.source.WakeSource
import org.opencarproject.launcher.presentation.common.OverlayOwner
import org.opencarproject.launcher.presentation.common.localized

/**
 * What the launcher does when the car starts (see [WakeRoutine]): lowers a volume left too loud and
 * plays the music where it was. A few seconds before the music it says so over any app, with a
 * button that leaves everything as it was.
 */
// Holds only a window built on the application context, removed when the routine ends.
@SuppressLint("StaticFieldLeak")
object WakeRoutineRunner {

    private const val COUNTDOWN_S = 6
    /** The firmware sets its own volume while it starts: it is checked again at this point of the countdown. */
    private const val RECHECK_AT_S = 2
    /** Longest wait for the startup animation or reverse gear before giving up. */
    private const val BUSY_LIMIT_MS = 120_000L

    private var settings = LauncherSettings()
    private var receiver: BroadcastReceiver? = null
    private var started = false
    private val scope: CoroutineScope = MainScope()
    private var job: Job? = null
    /** Volume to go back to if the driver cancels; null if it wasn't touched. */
    private var volumeBefore: Int? = null
    private var view: ComposeView? = null
    private var owner: OverlayOwner? = null

    /** What the notice shows: seconds until the music (null: only the volume) and the level it was lowered to. */
    private data class Notice(val seconds: Int?, val volumePercent: Int?)

    private val notice = MutableStateFlow(Notice(null, null))

    /** Follows the settings: called on every change from process start. */
    fun apply(context: Context, next: LauncherSettings) {
        val app = context.applicationContext
        settings = next
        val first = !started
        started = true
        if (!next.wakeVolume && !next.wakeMusic) {
            receiver?.let { app.unregisterReceiver(it) }
            receiver = null
            stop(app)
            return
        }
        if (receiver != null) return
        val source = WakeSource(app)
        if (first) react(app, source, WakeRoutine.onProcessStart(source.sleep, source.bootCount, source.now, source.screenOn, source.playing))
        // Asleep: what was recorded when the screen went off is still needed.
        if (source.screenOn) source.sleep = Sleep(source.bootCount, null)
        receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                if (intent.action == Intent.ACTION_SCREEN_OFF) {
                    stop(app)
                    source.sleep = Sleep(source.bootCount, source.now)
                } else {
                    val wake = WakeRoutine.onScreenOn(source.sleep, source.bootCount, source.now, source.playing)
                    source.sleep = Sleep(source.bootCount, null)
                    react(app, source, wake)
                }
            }
        }.also {
            val filter = IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) }
            ContextCompat.registerReceiver(app, it, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        }
    }

    /** Settings "Test" button. */
    fun test(context: Context) = run(context.applicationContext)

    private fun react(app: Context, source: WakeSource, wake: Wake?) {
        if (wake == null) return
        source.record(wake)
        if (wake == Wake.STARTED) run(app)
    }

    private fun run(app: Context) {
        stop(app)
        val s = settings
        volumeBefore = null
        if (s.wakeVolume) lower(app, s.wakeVolumePercent)
        job = scope.launch {
            MediaSessionSource.start(app)
            try {
                val ready = withTimeoutOrNull(BUSY_LIMIT_MS) {
                    StartupOverlay.covering.first { !it }
                    VehicleSignals.observe().first { !it.reverse }
                }
                if (ready == null) return@launch
                val music = s.wakeMusic && MediaSessionSource.canResume(app)
                if (!music && volumeBefore == null) {
                    // Nothing to say, but the firmware may still bring its own volume back.
                    delay((COUNTDOWN_S - RECHECK_AT_S) * 1000L)
                    if (s.wakeVolume) lower(app, s.wakeVolumePercent)
                    if (volumeBefore == null) return@launch
                }
                for (left in COUNTDOWN_S downTo 1) {
                    if (left == RECHECK_AT_S && s.wakeVolume) lower(app, s.wakeVolumePercent)
                    notice.value = Notice(left.takeIf { music }, s.wakeVolumePercent.takeIf { volumeBefore != null })
                    show(app)
                    delay(1_000)
                }
                // Some players start on their own with the car.
                if (music && !WakeSource(app).playing) MediaSessionSource.resume(app)
            } finally {
                MediaSessionSource.stop()
                hide(app)
            }
        }
    }

    private fun stop(app: Context) {
        job?.cancel()
        job = null
        hide(app)
    }

    private fun cancel(app: Context) {
        stop(app)
        volumeBefore?.let { setVolume(app, it) }
        volumeBefore = null
    }

    private fun lower(app: Context, percent: Int) {
        val stereo = StereoVolume.get()
        val audio = app.getSystemService(AudioManager::class.java)
        val current = stereo ?: audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        val max = if (stereo != null) StereoVolume.MAX else audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val target = WakeRoutine.lowerTo(percent, current, max) ?: return
        if (volumeBefore == null) volumeBefore = current
        setVolume(app, target)
    }

    private fun setVolume(app: Context, level: Int) {
        if (StereoVolume.get() != null) return StereoVolume.set(level)
        // Fails while "Do not disturb" is on.
        runCatching { app.getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_MUSIC, level, 0) }
    }

    /** Without the permission to draw over other apps the routine works the same, only silently. */
    private fun show(app: Context) {
        if (view != null || !Settings.canDrawOverlays(app)) return
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM }
        val lifecycle = OverlayOwner()
        val compose = ComposeView(app.localized(settings.appLanguage)).apply {
            setViewTreeLifecycleOwner(lifecycle)
            setViewTreeSavedStateRegistryOwner(lifecycle)
            setContent {
                val current by notice.collectAsStateWithLifecycle()
                LauncherTheme(themeMode = settings.themeMode, accent = settings.accentColor) {
                    NoticePill(current, onCancel = { cancel(app) })
                }
            }
        }
        if (runCatching { app.getSystemService(WindowManager::class.java).addView(compose, params) }.isFailure) return lifecycle.destroy()
        view = compose
        owner = lifecycle
        lifecycle.resume()
    }

    private fun hide(app: Context) {
        view?.let { runCatching { app.getSystemService(WindowManager::class.java).removeView(it) } }
        owner?.destroy()
        view = null
        owner = null
    }

    @Composable
    private fun NoticePill(notice: Notice, onCancel: () -> Unit) {
        Surface(
            // Above the dock.
            Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 120.dp),
            shape = RoundedCornerShape(32.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 12.dp,
        ) {
            Row(
                Modifier.padding(start = 24.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Icon(
                    if (notice.seconds != null) Icons.Rounded.MusicNote else Icons.Rounded.VolumeDown,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(36.dp),
                )
                Column {
                    notice.seconds?.let {
                        Text(pluralStringResource(R.plurals.wake_music_in, it, it), style = MaterialTheme.typography.titleLarge)
                    }
                    notice.volumePercent?.let {
                        Text(
                            stringResource(R.string.wake_volume_lowered, it),
                            style = if (notice.seconds == null) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
                Button(onClick = onCancel, modifier = Modifier.heightIn(min = 64.dp)) {
                    Text(stringResource(R.string.cancel), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}
