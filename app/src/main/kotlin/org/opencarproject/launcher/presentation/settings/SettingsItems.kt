package org.opencarproject.launcher.presentation.settings

import android.content.res.Resources
import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CallToAction
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.opencarproject.launcher.R
import org.opencarproject.launcher.core.pure.Backup
import org.opencarproject.launcher.core.model.AccentColor
import org.opencarproject.launcher.core.model.AppLanguage
import org.opencarproject.launcher.core.model.AppMenuStyle
import org.opencarproject.launcher.core.model.AssistantStyle
import org.opencarproject.launcher.core.model.BackgroundStyle
import org.opencarproject.launcher.core.model.BarView
import org.opencarproject.launcher.core.model.DockElement
import org.opencarproject.launcher.core.model.DockIconSize
import org.opencarproject.launcher.core.model.GlowColor
import org.opencarproject.launcher.core.model.GridSpec
import org.opencarproject.launcher.core.model.LauncherSettings
import org.opencarproject.launcher.core.model.ModuleShape
import org.opencarproject.launcher.core.model.MotionSource
import org.opencarproject.launcher.core.model.SceneTheme
import org.opencarproject.launcher.core.model.SpeedDialStyle
import org.opencarproject.launcher.core.model.SpeedSource
import org.opencarproject.launcher.core.model.SpeedUnit
import org.opencarproject.launcher.core.model.StartupAnimation
import org.opencarproject.launcher.core.model.TemperatureUnit
import org.opencarproject.launcher.core.model.ThemeMode
import org.opencarproject.launcher.core.model.TimeFormat
import org.opencarproject.launcher.core.model.VehicleColor
import org.opencarproject.launcher.core.model.VehicleShape
import org.opencarproject.launcher.core.model.VolumePosition
import org.opencarproject.launcher.core.model.VolumeSize
import org.opencarproject.launcher.core.model.WeatherPosition
import org.opencarproject.launcher.core.pure.MenuIconScaleRange
import org.opencarproject.launcher.core.pure.ModuleCornerRange
import org.opencarproject.launcher.core.pure.MotionGlowSensitivityRange
import org.opencarproject.launcher.core.pure.MotionGlowSmoothnessRange
import org.opencarproject.launcher.core.pure.SpeedUnits
import org.opencarproject.launcher.core.pure.TopBarSides
import org.opencarproject.launcher.core.pure.UiScaleRange
import org.opencarproject.launcher.presentation.common.AssistantButton
import org.opencarproject.launcher.presentation.common.SceneThumbnail
import org.opencarproject.launcher.presentation.common.SpeedDialThumbnail
import org.opencarproject.launcher.presentation.common.VehicleThumbnail
import org.opencarproject.launcher.presentation.grid.moduleShapeOf
import java.text.DecimalFormat
import java.util.Locale

/** Pages of the settings, in the order they're listed. */
enum class SettingsCategory(@StringRes val title: Int, val icon: ImageVector) {
    APPEARANCE(R.string.settings_category_appearance, Icons.Rounded.Palette),
    HOME(R.string.settings_category_home, Icons.Rounded.Home),
    BARS(R.string.settings_category_bars, Icons.Rounded.CallToAction),
    SPEED(R.string.settings_category_speed, Icons.Rounded.Speed),
    CAR(R.string.settings_category_car, Icons.Rounded.DirectionsCar),
    MEDIA(R.string.settings_category_media, Icons.Rounded.MusicNote),
    GENERAL(R.string.settings_category_general, Icons.Rounded.Tune),
}

/** Changes that aren't a plain one-field [onChange] (coupled fields, clamping, rounding) and what "Test" does. */
class SettingsActions(
    /** Receives the copy to apply (e.g. `{ it.copy(fullscreen = true) }`). */
    val onChange: ((LauncherSettings) -> LauncherSettings) -> Unit,
    val onWeatherPositionChange: (WeatherPosition) -> Unit,
    val onSpeedDialPositionChange: (WeatherPosition) -> Unit,
    val onSpeedSceneChange: (Boolean) -> Unit,
    val onRocketKmhChange: (Int) -> Unit,
    val onUltraTakeoffKmhChange: (Int) -> Unit,
    val onUltraTakeoffTest: () -> Unit,
    val onUiScaleChange: (Float) -> Unit,
    val onMenuIconScaleChange: (Float) -> Unit,
    val onMotionGlowSensitivityChange: (Float) -> Unit,
    val onMotionGlowSmoothnessChange: (Float) -> Unit,
    val onMotionGlowTest: () -> Unit,
    val onElementVisibilityChange: (DockElement, Boolean) -> Unit,
    val onLockLayoutChange: (Boolean) -> Unit,
    /** Closes the settings and opens the home screen's edit mode. */
    val onEditHome: () -> Unit,
    val onGridChange: (GridSpec) -> Unit,
    val onNativeAcPopupChange: (Boolean) -> Unit,
    /** What a backup made now would hold. */
    val currentBackup: () -> Backup,
    /** Replaces everything with a backup; false if it couldn't be saved. */
    val onRestoreBackup: suspend (Backup) -> Boolean,
)

/**
 * One setting: a row of its category's page and a search result. Both come from the same list, so
 * nothing can be in one and missing from the other.
 */
