package org.opencarproject.launcher.core.pure.assist

import org.opencarproject.launcher.core.model.AssistAlert
import org.opencarproject.launcher.core.model.DriveSample
import org.opencarproject.launcher.core.model.DriverAssist
import org.opencarproject.launcher.core.model.DrivingStint

/**
 * Two hours at the wheel without a 15-minute stop. Traffic lights and short stops count as driving.
 * The [stint] is saved between runs: refueling with the ignition off is not a rest.
 */
class BreakDetector(stint: DrivingStint?) : AssistDetector {

    var stint: DrivingStint? = stint
        private set

    /** UTC at boot according to the first fix. From then on only the monotonic clock counts, as GPS dates may jump. */
    private var bootUtcMs: Long? = null
    private var movingSince = 0L
    private var movingFixes = 0
    private var lastMovingMs = 0L
    private var wasMoving = false
    private var firstFixMs: Long? = null

    override fun update(sample: DriveSample): AssistAlert? {
        // The first date after a cold start may be years off, and it would look like a long rest. A
        // receiver that never gets it right is at least consistent: after a while its date will do.
        val firstFix = firstFixMs ?: sample.elapsedMs.also { firstFixMs = it }
        if (bootUtcMs == null && sample.utcMs < HeadlightsDetector.MIN_VALID_UTC_MS && sample.elapsedMs - firstFix < DATE_WAIT_MS) return null
        val now = sample.elapsedMs + (bootUtcMs ?: (sample.utcMs - sample.elapsedMs).also { bootUtcMs = it })
        // A lone moving fix is GPS noise, even if there is one every minute: it must not cancel a real rest.
        val moving = sample.kmh >= MOVING_KMH
        val trusted = moving && wasMoving
        wasMoving = moving
        if (!trusted) return null
        // Creeping in a jam is still driving: the stops in between only count once they are long.
        if (now - lastMovingMs > STILL_MS) movingFixes = 0
        lastMovingMs = now
        if (movingFixes++ == 0) movingSince = now
        if (movingFixes < MOVING_FIXES) return null
        // The stop, if any, ended when the car set off, not once that was certain.
        val resumed = if (movingFixes == MOVING_FIXES) movingSince else now
        val previous = stint?.takeIf { resumed - it.lastMovingUtcMs in -CLOCK_SLACK_MS until REST_MS }
        val current = previous?.copy(lastMovingUtcMs = now) ?: DrivingStint(resumed, now, FIRST_REMINDER_MIN)
        stint = current
        val minutes = current.minutes()
        return if (minutes >= current.nextReminderMin) AssistAlert(DriverAssist.BREAK, minutes = minutes) else null
    }

    override fun onShown(sample: DriveSample) {
        stint = stint?.let { it.copy(nextReminderMin = it.minutes() + REPEAT_MIN) }
    }

    private fun DrivingStint.minutes() = ((lastMovingUtcMs - startUtcMs) / 60_000).toInt()

    companion object {
        /** Above the drift a parked GPS reports. */
        const val MOVING_KMH = 5f
        const val MOVING_FIXES = 3
        const val STILL_MS = 60_000L
        const val DATE_WAIT_MS = 60_000L
        const val REST_MS = 15 * 60_000L

        /** The clock of the previous run may have been slightly ahead of this one's. */
        const val CLOCK_SLACK_MS = 60_000L
        const val FIRST_REMINDER_MIN = 120
        const val REPEAT_MIN = 30
    }
}
