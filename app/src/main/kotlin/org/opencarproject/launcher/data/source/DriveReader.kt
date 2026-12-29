package org.opencarproject.launcher.data.source

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.opencarproject.launcher.core.model.DriveSample
import org.opencarproject.launcher.core.pure.SpeedMath

/** What the driver assists read from the car: GPS fixes with turns and lights, and the raw accelerometer. */
object DriveReader {

    /** A bearing from two positions closer than this is GPS noise. */
    private const val MIN_DISTANCE_FOR_BEARING_M = 5f

    /** Slower or less accurate than this, the bearing and the position say nothing about the road. */
    private const val MIN_SPEED_FOR_BEARING_MPS = 2f
    const val MAX_ACCURACY_M = 25f

    /** One sample per GPS fix. [useSensors] false takes the turns from the GPS only. */
    fun samples(context: Context, useSensors: Boolean): Flow<DriveSample> = callbackFlow {
        var motion = VehicleMotion()
        var headlights = false
        var previous: Location? = null
        launch { MotionReader.motion(context, useSensors).collect { motion = it } }
        launch { VehicleSignals.observe().collect { headlights = it.headlights } }
        GpsFixes.get(context).collect { fix ->
            val sample = fix.toSample(previous, motion, headlights)
            previous = fix
            trySend(sample)
        }
        awaitClose { }
    }

    private fun Location.toSample(previous: Location?, motion: VehicleMotion, headlights: Boolean): DriveSample {
        // Some receivers (and mock locations) report no speed or bearing: derived from the positions.
        val moved = previous?.distanceTo(this) ?: 0f
        val speed = when {
            hasSpeed() -> speed
            previous == null -> 0f
            else -> (SpeedMath.speedKmh(previous.latitude, previous.longitude, previous.time, latitude, longitude, time) ?: 0f) / 3.6f
        }
        val heading = when {
            hasAccuracy() && accuracy > MAX_ACCURACY_M || speed < MIN_SPEED_FOR_BEARING_MPS -> null
            hasBearing() -> bearing
            previous != null && moved >= MIN_DISTANCE_FOR_BEARING_M -> (previous.bearingTo(this) + 360f) % 360f
            else -> null
        }
        return DriveSample(
            elapsedMs = elapsedRealtimeNanos / 1_000_000,
            utcMs = time,
            latitude = latitude,
            longitude = longitude,
            speedMps = speed,
            bearing = heading,
            yawRate = motion.yawRate,
            yawFromGps = motion.yawFromGps,
            headlights = headlights,
            accuracyM = if (hasAccuracy()) accuracy else null,
        )
    }

    /** Whether the screen is on: on many head units, whether the car is. */
    fun screenOn(context: Context): Flow<Boolean> = callbackFlow {
        val power = context.getSystemService(PowerManager::class.java)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                trySend(intent.action == Intent.ACTION_SCREEN_ON)
            }
        }
        val filter = IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        trySend(power.isInteractive)
        awaitClose { context.unregisterReceiver(receiver) }
    }.distinctUntilChanged()

    fun hasAccelerometer(context: Context): Boolean =
        context.getSystemService(SensorManager::class.java)?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null

    /**
     * Raw accelerometer at ~50 Hz, on the main thread: [onSample] gets the time since boot in ns and
     * the three axes in m/s². A callback and not a flow, to allocate nothing per sample. Returns how to stop.
     */
    fun listenAcceleration(context: Context, onSample: (Long, Float, Float, Float) -> Unit): () -> Unit {
        val manager = context.getSystemService(SensorManager::class.java)
        val sensor = manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return {}
        val listener = object : SensorEventListener {
            // Arrival time: on some units the event timestamps don't count from boot, as the GPS fixes do.
            override fun onSensorChanged(e: SensorEvent) =
                onSample(SystemClock.elapsedRealtimeNanos(), e.values[0], e.values[1], e.values[2])

            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) = Unit
        }
        manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        return { manager.unregisterListener(listener) }
    }
}
