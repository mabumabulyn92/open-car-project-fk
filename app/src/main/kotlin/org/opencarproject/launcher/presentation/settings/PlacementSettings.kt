package org.opencarproject.launcher.presentation.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.opencarproject.launcher.R
import org.opencarproject.launcher.core.model.CarSignalsPosition
import org.opencarproject.launcher.core.model.GearStyle
import org.opencarproject.launcher.core.model.IslandPosition
import org.opencarproject.launcher.core.model.LauncherSettings
import org.opencarproject.launcher.core.pure.GearLever
import org.opencarproject.launcher.presentation.common.GearIndicator
import org.opencarproject.launcher.presentation.common.TELLTALE_GREEN
import org.opencarproject.launcher.presentation.navbar.NavBarService

/** Turn signals and gear lever: whether they show, where and how. */
internal fun SettingItems.carSignals(settings: LauncherSettings, onChange: ((LauncherSettings) -> LauncherSettings) -> Unit) {
    val lever = settings.barGearLever
    val any = settings.barTurnSignals || lever
    switch(
        R.string.settings_bar_turn_signals, R.string.settings_bar_turn_signals_desc, settings.barTurnSignals,
        below = if (settings.barTurnSignals) { { ObdPermission() } } else null,
    ) { v -> onChange { it.copy(barTurnSignals = v) } }
    switch(
        R.string.settings_bar_gear_lever, R.string.settings_bar_gear_lever_desc, lever,
        below = if (lever && !settings.barTurnSignals) { { ObdPermission() } } else null,
    ) { v -> onChange { it.copy(barGearLever = v) } }
    catalog(
        R.string.settings_gear_style,
        listOf(
            GearStyle.PLATE to R.string.gear_style_plate,
            GearStyle.OUTLINE to R.string.gear_style_outline,
            GearStyle.LETTER to R.string.gear_style_letter,
            GearStyle.ALL_GEARS to R.string.gear_style_all,
        ),
        settings.gearStyle,
        onSelect = { v -> onChange { it.copy(gearStyle = v) } },
        parent = R.string.settings_bar_gear_lever,
        visible = lever,
    ) { style, preview ->
        Box(preview.background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
            GearIndicator(GearLever.DRIVE, style, Modifier.wrapContentWidth(unbounded = true).scale(if (style == GearStyle.ALL_GEARS) 0.65f else 1f))
        }
    }
    // Without the always-visible bar only the top is left.
    val places = CAR_SIGNALS_PLACES.filter { (place) -> place.top || settings.bottomBar }
    item(
        R.string.settings_car_signals_position,
        about = listOf(R.string.settings_car_signals_position_desc),
        options = places.map { it.second },
        parent = R.string.settings_bar_gear_lever,
        nested = false,
        visible = any,
    ) {
        Catalog(
            stringResource(R.string.settings_car_signals_position),
            places.named(),
            settings.carSignalsPlace,
            onSelect = { v -> onChange { it.copy(carSignalsPosition = v) } },
            description = stringResource(R.string.settings_car_signals_position_desc),
        ) { place, preview ->
            ScreenSketch(preview) {
                val vertical = if (place.top) Modifier.padding(top = 9.dp) else Modifier
                val corner = when {
                    place.top && place.left -> Alignment.TopStart
                    place.top -> Alignment.TopEnd
                    place.left -> Alignment.BottomStart
                    else -> Alignment.BottomEnd
                }
                // At the bottom the arrows stay at the sides of the centre.
                Row(Modifier.align(corner).then(vertical), Arrangement.spacedBy(2.dp), Alignment.CenterVertically) {
                    if (settings.barTurnSignals && place.top) SketchArrow(right = false)
                    if (lever) SketchPlate()
                    if (settings.barTurnSignals && place.top) SketchArrow(right = true)
                }
                if (settings.barTurnSignals && !place.top) {
                    Row(Modifier.align(Alignment.BottomCenter).width(48.dp), Arrangement.SpaceBetween) {
                        SketchArrow(right = false)
                        SketchArrow(right = true)
                    }
                }
            }
        }
    }
}

