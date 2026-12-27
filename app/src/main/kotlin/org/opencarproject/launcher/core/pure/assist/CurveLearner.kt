package org.opencarproject.launcher.core.pure.assist

import org.opencarproject.launcher.core.model.DriveSample
import org.opencarproject.launcher.core.pure.MotionMath
import kotlin.math.abs

/** A curve just driven: where it began and its tightest radius (positive = to the left). */
data class DrivenCurve(val entry: DriveSample, val radiusM: Float)

/**
 * Recognizes road curves from speed and yaw rate. Street corners (slow, tight) and lane changes
 * (the heading ends where it began) are not curves.
 */
class CurveLearner {

    private var previous: DriveSample? = null
    private var entry: DriveSample? = null
    private var side = 0f
    private var fixes = 0
    private var tightest = 0f
    private var strongest = 0f

    /** Returns the curve once the car leaves it. */
    fun update(sample: DriveSample): DrivenCurve? {
        val before = previous?.takeIf { it.bearing != null && sample.elapsedMs - it.elapsedMs <= RoadMemory.MAX_FIX_GAP_MS } ?: sample
        previous = sample
        val lateral = sample.speedMps * sample.yawRate
        val start = entry
        val turning = sample.bearing != null && sample.speedMps >= MIN_SPEED_MPS && abs(lateral) >= IN_CURVE_MPS2
        if (start == null) {
            if (turning) begin(before, sample, lateral)
            return null
        }
        if (turning && lateral * side > 0f) {
            fixes++
            strongest = maxOf(strongest, abs(lateral))
            tightest = maxOf(tightest, abs(sample.yawRate) / sample.speedMps)
            return null
        }
        val radius = 1f / tightest
        val turned = sample.bearing?.let { abs(MotionMath.bearingDelta(start.bearing!!, it)) } ?: 0f
        val curve = DrivenCurve(start, if (side > 0f) radius else -radius)
            .takeIf { fixes >= 2 && strongest >= LEARN_MPS2 && radius in RADIUS_RANGE_M && turned >= MIN_TURN_DEGREES }
        entry = null
        if (turning) begin(before, sample, lateral) // straight into the opposite curve
        return curve
    }

    /** The curve began at the fix [before]: once the turn is noticed, the car is already well into it. */
    private fun begin(before: DriveSample, sample: DriveSample, lateral: Float) {
        entry = before
        side = lateral
        fixes = 1
        strongest = abs(lateral)
        tightest = abs(sample.yawRate) / sample.speedMps
    }

    companion object {
        const val MIN_SPEED_MPS = 30 / 3.6f
        const val IN_CURVE_MPS2 = 1.2f
        const val LEARN_MPS2 = 2f
        const val MIN_TURN_DEGREES = 20f
        val RADIUS_RANGE_M = 30f..600f
    }
}
