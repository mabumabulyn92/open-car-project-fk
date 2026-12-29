package org.opencarproject.launcher.core.pure.assist

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Second-order band-pass between [lowHz] and [highHz], for a signal sampled at [rateHz]. */
class BandPass(lowHz: Float, highHz: Float, rateHz: Float) {

    private val b: Float
    private val a1: Float
    private val a2: Float
    private var x1 = 0f
    private var x2 = 0f
    private var y1 = 0f
    private var y2 = 0f

    init {
        val center = sqrt(lowHz * highHz)
        val w = 2 * PI.toFloat() * center / rateHz
        val alpha = sin(w) * (highHz - lowHz) / (2 * center)
        b = alpha / (1 + alpha)
        a1 = -2 * cos(w) / (1 + alpha)
        a2 = (1 - alpha) / (1 + alpha)
    }

    fun filter(x: Float): Float {
        val y = b * (x - x2) - a1 * y1 - a2 * y2
        x2 = x1; x1 = x
        y2 = y1; y1 = y
        return y
    }
}
