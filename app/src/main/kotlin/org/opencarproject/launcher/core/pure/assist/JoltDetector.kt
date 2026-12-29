package org.opencarproject.launcher.core.pure.assist

import org.opencarproject.launcher.core.pure.SpeedMath
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Vertical jolts (speed bumps, potholes) in the raw accelerometer. The vertical axis is gravity, so
 * the mount angle doesn't matter. A car answers to a bump in two bands, the body bouncing on its
 * springs and the wheels on their tires: each is compared with what the road was already doing in
 * that same band. That finds a wide bump taken slowly, which is weak but unlike the road before it,
 * and ignores cobblestones, which are strong but all alike.
 */
class JoltDetector {

    private class Band(lowHz: Float, highHz: Float, rateHz: Float) {
        private val filter = BandPass(lowHz, highHz, rateHz)

        /** Mean square of the band: the roughness of the road. */
        private var background = 0f

        var amplitude = 0f
            private set

        /** How many times the usual roughness this sample is; [weight] of it goes into the usual one. */
        fun update(vertical: Float, weight: Float, settling: Boolean): Float {
            val y = filter.filter(vertical)
            amplitude = abs(y)
            val times = amplitude / sqrt(max(background, MIN_BACKGROUND))
            // Capped so the jolt itself doesn't make the road look rough, yet a worse road is soon the usual.
            val power = if (settling) y * y else min(y * y, BACKGROUND_CAP * max(background, MIN_BACKGROUND))
            background = SpeedMath.smooth(background, power, weight)
            return times
        }
    }

    private val gravity = FloatArray(3)
    private var bands = emptyList<Band>()
    private var startNanos = 0L
    private var lastNanos = 0L
    private var lastJoltNanos = 0L

    // The rate is counted, not taken from each interval: the samples arrive in bursts.
    private var countingSince = 0L
    private var counted = 0

    /** Samples per second; 0 until it is known. */
    var rateHz = 0f
        private set

    /** Hardest shake so far in m/s², whether or not it counted as a jolt. */
    var strongest = 0f
        private set

    /** Feeds a sample in m/s², device axes; true when a jolt has just happened. */
    fun update(timestampNanos: Long, x: Float, y: Float, z: Float): Boolean {
        // One broken sample would spoil the averages for good.
        if (!(x + y + z).isFinite()) return false
        val dt = (timestampNanos - lastNanos) / 1e9f
        lastNanos = timestampNanos
        if (startNanos == 0L || dt !in 0f..MAX_GAP_SECONDS) {
            // First sample, or the sensor was paused: start over from here.
            gravity[0] = x; gravity[1] = y; gravity[2] = z
            restart(timestampNanos)
            return false
        }
        val elapsed = (timestampNanos - startNanos) / 1e9f
        // At first the average of what there is, so one odd first sample doesn't tilt it.
        val gravityAlpha = max(dt, 1e-4f) / ((if (elapsed < RATE_SECONDS) elapsed else GRAVITY_SECONDS) + dt).coerceAtLeast(1e-4f)
        gravity[0] = SpeedMath.smooth(gravity[0], x, gravityAlpha)
        gravity[1] = SpeedMath.smooth(gravity[1], y, gravityAlpha)
        gravity[2] = SpeedMath.smooth(gravity[2], z, gravityAlpha)
        if (measureRate(timestampNanos)) return false
        if (rateHz < MIN_RATE_HZ) return false

        val g = sqrt(gravity[0] * gravity[0] + gravity[1] * gravity[1] + gravity[2] * gravity[2])
        if (g < 1f) return false
        val vertical = (x * gravity[0] + y * gravity[1] + z * gravity[2]) / g - g
        val settling = elapsed < SETTLE_SECONDS
        val step = 1 / rateHz
        val weight = step / ((if (settling) (elapsed - RATE_SECONDS).coerceAtLeast(0f) else BACKGROUND_SECONDS) + step)
        var jolt = false
        for (band in bands) {
            val times = band.update(vertical, weight, settling)
            if (settling) continue
            strongest = max(strongest, band.amplitude)
            if (band.amplitude >= MIN_AMPLITUDE && times >= TIMES_BACKGROUND) jolt = true
        }
        if (!jolt || lastJoltNanos != 0L && timestampNanos - lastJoltNanos <= REFRACTORY_NANOS) return false
        lastJoltNanos = timestampNanos
        return true
    }

    private fun restart(nanos: Long) {
        startNanos = nanos
        countingSince = nanos
        counted = 0
        rateHz = 0f
        bands = emptyList()
    }

    /** Counts samples; true if the filters had to be made again for another rate. */
    private fun measureRate(nanos: Long): Boolean {
        counted++
        val seconds = (nanos - countingSince) / 1e9f
        if (seconds < if (rateHz == 0f) RATE_SECONDS else RATE_CHECK_SECONDS) return rateHz == 0f
        val measured = counted / seconds
        countingSince = nanos
        counted = 0
        if (rateHz != 0f && abs(measured - rateHz) <= rateHz * RATE_TOLERANCE) return false
        rateHz = measured
        startNanos = nanos - (RATE_SECONDS * 1e9f).toLong()
        bands = buildList {
            add(Band(BODY_LOW_HZ, BODY_HIGH_HZ, measured))
            // Slower sensors can't see the wheels.
            if (measured >= MIN_WHEEL_RATE_HZ) add(Band(WHEEL_LOW_HZ, min(WHEEL_HIGH_HZ, measured * 0.45f), measured))
        }
        return true
    }

    companion object {
        /** Chosen by comparing detectors on a simulated suspension, see JoltDetectorTest. */
        const val TIMES_BACKGROUND = 6f

        /** m/s² in a band. On a perfect road anything stands out: below this nobody would feel it. */
        const val MIN_AMPLITUDE = 1f

        /** Slower than this, not even the bouncing of the body can be followed. */
        const val MIN_RATE_HZ = 15f

        private const val BODY_LOW_HZ = 1f
        private const val BODY_HIGH_HZ = 5f
        private const val WHEEL_LOW_HZ = 8f
        private const val WHEEL_HIGH_HZ = 16f
        private const val MIN_WHEEL_RATE_HZ = 30f
        private const val MIN_BACKGROUND = 0.02f
        private const val BACKGROUND_CAP = 16f
        private const val BACKGROUND_SECONDS = 10f

        /** Slow, as the screen doesn't move: a long braking must not pass for the vertical. */
        private const val GRAVITY_SECONDS = 15f
        private const val MAX_GAP_SECONDS = 1f
        private const val RATE_SECONDS = 2f
        private const val RATE_CHECK_SECONDS = 10f
        private const val RATE_TOLERANCE = 0.2f
        private const val SETTLE_SECONDS = 4f

        /** The rear axle hits the same bump a moment later. */
        private const val REFRACTORY_NANOS = 2_000_000_000L
    }
}
