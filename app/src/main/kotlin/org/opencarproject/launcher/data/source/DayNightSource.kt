package org.opencarproject.launcher.data.source

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.opencarproject.launcher.core.model.LauncherSettings
import org.opencarproject.launcher.core.model.ThemeMode
import org.opencarproject.launcher.core.pure.DayNightDecider
import org.opencarproject.launcher.core.pure.SunPosition
import org.opencarproject.launcher.core.ui.theme.AutoTheme
import java.io.File
import java.util.Calendar
import java.util.Locale

/**
 * Drives [AutoTheme] while the theme is [ThemeMode.AUTO]. It never asks for a location of its own:
 * it reuses the last one the system knows and remembers a rough one (0.1°, about 11 km), so the sun
 * is right from the first second after the car starts, even in a garage or offline.
 */
object DayNightSource {

    private const val TICK_MS = 2_000L
    private const val AREA_REFRESH_MS = 60_000L

    private val scope: CoroutineScope = MainScope()
    private var job: Job? = null
    private var followHeadlights = true

    /** Follows the settings: called on every change from process start. */
    fun apply(context: Context, settings: LauncherSettings) {
        val app = context.applicationContext
        // Read on every tick, so switching it needs no restart.
        followHeadlights = settings.themeFollowsHeadlights
        if (settings.themeMode != ThemeMode.AUTO) {
            job?.cancel()
            job = null
            return
        }
        if (job != null) return
        // Immediate, and the first area read inline: the launcher never opens in the wrong theme and then flips.
        job = scope.launch(Dispatchers.Main.immediate) {
            val decider = DayNightDecider()
            var area: Pair<Double, Double>? = null
            var areaAt: Long? = null
            while (true) {
                val now = SystemClock.elapsedRealtime()
                if (areaAt.let { it == null || now - it >= AREA_REFRESH_MS }) {
                    area = if (areaAt == null) currentArea(app) else withContext(Dispatchers.IO) { currentArea(app) }
                    areaAt = now
                }
                val wantsNight = DayNightDecider.wantsNight(
                    headlightsOn = followHeadlights && VehicleSignals.headlightsOn(),
                    sunUp = area?.let { (lat, lon) -> SunPosition.isUp(System.currentTimeMillis() / 1000, lat, lon) },
                    hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY),
                )
                AutoTheme.night = decider.update(wantsNight, SystemClock.elapsedRealtime())
                delay(TICK_MS)
            }
        }
    }

    /** The last place the system knows, or the one remembered from an earlier drive. */
    @SuppressLint("MissingPermission") // checked here
    private fun currentArea(context: Context): Pair<Double, Double>? {
        // Outside backups: where the car is stays on the unit.
        val file = File(context.noBackupFilesDir, "last_area")
        val saved = runCatching { file.readText().split(",").let { it[0].toDouble() to it[1].toDouble() } }.getOrNull()
        if (context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) return saved
        val manager = context.getSystemService(LocationManager::class.java) ?: return saved
        val last = manager.getProviders(true)
            .mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time } ?: return saved
        // Locale.US: other locales write a decimal comma, which is the separator here.
        val text = String.format(Locale.US, "%.1f,%.1f", last.latitude, last.longitude)
        val area = text.split(",").let { it[0].toDouble() to it[1].toDouble() }
        if (area != saved) runCatching { file.writeText(text) }
        return area
    }
}