internal class SettingItem(
    /** Name; also its identity: no two items share it. */
    @StringRes val title: Int,
    /** Value the [title] takes ("Rocket from (km/h)"). */
    private val titleArg: String?,
    val category: SettingsCategory,
    /** Items of the same group go together, apart from the others. */
    val group: Int,
    /** Title of the group, when its first row doesn't already say what it is about. */
    @StringRes val heading: Int?,
    /** Item this one depends on; a search opens it while this one is hidden. */
    @StringRes val parent: Int?,
    /** Indented under its parent. */
    val nested: Boolean,
    /** `false` while its parent makes it pointless. What this device can't do isn't in the list at all. */
    val visible: Boolean,
    val searchable: Boolean,
    /** More text to find it by. */
    val about: List<Int>,
    /** Names of its options, to find it by them. */
    val options: List<Int>,
    /** Option names that aren't string resources. */
    val optionNames: List<String>,
    val content: @Composable () -> Unit,
) {
    fun name(resources: Resources): String = if (titleArg == null) resources.getString(title) else resources.getString(title, titleArg)
}

/** Builds the list of [SettingItem]s; [choice], [switch]… take the texts to search from the control itself. */
internal class SettingItems {
    val items = mutableListOf<SettingItem>()
    private var category = SettingsCategory.APPEARANCE
    private var group = 0
    private var heading: Int? = null

    fun category(category: SettingsCategory, block: () -> Unit) {
        this.category = category
        block()
    }

    fun group(@StringRes heading: Int? = null, block: () -> Unit) {
        group++
        this.heading = heading
        block()
    }

    fun item(
        @StringRes title: Int,
        titleArg: String? = null,
        about: List<Int> = emptyList(),
        options: List<Int> = emptyList(),
        optionNames: List<String> = emptyList(),
        @StringRes parent: Int? = null,
        nested: Boolean = parent != null,
        visible: Boolean = true,
        searchable: Boolean = true,
        content: @Composable () -> Unit,
    ) {
        items += SettingItem(title, titleArg, category, group, heading, parent, nested, visible, searchable, about, options, optionNames, content)
    }

    fun switch(
        @StringRes title: Int,
        @StringRes description: Int?,
        checked: Boolean,
        @StringRes parent: Int? = null,
        nested: Boolean = parent != null,
        visible: Boolean = true,
        enabled: Boolean = true,
        /** Buttons and warnings that belong to the switch. */
        below: (@Composable ColumnScope.() -> Unit)? = null,
        onChange: (Boolean) -> Unit,
    ) = item(title, about = listOfNotNull(description), parent = parent, nested = nested, visible = visible) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SwitchRow(stringResource(title), description?.let { stringResource(it) }, checked, enabled = enabled, onCheckedChange = onChange)
            if (below != null) {
                Column(Modifier.padding(horizontal = RowPadding), verticalArrangement = Arrangement.spacedBy(8.dp), content = below)
            }
        }
    }

    fun <T> choice(
        @StringRes title: Int,
        options: List<Pair<T, Int>>,
        selected: T,
        @StringRes description: Int? = null,
        about: List<Int> = emptyList(),
        @StringRes parent: Int? = null,
        nested: Boolean = parent != null,
        visible: Boolean = true,
        enabled: (T) -> Boolean = { true },
        onSelect: (T) -> Unit,
    ) = item(title, about = about + listOfNotNull(description), options = options.map { it.second }, parent = parent, nested = nested, visible = visible) {
        Choice(stringResource(title), options.named(), selected, onSelect, description?.let { stringResource(it) }, enabled)
    }

    fun <T> catalog(
        @StringRes title: Int,
        options: List<Pair<T, Int>>,
        selected: T,
        onSelect: (T) -> Unit,
        @StringRes parent: Int? = null,
        nested: Boolean = parent != null,
        visible: Boolean = true,
        preview: @Composable (T, Modifier) -> Unit,
    ) = item(title, options = options.map { it.second }, parent = parent, nested = nested, visible = visible) {
        Catalog(stringResource(title), options.named(), selected, onSelect, preview = preview)
    }

    fun slider(
        @StringRes title: Int,
        value: Float,
        range: ClosedFloatingPointRange<Float>,
        steps: Int,
        @StringRes parent: Int? = null,
        visible: Boolean = true,
        settle: Boolean = false,
        onChange: (Float) -> Unit,
    ) = item(title, parent = parent, visible = visible) { SliderRow(stringResource(title), value, range, steps, settle, onChange) }
}

@Composable
internal fun <T> List<Pair<T, Int>>.named(): List<Pair<T, String>> = map { (value, name) -> value to stringResource(name) }

/**
 * Every setting of the launcher, by category. A setting this device can't use (no vendor CAN app
 * for [nativeAcPopup], no navigation app…) is left out; one that needs another setting on is there
 * with `visible = false`.
 */
internal fun settingItems(
    settings: LauncherSettings,
    grid: GridSpec,
    gridError: GridSpec?,
    device: SettingsDevice,
    /** The head unit's own AC popup; null without its vendor CAN app. */
    nativeAcPopup: Boolean?,
    actions: SettingsActions,
    work: SettingsWork,
): List<SettingItem> = SettingItems().apply {
    category(SettingsCategory.APPEARANCE) { appearance(settings, device, actions) }
    category(SettingsCategory.HOME) { home(settings, grid, gridError, actions) }
    category(SettingsCategory.BARS) { bars(settings, nativeAcPopup, actions, work) }
    category(SettingsCategory.SPEED) { speed(settings, actions) }
    category(SettingsCategory.CAR) { car(settings, device, nativeAcPopup, actions, work) }
    category(SettingsCategory.MEDIA) { media(settings, device, nativeAcPopup, actions) }
    category(SettingsCategory.GENERAL) { general(settings, device, actions, work) }
}.items

