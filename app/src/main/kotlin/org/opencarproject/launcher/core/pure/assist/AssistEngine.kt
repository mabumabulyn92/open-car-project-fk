package org.opencarproject.launcher.core.pure.assist

import org.opencarproject.launcher.core.model.AssistAlert
import org.opencarproject.launcher.core.model.AssistMemory
import org.opencarproject.launcher.core.model.AssistStatus
import org.opencarproject.launcher.core.model.DriveSample
import org.opencarproject.launcher.core.model.DriverAssist
import org.opencarproject.launcher.core.model.PlaceOutcome
import org.opencarproject.launcher.core.model.RoadPlaceKind
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Runs the enabled assists on each GPS fix and lets one speak at a time: the most urgent. The others
 * keep waiting, so nothing is lost, and only a more urgent one may interrupt what is on screen.
 * Not thread-safe: feed it from a single thread.
 */
class AssistEngine(memory: AssistMemory, limitKmh: Int, var enabled: Set<DriverAssist>) {

    private val road = RoadMemory(memory.places)
    private val jolts = JoltDetector()
    private val curves = CurveLearner()
    private val speed = SpeedLimitDetector(limitKmh)
    private val headlights = HeadlightsDetector(memory.headlightsProven, memory.headlightsIgnored)
    private val breaks = BreakDetector(memory.stint)
    private val curvesAhead = CurveAheadDetector(road)
    private val bumpsAhead = BumpAheadDetector(road)

    private val detectors: List<Pair<DriverAssist, AssistDetector>> = listOf(
        DriverAssist.CURVE to curvesAhead,
        DriverAssist.BUMP to bumpsAhead,
        DriverAssist.SPEED to speed,
        DriverAssist.HEADLIGHTS to headlights,
        DriverAssist.BREAK to breaks,
    ).sortedBy { it.first }

    private var last: DriveSample? = null
    private var lastAccelerationMs = Long.MIN_VALUE / 2
    private var speaking: DriverAssist? = null
    private var speakingSince = 0L

    private var lastPlace: PlaceOutcome? = null
    private var placeWarnedMs = Long.MIN_VALUE / 2

    var limitKmh: Int by speed::limitKmh

    /** Announce every learned place, not only when the driver is late to slow down. */
    var always = false
        set(value) {
            field = value
            curvesAhead.always = value
            bumpsAhead.always = value
        }

    /** What must survive the ignition being turned off. */
    val memory: AssistMemory get() = AssistMemory(road.places, breaks.stint, headlights.proven, headlights.ignored)

    /** Places of the country known beforehand; null to go only by what was learned. */
    var map: RoadMap? by road::map

    fun forgetPlaces() = road.clear()

    /** How it is going at [nowMs] (time since boot). */
    fun status(nowMs: Long): AssistStatus {
        val (bumps, curves) = road.places.partition { it.kind == RoadPlaceKind.BUMP }
        val sensing = nowMs - lastAccelerationMs < RoadMemory.MAX_FIX_GAP_MS
        return AssistStatus(
            fixAgeMs = last?.let { (nowMs - it.elapsedMs).coerceAtLeast(0) },
            accuracyM = last?.accuracyM,
            kmh = last?.kmh ?: 0f,
            sensorHz = if (sensing) jolts.rateHz.roundToInt() else 0,
            strongestJolt = jolts.strongest,
            turnsFromGps = last?.yawFromGps ?: false,
            bumps = bumps.size,
            provenBumps = bumps.count { it.score >= RoadMemory.TRUSTED_SCORE },
            curves = curves.size,
            provenCurves = curves.count { it.score >= RoadMemory.TRUSTED_SCORE },
            lastPlace = lastPlace,
        )
    }

    /** Notes why nothing is said about a place the car is reaching. */
    private fun followPlaces(sample: DriveSample) {
        if (sample.elapsedMs - placeWarnedMs < PLACE_MS) return
        val near = listOf(DriverAssist.CURVE to RoadPlaceKind.CURVE, DriverAssist.BUMP to RoadPlaceKind.BUMP)
            .filter { it.first in enabled }
            .firstNotNullOfOrNull { road.ahead(it.second, sample, sample.speedMps * NEAR_SECONDS).firstOrNull() } ?: return
        lastPlace = if (near.trusted) PlaceOutcome.IN_TIME else PlaceOutcome.LEARNING
    }

    /** Raw accelerometer sample (m/s², device axes) at [elapsedNanos]; true if it was learned as a bump. */
    fun onAcceleration(elapsedNanos: Long, x: Float, y: Float, z: Float): Boolean {
        lastAccelerationMs = elapsedNanos / 1_000_000
        if (!jolts.update(elapsedNanos, x, y, z) || DriverAssist.BUMP !in enabled) return false
        val fix = last ?: return false
        val age = elapsedNanos / 1_000_000 - fix.elapsedMs
        if (fix.speedMps < MIN_BUMP_SPEED_MPS || fix.bearing == null || age !in 0..RoadMemory.MAX_FIX_GAP_MS) return false
        road.observe(RoadPlaceKind.BUMP, fix.advanced(age))
        return true
    }

    /** The alert to show now, if any. */
    fun onFix(sample: DriveSample): AssistAlert? {
        last = sample
        road.update(sample, feelsBumps = DriverAssist.BUMP in enabled && sample.elapsedMs - lastAccelerationMs < RoadMemory.MAX_FIX_GAP_MS)
        val driven = curves.update(sample)
        if (driven != null && DriverAssist.CURVE in enabled) road.observe(RoadPlaceKind.CURVE, driven.entry, driven.radiusM)

        // All of them follow the car, even while they can't speak.
        val wanting = detectors.mapNotNull { (assist, detector) ->
            detector.update(sample)?.takeIf { assist in enabled }?.let { it to detector }
        }
        if (sample.elapsedMs - speakingSince >= SPEAKING_MS) speaking = null
        followPlaces(sample)
        val (alert, detector) = wanting.firstOrNull() ?: return null
        if (speaking?.let { alert.assist >= it } == true) return null
        detector.onShown(sample)
        speaking = alert.assist
        speakingSince = sample.elapsedMs
        if (alert.assist <= DriverAssist.BUMP) {
            lastPlace = PlaceOutcome.WARNED
            placeWarnedMs = sample.elapsedMs
        }
        return alert
    }

    /** Where the car is [ms] after this fix, at the same speed and heading. */
    private fun DriveSample.advanced(ms: Long): DriveSample {
        val meters = speedMps * ms / 1000.0
        val heading = Math.toRadians(bearing!!.toDouble())
        return copy(
            elapsedMs = elapsedMs + ms,
            utcMs = utcMs + ms,
            latitude = latitude + meters * cos(heading) / RoadMemory.METERS_PER_DEGREE,
            longitude = longitude + meters * sin(heading) / (RoadMemory.METERS_PER_DEGREE * cos(Math.toRadians(latitude))),
        )
    }

    companion object {
        /** How long an alert stays on screen. */
        const val SPEAKING_MS = 7_000L

        /** Once this close without a word, there won't be one; and how long a warned place is followed. */
        private const val NEAR_SECONDS = 1.5f
        private const val PLACE_MS = 15_000L

        /** Slower than this it is a parking maneuver or a door, not the road. */
        const val MIN_BUMP_SPEED_MPS = 8 / 3.6f
    }
}
