package org.opencarproject.launcher.data.source

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import org.opencarproject.launcher.core.model.SpeedSource
import org.opencarproject.launcher.core.pure.FreshSpeed
import org.opencarproject.launcher.core.pure.SpeedMath
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import kotlin.math.sqrt

/**
 * Location listener for any API level. A Kotlin lambda only implements onLocationChanged; before
 * API 30 the other callbacks are abstract and the system calling them crashes the app.
 */
internal fun locationListener(onFix: (Location) -> Unit): LocationListener = object : LocationListener {
    override fun onLocationChanged(location: Location) = onFix(location)
    override fun onProviderEnabled(provider: String) = Unit
    override fun onProviderDisabled(provider: String) = Unit

    @Deprecated("Deprecated in API 29")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
}

/**
 * GPS fixes (1 s) shared by every reader: the speed scene, the speedometer and the motion glow
 * use a single system listener, which stops when nobody collects (the launcher is stopped).
 * Requires ACCESS_FINE_LOCATION; without it the flow stays silent.
 */
internal object GpsFixes {
    private const val MAX_FIX_AGE_NANOS = 10_000_000_000L
    private const val GPS_RETRY_MS = 10_000L

    private var shared: SharedFlow<Location>? = null

    // ponytail: process-wide scope, it only hosts this upstream and dies with the process.
    private val scope: CoroutineScope = MainScope()

    /** Without the permission there is nothing to share: callers subscribe again once granted. */
    fun get(context: Context): Flow<Location> {
        if (!SpeedReader.hasGpsPermission(context)) return emptyFlow()
        return shared ?: fixes(context.applicationContext)
            .shareIn(scope, SharingStarted.WhileSubscribed())
            .also { shared = it }
    }

    @SuppressLint("MissingPermission") // checked in get()
    private fun fixes(context: Context): Flow<Location> = callbackFlow {
        val manager = context.getSystemService(LocationManager::class.java) ?: return@callbackFlow awaitClose { }
        val listener = locationListener { fix ->
            // Some receivers stamp the fix with another clock (the calendar's): the arrival time is
            // close enough, and it is what every reader compares with the sensors and with "now".
            val now = SystemClock.elapsedRealtimeNanos()
            if (now - fix.elapsedRealtimeNanos !in 0..MAX_FIX_AGE_NANOS) fix.elapsedRealtimeNanos = now
            trySend(fix)
        }
        // Right after boot the GPS may not be there yet: giving up would leave every reader waiting forever.
        launch {
            while (true) {
                val asked = runCatching { manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener, Looper.getMainLooper()) }
                if (asked.isSuccess) break
                Log.w("OCP.Gps", "no GPS updates, trying again", asked.exceptionOrNull())
                delay(GPS_RETRY_MS)
            }
        }
        awaitClose { manager.removeUpdates(listener) }
    }
}

/** Vehicle speed in km/h from the source chosen in settings. */
object SpeedReader {

    private const val NO_FIX_TIMEOUT_MS = 4_000L

    /** Taking over from the car, which may be moving: the GPS gets this long before it reads 0. */
    private const val GPS_WAIT_MS = 2_000L