private fun SettingItems.appearance(settings: LauncherSettings, device: SettingsDevice, actions: SettingsActions) {
    val onChange = actions.onChange
    group {
        choice(
            R.string.settings_theme,
            listOf(ThemeMode.SYSTEM to R.string.option_system, ThemeMode.LIGHT to R.string.theme_light, ThemeMode.DARK to R.string.theme_dark, ThemeMode.AUTO to R.string.theme_auto),
            settings.themeMode,
            description = if (settings.themeMode == ThemeMode.AUTO) R.string.settings_theme_auto_note else null,
        ) { v -> onChange { it.copy(themeMode = v) } }
        if (device.reportsHeadlights) {
            switch(
                R.string.settings_theme_headlights, R.string.settings_theme_headlights_desc, settings.themeFollowsHeadlights,
                parent = R.string.settings_theme,
                visible = settings.themeMode == ThemeMode.AUTO,
            ) { v -> onChange { it.copy(themeFollowsHeadlights = v) } }
        }
        // Applying the zoom or the language restarts the screen at the top of the page they are in:
        // keep both among the first rows, so they are still in view afterwards.
        slider(R.string.settings_ui_scale, settings.uiScale, UiScaleRange, steps = 9, settle = true, onChange = actions.onUiScaleChange)
        switch(R.string.settings_fullscreen, R.string.settings_fullscreen_desc, settings.fullscreen) { v -> onChange { it.copy(fullscreen = v) } }
    }
    group {
        item(R.string.settings_accent, options = ACCENT_LABELS.map { it.second }) {
            AccentPicker(settings.accentColor) { v -> onChange { it.copy(accentColor = v) } }
        }
        choice(
            R.string.settings_background,
            listOf(
                BackgroundStyle.SOLID to R.string.background_solid,
                BackgroundStyle.WALLPAPER to R.string.background_wallpaper,
                BackgroundStyle.GRADIENT to R.string.background_gradient,
            ),
            settings.background,
        ) { v -> onChange { it.copy(background = v) } }
        item(
            R.string.settings_background_color,
            options = BACKGROUND_PRESETS.map { it.second } + R.string.background_color_custom,
            parent = R.string.settings_background,
            visible = settings.background == BackgroundStyle.SOLID,
        ) { BackgroundColorPicker(settings.backgroundColor) { v -> onChange { it.copy(backgroundColor = v) } } }
        switch(
            R.string.settings_particles, R.string.settings_particles_desc, settings.gradientParticles,
            parent = R.string.settings_background,
            visible = settings.background == BackgroundStyle.GRADIENT,
        ) { v -> onChange { it.copy(gradientParticles = v) } }
    }
    group {
        switch(R.string.settings_smooth_animations, R.string.settings_smooth_animations_desc, settings.smoothAnimations) { v -> onChange { it.copy(smoothAnimations = v) } }
    }
}

private fun SettingItems.home(settings: LauncherSettings, grid: GridSpec, gridError: GridSpec?, actions: SettingsActions) {
    val onChange = actions.onChange
    group {
        // The visible way into edit mode, besides the long press.
        item(R.string.settings_edit_home) {
            SettingButton(
                stringResource(R.string.settings_edit_home),
                actions.onEditHome,
                Modifier.padding(horizontal = RowPadding),
                icon = Icons.Rounded.Edit,
                enabled = !settings.lockLayout,
            )
        }
        switch(R.string.settings_lock_layout, R.string.settings_lock_layout_desc, settings.lockLayout, onChange = actions.onLockLayoutChange)
    }
    group {
        item(R.string.settings_grid, about = listOf(R.string.settings_columns, R.string.settings_rows)) {
            GridSetting(grid, gridError, actions.onGridChange)
        }
        switch(R.string.settings_app_labels, R.string.settings_app_labels_desc, settings.showAppLabels) { v -> onChange { it.copy(showAppLabels = v) } }
    }
    group {
        catalog(
            R.string.settings_module_shape,
            listOf(ModuleShape.ROUNDED to R.string.module_shape_rounded, ModuleShape.SCALLOPED to R.string.module_shape_scalloped),
            settings.moduleShape,
            onSelect = { v -> onChange { it.copy(moduleShape = v) } },
        ) { shape, preview ->
            Box(preview.background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
                Box(Modifier.size(96.dp, 48.dp).background(MaterialTheme.colorScheme.primaryContainer, moduleShapeOf(shape, settings.moduleCornerDp)))
            }
        }
        item(R.string.settings_module_roundness) {
            Stepper(stringResource(R.string.settings_module_roundness), settings.moduleCornerDp, ModuleCornerRange, step = 4) { v ->
                onChange { it.copy(moduleCornerDp = v.coerceIn(ModuleCornerRange)) }
            }
        }
    }
    group {
        choice(
            R.string.settings_app_menu,
            listOf(AppMenuStyle.BOTTOM_SHEET to R.string.app_menu_bottom_sheet, AppMenuStyle.SWIPE_PAGE to R.string.app_menu_swipe_page),
            settings.appMenuStyle,
        ) { v -> onChange { it.copy(appMenuStyle = v) } }
        slider(R.string.settings_menu_icon_size, settings.menuIconScale, MenuIconScaleRange, steps = 14, onChange = actions.onMenuIconScaleChange)
    }
}

