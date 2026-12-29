package org.opencarproject.launcher.presentation.navbar

import android.annotation.SuppressLint
import android.content.Context
import org.opencarproject.launcher.core.pure.NavBarMath

/** The measures of the back, home and recents buttons that some head units keep in the status bar, in pixels. */
internal class StatusBarButtons private constructor(private val padding: Int, private val gap: Int) {

    fun panes(displayWidth: Int, barHeight: Int): List<NavPane> =
        NavBarMath.statusBarButtons(displayWidth, barHeight, padding, gap).zip(GROUPS, ::NavPane)

    companion object {
        const val SYSTEM_UI = "com.android.systemui"

        /** Same places as the firmware's own, so that a hand that knows them still finds them. */
        private val GROUPS = listOf(listOf(NavAction.HOME), listOf(NavAction.RECENTS, NavAction.BACK))

        /**
         * Read from the resources of the system's own interface; `null` on any other firmware.
         * ponytail: only the QF one (K706) is known, told apart by its volume button in the status
         * bar; other makers need their own names here. A QF unit that also had a bottom bar would be
         * taken for one of these; none is known, and `qemu.hw.mainkeys` is 0 on the K706 too.
         */
        @SuppressLint("DiscouragedApi") // Another app's resources have no R class here.
        fun find(context: Context): StatusBarButtons? = runCatching {
            val res = context.createPackageContext(SYSTEM_UI, 0).resources
            fun px(name: String) = res.getIdentifier(name, "dimen", SYSTEM_UI).takeIf { it != 0 }?.let(res::getDimensionPixelSize)
            px("status_bar_volume_view_width") ?: return null
            StatusBarButtons(px("status_bar_padding_end") ?: return null, px("dp_w10") ?: return null)
        }.getOrNull()
    }
}
