package org.opencarproject.launcher.core.pure

import org.opencarproject.launcher.core.model.BarView

/**
 * Decides what the centre of the docked bottom bar shows (the rules are in `docs/BOTTOM_BAR.md`):
 * a timed [notice], else the latest of the view asked for with [next] and the player when the music
 * started, else the one for a car at rest. Nothing changes by itself right after a touch, except a
 * view left without data.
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
    /** The player came after [chosen], until [playerEndMs] (null: no end). */
    private var playerUp = false
    private var playerEndMs: Long? = null
    private var musicStoppedAtMs: Long? = null
    private var notice: BarView? = null
    private var noticeEndMs = 0L

    /** [views]: the ones that can be shown now, from [showable]. Call it after every event and at [Pick.nextChangeMs]. */
    fun pick(views: Set<BarView>, climateOn: Boolean, nowMs: Long): Pick {
        if (nowMs >= noticeEndMs) notice = null
        if (playerEndMs?.let { nowMs >= it } == true) showPlayer(false)
        val wanted = listOf(notice, BarView.PLAYER.takeIf { playerUp }, chosen).firstOrNull { it in views } ?: atRest(views, climateOn)
        val current = shown
        val touchEndMs = touchedAtMs?.let { it + TOUCH_LOCK_MS } ?: nowMs
        if (current != null && current != wanted && current in views && nowMs < touchEndMs) return Pick(current, touchEndMs)
        if (current != wanted) show(wanted, nowMs)
        return Pick(wanted, listOfNotNull(noticeEndMs.takeIf { notice != null }, playerEndMs).minOrNull())
    }

    /** Shows [view] for [durationMs], in place of any other notice. Only for a view that can be shown. */
    fun notice(view: BarView, durationMs: Long, nowMs: Long) {
        notice = view
        noticeEndMs = nowMs + durationMs
    }

    /**
     * The air conditioning changed. True: it shows here for a while. False: the centre is kept for the
     * player, the view the driver chose or another notice, and the change has to be shown elsewhere.
     */
    fun climateChanged(views: Set<BarView>, nowMs: Long): Boolean {
        val kept = listOf(notice.takeIf { nowMs < noticeEndMs }, BarView.PLAYER.takeIf { playerUp }, chosen).firstOrNull { it in views }
        if (kept != null && kept != BarView.CLIMATE) return false
        notice(BarView.CLIMATE, CLIMATE_NOTICE_MS, nowMs)
        return true
    }

    /** The music started: the player stays until another view is chosen. Not after a short gap, as between tracks. */
    fun musicStarted(nowMs: Long) {
        val gap = musicStoppedAtMs?.let { nowMs - it < MUSIC_GAP_MS } == true
        if (gap && chosen != null && !playerUp) return
        if (notice == BarView.CLIMATE) notice = null
        showPlayer(true)
    }

    /** The music stopped: the player gives way in a while, unless the driver chooses a view by then. */
    fun musicStopped(nowMs: Long) {
        musicStoppedAtMs = nowMs
        if (playerUp) playerEndMs = nowMs + PAUSE_GRACE_MS
    }

    private fun showPlayer(up: Boolean) {
        playerUp = up
        playerEndMs = null
    }

    /** The driver tapped the free part of the bar: the next of [views], unless the view has just changed. */
    fun next(views: Set<BarView>, nowMs: Long) {
        val current = shown ?: return
        if (justChanged(nowMs)) return
        val sorted = views.sorted()
        val next = sorted.firstOrNull { it > current } ?: sorted.firstOrNull() ?: return
        if (next == current) return
        showPlayer(next == BarView.PLAYER)
        if (!playerUp) chosen = next
        notice = null
        show(next, nowMs)
    }

    /** The view is so new that a tap now was meant for the one before. */
    fun justChanged(nowMs: Long) = nowMs - shownAtMs < TAP_LOCK_MS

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
        const val TURN_NOTICE_MS = 8_000L
        const val WARNING_NOTICE_MS = 8_000L
        const val VOLUME_NOTICE_MS = 5_000L
        const val PAUSE_GRACE_MS = 15_000L
        const val MUSIC_GAP_MS = 3_000L

        /** The driver's choice from its saved names; without a known one, the air conditioning as always. */
        fun fromNames(names: Set<String>?): Set<BarView> =
            BarView.entries.filterTo(mutableSetOf()) { it.name in names.orEmpty() }.orDefault()

        fun Set<BarView>.orDefault(): Set<BarView> = ifEmpty { setOf(BarView.CLIMATE) }

        /** The [chosen] views with something to show; the clock takes the place of a climate the car doesn't have. */
        fun showable(chosen: Set<BarView>, hasData: (BarView) -> Boolean): Set<BarView> =
            chosen.orDefault()
                .map { if (it == BarView.CLIMATE && !hasData(it)) BarView.CLOCK else it }
                .filterTo(mutableSetOf(), hasData)
    }
}
