package org.opencarproject.launcher.core.pure

/**
 * The measured speed as a speedometer may show it: slightly smoothed, and only while it is recent.
 * After a gap it starts over from the new measurement. Times are elapsed real time.
 */
class FreshSpeed {

    private var kmh = 0f
    private var measuredAtMs: Long? = null

    fun measured(sampleKmh: Float, nowMs: Long) {
        kmh = at(nowMs)?.let { SpeedMath.smooth(it, sampleKmh, 0.5f) } ?: sampleKmh
        measuredAtMs = nowMs
    }

    /** km/h, or null when the last measurement says nothing about now. */
    fun at(nowMs: Long): Float? =
        (if (kmh < NOISE_KMH) 0f else kmh).takeIf { measuredAtMs?.let { nowMs - it < MAX_AGE_MS } == true }

    companion object {
        /** What the GPS measures with the car stopped. */
        private const val NOISE_KMH = 1.5f

        /** The GPS measures once a second. */
        const val MAX_AGE_MS = 4_000L
    }
}
