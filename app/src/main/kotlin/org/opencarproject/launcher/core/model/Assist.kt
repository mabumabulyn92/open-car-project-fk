package org.opencarproject.launcher.core.model

import kotlinx.serialization.Serializable

/**
 * Driver assists, most urgent first: the order is the priority when two want to speak at once.
 * The names are persisted in the settings: never rename them.
 */
enum class DriverAssist {
    /** Too fast for a curve learned on an earlier trip. */
    CURVE,

    /** Speed bump or pothole ahead, learned on earlier trips. */
    BUMP,

    /** Above the speed chosen by the driver. */
    SPEED,

    /** Driving at night with the headlights off. */
    HEADLIGHTS,

    /** Too long at the wheel without a stop. */
    BREAK,
}

/** What an assist says. Speeds in km/h; the unit is applied on display. */
data class AssistAlert(
    val assist: DriverAssist,
    /** Recommended speed ([DriverAssist.CURVE]) or the limit exceeded ([DriverAssist.SPEED]). */
    val kmh: Int = 0,
    /** Minutes at the wheel ([DriverAssist.BREAK]). */
    val minutes: Int = 0,
    /** The curve goes to the left ([DriverAssist.CURVE]). */
    val left: Boolean = false,
)

/** One GPS fix with what the assists need to know about the car at that moment. */
data class DriveSample(
    /** Monotonic time, for intervals. */
    val elapsedMs: Long,
    /** GPS clock: right even on head units without a battery-backed clock. */
    val utcMs: Long,
    val latitude: Double,
    val longitude: Double,
    val speedMps: Float,
    /** Degrees clockwise from north; null when it can't be trusted (crawling, poor accuracy). */
    val bearing: Float?,
    /** Yaw rate in rad/s, positive = turning left. */
    val yawRate: Float = 0f,
    /** [yawRate] comes from the GPS bearing, about a second late: there is no gyroscope. */
    val yawFromGps: Boolean = false,
    val headlights: Boolean = false,
    /** Radius of the likely error of the position; null if the receiver doesn't say. */
    val accuracyM: Float? = null,
) {
    val kmh: Float get() = speedMps * 3.6f
}

/** What happened at the last learned place the car went through. */
enum class PlaceOutcome {
    WARNED,

    /** The car was slow, or slowing down in time: nothing to say. */
    IN_TIME,

    /** Not found enough times yet to be believed. */
    LEARNING,
}

/** How the running assists are doing, for the settings: without it, broken and silent look the same. */
data class AssistStatus(
    /** Time since the last GPS fix; null if there has been none. */
    val fixAgeMs: Long?,
    val accuracyM: Float?,
    val kmh: Float,
    /** Accelerometer samples per second; 0 while it is off (parked) or silent. */
    val sensorHz: Int,
    /** Hardest shake of the trip, m/s². */
    val strongestJolt: Float,
    val turnsFromGps: Boolean,
    val bumps: Int,
    val provenBumps: Int,
    val curves: Int,
    val provenCurves: Int,
    val lastPlace: PlaceOutcome?,
)

@Serializable
enum class RoadPlaceKind { BUMP, CURVE }

/** A bump or curve learned while driving, for one direction of travel. */
@Serializable
data class RoadPlace(
    val kind: RoadPlaceKind,
    val latitude: Double,
    val longitude: Double,
    val bearing: Float,
    /** How well proven it is; negative for a fork, a curve that is not always taken (see RoadMemory). */
    val score: Int = 1,
    /** Tightest radius in meters, positive = to the left (curves only). */
    val radiusM: Float = 0f,
    val lastSeenUtcMs: Long = 0,
    /** Hardest braking this driver usually leaves for it, in m/s² (curves only). */
    val usualMps2: Float = 0f,
    /** It comes from the downloaded map, and [score] only says what driving there has shown since. */
    val mapped: Boolean = false,
)

/** Time at the wheel since the last real stop. */
@Serializable
data class DrivingStint(
    val startUtcMs: Long,
    val lastMovingUtcMs: Long,
    /** Minutes at the wheel at which the next reminder is due. */
    val nextReminderMin: Int,
)

/** Everything the assists remember between trips. Never leaves the device. */
@Serializable
data class AssistMemory(
    val places: List<RoadPlace> = emptyList(),
    val stint: DrivingStint? = null,
    /** The car has reported its headlights on at least once, so "off" can be believed. */
    val headlightsProven: Boolean = false,
    /** Headlight alerts in a row after which the lights didn't come on. */
    val headlightsIgnored: Int = 0,
)