private fun SettingItems.bars(settings: LauncherSettings, nativeAcPopup: Boolean?, actions: SettingsActions, work: SettingsWork) {
    val onChange = actions.onChange
    group {
        item(R.string.settings_show, about = listOf(R.string.settings_show_desc), options = DOCK_ELEMENT_LABELS.map { it.second }) {
            SwitchGrid(stringResource(R.string.settings_show), stringResource(R.string.settings_show_desc), DOCK_ELEMENT_LABELS, { it !in settings.hiddenElements }, actions.onElementVisibilityChange)
        }
        choice(
            R.string.settings_dock_icon_size,
            listOf(DockIconSize.SMALL to R.string.size_small, DockIconSize.MEDIUM to R.string.size_medium, DockIconSize.LARGE to R.string.size_large),
            settings.dockIconSize,
        ) { v -> onChange { it.copy(dockIconSize = v) } }
        choice(
            R.string.settings_weather_position,
            SIDES,
            settings.weatherPosition,
            description = if (settings.speedScene) R.string.settings_weather_center_unavailable else null,
            about = listOf(R.string.element_weather),
            // The center is freed when the speed scene is disabled.
            enabled = { it != WeatherPosition.CENTER || !settings.speedScene },
            onSelect = actions.onWeatherPositionChange,
        )
        switch(R.string.settings_weather_warnings, R.string.settings_weather_warnings_desc, settings.weatherWarnings) { v -> onChange { it.copy(weatherWarnings = v) } }
    }
    group {
        catalog(
            R.string.settings_assistant_style,
            listOf(
                AssistantStyle.GOOGLE_ANIMATED to R.string.assistant_style_google,
                AssistantStyle.APP_LOGO to R.string.assistant_style_logo,
                AssistantStyle.SPARKLES to R.string.assistant_style_sparkles,
            ),
            settings.assistantStyle,
            onSelect = { v -> onChange { it.copy(assistantStyle = v) } },
            parent = R.string.settings_show,
            nested = false,
            visible = DockElement.ASSISTANT !in settings.hiddenElements,
        ) { style, preview ->
            // The real button, scaled down; tapping it selects the style instead of opening the assistant.
            Box(preview.background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
                AssistantButton(
                    style = style,
                    showGlow = settings.assistantGlow,
                    onClick = { onChange { it.copy(assistantStyle = style) } },
                    modifier = if (style == AssistantStyle.SPARKLES) Modifier.scale(0.9f) else Modifier.requiredWidth(280.dp).scale(0.4f),
                )
            }
        }
        switch(
            R.string.settings_assistant_glow, R.string.settings_assistant_glow_desc, settings.assistantGlow,
            parent = R.string.settings_assistant_style,
            visible = DockElement.ASSISTANT !in settings.hiddenElements && settings.assistantStyle != AssistantStyle.SPARKLES,
        ) { v -> onChange { it.copy(assistantGlow = v) } }
    }
    group {
        switch(
            R.string.settings_climate_bar_docked, R.string.settings_climate_bar_docked_desc, settings.bottomBar,
            below = { OverlayPermission(settings.bottomBar) },
        ) { v ->
            // It is the climate bar, over every app: on, it brings those options with it.
            onChange { if (v) it.copy(climateBar = true, climateBarEverywhere = true, climateBarDocked = true) else it.copy(climateBarDocked = false) }
        }
        val views = BAR_VIEW_LABELS.filter { (view) -> view != BarView.CLIMATE || nativeAcPopup != null }
        // With a single one there is nothing to choose.
        if (views.size > 1) {
            item(
                R.string.settings_bar_views,
                about = listOf(R.string.settings_bar_views_desc),
                options = views.map { it.second },
                parent = R.string.settings_climate_bar_docked,
                visible = settings.bottomBar,
            ) {
                Column {
                    SwitchGrid(stringResource(R.string.settings_bar_views), stringResource(R.string.settings_bar_views_desc), views, { it in settings.barViews }) { view, on ->
                        onChange { it.copy(barViews = if (on) it.barViews + view else it.barViews - view) }
                    }
                    if (settings.barUsesLocation) LocationPermission()
                }
            }
        }
        if (nativeAcPopup != null) {
            switch(
                R.string.settings_bar_climate_buttons, R.string.settings_bar_climate_buttons_desc, settings.barClimateButtons,
                parent = R.string.settings_bar_views,
                visible = settings.bottomBar && BarView.CLIMATE in settings.barViews,
            ) { v -> onChange { it.copy(barClimateButtons = v) } }
        }
        switch(
            R.string.settings_bar_turn_signals, R.string.settings_bar_turn_signals_desc, settings.barTurnSignals,
            parent = R.string.settings_climate_bar_docked,
            visible = settings.bottomBar,
            below = if (settings.barTurnSignals) { { ObdPermission() } } else null,
        ) { v -> onChange { it.copy(barTurnSignals = v) } }
        switch(
            R.string.settings_bar_gear_lever, R.string.settings_bar_gear_lever_desc, settings.barGearLever,
            parent = R.string.settings_climate_bar_docked,
            visible = settings.bottomBar,
            below = if (settings.barGearLever && !settings.barTurnSignals) { { ObdPermission() } } else null,
        ) { v -> onChange { it.copy(barGearLever = v) } }
    }
    group { navigationBar(settings, onChange, work) }
}

