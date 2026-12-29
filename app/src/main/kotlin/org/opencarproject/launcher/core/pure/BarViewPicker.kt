package org.opencarproject.launcher.core.pure

import org.opencarproject.launcher.core.model.BarView

/**
 * Decides what the centre of the docked bottom bar shows (the rules are in `docs/BOTTOM_BAR.md`):
 * a timed [notice], else the latest view asked for with [choose] or [next], else the one for a car
 * at rest. Nothing changes by itself right after a touch, except a view left without data.
 *
 * Every `nowMs` is elapsed real time, which keeps counting while the unit sleeps.
 */
class BarViewPicker {

    /** [view] is on screen; nothing changes without an event before [nextChangeMs] (null: ever). */
    data class Pick(val view: BarView, val nextChangeMs: Long?)

    private var shown: BarView? = null
    private var shownAtMs = 0L
    private var touchedAtMs: Long? = null
    private var chosen: BarView? = null
    private var notice: BarView? = null
    private var noticeEndMs = 0L

    /** [views]: the ones that can be shown now, from [showable]. Call it after every event and at [Pick.nextChangeMs]. */
    fun pick(views: Set<BarView>, climateOn: Boolean, nowMs: Long): Pick {
        if (nowMs >= noticeEndMs) notice = null
        val wanted = notice?.takeIf { it in views } ?: chosen?.takeIf { it in views } ?: atRest(views, climateOn)
        val current = shown
        val touchEndMs = touchedAtMs?.let { it + TOUCH_LOCK_MS } ?: nowMs
        if (current != null && current != wanted && current in views && nowMs < touchEndMs) return Pick(current, touchEndMs)
        if (current != wanted) show(wanted, nowMs)
        return Pick(wanted, noticeEndMs.takeIf { notice != null })
    }

    /** Shows [view] for [durationMs], in place of any other notice. Only for a view that can be shown. */
    fun notice(view: BarView, durationMs: Long, nowMs: Long) {
        notice = view
        noticeEndMs = nowMs + durationMs
    }

    /** [view] stays until another one is chosen; without data it gives way, and comes back with it. */
    fun choose(view: BarView) {
        chosen = view
    }

    /** The driver tapped the free part of the bar: the next of [views], unless the view has just changed. */
    fun next(views: Set<BarView>, nowMs: Long) {
        val current = shown ?: return
        if (nowMs - shownAtMs < TAP_LOCK_MS) return
        val sorted = views.sorted()
        val next = sorted.firstOrNull { it > current } ?: sorted.firstOrNull() ?: return
        if (next == current) return
        choose(next)
        notice = null
        show(next, nowMs)
    }

    /** A finger is on the bar, buttons included. */
    fun touched(nowMs: Long) {
        touchedAtMs = nowMs
    }

    private fun show(view: BarView, nowMs: Long) {
        shown = view
        shownAtMs = nowMs
    }

    private fun atRest(views: Set<BarView>, climateOn: Boolean): BarView =
        BarView.CLOCK.takeIf { it in views && !climateOn } ?: views.minOrNull() ?: BarView.CLOCK

    companion object {
        const val TOUCH_LOCK_MS = 1_000L
        const val TAP_LOCK_MS = 400L
        const val CLIMATE_NOTICE_MS = 5_000L

        /** The driver's choice from its saved names; without a known one, the air conditioning as always. */
        fun fromNames(names: Set<String>?): Set<BarView> =
            BarView.entries.filterTo(mutableSetOf()) { it.name in names.orEmpty() }.orDefault()

        fun Set<BarView>.orDefault(): Set<BarView> = ifEmpty { setOf(BarView.CLIMATE) }

        /** The [chosen] views with something to show. */
        fun showable(chosen: Set<BarView>, hasData: (BarView) -> Boolean): Set<BarView> =
            chosen.orDefault().filterTo(mutableSetOf(), hasData)
    }
}