/** Where Home's notification island goes. */
internal fun SettingItems.islandPlace(settings: LauncherSettings, onChange: ((LauncherSettings) -> LauncherSettings) -> Unit, work: SettingsWork) {
    val places = listOf(
        IslandPosition.TOP to R.string.position_top,
        IslandPosition.STATUS_BAR to R.string.island_status_bar,
        IslandPosition.BOTTOM to R.string.position_bottom,
    )
    item(
        R.string.settings_island_position,
        about = listOf(R.string.settings_island_position_top, R.string.settings_island_position_status_bar, R.string.settings_island_position_bottom),
        options = places.map { it.second },
    ) {
        val connected by NavBarService.connected.collectAsStateWithLifecycle()
        val chosen = settings.islandPosition
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Catalog(
                stringResource(R.string.settings_island_position),
                places.named(),
                chosen,
                onSelect = { v -> onChange { it.copy(islandPosition = v) } },
                description = stringResource(
                    when (chosen) {
                        IslandPosition.TOP -> R.string.settings_island_position_top
                        IslandPosition.STATUS_BAR -> R.string.settings_island_position_status_bar
                        IslandPosition.BOTTOM -> R.string.settings_island_position_bottom
                    },
                ),
            ) { place, preview ->
                ScreenSketch(preview) {
                    val at = when (place) {
                        IslandPosition.TOP -> Modifier.align(Alignment.TopCenter).padding(top = 9.dp)
                        IslandPosition.STATUS_BAR -> Modifier.align(Alignment.TopCenter)
                        IslandPosition.BOTTOM -> Modifier.align(Alignment.BottomCenter)
                    }
                    Box(at.size(36.dp, 8.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(50)))
                }
            }
            if (chosen == IslandPosition.STATUS_BAR && !connected) {
                Column(Modifier.padding(horizontal = RowPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Description(stringResource(R.string.settings_island_touch))
                    NavBarActivation(work)
                }
            }
        }
    }
}

private val CAR_SIGNALS_PLACES = listOf(
    CarSignalsPosition.TOP_LEFT to R.string.car_signals_top_left,
    CarSignalsPosition.TOP_RIGHT to R.string.car_signals_top_right,
    CarSignalsPosition.BOTTOM_LEFT to R.string.car_signals_bottom_left,
    CarSignalsPosition.BOTTOM_RIGHT to R.string.car_signals_bottom_right,
)

/** The screen in miniature: status bar with its buttons, two cards and the bar at the bottom. [mark] is what the option moves. */
@Composable
private fun ScreenSketch(modifier: Modifier, mark: @Composable BoxScope.() -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f)
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(5.dp)) {
        Row(Modifier.fillMaxWidth().height(8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            repeat(2) { SketchBlock(ink, Modifier.size(14.dp, 5.dp)) }
        }
        Row(Modifier.fillMaxSize().padding(top = 20.dp, bottom = 11.dp), Arrangement.spacedBy(3.dp)) {
            repeat(2) { SketchBlock(ink, Modifier.weight(1f).fillMaxSize()) }
        }
        SketchBlock(ink, Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(8.dp))
        mark()
    }
}

@Composable
private fun SketchBlock(color: Color, modifier: Modifier) = Box(modifier.background(color, RoundedCornerShape(2.dp)))

@Composable
private fun SketchPlate() = SketchBlock(MaterialTheme.colorScheme.primary, Modifier.size(14.dp, 8.dp))

@Composable
private fun SketchArrow(right: Boolean) =
    Icon(painterResource(R.drawable.ic_turn_signal), null, Modifier.size(9.dp).scale(if (right) -1f else 1f, 1f), tint = TELLTALE_GREEN)
