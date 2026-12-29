package org.opencarproject.launcher.core.pure.assist

import java.util.Random
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

/** One wheel, its suspension and its share of the body: the textbook model of how a car rides. */
class QuarterCar(soft: Boolean) {
    private val bodyKg = if (soft) 350f else 300f
    private val spring = if (soft) 16_000f else 32_000f
    private val damper = if (soft) 1_300f else 2_600f
    private val tire = if (soft) 180_000f else 220_000f
    private var body = 0f
    private var bodySpeed = 0f
    private var wheel = 0f
    private var wheelSpeed = 0f

    /** Vertical acceleration of the body, m/s², [dt] seconds later on a road [height] meters high. */
    fun step(height: Float, dt: Float): Float {
        val force = spring * (wheel - body) + damper * (wheelSpeed - bodySpeed)
        val acceleration = force / bodyKg
        wheelSpeed += dt * (tire * (height - wheel) - force) / WHEEL_KG
        bodySpeed += dt * acceleration
        body += dt * bodySpeed
        wheel += dt * wheelSpeed
        return acceleration
    }

    private companion object {
        const val WHEEL_KG = 40f
    }
}

/** A speed bump: a wide hump is gentle, a short one is harsh. */
data class Bump(val heightM: Float, val lengthM: Float) {
    fun heightAt(meters: Float) =
        if (meters !in 0f..lengthM) 0f else sin(PI * meters / lengthM).toFloat().let { it * it * heightM }

    companion object {
        val NORMAL = Bump(0.09f, 1f)
        val LOW = Bump(0.05f, 0.6f)
        val WIDE = Bump(0.09f, 3.5f)
    }
}

/** What the screen of a car feels driving over [bumps] (meters from the start). [roughness] as in ISO 8608, m³. */
class RidingCar(soft: Boolean, private val roughness: Float, private val bumps: List<Float>, private val bump: Bump, private val random: Random) {
    private val axles = List(2) { QuarterCar(soft) }
    private val road = FloatArray(2)

    /** Vertical acceleration, without gravity, after [seconds] at [speedMps] from [meters]. */
    fun ride(meters: Float, speedMps: Float, seconds: Float): Float {
        var acceleration = 0f
        val steps = (seconds / STEP).toInt()
        repeat(steps) { step ->
            val s = meters + step * STEP * speedMps
            acceleration = 0f
            for (axle in 0..1) {
                val noise = (random.nextGaussian() * sqrt(roughness * speedMps / STEP)).toFloat()
                road[axle] += STEP * (-0.111f * speedMps * road[axle] + 0.628f * noise)
                val at = s - axle * WHEELBASE_M
                val height = road[axle] + bumps.maxOfOrNull { bump.heightAt(at - it) }.let { it ?: 0f }
                acceleration += (if (axle == 0) 0.7f else 0.3f) * axles[axle].step(height, STEP)
            }
        }
        return acceleration + (random.nextGaussian() * 0.15).toFloat()
    }

    companion object {
        const val ASPHALT = 32e-6f
        const val WORN = 256e-6f
        const val COBBLES = 1500e-6f
        private const val STEP = 0.0025f
        private const val WHEELBASE_M = 2.7f
    }
}
