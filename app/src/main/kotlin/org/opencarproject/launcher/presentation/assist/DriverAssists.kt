package org.opencarproject.launcher.presentation.assist

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.opencarproject.launcher.core.model.AssistAlert
import org.opencarproject.launcher.core.model.AssistStatus
import org.opencarproject.launcher.core.model.DriverAssist
import org.opencarproject.launcher.core.model.LauncherSettings
import org.opencarproject.launcher.core.model.MotionSource
import org.opencarproject.launcher.core.pure.assist.AssistEngine
import org.opencarproject.launcher.data.source.AssistStore
import org.opencarproject.launcher.data.source.DriveReader
import org.opencarproject.launcher.data.source.RoadMapSource
import org.opencarproject.launcher.data.source.SpeedReader
import org.opencarproject.launcher.presentation.widget.FloatingIsland

/**
 * The driver assists: reads the car with [DriveReader], decides with [AssistEngine] and speaks
 * through [AssistOverlay] and a short tone, over any app. [AssistService] keeps it running (and the
 * GPS available) while another app, such as the navigation, is in front. Main thread only.
 */
object DriverAssists {

    private const val TAG = "OCP.Assist"

    /** The car can be turned off at any moment: at most this much of the trip is forgotten. */
    private const val SAVE_EVERY_MS = 60_000L

    /** Between attempts to start while Home is in front; it costs nothing once running. */
    private const val RETRY_MS = 30_000L

    private const val MOVING_KMH = 5f
    private const val PARKED_AFTER_MS = 60_000L

    private val settings = MutableStateFlow(LauncherSettings())
    private var watcher: CoroutineScope? = null
    private var running: CoroutineScope? = null
    private var engine: AssistEngine? = null
    private val mapScope = MainScope()
    private var mapJob: Job? = null
    private var mapDeleted = false

    private val _gpsReady = MutableStateFlow(false)
    /** [AssistService] is up: the GPS also works while another app is in front. */
    val gpsReady: StateFlow<Boolean> = _gpsReady

    fun hasPermissions(context: Context) = SpeedReader.hasGpsPermission(context) && Settings.canDrawOverlays(context)

    /** How they are doing right now; null while they aren't running. */
    fun status(): AssistStatus? = engine?.status(SystemClock.elapsedRealtime())

    /** Follows the settings: called on every change from process start. */
    fun apply(context: Context, next: LauncherSettings) {
        val app = context.applicationContext
        settings.value = next
        engine?.let {
            it.enabled = next.driverAssists
            it.limitKmh = next.assistSpeedLimitKmh
            it.always = next.assistAlways
        }
        followMap(app, next)
        // Now, not in the service's onDestroy: turning one on right away must find it stopped.
        if (next.driverAssists.isEmpty()) stopAssists()
        if (!next.needsGps) {
            watcher?.cancel(); watcher = null
            stop()
            app.stopService(Intent(app, AssistService::class.java))
            return
        }
        startIfPossible(app)
        if (watcher != null) return
        // Android only lets the service use the GPS if it starts while Home is visible; it is also
        // when the permissions may have just been granted.
        watcher = MainScope().apply {
            launch {
                FloatingIsland.launcherVisible.collectLatest { visible ->
                    // Android may refuse once and accept a moment later.
                    while (visible) {
                        startIfPossible(app)
                        delay(RETRY_MS)
                    }
                }
            }
        }
    }

    /** Gets the road map while it is on, and frees its space once off. */
    private fun followMap(app: Context, next: LauncherSettings) {
        if (!next.assistMap) {
            // Once: afterwards there is nothing left to delete.
            if (mapDeleted) return
            mapDeleted = true
            mapJob?.cancel(); mapJob = null
            mapScope.launch { RoadMapSource.delete(app) }
            return
        }
        mapDeleted = false
        val wanted = DriverAssist.BUMP in next.driverAssists || DriverAssist.CURVE in next.driverAssists
        if (wanted && mapJob == null) {
            mapJob = mapScope.launch { RoadMapSource.follow(app) }
        } else if (!wanted) {
            mapJob?.cancel(); mapJob = null
        }
    }

    /** Also called when a permission has just been granted without leaving Home. */
    fun startIfPossible(context: Context) {
        val app = context.applicationContext
        if (gpsReady.value) return start(app)
        if (!settings.value.needsGps || !FloatingIsland.launcherVisible.value || !hasPermissions(app)) return
        // Not startForegroundService: Home is visible, and that one crashes the app if the system then refuses.
        runCatching { app.startService(Intent(app, AssistService::class.java)) }.onFailure { Log.w(TAG, "service not started", it) }
    }

