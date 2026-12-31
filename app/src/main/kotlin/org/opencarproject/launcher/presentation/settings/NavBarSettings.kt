package org.opencarproject.launcher.presentation.settings

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.opencarproject.launcher.R
import org.opencarproject.launcher.core.model.LauncherSettings
import org.opencarproject.launcher.core.model.NavBarAlign
import org.opencarproject.launcher.core.model.NavBarBackground
import org.opencarproject.launcher.core.model.NavExtraButton
import org.opencarproject.launcher.core.model.NavIconSize
import org.opencarproject.launcher.core.model.NavIconStyle
import org.opencarproject.launcher.presentation.navbar.NavAction
import org.opencarproject.launcher.presentation.navbar.NavBar
import org.opencarproject.launcher.presentation.navbar.NavBarService
import org.opencarproject.launcher.presentation.navbar.NavBarState
import org.opencarproject.launcher.presentation.navbar.NavGlyph
import org.opencarproject.launcher.presentation.navbar.RootResult
import org.opencarproject.launcher.presentation.navbar.action

/** The launcher's navigation bar: switch, how to turn its service on while it is off, and its look. */
internal fun SettingItems.navigationBar(settings: LauncherSettings, onChange: ((LauncherSettings) -> LauncherSettings) -> Unit, work: SettingsWork) {
    val on = settings.navBar
    val parent = R.string.settings_nav_bar
    // Buttons that stay in the places of the status bar have no order, position or company to choose.
    val movable = on && !work.navInStatusBar
    switch(
        parent, R.string.settings_nav_bar_desc, on,
        below = if (on) { { NavBarStatus(settings, work) } } else null,
    ) { v -> onChange { it.copy(navBar = v) } }
    catalog(
        R.string.settings_nav_icon_style,
        listOf(NavIconStyle.LINE to R.string.nav_icon_line, NavIconStyle.SOLID to R.string.nav_icon_solid, NavIconStyle.MINIMAL to R.string.nav_icon_minimal),
        settings.navIconStyle,
        onSelect = { v -> onChange { it.copy(navIconStyle = v) } },
        parent = parent,
        visible = on,
    ) { style, preview ->
        Row(
            preview.background(MaterialTheme.colorScheme.surfaceContainerHighest),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            listOf(NavAction.BACK, NavAction.HOME, NavAction.RECENTS).forEach { NavGlyph(it, style, MaterialTheme.colorScheme.onSurface, Modifier.size(24.dp)) }
        }
    }
    choice(
        R.string.settings_nav_icon_size,
        listOf(NavIconSize.SMALL to R.string.size_small, NavIconSize.MEDIUM to R.string.size_medium, NavIconSize.LARGE to R.string.size_large),
        settings.navIconSize,
        parent = parent,
        visible = on,
    ) { v -> onChange { it.copy(navIconSize = v) } }
    choice(
        R.string.settings_nav_bar_align,
        listOf(
            NavBarAlign.START to R.string.position_left,
            NavBarAlign.CENTER to R.string.position_center,
            NavBarAlign.END to R.string.position_right,
            NavBarAlign.SPREAD to R.string.nav_bar_spread,
        ),
        settings.navBarAlign,
        parent = parent,
        visible = movable,
    ) { v -> onChange { it.copy(navBarAlign = v) } }
    switch(R.string.settings_nav_back_right, R.string.settings_nav_back_right_desc, settings.navBackOnRight, parent = parent, visible = movable) { v ->
        onChange { it.copy(navBackOnRight = v) }
    }
    catalog(
        R.string.settings_nav_extra,
        listOf(
            NavExtraButton.NONE to R.string.nav_extra_none,
            NavExtraButton.NOTIFICATIONS to R.string.notifications,
            NavExtraButton.QUICK_SETTINGS to R.string.nav_quick_settings,
            NavExtraButton.ASSISTANT to R.string.element_assistant,
        ),
        settings.navExtraButton,
        onSelect = { v -> onChange { it.copy(navExtraButton = v) } },
        parent = parent,
        visible = movable,
    ) { button, preview ->
        Box(preview.background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
            button.action?.let { NavGlyph(it, settings.navIconStyle, MaterialTheme.colorScheme.onSurface, Modifier.size(24.dp)) }
        }
    }
    choice(
        R.string.settings_nav_bar_background,
        listOf(NavBarBackground.LAUNCHER to R.string.nav_bar_background_launcher, NavBarBackground.BLACK to R.string.nav_bar_background_black),
        settings.navBarBackground,
        parent = parent,
        visible = on,
    ) { v -> onChange { it.copy(navBarBackground = v) } }
    switch(R.string.settings_nav_bar_accent, null, settings.navBarAccent, parent = parent, visible = on) { v -> onChange { it.copy(navBarAccent = v) } }
    switch(R.string.settings_nav_bar_dim, R.string.settings_nav_bar_dim_desc, settings.navBarDim, parent = parent, visible = on) { v ->
        onChange { it.copy(navBarDim = v) }
    }
}

private val STATUS_BAR_ORDER = listOf(NavAction.HOME, NavAction.RECENTS, NavAction.BACK)

/** How to turn the bar's service on while it is off, and the bar as it looks with the options below. */
@Composable
private fun NavBarStatus(settings: LauncherSettings, work: SettingsWork) {
    val connected by NavBarService.connected.collectAsStateWithLifecycle()
    if (!connected) NavBarActivation(work)
    // The real bar; its buttons only animate, the working ones are at the edge of the screen.
    Box(
        Modifier
            .pictureOnly()
            .fillMaxWidth()
            .height(56.dp)
            .clip(RoundedCornerShape(16.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
    ) { NavBar(settings, NavBarState(), onCommand = {}, fixed = STATUS_BAR_ORDER.takeIf { work.navInStatusBar }) }
    Description(stringResource(if (work.navInStatusBar) R.string.settings_nav_bar_gestures_status_bar else R.string.settings_nav_bar_gestures))
}

/** One tap with root; otherwise the system's Accessibility screen. */
@Composable
internal fun NavBarActivation(work: SettingsWork) {
    val context = LocalContext.current
    ButtonRow {
        SettingButton(stringResource(R.string.settings_nav_bar_root), work::enableNavBar, busy = work.enablingNavBar)
        OutlinedButton(
            onClick = {
                runCatching {
                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            },
            modifier = Modifier.heightIn(min = 48.dp),
        ) { Text(stringResource(R.string.settings_nav_bar_permission)) }
    }
    StatusText(
        when (work.navBarResult) {
            RootResult.ON -> null
            RootResult.NOT_STARTED -> stringResource(R.string.settings_nav_bar_not_started)
            RootResult.NO_ROOT -> stringResource(R.string.settings_nav_bar_root_failed)
        },
        MaterialTheme.colorScheme.error,
    )
}
