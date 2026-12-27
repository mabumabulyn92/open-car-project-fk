package org.opencarproject.launcher.core.pure.assist

import org.opencarproject.launcher.core.model.AssistAlert
import org.opencarproject.launcher.core.model.DriveSample
import org.opencarproject.launcher.core.model.DriverAssist
import org.opencarproject.launcher.core.pure.turn.GpsBearingYawEstimator
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** A stretch of road: [radiusM] 0 = straight, positive = curve to the left. */
data class Stretch(val meters: Float, val radiusM: Float = 0f)

/** An alert during a simulated drive, with where the car was (meters from the start) and its speed. */
data class Heard(val alert: AssistAlert, val meters: Float, val kmh: Float, val second: Int)

/**
 * Drives a car along a road and feeds an [AssistEngine] what a head unit would measure: one GPS fix
 * per second with drifting error, a noisy gyroscope with bias, and a 50 Hz accelerometer on a
 * tilted screen with road vibration.
 */
class DriveSimulator(
    private val road: List<Stretch>,
    /** Bumps, in meters from the start. */
    private val bumps: List<Float> = emptyList(),
    /** RMS of the road's vertical vibration, m/s². */
    private val vibration: Float = 0.5f,
    seed: Long = 1,
    /** How late the GPS reports the position, speed and bearing. */
    private val lagSeconds: Float = 0f,
    /** No gyroscope: the turns come from the change of GPS bearing, about a fix late. */
    private val gpsYaw: Boolean = false,
    /** Moves the whole road sideways (+ = right): a parallel one. */
    private val asideM: Float = 0f,
) {
    private val random = Random(seed)
    private var elapsedMs = 1_000_000L

    /**
     * One trip from the start of the road. [speedKmh] is the speed the driver wants at each meter;
     * the car gets there at up to [ACCELERATION]/[BRAKING].
     */
    fun drive(engine: AssistEngine, utcMs: Long = NOON_UTC, startHeadingDegrees: Float = 40f, speedKmh: (Float) -> Float): List<Heard> {
        elapsedMs += 3_600_000 // hours apart: each trip is a separate pass
        val heard = mutableListOf<Heard>()
        val length = road.sumOf { it.meters.toDouble() }.toFloat()
        var s = 0f
        var v = speedKmh(0f) / 3.6f
        var heading = Math.toRadians(startHeadingDegrees.toDouble())
        var north = -asideM * sin(heading)
        var east = asideM * cos(heading)
        var driftNorth = random.nextGaussian() * DRIFT_M
        var driftEast = random.nextGaussian() * DRIFT_M
        val gyroBias = (random.nextGaussian() * 0.005).toFloat()
        var tick = 0
        val gpsTurns = GpsBearingYawEstimator()
        val history = ArrayDeque<State>()
        while (s < length) {
            val radius = radiusAt(s)
            val yaw = if (radius == 0f) 0f else v / radius
            history += State(north, east, heading, v)
            if (history.size > lagSeconds / DT + 1) history.removeFirst()
            if (tick % TICKS_PER_FIX == 0) {
                val seen = history.first()
                // Slowly wandering error, as a real receiver has, not white noise.
                driftNorth = driftNorth * 0.95 + random.nextGaussian() * DRIFT_M * sqrt(1 - 0.95 * 0.95)
                driftEast = driftEast * 0.95 + random.nextGaussian() * DRIFT_M * sqrt(1 - 0.95 * 0.95)
                val bearing = ((Math.toDegrees(seen.heading) + random.nextGaussian() * 1.5) % 360 + 360) % 360
                val speed = (seen.speed + random.nextGaussian() * 0.2).toFloat().coerceAtLeast(0f)
                gpsTurns.updateGpsFix(elapsedMs * 1_000_000, speed, bearing.toFloat())
                engine.onFix(
                    DriveSample(
                        elapsedMs = elapsedMs,
                        utcMs = utcMs + tick * TICK_MS,
                        latitude = LATITUDE + (seen.north + driftNorth) / RoadMemory.METERS_PER_DEGREE,
                        longitude = LONGITUDE + (seen.east + driftEast) / (RoadMemory.METERS_PER_DEGREE * cos(Math.toRadians(LATITUDE))),
                        speedMps = speed,
                        bearing = bearing.toFloat(),
                        yawFromGps = gpsYaw,
                        yawRate = if (gpsYaw) gpsTurns.currentYawRateRadiansPerSecond else yaw + gyroBias + (random.nextGaussian() * 0.01).toFloat(),
                    ),
                )?.let { heard += Heard(it, s, v * 3.6f, tick / TICKS_PER_FIX) }
            }
            // Screen tilted 30° back: gravity is split between two axes.
            val vertical = 9.81f + (random.nextGaussian() * vibration).toFloat() + bumpAt(s, v)
            val braking = (random.nextGaussian() * 0.3).toFloat()
            engine.onAcceleration(elapsedMs * 1_000_000, 0f, vertical * COS30 + braking * 0.5f, vertical * 0.5f - braking * COS30)

            val target = speedKmh(s) / 3.6f
            v = if (target > v) minOf(target, v + ACCELERATION * DT) else maxOf(target, v - BRAKING * DT)
            v = v.coerceAtLeast(1f)
            heading -= yaw * DT // the bearing grows to the right
            north += v * cos(heading) * DT
            east += v * sin(heading) * DT
            s += v * DT
            elapsedMs += TICK_MS
            tick++
        }
        return heard
    }

    private class State(val north: Double, val east: Double, val heading: Double, val speed: Float)

    private fun radiusAt(s: Float): Float {
        var left = s
        for (stretch in road) {
            if (left < stretch.meters) return stretch.radiusM
            left -= stretch.meters
        }
        return 0f
    }

    /** Both axles over a 0.6 m bump: up, then down, harder the faster the car goes. */
    private fun bumpAt(s: Float, v: Float): Float {
        val strength = (v / (20 / 3.6f)).coerceIn(0.3f, 1.6f) * 5f
        var total = 0f
        for (bump in bumps) for (axle in listOf(0f, 2.7f)) {
            val seconds = (s - bump - axle) / v
            if (seconds in 0f..BUMP_SECONDS) total += strength * sin(2 * PI * seconds / BUMP_SECONDS).toFloat()
        }
        return total
    }

    companion object {
        const val LATITUDE = 19.43
        const val LONGITUDE = -99.13

        /** 2026-06-15 18:00 UTC, midday there. */
        const val NOON_UTC = 1_781_546_400_000L
        const val DRIFT_M = 4.0
        const val ACCELERATION = 2f
        const val BRAKING = 2.5f
        private const val TICK_MS = 20L
        private const val TICKS_PER_FIX = 50
        private const val DT = 0.02f
        private const val BUMP_SECONDS = 0.3f
        private const val COS30 = 0.8660254f
    }
}

fun List<Heard>.of(assist: DriverAssist) = filter { it.alert.assist == assist }

/** Slows down before each of [points] to [slowKmh], like a careful driver who knows the road. */
fun slowingAt(cruiseKmh: Float, slowKmh: Float, points: List<Float>, before: Float = 60f, after: Float = 5f): (Float) -> Float =
    { s -> if (points.any { s > it - before && s < it + after }) slowKmh else cruiseKmh }
