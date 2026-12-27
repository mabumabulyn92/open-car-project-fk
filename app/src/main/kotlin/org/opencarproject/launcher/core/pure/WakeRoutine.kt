package org.opencarproject.launcher.core.pure

/**
 * Decisions of what runs when the car starts. Head units sleep with the ignition instead of
 * shutting down, so a start is the screen coming back on after a while, or a real boot.
 * Times are `elapsedRealtime`, which also counts while asleep but starts over on every boot.
 */
object WakeRoutine {

    /** With the screen off for less than this, someone turned the screen off, or stopped at a shop. */
    const val MIN_SLEEP_MS = 5 * 60_000L

    /** What is known about the last time the screen went off. */
    data class Sleep(
        /** Tells apart times from different boots; null: never recorded. */
        val bootCount: Int?,
        /** When the screen went off; null if it came back on since. */
        val offAtMs: Long?,
    )

    /** Why something happened, or didn't, on waking: shown in Settings to tell whether it works on this unit. */
    enum class Wake { STARTED, SHORT_SLEEP, ALREADY_PLAYING }

    /** The screen came on. Null if it wasn't off: nothing woke up. */
    fun onScreenOn(sleep: Sleep, bootCount: Int, nowMs: Long, playing: Boolean): Wake? {
        val slept = sleep.sleptMs(bootCount, nowMs) ?: return null
        return when {
            slept < MIN_SLEEP_MS -> Wake.SHORT_SLEEP
            // The car was in use with the screen off.
            playing -> Wake.ALREADY_PLAYING
            else -> Wake.STARTED
        }
    }

    /**
     * The launcher's process started: by the boot, or because the unit closed it while asleep and
     * opened it again on waking. An update or a crash is neither.
     */
    fun onProcessStart(sleep: Sleep, bootCount: Int, nowMs: Long, screenOn: Boolean, playing: Boolean): Wake? = when {
        !screenOn -> null
        // Only the first process of this boot: later ones find it recorded.
        sleep.bootCount != bootCount -> if (StartupMath.isBoot(nowMs)) Wake.STARTED else null
        else -> onScreenOn(sleep, bootCount, nowMs, playing)
    }

    private fun Sleep.sleptMs(boot: Int, nowMs: Long): Long? = offAtMs?.takeIf { bootCount == boot && it <= nowMs }?.let { nowMs - it }

    /** Level to set so the volume is at most [percent] of [max]; null if it already is. It never raises it. */
    fun lowerTo(percent: Int, current: Int, max: Int): Int? {
        // Rounded down, but never to silence: the driver would think that the sound is broken.
        val cap = (max * percent / 100).coerceAtLeast(1)
        return cap.takeIf { current > it }
    }
}
