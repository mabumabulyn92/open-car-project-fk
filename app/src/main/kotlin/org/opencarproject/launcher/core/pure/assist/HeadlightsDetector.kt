package org.opencarproject.launcher.core.pure.assist

import org.opencarproject.launcher.core.model.AssistAlert
import org.opencarproject.launcher.core.model.DriveSample
import org.opencarproject.launcher.core.model.DriverAssist

/**
 * Driving in the dark with the headlights off. A car whose lights wire isn't connected always
 * reads "off", so the signal is only believed once it has been seen "on" ([proven]), and no longer
 * after several alerts without the lights coming on: the wire may have come loose.
 */
class HeadlightsDetector(proven: Boolean, ignored: Int = 0) : AssistDetector {

    var proven: Boolean = proven
        private set

    /** Alerts in a row without the lights coming on; saved, as a short trip only has time for one or two. */
    var ignored: Int = ignored
        private set

    private var onSince: Long? = null
    private var darkSince: Long? = null
    private var shownAt: Long? = null

    override fun update(sample: DriveSample): AssistAlert? {
        val now = sample.elapsedMs
        if (sample.headlights) {
            darkSince = null
            val since = onSince ?: now.also { onSince = it }
            // A blink (a flash, a loose wire) is not the lights being on.
            if (now - since >= ON_MS) {
                proven = true
                shownAt = null
                ignored = 0
            }
            return null
        }
        onSince = null
        if (!proven || sample.kmh < MOVING_KMH || !isDark(sample)) {
            darkSince = null
            return null
        }
        val since = darkSince ?: now.also { darkSince = it }
        val waiting = shownAt?.let { now - it < REPEAT_MS } ?: false
        return if (now - since >= SUSTAINED_MS && !waiting) AssistAlert(DriverAssist.HEADLIGHTS) else null
    }

    override fun onShown(sample: DriveSample) {
        shownAt = sample.elapsedMs
        if (++ignored >= MAX_IGNORED) proven = false
    }

    private fun isDark(sample: DriveSample) = sample.utcMs >= MIN_VALID_UTC_MS &&
        SunPosition.elevationDegrees(sample.utcMs, sample.latitude, sample.longitude) < DARK_BELOW_DEGREES

    companion object {
        /** About 15-20 minutes after sunset: lights are needed, and nobody is nagged at dusk. */
        const val DARK_BELOW_DEGREES = -4.0
        const val MOVING_KMH = 10f
        const val ON_MS = 5_000L
        const val SUSTAINED_MS = 15_000L
        const val REPEAT_MS = 5 * 60_000L
        const val MAX_IGNORED = 3

        /** 2026-01-01. Old receivers report dates 1024 weeks back: with those the sun is unknown. */
        const val MIN_VALID_UTC_MS = 1_767_225_600_000L
    }
}