private fun SettingItems.speed(settings: LauncherSettings, actions: SettingsActions) {
    val onChange = actions.onChange
    val dial = settings.showSpeedDial
    val speedUnit = SpeedUnits.label(SpeedUnits.usesMph(settings.speedUnit, Locale.getDefault().country))
    group {
        switch(
            R.string.settings_speed_dial,
            if (settings.speedScene) R.string.settings_speed_dial_desc_scene else R.string.settings_speed_dial_desc,
            dial,
        ) { v -> onChange { it.copy(showSpeedDial = v) } }
        catalog(
            R.string.settings_speed_dial_style,
            SpeedDialStyle.entries.map { it to speedDialLabel(it) },
            settings.speedDialStyle,
            onSelect = { v -> onChange { it.copy(speedDialStyle = v) } },
            parent = R.string.settings_speed_dial,
            visible = dial,
        ) { style, preview ->
            SpeedDialThumbnail(
                style,
                mph = SpeedUnits.usesMph(settings.speedUnit, androidx.compose.ui.text.intl.Locale.current.region),
                rocketKmh = settings.rocketKmh,
                ink = MaterialTheme.colorScheme.onSurface,
                modifier = preview.background(MaterialTheme.colorScheme.surfaceContainerHighest),
            )
        }
        choice(
            R.string.settings_speed_dial_position,
            SIDES,
            TopBarSides.speedometer(settings.speedDialPosition.takeUnless { settings.speedScene }, settings.weatherPosition),
            // Inside the scene it goes where the scene is.
            description = if (settings.speedScene) R.string.settings_speed_dial_position_scene else null,
            parent = R.string.settings_speed_dial,
            visible = dial,
            enabled = { !settings.speedScene },
            onSelect = actions.onSpeedDialPositionChange,
        )
    }
    group {
        val scene = settings.speedScene
        switch(R.string.settings_speed_scene, R.string.settings_speed_scene_desc, scene, onChange = actions.onSpeedSceneChange)
        catalog(
            R.string.settings_vehicle_shape,
            VEHICLE_LABELS,
            settings.vehicleShape,
            onSelect = { v -> onChange { it.copy(vehicleShape = v) } },
            parent = R.string.settings_speed_scene,
            visible = scene,
        ) { shape, preview ->
            VehicleThumbnail(shape, Color(settings.vehicleColor.argb), MaterialTheme.colorScheme.outlineVariant, preview.background(MaterialTheme.colorScheme.surfaceContainerHighest))
        }
        item(R.string.settings_color, options = VEHICLE_COLORS.map { it.name }, parent = R.string.settings_speed_scene, visible = scene) {
            if (settings.vehicleShape == VehicleShape.PIXEL_CAT) {
                SettingBlock(stringResource(R.string.settings_color), stringResource(R.string.settings_color_pixel_cat))
            } else {
                ColorChoice(stringResource(R.string.settings_color), VEHICLE_COLORS, settings.vehicleColor, onSelect = { v -> onChange { it.copy(vehicleColor = v) } })
            }
        }
        catalog(
            R.string.settings_scene_theme,
            listOf(
                SceneTheme.CITY to R.string.scene_city,
                SceneTheme.PIXEL to R.string.scene_pixel,
                SceneTheme.COUNTRYSIDE to R.string.scene_countryside,
                SceneTheme.BEACH to R.string.scene_beach,
                SceneTheme.DESERT to R.string.scene_desert,
                SceneTheme.SNOW to R.string.scene_snow,
                SceneTheme.JUNGLE to R.string.scene_jungle,
            ),
            settings.sceneTheme,
            onSelect = { v -> onChange { it.copy(sceneTheme = v) } },
            parent = R.string.settings_speed_scene,
            visible = scene,
        ) { theme, preview -> SceneThumbnail(theme, preview) }
        item(R.string.settings_rocket_from, titleArg = speedUnit, parent = R.string.settings_speed_scene, visible = scene) {
            SpeedThreshold(R.string.settings_rocket_from, settings.rocketKmh, settings.speedUnit, actions.onRocketKmhChange)
        }
        val sources = listOf(
            SpeedSource.GPS to R.string.speed_source_gps,
            SpeedSource.SENSORS to R.string.speed_source_sensors,
            SpeedSource.OBD to R.string.speed_source_obd,
        )
        item(
            R.string.settings_speed_source,
            about = listOf(R.string.speed_source_obd_desc),
            options = sources.map { it.second },
            parent = R.string.settings_speed_dial,
            nested = false,
            visible = scene || dial || settings.barHasSpeed,
        ) {
            val obd = settings.speedSource == SpeedSource.OBD
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice(
                    stringResource(R.string.settings_speed_source),
                    sources.map { (source, name) -> source to stringResource(name) },
                    settings.speedSource,
                    { v -> onChange { it.copy(speedSource = v) } },
                    if (obd) stringResource(R.string.speed_source_obd_desc) else null,
                )
                if (obd) ObdPermission()
            }
        }
    }
    group {
        val glow = settings.motionGlow
        switch(
            R.string.settings_motion_glow, R.string.settings_motion_glow_desc, glow,
            below = if (glow) { { TestButton(R.string.settings_motion_glow_test, actions.onMotionGlowTest) } } else null,
        ) { v -> onChange { it.copy(motionGlow = v) } }
        slider(R.string.settings_motion_glow_sensitivity, settings.motionGlowSensitivity, MotionGlowSensitivityRange, steps = 14, parent = R.string.settings_motion_glow, visible = glow, onChange = actions.onMotionGlowSensitivityChange)
        slider(R.string.settings_motion_glow_smoothness, settings.motionGlowSmoothness, MotionGlowSmoothnessRange, steps = 9, parent = R.string.settings_motion_glow, visible = glow, onChange = actions.onMotionGlowSmoothnessChange)
        choice(
            R.string.settings_motion_source,
            listOf(MotionSource.SENSORS_AND_GPS to R.string.motion_source_sensors_gps, MotionSource.GPS_ONLY to R.string.motion_source_gps),
            settings.motionSource,
            parent = R.string.settings_motion_glow,
            visible = glow,
        ) { v -> onChange { it.copy(motionSource = v) } }
        item(R.string.settings_motion_glow_color, options = GlowColor.entries.map(::glowColorName), parent = R.string.settings_motion_glow, visible = glow) {
            val accent = MaterialTheme.colorScheme.primary
            ColorChoice(
                stringResource(R.string.settings_motion_glow_color),
                GlowColor.entries.map { ColorOption(it, glowColorName(it), it.argb?.let(::Color) ?: accent) },
                settings.motionGlowColor,
                onSelect = { v -> onChange { it.copy(motionGlowColor = v) } },
            )
        }
    }
    group {
        switch(
            R.string.settings_ultra_takeoff, R.string.settings_ultra_takeoff_desc, settings.ultraTakeoff,
            // Always there: it can be tried before turning it on.
            below = { TestButton(R.string.settings_motion_glow_test, actions.onUltraTakeoffTest) },
        ) { v -> onChange { it.copy(ultraTakeoff = v) } }
        item(R.string.settings_ultra_takeoff_from, titleArg = speedUnit, parent = R.string.settings_ultra_takeoff, visible = settings.ultraTakeoff) {
            SpeedThreshold(R.string.settings_ultra_takeoff_from, settings.ultraTakeoffKmh, settings.speedUnit, actions.onUltraTakeoffKmhChange)
        }
    }
}

