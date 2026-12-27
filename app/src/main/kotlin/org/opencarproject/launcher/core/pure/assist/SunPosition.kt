package org.opencarproject.launcher.core.pure.assist

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin

/** Height of the sun without network or time zone: only the GPS clock and position. */
object SunPosition {

    private const val J2000_UTC_MS = 946_728_000_000L
    private const val DAY_MS = 86_400_000.0

    /** Degrees above the horizon (negative = below), accurate to a fraction of a degree. */
    fun elevationDegrees(utcMs: Long, latitude: Double, longitude: Double): Double {
        val days = (utcMs - J2000_UTC_MS) / DAY_MS
        val anomaly = Math.toRadians(357.529 + 0.98560028 * days)
        val meanLongitude = 280.459 + 0.98564736 * days
        val ecliptic = Math.toRadians(meanLongitude + 1.915 * sin(anomaly) + 0.020 * sin(2 * anomaly))
        val obliquity = Math.toRadians(23.439 - 0.00000036 * days)
        val declination = asin(sin(obliquity) * sin(ecliptic))
        val rightAscension = kotlin.math.atan2(cos(obliquity) * sin(ecliptic), cos(ecliptic))
        val siderealDegrees = 280.46061837 + 360.98564736629 * days + longitude
        val hourAngle = Math.toRadians(siderealDegrees) - rightAscension
        val lat = Math.toRadians(latitude)
        return Math.toDegrees(asin(sin(lat) * sin(declination) + cos(lat) * cos(declination) * cos(hourAngle)))
    }
}
