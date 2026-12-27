package org.opencarproject.launcher.data.source

import android.content.Context
import android.location.Location
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.opencarproject.launcher.core.model.Weather
import org.opencarproject.launcher.core.pure.WeatherReport
import org.opencarproject.launcher.core.pure.WeatherSchedule
import org.opencarproject.launcher.core.pure.WeatherWarnings
import java.io.File

/**
 * The weather every view shares: the top bar, the speed scene, the weather card and the warnings.
 * The last report is saved, so it is there right after the car starts, before there is internet.
 */
object WeatherStore {

    private val _current = MutableStateFlow<Weather?>(null)

    /** Last known weather; see [Weather.fetchedAtMs] for its age. */
    val current: StateFlow<Weather?> = _current

    /** Only one follower fetches at a time; when it leaves, another takes over. */
    private val turn = Mutex()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var refreshAsked = false
    private var loaded = false

    /** Fetches again now, unless it was just done. */
    fun refresh() {
        refreshAsked = true
        wake.trySend(Unit)
    }

    /** Debug builds only: shows [report] as if it had just been fetched. */
    fun debugShow(report: WeatherReport) {
        _current.value = report.toWeather()
    }

    /**
     * Keeps [current] up to date until cancelled: every 15 minutes, as soon as the internet is back
     * after a failure, and when the car has driven to another area.
     */
    suspend fun follow(context: Context): Nothing = turn.withLock {
        val app = context.applicationContext
        val source = WeatherSource(app)
        load(app)
        coroutineScope {
            var lastAttemptFailed = false
            var movedAway = false
            launch { NetworkEvents.internetAvailable(app).collect { if (lastAttemptFailed) wake.trySend(Unit) } }
            launch {
                GpsFixes.get(app).collect { fix ->
                    val at = _current.value ?: return@collect
                    val meters = FloatArray(1).also { Location.distanceBetween(at.latitude, at.longitude, fix.latitude, fix.longitude, it) }[0]
                    if (!movedAway && WeatherSchedule.hasMovedFarEnough(meters)) {
                        movedAway = true
                        wake.trySend(Unit)
                    }
                }
            }
            while (true) {
                val known = _current.value
                val ageMs = System.currentTimeMillis() - (known?.fetchedAtMs ?: 0)
                // No city yet (the geocoder timed out or failed): retry on the next pass.
                val stale = known?.city == null || ageMs !in 0..WeatherSchedule.FRESH_MS
                val asked = refreshAsked && ageMs !in 0..JUST_FETCHED_MS
                refreshAsked = false
                if (asked || stale || lastAttemptFailed || movedAway) {
                    // A failed lookup keeps the last known city instead of falling back to the condition.
                    val report = source.fetch()?.let { if (it.city == null) it.copy(city = known?.city) else it }
                    val fresh = report?.toWeather()
                    lastAttemptFailed = fresh == null
                    if (fresh != null) {
                        _current.value = fresh
                        movedAway = false
                        withContext(Dispatchers.IO) { runCatching { file(app).writeText(report.encode()) } }
                    }
                }
                withTimeoutOrNull(WeatherSchedule.nextWaitMs(lastAttemptFailed)) { wake.receive() }
            }
            @Suppress("UNREACHABLE_CODE")
            error("the loop only ends by cancellation")
        }
    }

    private suspend fun load(app: Context) {
        if (loaded) return
        loaded = true
        val saved = withContext(Dispatchers.IO) { runCatching { WeatherReport.decode(file(app).readText()) }.getOrNull() } ?: return
        // From an earlier drive: it says nothing about now.
        if (System.currentTimeMillis() - saved.fetchedAtMs !in 0..WeatherWarnings.MAX_AGE_MS) return
        if (_current.value == null) _current.value = saved.toWeather()
    }

    /** Outside backups: it holds where the car was. */
    private fun file(app: Context) = File(app.noBackupFilesDir, "weather.json")

    private const val JUST_FETCHED_MS = 5_000L
}
