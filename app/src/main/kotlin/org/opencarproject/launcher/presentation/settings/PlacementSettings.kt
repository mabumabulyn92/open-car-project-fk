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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.opencarproject.launcher.R
import org.opencarproject.launcher.core.model.LeverPosition
import org.opencarproject.launcher.core.model.TurnSignalsPosition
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
    switch(
        R.string.settings_bar_turn_signals, R.string.settings_bar_turn_signals_desc, settings.barTurnSignals,
        below = if (settings.barTurnSignals) { { ObdPermission() } } else null,
    ) { v -> onChange { it.copy(barTurnSignals = v) } }
    val arrowPlaces = TURN_SIGNALS_PLACES.filter { (place) ->
        when (place) {
            TurnSignalsPosition.WITH_LEVER -> lever
            TurnSignalsPosition.BOTTOM -> settings.bottomBar
            else -> true
        }
    }
    item(
        R.string.settings_turn_signals_position,
        about = listOf(R.string.settings_lever_position_desc),
        options = arrowPlaces.map { it.second },
        parent = R.string.settings_bar_turn_signals,
        visible = settings.barTurnSignals,
    ) {
        Catalog(
            stringResource(R.string.settings_turn_signals_position),
            arrowPlaces.named(),
            settings.turnSignalsPlace,
            onSelect = { v -> onChange { it.copy(turnSignalsPosition = v) } },
            description = stringResource(R.string.settings_lever_position_desc),
        ) { place, preview ->
            ScreenSketch(preview) {
                when (place) {
                    TurnSignalsPosition.WITH_LEVER -> SketchSignals(leverCorner(settings.leverPlace), arrows = true, lever = true)
                    TurnSignalsPosition.BOTTOM -> SketchSignals(Modifier.align(Alignment.BottomCenter), arrows = true, lever = false, gap = 26.dp)
                    TurnSignalsPosition.TOP_LEFT -> SketchSignals(leverCorner(LeverPosition.TOP_LEFT), arrows = true, lever = false)
                    TurnSignalsPosition.TOP_RIGHT -> SketchSignals(leverCorner(LeverPosition.TOP_RIGHT), arrows = true, lever = false)
                }
            }
        }
    }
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
    val places = LEVER_PLACES.filter { (place) -> place.top || settings.bottomBar }
    item(
        R.string.settings_lever_position,
        about = listOf(R.string.settings_lever_position_desc),
        options = places.map { it.second },
        parent = R.string.settings_bar_gear_lever,
        visible = lever,
    ) {
        Catalog(
            stringResource(R.string.settings_lever_position),
            places.named(),
            settings.leverPlace,
            onSelect = { v -> onChange { it.copy(leverPosition = v) } },
            description = stringResource(R.string.settings_lever_position_desc),
        ) { place, preview ->
            ScreenSketch(preview) {
                val together = settings.barTurnSignals && settings.turnSignalsPlace == TurnSignalsPosition.WITH_LEVER
                SketchSignals(leverCorner(place), arrows = together, lever = true)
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

private val TURN_SIGNALS_PLACES = listOf(
    TurnSignalsPosition.WITH_LEVER to R.string.turn_signals_with_lever,
    TurnSignalsPosition.TOP_LEFT to R.string.place_top_left,
    TurnSignalsPosition.TOP_RIGHT to R.string.place_top_right,
    TurnSignalsPosition.BOTTOM to R.string.turn_signals_bottom,
)

private val LEVER_PLACES = listOf(
    LeverPosition.TOP_LEFT to R.string.place_top_left,
    LeverPosition.TOP_RIGHT to R.string.place_top_right,
    LeverPosition.BOTTOM_LEFT to R.string.place_bottom_left,
    LeverPosition.BOTTOM_RIGHT to R.string.place_bottom_right,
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

private fun BoxScope.leverCorner(place: LeverPosition): Modifier = Modifier
    .align(
        when (place) {
            LeverPosition.TOP_LEFT -> Alignment.TopStart
            LeverPosition.TOP_RIGHT -> Alignment.TopEnd
            LeverPosition.BOTTOM_LEFT -> Alignment.BottomStart
            LeverPosition.BOTTOM_RIGHT -> Alignment.BottomEnd
        },
    )
    // Below the status bar.
    .padding(top = if (place.top) 9.dp else 0.dp)

@Composable
private fun SketchSignals(modifier: Modifier, arrows: Boolean, lever: Boolean, gap: Dp = 2.dp) {
    Row(modifier, Arrangement.spacedBy(gap), Alignment.CenterVertically) {
        if (arrows) SketchArrow(right = false)
        if (lever) SketchPlate()
        if (arrows) SketchArrow(right = true)
    }
}

@Composable
private fun SketchPlate() = SketchBlock(MaterialTheme.colorScheme.primary, Modifier.size(14.dp, 8.dp))

@Composable
private fun SketchArrow(right: Boolean) =
    Icon(painterResource(R.drawable.ic_turn_signal), null, Modifier.size(9.dp).scale(if (right) -1f else 1f, 1f), tint = TELLTALE_GREEN)
