package org.opencarproject.launcher.core.pure

/**
 * Whether the automatic theme is dark. The headlights win when they are on (the car's own idea of
 * "it's dark"); otherwise the sun decides, and fixed hours when the place is unknown.
 *
 * A change must last [HOLD_MS] before it shows, so a short tunnel doesn't flash the whole screen.
 */
class DayNightDecider {

    private var night: Boolean? = null
    private var pendingSinceMs: Long? = null
    private var lastMs = 0L

    /**
     * Call every few seconds. [nowMs] must keep counting while the unit sleeps: after a long gap
     * (the car was parked) the new state applies at once instead of waiting.
     */
    fun update(wantsNight: Boolean, nowMs: Long): Boolean {
        val slept = nowMs - lastMs > SLEEP_GAP_MS
        lastMs = nowMs
        val current = night
        if (current == null || slept || wantsNight == current) {
            pendingSinceMs = null
            return wantsNight.also { night = it }
        }
        val since = pendingSinceMs ?: nowMs.also { pendingSinceMs = it }
        if (nowMs - since < HOLD_MS) return current
        pendingSinceMs = null
        return wantsNight.also { night = it }
    }

    companion object {
        const val HOLD_MS = 15_000L
        const val SLEEP_GAP_MS = 60_000L

        /** Night by the clock when there is no location to work out the sun: from 19:00 to 7:00. */
        private const val NIGHT_FROM_HOUR = 19
        private const val DAY_FROM_HOUR = 7

        /** [sunUp] is null when the place is unknown. */
        fun wantsNight(headlightsOn: Boolean, sunUp: Boolean?, hour: Int): Boolean =
            headlightsOn || !(sunUp ?: (hour in DAY_FROM_HOUR until NIGHT_FROM_HOUR))
    }
}
