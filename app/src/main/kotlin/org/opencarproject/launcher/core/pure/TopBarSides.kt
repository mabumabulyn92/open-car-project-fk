package org.opencarproject.launcher.core.pure

import org.opencarproject.launcher.core.model.WeatherPosition

/** Places the weather and the standalone speedometer in the top bar so they never share a spot. */
object TopBarSides {

    /**
     * Where the speedometer goes: its [chosen] spot or, without one (or when the weather already
     * took it), the side opposite the [weather] (the right one if the weather is centered).
     */
    fun speedometer(chosen: WeatherPosition?, weather: WeatherPosition): WeatherPosition =
        chosen?.takeIf { it != weather }
            ?: if (weather == WeatherPosition.RIGHT) WeatherPosition.LEFT else WeatherPosition.RIGHT

    /**
     * Left edge of something [width] wide that goes next to what is already on its side of the [bar]:
     * on the [left] or the right one or, when it would run into what is in the middle, on the other
     * if it fits there. [others] are the (left, right) bounds; empty ones (hidden) don't count.
     */
    fun beside(bar: Pair<Float, Float>, others: Collection<Pair<Float, Float>>, width: Float, left: Boolean, margin: Float): Float {
        val center = (bar.first + bar.second) / 2
        val shown = others.filter { it.second > it.first }
        fun start(left: Boolean) =
            if (left) (shown.filter { it.second <= center }.maxOfOrNull { it.second + margin } ?: bar.first)
            else (shown.filter { it.first >= center }.minOfOrNull { it.first - margin } ?: bar.second) - width
        fun fits(at: Float) = at >= bar.first && at + width <= bar.second && shown.none { at < it.second && at + width > it.first }
        val chosen = start(left)
        return if (fits(chosen)) chosen else start(!left).takeIf(::fits) ?: chosen
    }

    /** New weather spot after moving the speedometer to [target]: they swap if it was the weather's. */
    fun weatherAfterMovingSpeedometer(target: WeatherPosition, chosen: WeatherPosition?, weather: WeatherPosition): WeatherPosition =
        if (target == weather) speedometer(chosen, weather) else weather

    /** New speedometer choice after moving the weather to [target]: they swap if it was the speedometer's. */
    fun speedometerAfterMovingWeather(target: WeatherPosition, chosen: WeatherPosition?, weather: WeatherPosition): WeatherPosition? =
        if (chosen != null && target != weather && target == speedometer(chosen, weather)) weather else chosen
}