    /** The speed and the weather in the docked bar have the same need: Android gives no location to an app that is only an overlay. */
    private val LauncherSettings.needsGps get() = driverAssists.isNotEmpty() || barUsesLocation

    /** From [AssistService], once it is in the foreground. */
    internal fun start(app: Context) {
        _gpsReady.value = true
        if (running != null || settings.value.driverAssists.isEmpty()) return
        val store = AssistStore(app)
        running = MainScope().apply {
            launch {
                val current = settings.value
                val assists = AssistEngine(store.load(), current.assistSpeedLimitKmh, current.driverAssists)
                // The settings may have changed while loading.
                assists.enabled = settings.value.driverAssists
                assists.limitKmh = settings.value.assistSpeedLimitKmh
                assists.always = settings.value.assistAlways
                engine = assists
                launch { RoadMapSource.state.map { it.map }.distinctUntilChanged().collect { assists.map = it } }
                var saved = assists.memory
                suspend fun save() {
                    val memory = assists.memory
                    if (memory == saved) return
                    store.save(memory)
                    saved = memory
                }
                launch {
                    // Units that sleep instead of turning off would drain the battery with the GPS on.
                    DriveReader.screenOn(app).collectLatest { on -> if (on) read(app, assists, ::save) }
                }
                try {
                    while (true) {
                        delay(SAVE_EVERY_MS)
                        save()
                    }
                } finally {
                    withContext(NonCancellable) { save() }
                }
            }
        }
    }

    /** Feeds [assists] with the car's data until cancelled. */
    private suspend fun read(app: Context, assists: AssistEngine, save: suspend () -> Unit) = coroutineScope {
        val movedAt = MutableStateFlow<Long?>(null)
        launch {
            // 50 samples a second are only worth it on the road: not while parked.
            combine(settings, movedAt) { s, moved -> DriverAssist.BUMP in s.driverAssists && moved != null }
                .distinctUntilChanged()
                .collectLatest { feelBumps ->
                    if (!feelBumps) return@collectLatest
                    val stop = DriveReader.listenAcceleration(app) { nanos, x, y, z ->
                        if (assists.onAcceleration(nanos, x, y, z)) Log.i(TAG, "bump learned or confirmed")
                    }
                    try { awaitCancellation() } finally { stop() }
                }
        }
        // Only the curves need the gyroscope.
        settings.map { it.motionSource != MotionSource.GPS_ONLY && DriverAssist.CURVE in it.driverAssists }
            .distinctUntilChanged()
            .collectLatest { useSensors ->
                DriveReader.samples(app, useSensors).collect { sample ->
                    if (sample.kmh >= MOVING_KMH) {
                        movedAt.value = sample.elapsedMs
                    } else if (movedAt.value?.let { sample.elapsedMs - it > PARKED_AFTER_MS } == true) {
                        movedAt.value = null
                    }
                    assists.onFix(sample)?.let {
                        speak(app, it)
                        // Said once: a restart a moment later must not repeat it.
                        save()
                    }
                }
            }
    }

    internal fun stop() {
        _gpsReady.value = false
        stopAssists()
    }

    private fun stopAssists() {
        running?.cancel(); running = null
        engine = null
    }

    /** Shows [alert] now; also the "Test" button and the debug tools. False without the overlay permission. */
    fun speak(context: Context, alert: AssistAlert): Boolean {
        val app = context.applicationContext
        val current = settings.value
        if (!AssistOverlay.show(app, current, alert)) return false
        if (current.assistSound) beep(urgent = alert.assist <= DriverAssist.BUMP)
        return true
    }

    /** Deletes the learned bumps and curves. */
    fun forgetPlaces(context: Context) {
        val app = context.applicationContext
        engine?.forgetPlaces()
        val live = engine
        val store = AssistStore(app)
        MainScope().launch { store.save((live?.memory ?: store.load()).copy(places = emptyList())) }
    }

    private fun beep(urgent: Boolean) {
        MainScope().launch {
            // On the music stream: on many head units the notification one is silent.
            val tone = runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, ToneGenerator.MAX_VOLUME * 7 / 10) }.getOrNull() ?: return@launch
            tone.startTone(if (urgent) ToneGenerator.TONE_PROP_BEEP2 else ToneGenerator.TONE_PROP_BEEP)
            delay(600)
            tone.release()
        }
    }
}
