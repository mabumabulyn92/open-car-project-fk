package org.opencarproject.launcher.presentation.settings

import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.opencarproject.launcher.R
import org.opencarproject.launcher.core.model.LauncherSettings
import org.opencarproject.launcher.core.pure.WakeRoutine
import org.opencarproject.launcher.core.pure.WakeVolumeRange
import org.opencarproject.launcher.core.pure.snap
import org.opencarproject.launcher.data.source.WakeSource
import org.opencarproject.launcher.presentation.widget.WakeRoutineRunner

/** What to do when the car starts. */
internal fun SettingItems.wakeRoutine(settings: LauncherSettings, onChange: ((LauncherSettings) -> LauncherSettings) -> Unit) {
    val range = WakeVolumeRange.first / 100f..WakeVolumeRange.last / 100f
    switch(R.string.settings_wake_volume, R.string.settings_wake_volume_desc, settings.wakeVolume) { v -> onChange { it.copy(wakeVolume = v) } }
    slider(
        R.string.settings_wake_volume_max, settings.wakeVolumePercent / 100f, range, steps = 11,
        parent = R.string.settings_wake_volume,
        visible = settings.wakeVolume,
    ) { v -> onChange { it.copy(wakeVolumePercent = Math.round(snap(v, 20, range) * 100)) } }
    switch(R.string.settings_wake_music, R.string.settings_wake_music_desc, settings.wakeMusic) { v -> onChange { it.copy(wakeMusic = v) } }
    item(
        R.string.settings_wake_check,
        parent = R.string.settings_wake_music,
        nested = false,
        visible = settings.wakeVolume || settings.wakeMusic,
    ) { WakeCheck() }
}

/** Whether this unit has let the launcher notice a start, and a test of the routine. */
@Composable
private fun WakeCheck() {
    val context = LocalContext.current
    val report by remember { WakeSource(context.applicationContext).report }.collectAsStateWithLifecycle()
    val last = report
    val status = if (last == null) {
        stringResource(R.string.wake_none)
    } else {
        val text = when (last.wake) {
            WakeRoutine.Wake.STARTED -> R.string.wake_started
            WakeRoutine.Wake.SHORT_SLEEP -> R.string.wake_short
            WakeRoutine.Wake.ALREADY_PLAYING -> R.string.wake_playing
        }
        val flags = DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH
        stringResource(text, DateUtils.formatDateTime(context, last.atMs, flags))
    }
    SettingBlock(stringResource(R.string.settings_wake_check), status) {
        OverlayPermission(true)
        TestButton(R.string.settings_reverse_test) { WakeRoutineRunner.test(context) }
    }
}
