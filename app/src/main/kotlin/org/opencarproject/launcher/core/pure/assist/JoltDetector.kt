package org.opencarproject.launcher.core.pure.assist

import org.opencarproject.launcher.core.pure.SpeedMath
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Vertical jolts (speed bumps, potholes) in the raw accelerometer. The vertical axis is gravity, so
 * the mount angle doesn't matter, and the threshold follows how rough the road already is: on
 * cobblestones only something much worse counts.
 */
class JoltDetector {

    private val gravity = FloatArray(3)
    private var startNanos = 0L
    private var lastNanos = 0L
    private var lastJoltNanos = 0L

    /** Mean square of the vertical acceleration: the roughness of the road. */
    private var roughness = INITIAL_ROUGHNESS

    // Extremes of the current and previous half windows: a jolt split between two is still seen whole.
    private var halfStart = 0L
    private var low = 0f
    private var high = 0f
    private var previousLow = 0f
    private var previousHigh = 0f

    /** Feeds a sample in m/s², device axes; true when a jolt has just happened. */
    fun update(timestampNanos: Long, x: Float, y: Float, z: Float): Boolean {
        // One broken sample would spoil the averages for good.
        if (!(x + y + z).isFinite()) return false
        val dt = (timestampNanos - lastNanos) / 1e9f
        lastNanos = timestampNanos
        if (startNanos == 0L || dt !in 0f..MAX_GAP_SECONDS) {
            // First sample, or the sensor was paused: start over from here.
            gravity[0] = x; gravity[1] = y; gravity[2] = z
            startNanos = timestampNanos
            halfStart = timestampNanos
            low = 0f; high = 0f; previousLow = 0f; previousHigh = 0f
            return false
        }
        // Time-based, as each head unit delivers at its own rate.
        val gravityAlpha = dt / (GRAVITY_SECONDS + dt)
        gravity[0] = SpeedMath.smooth(gravity[0], x, gravityAlpha)
        gravity[1] = SpeedMath.smooth(gravity[1], y, gravityAlpha)
        gravity[2] = SpeedMath.smooth(gravity[2], z, gravityAlpha)
        val g = sqrt(gravity[0] * gravity[0] + gravity[1] * gravity[1] + gravity[2] * gravity[2])
        if (g < 1f) return false
        val vertical = (x * gravity[0] + y * gravity[1] + z * gravity[2]) / g - g

        if (timestampNanos - halfStart > HALF_WINDOW_NANOS) {
            previousLow = low; previousHigh = high
            low = vertical; high = vertical
            halfStart = timestampNanos
        } else {
            low = min(low, vertical); high = max(high, vertical)
        }
        val swing = max(high, previousHigh) - min(low, previousLow)
        val threshold = max(MIN_SWING, sqrt(roughness) * ROUGHNESS_FACTOR)
        // Capped so the jolt itself doesn't make the road look rough for long.
        roughness = SpeedMath.smooth(roughness, min(vertical * vertical, MIN_SWING), dt / (ROUGHNESS_SECONDS + dt))

        val settled = timestampNanos - startNanos > SETTLE_NANOS
        val quiet = lastJoltNanos == 0L || timestampNanos - lastJoltNanos > REFRACTORY_NANOS
        if (!settled || !quiet || swing < threshold) return false
        lastJoltNanos = timestampNanos
        return true
    }

    companion object {
        /** Peak to peak, m/s². Plain asphalt stays around 2-3; a speed bump at 25 km/h goes past 7. */
        const val MIN_SWING = 6.5f
        const val ROUGHNESS_FACTOR = 9f
        private const val INITIAL_ROUGHNESS = 0.25f
        private const val GRAVITY_SECONDS = 1f
        private const val ROUGHNESS_SECONDS = 10f
        private const val MAX_GAP_SECONDS = 1f
        private const val HALF_WINDOW_NANOS = 300_000_000L
        private const val SETTLE_NANOS = 3_000_000_000L

        /** The rear axle hits the same bump a moment later. */
        private const val REFRACTORY_NANOS = 2_000_000_000L
    }
}
