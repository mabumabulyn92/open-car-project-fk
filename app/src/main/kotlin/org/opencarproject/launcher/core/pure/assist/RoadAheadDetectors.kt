package org.opencarproject.launcher.core.pure.assist

import org.opencarproject.launcher.core.model.AssistAlert
import org.opencarproject.launcher.core.model.DriveSample
import org.opencarproject.launcher.core.model.DriverAssist
import org.opencarproject.launcher.core.model.RoadPlaceKind
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Tells whether the driver is late to slow down for something ahead. Whoever brakes in time, or is
 * already braking hard enough, must never hear about it.
 */
class LateBraking {

    private var previous: DriveSample? = null
    private var deceleration = 0f

    /** Call on every fix. */
    fun update(sample: DriveSample) {
        val seconds = previous?.let { (sample.elapsedMs - it.elapsedMs) / 1000f } ?: 0f
        deceleration = if (seconds in 0.2f..3f) (previous!!.speedMps - sample.speedMps) / seconds else 0f
        previous = sample
    }

    /** How hard the car must brake to reach [targetMps] in [distanceM]. */
    fun needed(speedMps: Float, targetMps: Float, distanceM: Float): Float {
        // So little too fast is lost by lifting off, and close by it would look like an emergency.
        if (speedMps <= targetMps + NEGLIGIBLE_MPS) return 0f
        // The time to react is only needed by a driver who hasn't reacted yet. Lifting off the
        // throttle is not braking: the harder the car slows down, the less of it is left.
        val reaction = REACTION_SECONDS * (1 - (deceleration - NOISE_MPS2) / REACTED_MPS2).coerceIn(0f, 1f)
        val room = max(distanceM - speedMps * reaction, 1f)
        return (speedMps * speedMps - targetMps * targetMps) / (2 * room)
    }

    /** Whether braking at [neededMps2] is more than [limitMps2] and more than the driver is already doing. */
    fun isLate(neededMps2: Float, limitMps2: Float) =
        neededMps2 > if (deceleration >= BRAKING_MPS2) max(limitMps2, deceleration * 1.2f) else limitMps2

    private companion object {
        const val BRAKING_MPS2 = 0.8f
        const val REACTION_SECONDS = 1.5f
        const val NEGLIGIBLE_MPS = 1f

        /** What the speed alone shakes between fixes, and how much braking beyond it is a full reaction. */
        const val NOISE_MPS2 = 0.5f
        const val REACTED_MPS2 = 1.5f
    }
}

/** Reaching a learned bump too fast to slow down gently. */
class BumpAheadDetector(private val memory: RoadMemory) : AssistDetector {

    private val lateBraking = LateBraking()
    private var shownAt: Long? = null

    /** Speak before every bump, not only when late to slow down. */
    var always = false

    override fun update(sample: DriveSample): AssistAlert? {
        lateBraking.update(sample)
        if (sample.kmh < (if (always) MIN_ALWAYS_KMH else MIN_KMH) || shownAt?.let { sample.elapsedMs - it < QUIET_MS } == true) return null
        val ahead = memory.ahead(RoadPlaceKind.BUMP, sample, sample.speedMps * WARN_SECONDS).firstOrNull { it.trusted } ?: return null
        // Too close to do anything about it: it would only startle.
        if (ahead.distanceM < sample.speedMps * MIN_SECONDS) return null
        return if (always || lateBraking.isLate(lateBraking.needed(sample.speedMps, BUMP_SPEED_MPS, ahead.distanceM), LATE_BRAKING_MPS2)) AssistAlert(DriverAssist.BUMP) else null
    }

    override fun onShown(sample: DriveSample) {
        shownAt = sample.elapsedMs
    }

