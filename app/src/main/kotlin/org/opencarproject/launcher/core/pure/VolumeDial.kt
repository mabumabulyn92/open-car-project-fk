package org.opencarproject.launcher.core.pure

/**
 * The volume shown while it is changed by taps faster than the stereo applies them: each press counts
 * from the one before, and what the stereo answers meanwhile, which may still be the old level, waits.
 * Times are elapsed real time.
 */
class VolumeDial(private val max: Int) {

    /** What to show; null: unknown. */
    var level: Int? = null
        private set
    private var pressedAtMs: Long? = null
    private var unsent = false

    /** Nothing happens while the level is unknown: there is nothing to count from. */
    fun press(steps: Int, nowMs: Long) {
        level = ((level ?: return) + steps).coerceIn(0, max)
        pressedAtMs = nowMs
        unsent = true
    }

    /** The level to set now, once; only the last one counts. */
    fun takeUnsent(): Int? = level.takeIf { unsent }.also { unsent = false }

    /** The stereo says [reading] (null: it doesn't answer). Returns after how long to ask again, or null: no need. */
    fun read(reading: Int?, nowMs: Long): Long? {
        val settledMs = pressedAtMs?.let { it + SETTLE_MS - nowMs } ?: 0
        if (settledMs > 0) return settledMs
        level = reading?.coerceIn(0, max)
        return null
    }

    companion object {
        /** Time for the stereo to apply a press and say so. */
        const val SETTLE_MS = 1_000L
    }
}
