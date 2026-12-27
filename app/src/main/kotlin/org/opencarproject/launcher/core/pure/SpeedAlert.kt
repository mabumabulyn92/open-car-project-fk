package org.opencarproject.launcher.core.pure

/**
 * The driver's own speed reminder: on after going more than [MARGIN_KMH] over the chosen speed for
 * [HOLD_MS], off as soon as the car is back at it. The margin and the wait keep it from flickering
 * while driving right at that speed.
 */
class SpeedAlert {

    private var aboveSinceMs: Long? = null
    private var on = false

    fun update(kmh: Float, limitKmh: Int, nowMs: Long): Boolean {
        when {
            kmh <= limitKmh -> {
                on = false
                aboveSinceMs = null
            }
            // Between the limit and the margin it stays as it was, but the wait starts over.
            kmh <= limitKmh + MARGIN_KMH -> aboveSinceMs = null
            else -> {
                val since = aboveSinceMs ?: nowMs.also { aboveSinceMs = it }
                if (nowMs - since >= HOLD_MS) on = true
            }
        }
        return on
    }

    companion object {
        const val MARGIN_KMH = 3
        const val HOLD_MS = 2_000L
    }
}