    companion object {
        const val MIN_KMH = 35f

        /** Slower than this the bump is no surprise to anyone. */
        const val MIN_ALWAYS_KMH = 15f
        const val WARN_SECONDS = 7f
        const val MIN_SECONDS = 1.5f
        const val BUMP_SPEED_MPS = 25 / 3.6f
        const val LATE_BRAKING_MPS2 = 2f

        /** Bumps come in rows: one warning is enough for the street. */
        const val QUIET_MS = 20_000L
    }
}

/**
 * Reaching a learned curve too fast to slow down gently before it. "Gently" depends on who drives: it
 * learns how late this driver usually brakes for each curve, and only speaks when it is clearly later.
 */
class CurveAheadDetector(private val memory: RoadMemory) : AssistDetector {

    private val lateBraking = LateBraking()

    /** Hardest braking needed so far for each curve being approached. */
    private val approaches = mutableMapOf<Int, Float>()
    private var candidate: Int? = null
    private var shown: Int? = null
    private var shownAt = 0L

    /** Speak before every curve above its comfortable speed, not only when late to slow down. */
    var always = false

    override fun update(sample: DriveSample): AssistAlert? {
        candidate = null
        lateBraking.update(sample)
        val curves = memory.ahead(RoadPlaceKind.CURVE, sample, MAX_DISTANCE_M)
        follow(sample, curves)
        val ahead = curves.firstOrNull { it.trusted } ?: return null
        if (ahead.id == shown && sample.elapsedMs - shownAt < QUIET_MS) return null
        val usual = ahead.place.usualMps2 * USUAL_MARGIN
        val limit = if (sample.yawFromGps) usual.coerceIn(LATE_BRAKING_GPS_MPS2, LATE_BRAKING_MPS2) else usual.coerceIn(LATE_BRAKING_MPS2, HARD_BRAKING_MPS2)
        val comfortable = (sqrt(COMFORT_LATERAL_MPS2 * abs(ahead.place.radiusM)) * 3.6f / 5).toInt() * 5
        val announce = always && sample.kmh > comfortable && ahead.distanceM <= sample.speedMps * ANNOUNCE_SECONDS
        if (!announce && !lateBraking.isLate(needed(sample, ahead), limit)) return null
        candidate = ahead.id
        return AssistAlert(DriverAssist.CURVE, kmh = comfortable, left = ahead.place.radiusM > 0)
    }

    override fun onShown(sample: DriveSample) {
        shown = candidate
        shownAt = sample.elapsedMs
    }

    private fun needed(sample: DriveSample, curve: PlaceAhead) =
        lateBraking.needed(sample.speedMps, sqrt(MAX_LATERAL_MPS2 * abs(curve.place.radiusM)), curve.distanceM)

    /** Learns how the driver approaches each curve, once it is no longer ahead. */
    private fun follow(sample: DriveSample, curves: List<PlaceAhead>) {
        for (curve in curves) approaches[curve.id] = max(approaches[curve.id] ?: 0f, needed(sample, curve))
        val passed = approaches.keys - curves.map { it.id }.toSet()
        for (id in passed) {
            // Beyond hard braking it was a scare, or an exit not taken: not a habit.
            approaches.remove(id)?.takeIf { it <= HARD_BRAKING_MPS2 }?.let { memory.approached(id, it) }
        }
    }

    companion object {
        /** Sideways acceleration most drivers never reach (0.35 g), and a comfortable one. */
        const val MAX_LATERAL_MPS2 = 3.5f
        const val COMFORT_LATERAL_MPS2 = 2.5f
        const val LATE_BRAKING_MPS2 = 3.5f

        /** Without a gyroscope the curve was noticed late and is nearer than it seems: warn earlier. */
        const val LATE_BRAKING_GPS_MPS2 = 2.5f

        /** However late the driver usually brakes, from here on it is always too late. */
        const val HARD_BRAKING_MPS2 = 5f
        const val USUAL_MARGIN = 1.2f
        const val MAX_DISTANCE_M = 300f
        const val ANNOUNCE_SECONDS = 7f
        const val QUIET_MS = 60_000L
    }
}
