package org.opencarproject.launcher.core.pure

/** How much of the display to reserve for the docked bar, whose height is `height`, and what that did. */
object DockedStrip {

    /**
     * Android ends the apps at the reserved area. Some head units (QF firmware) also make the display itself that much
     * shorter, which [takesTwice]: there half is enough, and more leaves an empty band as tall as the bar.
     */
    fun reserve(height: Int, takesTwice: Boolean): Int = if (takesTwice) (height + 1) / 2 else height

    /**
     * Whether the display lost exactly the [reserved] px: [width] and [height] are what Android gives as its size now,
     * and [panelA] and [panelB] the sides of the panel, in any order as they don't follow the rotation.
     */
    fun takesTwice(width: Int, height: Int, panelA: Int, panelB: Int, reserved: Int): Boolean {
        val full = when (width) {
            panelA -> panelB
            panelB -> panelA
            else -> return false
        }
        return reserved > 0 && full - height == reserved
    }

    /**
     * Whether the [gap] between the apps and the end of the display holds the system's buttons, and not
     * only the reserved area (never more than [height]) or a keyboard, taller than any bar ([maxBar]).
     */
    fun hasButtons(gap: Int, height: Int, maxBar: Int): Boolean = gap in 1..(height + maxBar) && gap != height && gap != (height + 1) / 2
}
