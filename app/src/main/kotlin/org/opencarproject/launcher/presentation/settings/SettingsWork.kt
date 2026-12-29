package org.opencarproject.launcher.presentation.settings

import android.content.Context
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.opencarproject.launcher.R
import org.opencarproject.launcher.core.pure.AppVersion
import org.opencarproject.launcher.data.source.AppRelease
import org.opencarproject.launcher.data.source.DriveReader
import org.opencarproject.launcher.data.source.PhoneLinkSource
import org.opencarproject.launcher.data.source.StartupMediaSource
import org.opencarproject.launcher.data.source.UpdateSource
import org.opencarproject.launcher.data.source.VehicleSignals
import org.opencarproject.launcher.presentation.navbar.NavBarService
import org.opencarproject.launcher.presentation.navbar.RootResult
import org.opencarproject.launcher.presentation.navbar.StatusBarButtons
import org.opencarproject.launcher.presentation.widget.installedNavigationApps

/** What this device has that some settings need. Empty until [load] answers: those settings aren't listed. */
class SettingsDevice(
    /** Package and name of each navigation app. */
    val navApps: List<Pair<String, String>> = emptyList(),
    val hasZLink: Boolean = false,
    /** The head unit says whether the headlights are on. */
    val reportsHeadlights: Boolean = false,
    val cameraIds: List<String> = emptyList(),
    val hasAccelerometer: Boolean = false,
    /** Installed version of the launcher. */
    val version: String = "",
) {
    companion object {
        /** Asks the system services, off the main thread: some head units take long to answer. */
        suspend fun load(context: Context): SettingsDevice = withContext(Dispatchers.IO) {
            SettingsDevice(
                navApps = runCatching { context.installedNavigationApps().map { it.packageName to it.label } }.getOrDefault(emptyList()),
                hasZLink = context.packageManager.getLaunchIntentForPackage(PhoneLinkSource.ZLINK) != null,
                reportsHeadlights = VehicleSignals.reportsHeadlights(),
                cameraIds = runCatching { context.getSystemService(CameraManager::class.java).cameraIdList.toList() }.getOrDefault(emptyList()),
                hasAccelerometer = DriveReader.hasAccelerometer(context),
                version = UpdateSource.currentVersion(context),
            )
        }
    }
}

/**
 * Slow work started from a setting. It belongs to the whole settings screen, not to its row, so
 * scrolling away or opening another category doesn't cancel a download; closing the settings does.
 */
@Stable
internal class SettingsWork(private val context: Context, val scope: CoroutineScope) {

    // ---- Updates ----

    /** Newer release found by the last check. */
    var release by mutableStateOf<AppRelease?>(null)
        private set

    /** Message about the update (string resource), null before the first check. */
    var updateStatus by mutableStateOf<Int?>(null)
        private set
    var updating by mutableStateOf(false)
        private set

    fun checkForUpdate() = update(R.string.settings_updates_checking) {
        val latest = UpdateSource.latest()
        release = latest?.takeIf { AppVersion.isNewer(it.version, UpdateSource.currentVersion(context)) }
        when {
            latest == null -> R.string.settings_updates_error
            release != null -> R.string.settings_updates_available
            else -> R.string.settings_updates_latest
        }
    }

    /** Success shows Android's install screen; the app restarts once it's done. */
    fun installUpdate() {
        val found = release ?: return
        update(R.string.settings_updates_downloading) {
            if (UpdateSource.install(context, found)) R.string.settings_updates_available else R.string.settings_updates_error
        }
    }

    private fun update(progress: Int, block: suspend () -> Int) {
        if (updating) return
        updating = true
        updateStatus = progress
        scope.launch {
            updateStatus = block()
            updating = false
        }
    }

    // ---- Navigation bar ----

    /** This head unit's buttons are in the status bar, each in its own fixed place. */
    val navInStatusBar by lazy { StatusBarButtons.find(context) != null }
    var enablingNavBar by mutableStateOf(false)
        private set
    var navBarResult by mutableStateOf(RootResult.ON)
        private set

    fun enableNavBar() {
        if (enablingNavBar) return
        enablingNavBar = true
        scope.launch {
            navBarResult = NavBarService.enableWithRoot(context)
            enablingNavBar = false
        }
    }

    // ---- Startup animation ----

    /** Opens the system's file picker for the driver's own startup animation. */
    var pickStartupFile: () -> Unit = {}
        internal set
    var importingStartup by mutableStateOf(false)
        private set

    internal fun importStartup(uri: Uri, onImported: () -> Unit) {
        importingStartup = true
        scope.launch {
            if (StartupMediaSource.import(context.applicationContext, uri)) onImported() else startupFailed()
            importingStartup = false
        }
    }

    internal fun startupFailed() = Toast.makeText(context, R.string.startup_custom_error, Toast.LENGTH_LONG).show()
}

@Composable
internal fun rememberSettingsWork(onStartupImported: () -> Unit): SettingsWork {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val work = remember { SettingsWork(context, scope) }
    val imported by rememberUpdatedState(onStartupImported)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) work.importStartup(uri) { imported() }
    }
    // Some head units ship without a file picker.
    work.pickStartupFile = pick@{
        // Two copies at once would write the same file.
        if (work.importingStartup) return@pick
        runCatching { picker.launch(arrayOf("video/*", "image/*")) }.onFailure { work.startupFailed() }
    }
    return work
}
