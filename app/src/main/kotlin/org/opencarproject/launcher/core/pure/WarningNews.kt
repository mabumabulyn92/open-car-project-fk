package org.opencarproject.launcher.core.pure

import org.opencarproject.launcher.core.model.WeatherWarning
import org.opencarproject.launcher.core.model.WeatherWarningKind
import kotlin.math.abs

/** Tells a new weather warning from one already announced, which every update of the forecast repeats. */
class WarningNews(saved: String? = null) {

    /** When the last one of each kind starts, in Unix seconds. */
    private val announced: MutableMap<WeatherWarningKind, Long> = saved.orEmpty().split(",").mapNotNull { entry ->
        val kind = WeatherWarningKind.entries.firstOrNull { it.name == entry.substringBefore("=") }
        val at = entry.substringAfter("=", "").toLongOrNull()
        if (kind != null && at != null) kind to at else null
    }.toMap(mutableMapOf())

    /** Whether to announce [warning]; asked again, no. */
    fun isNew(warning: WeatherWarning): Boolean {
        val last = announced[warning.kind]
        val new = last == null || !WeatherWarnings.isSameEvent(warning.copy(atSeconds = last), warning)
        // The start of one that goes on moves with the clock: followed, or it would be new again in a few hours.
        if (new || abs(warning.atSeconds - last!!) >= FOLLOW_SECONDS) announced[warning.kind] = warning.atSeconds
        return new
    }

    /** To go on after a restart; it changes once an hour at most while a warning lasts. */
    fun encode(): String = announced.entries.joinToString(",") { (kind, at) -> "$kind=$at" }

    private companion object {
        const val FOLLOW_SECONDS = 3_600L
    }
}
