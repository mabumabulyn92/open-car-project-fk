package org.opencarproject.launcher

import android.app.Application
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import org.opencarproject.launcher.data.source.DayNightSource
import org.opencarproject.launcher.data.source.PhoneLinkSource
import org.opencarproject.launcher.data.source.SettingsDataSource
import org.opencarproject.launcher.presentation.reverse.ReverseOverlay
import org.opencarproject.launcher.presentation.update.UpdateNotifier
import org.opencarproject.launcher.presentation.widget.ClimateOverlay
import org.opencarproject.launcher.presentation.widget.DoorOverlay
import org.opencarproject.launcher.presentation.assist.DriverAssists
import org.opencarproject.launcher.presentation.widget.NativeAcPopupGuard
import org.opencarproject.launcher.presentation.widget.StartupOverlay
import org.opencarproject.launcher.presentation.widget.VolumeOverlay
import org.opencarproject.launcher.presentation.widget.WakeRoutineRunner
import org.opencarproject.launcher.presentation.widget.FloatingIsland
import org.opencarproject.launcher.presentation.common.MusicLevels

/**
 * Starts what must work without the home screen being open: the reverse overlay and the floating
 * music island and the climate bar follow the settings (as does the daily update check) the settings from process start (boot, reinstall, or the system rebinding the notification
 * listener), so reverse gear shows it even while another app is in front.
 */
class LauncherApp : Application() {
    override fun onCreate() {
        super.onCreate()
        PhoneLinkSource.start(this)
        MainScope().launch { SettingsDataSource(this@LauncherApp).settingsFlow.collect {
            DayNightSource.apply(this@LauncherApp, it)
            ReverseOverlay.apply(this@LauncherApp, it)
            FloatingIsland.apply(this@LauncherApp, it)
            MusicLevels.apply(it)
            ClimateOverlay.apply(this@LauncherApp, it)
            NativeAcPopupGuard.apply(this@LauncherApp, it)
            DoorOverlay.apply(this@LauncherApp, it)
            VolumeOverlay.apply(this@LauncherApp, it)
            StartupOverlay.apply(this@LauncherApp, it)
            DriverAssists.apply(this@LauncherApp, it)
            WakeRoutineRunner.apply(this@LauncherApp, it)
            UpdateNotifier.apply(this@LauncherApp, it)
        } }
    }
}
