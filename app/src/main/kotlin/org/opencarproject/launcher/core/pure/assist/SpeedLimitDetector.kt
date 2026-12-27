package org.opencarproject.launcher.core.pure.assist

import org.opencarproject.launcher.core.model.AssistAlert
import org.opencarproject.launcher.core.model.DriveSample
import org.opencarproject.launcher.core.model.DriverAssist

/**
 * Above the speed the driver chose for a few seconds. It speaks once per excess: hovering around
 * the limit must not repeat it, staying above it only reminds now and then, and a city full of
 * traffic lights must not turn into a string of beeps. Only going much faster than when it last
 * spoke is news.
 */
class SpeedLimitDetector(var limitKmh: Int) : AssistDetector {

    private var overSince: Long? = null
    private var belowSince: Long? = null
    private var shownAt: Long? = null
    private var shownKmh = 0f
    private var rearmed = true

    override fun update(sample: DriveSample): AssistAlert? {
        val now = sample.elapsedMs
        if (sample.kmh < limitKmh - REARM_MARGIN_KMH) {
            val since = belowSince ?: now.also { belowSince = it }
            if (now - since >= REARM_MS) rearmed = true
        } else {
            belowSince = null
        }
        if (sample.kmh <= limitKmh + TOLERANCE_KMH) {
            overSince = null
            return null
        }
        val since = overSince ?: now.also { overSince = it }
        val gap = when {
            sample.kmh >= shownKmh + MUCH_FASTER_KMH -> MUCH_FASTER_GAP_MS
            rearmed -> MIN_GAP_MS
            else -> REPEAT_MS
        }
        val waiting = shownAt?.let { now - it < gap } ?: false
        return if (now - since >= SUSTAINED_MS && !waiting) AssistAlert(DriverAssist.SPEED, kmh = limitKmh) else null
    }

    override fun onShown(sample: DriveSample) {
        shownAt = sample.elapsedMs
        shownKmh = sample.kmh
        rearmed = false
    }

    companion object {
        /** GPS noise at a steady speed. */
        const val TOLERANCE_KMH = 3
        const val SUSTAINED_MS = 3_000L
        const val REARM_MARGIN_KMH = 5
        const val REARM_MS = 10_000L
        const val MIN_GAP_MS = 3 * 60_000L
        const val REPEAT_MS = 5 * 60_000L
        const val MUCH_FASTER_KMH = 15
        const val MUCH_FASTER_GAP_MS = 30_000L
    }
}
