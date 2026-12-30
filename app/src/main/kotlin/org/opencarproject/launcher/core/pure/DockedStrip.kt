package org.opencarproject.launcher.core.pure

/** How much of the display to reserve for the docked bar, whose height is `height`, and what that did. */
object DockedStrip {

    private const val MAX_TIMES = 3
    // Only the characters of a component name, as it goes into a root command.
    private val RESUMED = Regex("""^\[\d+,([\w.]+/[\w.$]+),""")
    private val VIEW = Regex("""^( *)[^ {]+\{\S+ \S+ \S+ -?\d+,(-?\d+)--?\d+,(-?\d+)""")

    /**
     * How many times the app in front takes the [reserved] px: Android 10 insets some windows once and others two or three
     * times. Read from where its content ends in the view tree of [dump] (`dumpsys activity <component>`), on a display
     * [displayHeight] tall. `null` if it can't be told: no such view, or an end that the reserved area doesn't explain.
     */
    fun timesTaken(dump: String, displayHeight: Int, reserved: Int): Int? {
        if (reserved <= 0) return null
        // Indentation and top on the display of each view down to the current one: the dump gives them relative to the parent.
        val parents = ArrayDeque<Pair<Int, Int>>()
        for (line in dump.lineSequence()) {
            val (indent, top, bottom) = VIEW.find(line)?.destructured ?: continue
            while (parents.isNotEmpty() && parents.last().first >= indent.length) parents.removeLast()
            val parentTop = parents.lastOrNull()?.second ?: 0
            if (line.trimEnd().endsWith("android:id/content}")) {
                val gap = displayHeight - parentTop - bottom.toInt()
                return (gap / reserved).takeIf { gap % reserved == 0 && it in 1..MAX_TIMES }
            }
            parents.addLast(indent.length to parentTop + top.toInt())
        }
        return null
    }

    /** What to reserve so that an area taken [times] times is no less than the bar's [height]. */
    fun reserve(height: Int, times: Int): Int = (height + times - 1) / times

    /** The activity in a line of the `am_set_resumed_activity` system event: `[0,com.example/.Main,reason]`. */
    fun resumedActivity(line: String): String? = RESUMED.find(line)?.groupValues?.get(1)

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
}