private fun SettingItems.car(settings: LauncherSettings, device: SettingsDevice, nativeAcPopup: Boolean?, actions: SettingsActions, work: SettingsWork) {
    val onChange = actions.onChange
    group { driverAssists(settings, device, onChange) }
    group { reverseCamera(settings, device, onChange) }
    if (nativeAcPopup != null) {
        group(R.string.settings_climate) {
            switch(R.string.settings_climate_bar, R.string.settings_climate_bar_desc, settings.climateBar) { v -> onChange { it.copy(climateBar = v) } }
            switch(
                R.string.settings_climate_bar_everywhere, R.string.settings_climate_bar_everywhere_desc, settings.climateBarEverywhere,
                parent = R.string.settings_climate_bar,
                visible = settings.climateBar,
                below = { OverlayPermission(settings.climateBar && settings.climateBarEverywhere) },
            ) { v -> onChange { it.copy(climateBarEverywhere = v) } }
            // The value lives in the head unit (its CAN app); this switch only asks it to change.
            switch(R.string.settings_climate_native_popup, R.string.settings_climate_native_popup_desc, nativeAcPopup, onChange = actions.onNativeAcPopupChange)
        }
        group {
            switch(
                R.string.settings_door_alert, R.string.settings_door_alert_desc, settings.launcherDoorAlert,
                below = { OverlayPermission(settings.launcherDoorAlert) },
            ) { v -> onChange { it.copy(launcherDoorAlert = v) } }
        }
    }
    group {
        item(R.string.settings_startup, about = listOf(R.string.settings_startup_desc), options = STARTUP_LABELS.map { it.second }) {
            StartupAnimationSetting(settings.startupAnimation, work) { v -> onChange { it.copy(startupAnimation = v) } }
        }
    }
    group(R.string.settings_wake) { wakeRoutine(settings, onChange) }
}

private fun SettingItems.media(settings: LauncherSettings, device: SettingsDevice, nativeAcPopup: Boolean?, actions: SettingsActions) {
    val onChange = actions.onChange
    group { musicIsland(settings, onChange) }
    if (nativeAcPopup != null) {
        group {
            val shown = settings.launcherVolumeIndicator
            switch(
                R.string.settings_volume_indicator, R.string.settings_volume_indicator_desc, shown,
                below = { OverlayPermission(shown) },
            ) { v -> onChange { it.copy(launcherVolumeIndicator = v) } }
            choice(
                R.string.settings_volume_position,
                listOf(VolumePosition.TOP to R.string.position_top, VolumePosition.CENTER to R.string.position_center, VolumePosition.BOTTOM to R.string.position_bottom),
                settings.volumePosition,
                parent = R.string.settings_volume_indicator,
                visible = shown,
            ) { v -> onChange { it.copy(volumePosition = v) } }
            choice(
                R.string.settings_volume_size,
                listOf(VolumeSize.SMALL to R.string.size_small, VolumeSize.MEDIUM to R.string.size_medium, VolumeSize.LARGE to R.string.size_large),
                settings.volumeSize,
                parent = R.string.settings_volume_indicator,
                visible = shown,
            ) { v -> onChange { it.copy(volumeSize = v) } }
            item(R.string.settings_volume_duration, parent = R.string.settings_volume_indicator, visible = shown) {
                val seconds = DecimalFormat("0.#")
                Choice(
                    stringResource(R.string.settings_volume_duration),
                    VOLUME_SHOW_MS.map { it to stringResource(R.string.seconds_short, seconds.format(it / 1000.0)) },
                    // A value from an older build that isn't an option selects nothing.
                    settings.volumeShowMs,
                    onSelect = { v -> onChange { it.copy(volumeShowMs = v) } },
                )
            }
        }
    }
    group {
        val navApps = device.navApps
        if (navApps.isNotEmpty()) {
            item(R.string.settings_embedded_map_app, options = listOf(R.string.embedded_map_app_auto), optionNames = navApps.map { it.second }) {
                Choice(
                    stringResource(R.string.settings_embedded_map_app),
                    listOf("" to stringResource(R.string.embedded_map_app_auto)) + navApps,
                    settings.embeddedMapApp.takeIf { pkg -> navApps.any { it.first == pkg } } ?: "",
                    onSelect = { v -> onChange { it.copy(embeddedMapApp = v) } },
                )
            }
            item(R.string.settings_embedded_map_scale, about = listOf(R.string.settings_embedded_map_scale_note)) {
                Choice(
                    stringResource(R.string.settings_embedded_map_scale),
                    listOf(100, 75, 50).map { it to stringResource(R.string.percent_value, it) },
                    settings.embeddedMapScale,
                    onSelect = { v -> onChange { it.copy(embeddedMapScale = v) } },
                    description = stringResource(R.string.settings_embedded_map_scale_note),
                )
            }
        }
        if (device.hasZLink) {
            switch(R.string.settings_phone_covers_top, R.string.settings_phone_covers_top_desc, settings.phoneCoversTopBar) { v -> onChange { it.copy(phoneCoversTopBar = v) } }
        }
    }
}

