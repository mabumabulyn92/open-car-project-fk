package org.opencarproject.launcher.core.pure

/** When the decorative loops of the home screen stop: each of their ticks redraws the whole window. */
object AmbientRest {
    const val AFTER_MS = 30_000L

    /** True once nobody has used the screen for [AFTER_MS]; music and "smooth animations" keep the loops going. */
    fun rests(nowMs: Long, lastUseMs: Long, playing: Boolean, smooth: Boolean): Boolean =
        !playing && !smooth && nowMs - lastUseMs >= AFTER_MS
}
