package org.opencarproject.launcher.presentation.common

import androidx.annotation.StringRes
import org.opencarproject.launcher.R
import org.opencarproject.launcher.core.pure.GearLever

/** The letter of the gear, as on the dashboard. */
@get:StringRes
val GearLever.label: Int
    get() = when (this) {
        GearLever.PARK_OR_NEUTRAL -> R.string.lever_park_neutral
        GearLever.REVERSE -> R.string.lever_reverse
        GearLever.DRIVE -> R.string.lever_drive
    }