private fun SettingItems.general(settings: LauncherSettings, device: SettingsDevice, actions: SettingsActions, work: SettingsWork) {
    val onChange = actions.onChange
    group {
        // First on its page: see the zoom.
        choice(
            R.string.settings_language,
            listOf(
                AppLanguage.SYSTEM to R.string.option_system,
                AppLanguage.ES to R.string.language_es,
                AppLanguage.EN to R.string.language_en,
                AppLanguage.ZH to R.string.language_zh,
                AppLanguage.PT to R.string.language_pt,
                AppLanguage.FR to R.string.language_fr,
            ),
            settings.appLanguage,
        ) { v -> onChange { it.copy(appLanguage = v) } }
    }
    group(R.string.settings_group_units) {
        val kmh = SpeedUnits.label(mph = false)
        val mph = SpeedUnits.label(mph = true)
        item(R.string.settings_speed_unit, options = listOf(R.string.option_auto), optionNames = listOf(kmh, mph)) {
            Choice(
                stringResource(R.string.settings_speed_unit),
                listOf(SpeedUnit.AUTO to stringResource(R.string.option_auto), SpeedUnit.KMH to kmh, SpeedUnit.MPH to mph),
                settings.speedUnit,
                onSelect = { v -> onChange { it.copy(speedUnit = v) } },
            )
        }
        choice(
            R.string.settings_temperature,
            listOf(TemperatureUnit.AUTO to R.string.option_auto, TemperatureUnit.CELSIUS to R.string.temperature_celsius, TemperatureUnit.FAHRENHEIT to R.string.temperature_fahrenheit),
            settings.temperatureUnit,
        ) { v -> onChange { it.copy(temperatureUnit = v) } }
        choice(
            R.string.settings_time_format,
            listOf(TimeFormat.SYSTEM to R.string.option_auto, TimeFormat.H12 to R.string.time_12h, TimeFormat.H24 to R.string.time_24h),
            settings.timeFormat,
        ) { v -> onChange { it.copy(timeFormat = v) } }
    }
    group {
        item(R.string.settings_backup, about = listOf(R.string.settings_backup_desc), options = listOf(R.string.backup_save, R.string.backup_restore)) {
            BackupSettings(work.scope, actions.currentBackup, actions.onRestoreBackup)
        }
    }
    group(R.string.settings_updates) { updates(settings, device, onChange, work) }
    group {
        // Attribution required by the CC BY 4.0 license of the weather data.
        item(R.string.settings_weather_attribution, searchable = false) {
            Text(
                stringResource(R.string.settings_weather_attribution),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(horizontal = RowPadding),
            )
        }
    }
}

@Composable
internal fun TestButton(@StringRes label: Int, onClick: () -> Unit) = SettingButton(stringResource(label), onClick, icon = Icons.Rounded.PlayArrow)

private val SIDES = listOf(
    WeatherPosition.LEFT to R.string.position_left,
    WeatherPosition.CENTER to R.string.position_center,
    WeatherPosition.RIGHT to R.string.position_right,
)

/** What the docked bottom bar can show. */
internal val BAR_VIEW_LABELS = listOf(
    BarView.CLIMATE to R.string.settings_climate,
    BarView.CLOCK to R.string.element_clock,
    BarView.PLAYER to R.string.module_media,
    BarView.ROUTE to R.string.bar_route,
    BarView.SPEED to R.string.settings_speed_dial,
    BarView.WEATHER to R.string.element_weather,
    BarView.VOLUME to R.string.element_volume,
)

/** Items that can be hidden from the bars, in the order they appear. */
internal val DOCK_ELEMENT_LABELS = listOf(
    DockElement.WEATHER to R.string.element_weather,
    DockElement.CLOCK to R.string.element_clock,
    DockElement.APPS to R.string.apps,
    DockElement.ASSISTANT to R.string.element_assistant,
    DockElement.HOTSPOT to R.string.element_hotspot,
    DockElement.SIGNAL to R.string.element_signal,
    DockElement.VOLUME to R.string.element_volume,
    DockElement.NOTIFICATIONS to R.string.notifications,
)

/** Startup animations in the order they're shown. */
internal val STARTUP_LABELS = listOf(
    StartupAnimation.OFF to R.string.startup_off,
    StartupAnimation.CUSTOM to R.string.startup_custom,
    StartupAnimation.KIA_GT_LINE to R.string.brand_kia_gt_line,
    StartupAnimation.KIA to R.string.brand_kia,
    StartupAnimation.JEEP to R.string.brand_jeep,
    StartupAnimation.CHEVROLET to R.string.brand_chevrolet,
    StartupAnimation.FORD to R.string.brand_ford,
    StartupAnimation.TOYOTA to R.string.brand_toyota,
    StartupAnimation.NISSAN to R.string.brand_nissan,
    StartupAnimation.SUZUKI to R.string.brand_suzuki,
    StartupAnimation.HONDA to R.string.brand_honda,
)

