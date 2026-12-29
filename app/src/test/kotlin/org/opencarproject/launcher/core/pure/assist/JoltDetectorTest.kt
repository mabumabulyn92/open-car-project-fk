package org.opencarproject.launcher.core.pure.assist

import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/** The bump detector on simulated suspensions, soft and stiff, at the rates head units deliver. */
class JoltDetectorTest {

    private fun jolts(kmh: Float, seconds: Int, rateHz: Int, roughness: Float, seed: Int, bump: Bump? = null): Int {
        val v = kmh / 3.6f
        val car = RidingCar(seed % 2 == 0, roughness, if (bump == null) emptyList() else listOf(v * 12), bump ?: Bump.NORMAL, Random(seed.toLong()))
        val detector = JoltDetector()
        val dt = 1f / rateHz
        return (0 until seconds * rateHz).count { i ->
            detector.update(1_000_000_000L + i * 1_000_000_000L / rateHz, 0f, 0f, 9.81f + car.ride(i * dt * v, v, dt))
        }
    }

    private fun felt(kmh: Float, rateHz: Int, roughness: Float, bump: Bump) = (0 until 40).count { jolts(kmh, 16, rateHz, roughness, it, bump) == 1 } / 40f

    /** A slow sensor can't see the wheels, and misses a few. */
    private fun expected(rateHz: Int) = if (rateHz == 25) 0.9f else 0.95f

    @Test
    fun speedBumpsAreFeltFromSlowToFast() {
        for (rate in listOf(25, 50, 100)) for (kmh in listOf(10f, 15f, 20f, 30f, 45f)) {
            for (road in listOf(RidingCar.ASPHALT, RidingCar.WORN)) {
                val share = felt(kmh, rate, road, Bump.NORMAL)
                assertTrue("$share at $kmh km/h, $rate Hz, road $road", share >= expected(rate))
            }
            // A 5 cm one on a worn street at 45 km/h is hardly more than the street itself.
            val share = felt(kmh, rate, RidingCar.ASPHALT, Bump.LOW)
            assertTrue("low: $share at $kmh km/h, $rate Hz", share >= expected(rate))
        }
    }

    @Test
    fun wideHumpsAreFeltAtTheSpeedOfTheStreet() {
        for (rate in listOf(25, 50, 100)) for (kmh in listOf(20f, 30f, 45f)) {
            val share = felt(kmh, rate, RidingCar.ASPHALT, Bump.WIDE)
            assertTrue("$share at $kmh km/h, $rate Hz", share >= 0.95f)
        }
    }

    @Test
    fun roadsWithoutBumpsAreQuiet() {
        for (road in listOf(RidingCar.ASPHALT, RidingCar.WORN, RidingCar.COBBLES)) for (rate in listOf(25, 50, 100)) {
            // 100 km at 40 km/h.
            val found = (0 until 30).sumOf { jolts(40f, 300, rate, road, it) }
            assertTrue("$found jolts in 100 km, road $road, $rate Hz", found <= if (road == RidingCar.COBBLES) 12 else 2)
        }
    }
}
