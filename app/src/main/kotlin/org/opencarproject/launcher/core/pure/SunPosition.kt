package org.opencarproject.launcher.core.pure

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin

/** Where the sun is, worked out offline (low-precision almanac formula, good to a fraction of a degree). */
object SunPosition {

    /** Height at which the sun's upper edge touches the horizon, refraction included. */
    private const val HORIZON_DEGREES = -0.833

    /** Unix time of the J2000 epoch the formula counts days from (2000-01-01 12:00 UTC). */
    private const val J2000_SECONDS = 946_728_000L

    /** Degrees of the sun above (+) or below (-) the horizon at that moment and place. */
    fun elevationDegrees(epochSeconds: Long, latitude: Double, longitude: Double): Double {
        val days = (epochSeconds - J2000_SECONDS) / 86_400.0
        val anomaly = Math.toRadians(357.529 + 0.98560028 * days)
        val eclipticLongitude = Math.toRadians(280.459 + 0.98564736 * days + 1.915 * sin(anomaly) + 0.020 * sin(2 * anomaly))
        val tilt = Math.toRadians(23.439 - 0.00000036 * days)
        val declination = asin(sin(tilt) * sin(eclipticLongitude))
        val rightAscension = kotlin.math.atan2(cos(tilt) * sin(eclipticLongitude), cos(eclipticLongitude))
        val siderealHours = 18.697374558 + 24.06570982441908 * days
        val hourAngle = Math.toRadians(siderealHours * 15 + longitude) - rightAscension
        val lat = Math.toRadians(latitude)
        return Math.toDegrees(asin(sin(lat) * sin(declination) + cos(lat) * cos(declination) * cos(hourAngle)))
    }

    /** Polar days and nights need no special case: the sun simply stays up or down. */
    fun isUp(epochSeconds: Long, latitude: Double, longitude: Double): Boolean =
        elevationDegrees(epochSeconds, latitude, longitude) > HORIZON_DEGREES
}