/** Accent names in the order they're shown; "Dynamic" only on Android 12+. */
internal val ACCENT_LABELS = listOfNotNull(
    AccentColor.BLUE to R.string.accent_blue,
    AccentColor.TEAL to R.string.accent_teal,
    AccentColor.GREEN to R.string.accent_green,
    AccentColor.PURPLE to R.string.accent_purple,
    AccentColor.PINK to R.string.accent_pink,
    AccentColor.ORANGE to R.string.accent_orange,
    AccentColor.RED to R.string.accent_red,
    (AccentColor.DYNAMIC to R.string.accent_dynamic).takeIf { Build.VERSION.SDK_INT >= Build.VERSION_CODES.S },
)

/** Ready-made launcher backgrounds (ARGB), dark first: the launcher's text follows the theme. */
internal val BACKGROUND_PRESETS = listOf(
    0xFF000000.toInt() to R.string.nav_bar_background_black,
    0xFF1C1C1E.toInt() to R.string.color_dark_gray,
    0xFF0B1A2E.toInt() to R.string.color_dark_blue,
    0xFF0F2A1E.toInt() to R.string.color_dark_green,
    0xFF2B0F14.toInt() to R.string.color_dark_red,
    0xFF241334.toInt() to R.string.color_dark_purple,
    0xFFF2F2F7.toInt() to R.string.color_light_gray,
)

private val VEHICLE_LABELS = listOf(
    VehicleShape.CAR to R.string.vehicle_car,
    VehicleShape.SPORTS to R.string.vehicle_sports,
    VehicleShape.SUV to R.string.vehicle_suv,
    VehicleShape.PICKUP to R.string.vehicle_pickup,
    VehicleShape.VAN to R.string.vehicle_van,
    VehicleShape.BUS to R.string.vehicle_bus,
    VehicleShape.MOTORBIKE to R.string.vehicle_motorbike,
    VehicleShape.CAT to R.string.vehicle_cat,
    VehicleShape.DOG to R.string.vehicle_dog,
    VehicleShape.PIXEL_CAT to R.string.vehicle_pixel_cat,
)

private val VEHICLE_COLORS = VehicleColor.entries.map {
    val name = when (it) {
        VehicleColor.RED -> R.string.accent_red
        VehicleColor.BLUE -> R.string.accent_blue
        VehicleColor.GREEN -> R.string.accent_green
        VehicleColor.YELLOW -> R.string.color_yellow
        VehicleColor.BLACK -> R.string.nav_bar_background_black
        VehicleColor.WHITE -> R.string.color_white
        VehicleColor.ORANGE -> R.string.accent_orange
        VehicleColor.PURPLE -> R.string.accent_purple
    }
    ColorOption(it, name, Color(it.argb))
}

@StringRes
private fun glowColorName(color: GlowColor): Int = when (color) {
    GlowColor.ACCENT -> R.string.settings_accent
    GlowColor.CYAN -> R.string.color_cyan
    GlowColor.GREEN -> R.string.accent_green
    GlowColor.PURPLE -> R.string.accent_purple
    GlowColor.PINK -> R.string.accent_pink
    GlowColor.ORANGE -> R.string.accent_orange
    GlowColor.WHITE -> R.string.color_white
}

/** Volume indicator durations offered, in ms; 2.5 s is the original. */
private val VOLUME_SHOW_MS = listOf(1_500, 2_500, 4_000, 6_000)

/** Name of a speedometer style in the catalog. */
@StringRes
private fun speedDialLabel(style: SpeedDialStyle): Int = when (style) {
    SpeedDialStyle.CIRCLE -> R.string.speed_dial_circle
    SpeedDialStyle.INLINE -> R.string.speed_dial_inline
    SpeedDialStyle.PIXEL_DIGITS -> R.string.speed_dial_pixel_digits
    SpeedDialStyle.PIXEL_TACH -> R.string.speed_dial_pixel_tach
    SpeedDialStyle.PIXEL_STAIRS -> R.string.speed_dial_pixel_stairs
    SpeedDialStyle.PIXEL_HEARTS -> R.string.speed_dial_pixel_hearts
    SpeedDialStyle.PIXEL_HANDHELD -> R.string.speed_dial_pixel_handheld
    SpeedDialStyle.MINIMAL_NUMBER -> R.string.speed_dial_minimal_number
    SpeedDialStyle.MINIMAL_ARC -> R.string.speed_dial_minimal_arc
    SpeedDialStyle.MINIMAL_NEEDLE -> R.string.speed_dial_minimal_needle
    SpeedDialStyle.MINIMAL_LINE -> R.string.speed_dial_minimal_line
    SpeedDialStyle.MINIMAL_DOTS -> R.string.speed_dial_minimal_dots
    SpeedDialStyle.CLASSIC_TACH -> R.string.speed_dial_classic_tach
    SpeedDialStyle.SPORT_TACH -> R.string.speed_dial_sport_tach
    SpeedDialStyle.SHIFT_LIGHTS -> R.string.speed_dial_shift_lights
    SpeedDialStyle.RISING_TACH -> R.string.speed_dial_rising_tach
    SpeedDialStyle.SEVEN_SEGMENT -> R.string.speed_dial_seven_segment
    SpeedDialStyle.NEON -> R.string.speed_dial_neon
    SpeedDialStyle.HUD -> R.string.speed_dial_hud
    SpeedDialStyle.VINTAGE -> R.string.speed_dial_vintage
    SpeedDialStyle.ODOMETER -> R.string.speed_dial_odometer
    SpeedDialStyle.TERMINAL -> R.string.speed_dial_terminal
}