    fun hasGpsPermission(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun speedKmh(context: Context, source: SpeedSource): Flow<Float> = when (source) {
        SpeedSource.GPS -> gps(context)
        SpeedSource.SENSORS -> sensors(context)
        SpeedSource.OBD -> obdOr(context, gps(context, zeroAfterMs = GPS_WAIT_MS))
    }

    /** km/h from the car, and from [fallback] while no adapter answers. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun <T : Float?> obdOr(context: Context, fallback: Flow<T>): Flow<T> = ObdSource.readings(context)
        .map { it?.kmh?.toFloat() }
        .distinctUntilChanged()
        .flatMapLatest { kmh ->
            @Suppress("UNCHECKED_CAST") // a Float is a T, whether T is nullable or not
            if (kmh == null) fallback else flowOf(kmh as T)
        }

    /** km/h for a figure to be read, never estimated: from the car if [source] says so, else by GPS. */
    fun freshKmh(context: Context, source: SpeedSource): Flow<Float?> =
        if (source == SpeedSource.OBD) obdOr(context, freshGps(context).onStart { emit(null) }) else freshGps(context)

    /** km/h by GPS: null as soon as there is no recent fix ([FreshSpeed]). */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun freshGps(context: Context): Flow<Float?> {
        val speed = FreshSpeed()
        return fixSpeeds(context).filterNotNull().transformLatest { kmh ->
            speed.measured(kmh, SystemClock.elapsedRealtime())
            emit(speed.at(SystemClock.elapsedRealtime()))
            delay(FreshSpeed.MAX_AGE_MS)
            emit(speed.at(SystemClock.elapsedRealtime()))
        }
    }

    /**
     * km/h of each fix: its own; if missing (some receivers or mock locations), computed
     * from distance/time between readings.
     */
    private fun fixSpeeds(context: Context): Flow<Float?> = flow {
        var last: Location? = null
        GpsFixes.get(context).collect { fix ->
            val raw = when {
                fix.hasSpeed() -> fix.speed * 3.6f
                else -> last?.let { SpeedMath.speedKmh(it.latitude, it.longitude, it.time, fix.latitude, fix.longitude, fix.time) }
            }
            last = fix
            emit(raw)
        }
    }

    /** GPS, for the scenes: with no signal for a few seconds, it decays to 0. */
    private fun gps(context: Context, zeroAfterMs: Long = 0): Flow<Float> = callbackFlow {
        var smoothed = 0f
        var lastFixAt = 0L
        launch {
            delay(zeroAfterMs)
            if (lastFixAt == 0L) trySend(0f)
        }
        // No readings (tunnel, or stopped without changing position): speed decays to 0.
        launch {
            while (true) {
                delay(1000)
                if (lastFixAt != 0L && SystemClock.elapsedRealtime() - lastFixAt > NO_FIX_TIMEOUT_MS && smoothed > 0f) {
                    smoothed = 0f
                    trySend(0f)
                }
            }
        }
        launch {
            fixSpeeds(context).collect { raw ->
                lastFixAt = SystemClock.elapsedRealtime()
                if (raw != null) {
                    smoothed = SpeedMath.smooth(smoothed, raw, 0.5f)
                    trySend(if (smoothed < 1.5f) 0f else smoothed)
                }
            }
        }
        awaitClose { }
    }

    /**
     * Sensors (approximate): RMS of linear acceleration over a ~1 s window. The gyroscope
     * does not measure speed; this only distinguishes stopped / slow / fast by the car's vibration.
     */
    private fun sensors(context: Context): Flow<Float> = callbackFlow {
        val sm = context.getSystemService(SensorManager::class.java)
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION) ?: sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (sm == null || sensor == null) {
            trySend(0f)
            awaitClose { }
            return@callbackFlow
        }
        val linear = sensor.type == Sensor.TYPE_LINEAR_ACCELERATION
        // Seeded with the first reading: starting at 0 would count gravity (~9.8 m/s²) as motion.
        var gravity: FloatArray? = null
        var sumSq = 0f
        var count = 0
        var windowStart = 0L
        var smoothed = 0f
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                // ~50 events per second: no allocations here.
                var magnitudeSq = 0f
                if (linear) {
                    for (i in 0..2) magnitudeSq += e.values[i] * e.values[i]
                } else {
                    // No linear sensor: gravity is removed with a low-pass filter.
                    val g = gravity ?: e.values.copyOf(3).also { gravity = it }
                    for (i in 0..2) {
                        g[i] = 0.9f * g[i] + 0.1f * e.values[i]
                        val d = e.values[i] - g[i]
                        magnitudeSq += d * d
                    }
                }
                sumSq += magnitudeSq
                count++
                if (windowStart == 0L) windowStart = e.timestamp
                if (e.timestamp - windowStart > 1_000_000_000L) {
                    val rms = sqrt(sumSq / count)
                    smoothed = SpeedMath.smooth(smoothed, SpeedMath.estimateKmhFromMotion(rms), 0.3f)
                    trySend(if (smoothed < 2f) 0f else smoothed)
                    sumSq = 0f
                    count = 0
                    windowStart = e.timestamp
                }
            }

            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) = Unit
        }
        sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        awaitClose { sm.unregisterListener(listener) }
    }
}
