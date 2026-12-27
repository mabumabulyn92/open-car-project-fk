package org.opencarproject.launcher.presentation.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import org.opencarproject.launcher.R
import org.opencarproject.launcher.core.model.AccentColor
import org.opencarproject.launcher.core.model.DockElement
import org.opencarproject.launcher.core.model.GridSpec
import org.opencarproject.launcher.core.model.LauncherSettings
import org.opencarproject.launcher.core.model.LayoutDefinition
import org.opencarproject.launcher.core.model.StartupAnimation
import org.opencarproject.launcher.core.pure.GridColumnsRange
import org.opencarproject.launcher.core.pure.GridRowsRange
import org.opencarproject.launcher.core.ui.theme.swatch
import org.opencarproject.launcher.data.source.ForegroundSource
import org.opencarproject.launcher.data.source.StartupMediaSource
import org.opencarproject.launcher.presentation.common.MusicLevels
import org.opencarproject.launcher.presentation.reverse.ReverseOverlay
import org.opencarproject.launcher.presentation.update.UpdateNotifier
import org.opencarproject.launcher.presentation.widget.FloatingIsland
import org.opencarproject.launcher.presentation.widget.StartupOverlay
import org.opencarproject.launcher.presentation.widget.rememberOnResume
import org.opencarproject.launcher.presentation.widget.thumbnail
import kotlin.math.roundToInt

// Settings with more to them than a single control.

/** Pane width from which two columns fit. */
private val TwoColumns = 480.dp

/** Swatches with their name under them: one target each, bigger to hit and read together by TalkBack. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AccentPicker(selected: AccentColor, onSelect: (AccentColor) -> Unit) {
    val (shown, select) = rememberInstant(selected, onSelect)
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    SettingBlock(stringResource(R.string.settings_accent), heading = true, contentPadding = RowPadding - 4.dp) {
        FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ACCENT_LABELS.forEach { (accent, label) ->
                Column(
                    Modifier
                        .focusRing(RowShape)
                        .clip(RowShape)
                        .selectable(accent == shown, role = Role.RadioButton) { select(accent) }
                        .padding(4.dp)
                        .width(64.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Swatch(if (accent == AccentColor.DYNAMIC) DynamicSwatch else SolidColor(accent.swatch(dark)), accent == shown)
                    Text(stringResource(label), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

/** "Dynamic" accent: the wallpaper decides, shown as a Google-colors wheel. */
private val DynamicSwatch = Brush.sweepGradient(
    listOf(Color(0xFF4285F4), Color(0xFFEA4335), Color(0xFFFBBC05), Color(0xFF34A853), Color(0xFF4285F4)),
)

/** "Custom" before one is picked: a hue wheel. */
private val CustomSwatch = Brush.sweepGradient(
    listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red),
)

/**
 * Background color of the flat background: the theme's own (null), a preset, or a custom color
 * picked with hue / saturation / brightness sliders. A custom color shows as the last swatch.
 */
@Composable
internal fun BackgroundColorPicker(selected: Int?, onSelect: (Int?) -> Unit) {
    var editing by remember { mutableStateOf(false) }
    val custom = selected?.takeIf { color -> BACKGROUND_PRESETS.none { it.first == color } }
    ColorChoice(
        stringResource(R.string.settings_background_color),
        listOf(ColorOption<Int?>(null, R.string.settings_theme, MaterialTheme.colorScheme.surface)) + BACKGROUND_PRESETS.map { (color, name) -> ColorOption(color, name, Color(color)) },
        selected,
        onSelect,
    ) {
        Row(
            Modifier
                .focusRing(CircleShape)
                .clip(CircleShape)
                .selectable(custom != null, role = Role.Button) { editing = true }
                .padding(end = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Swatch(custom?.let { SolidColor(Color(it)) } ?: CustomSwatch, custom != null)
            Text(stringResource(R.string.background_color_custom), style = MaterialTheme.typography.labelLarge)
        }
    }
    if (editing) {
        CustomColorDialog(
            initial = Color(selected ?: MaterialTheme.colorScheme.surface.toArgb()),
            onDismiss = { editing = false },
            onConfirm = { onSelect(it.toArgb()); editing = false },
        )
    }
}

/** Hue / saturation / brightness sliders over a live preview. */
@Composable
private fun CustomColorDialog(initial: Color, onDismiss: () -> Unit, onConfirm: (Color) -> Unit) {
    val hsv = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(initial.toArgb(), it) } }
    var hue by remember { mutableFloatStateOf(hsv[0]) }
    var saturation by remember { mutableFloatStateOf(hsv[1]) }
    var value by remember { mutableFloatStateOf(hsv[2]) }
    val color = Color.hsv(hue, saturation, value)
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { onConfirm(color) }) { Text(stringResource(R.string.background_color_apply)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
        title = { Text(stringResource(R.string.background_color_custom)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(12.dp)).background(color)
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp)),
                )
                ColorSlider(stringResource(R.string.color_hue), hue, 360f) { hue = it }
                ColorSlider(stringResource(R.string.color_saturation), saturation) { saturation = it }
                ColorSlider(stringResource(R.string.color_brightness), value) { value = it }
            }
        },
    )
}

@Composable
private fun ColorSlider(name: String, value: Float, max: Float = 1f, onChange: (Float) -> Unit) {
    val percent = stringResource(R.string.percent, (value / max * 100).roundToInt())
    Text(name, style = MaterialTheme.typography.labelLarge, modifier = Modifier.clearAndSetSemantics { })
    Slider(
        value = value,
        onValueChange = onChange,
        valueRange = 0f..max,
        modifier = Modifier.semantics {
            contentDescription = name
            stateDescription = percent
        },
    )
}

/** Switches for what the bars show, in two columns when they fit. */
@Composable
internal fun BarElements(hidden: Set<DockElement>, onVisibilityChange: (DockElement, Boolean) -> Unit) {
    val columns = if (LocalPaneWidth.current >= TwoColumns) 2 else 1
    SettingBlock(stringResource(R.string.settings_show), stringResource(R.string.settings_show_desc), contentPadding = 0.dp) {
        Column {
            DOCK_ELEMENT_LABELS.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { (element, label) ->
                        SwitchRow(stringResource(label), null, element !in hidden, Modifier.weight(1f)) { onVisibilityChange(element, it) }
                    }
                }
            }
        }
    }
}

/** Columns and rows of the home screen next to a thumbnail of the result. */
@Composable
internal fun GridSetting(grid: GridSpec, error: GridSpec?, onChange: (GridSpec) -> Unit) {
    // An error from an earlier visit says nothing about what is on screen now.
    var touched by remember { mutableStateOf(false) }
    // One pending grid for both steppers: the rows are changed on top of columns still being saved.
    val (shown, change) = rememberInstant(grid) {
        touched = true
        onChange(it)
    }
    val steppers = @Composable { modifier: Modifier ->
        Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Stepper(stringResource(R.string.settings_columns), shown.columns, GridColumnsRange) { change(shown.copy(columns = it)) }
            Stepper(stringResource(R.string.settings_rows), shown.rows, GridRowsRange) { change(shown.copy(rows = it)) }
        }
    }
    SettingBlock(stringResource(R.string.settings_grid), contentPadding = 0.dp) {
        Column {
            if (LocalPaneWidth.current >= TwoColumns) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    steppers(Modifier.weight(1f))
                    GridPreview(shown, Modifier.padding(horizontal = RowPadding).width(160.dp))
                }
            } else {
                steppers(Modifier)
                GridPreview(shown, Modifier.padding(horizontal = RowPadding).padding(top = 12.dp).width(160.dp))
            }
            StatusText(
                error?.takeIf { touched }?.let { stringResource(R.string.settings_grid_error, it.columns / LayoutDefinition.COLUMN_SCALE, it.rows) },
                MaterialTheme.colorScheme.error,
                Modifier.padding(horizontal = RowPadding).padding(top = 12.dp),
            )
        }
    }
}

/** Grid thumbnail with the screen's aspect ratio. */
@Composable
private fun GridPreview(grid: GridSpec, modifier: Modifier = Modifier) {
    Column(
        modifier
            .aspectRatio(16f / 10f)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(10.dp))
            .padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        repeat(grid.rows) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                repeat(grid.columns) {
                    Box(
                        Modifier
                            .weight(1f)
                            .aspectRatio(1f, matchHeightConstraintsFirst = true)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), RoundedCornerShape(3.dp)),
                    )
                }
            }
        }
    }
}

/** Result of something the user did; always composed so TalkBack announces its changes. [modifier] is for the text. */
@Composable
internal fun StatusText(text: String?, color: Color, modifier: Modifier = Modifier) {
    Box(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
        if (text != null) Text(text, style = MaterialTheme.typography.bodyMedium, color = color, modifier = modifier)
    }
}

/** Startup animation: brand catalog, the driver's own file, overlay permission and a test button. */
@Composable
internal fun StartupAnimationSetting(selected: StartupAnimation, work: SettingsWork, onSelect: (StartupAnimation) -> Unit) {
    val context = LocalContext.current
    val canDraw = rememberOnResume(FloatingIsland::canDraw)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Catalog(
            title = stringResource(R.string.settings_startup),
            options = STARTUP_LABELS.named(),
            selected = selected,
            onSelect = onSelect,
            description = stringResource(R.string.settings_startup_desc),
            // The driver's own animation needs a file first.
            intercept = { value -> (value == StartupAnimation.CUSTOM && StartupMediaSource.current(context) == null).also { if (it) work.pickStartupFile() } },
        ) { value, modifier ->
            val thumbnail = value.thumbnail
            if (thumbnail != null) {
                Image(painterResource(thumbnail), contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier)
            } else {
                Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
                    if (value == StartupAnimation.CUSTOM && work.importingStartup) {
                        CircularProgressIndicator(Modifier.size(24.dp))
                    } else {
                        Icon(if (value == StartupAnimation.OFF) Icons.Rounded.Block else Icons.Rounded.Add, contentDescription = null)
                    }
                }
            }
        }
        if (selected != StartupAnimation.OFF) {
            Column(Modifier.padding(horizontal = RowPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OverlayPermission(needed = true)
                ButtonRow {
                    SettingButton(stringResource(R.string.settings_reverse_test), { StartupOverlay.preview(context) }, icon = Icons.Rounded.PlayArrow, enabled = canDraw)
                    if (selected == StartupAnimation.CUSTOM) {
                        SettingButton(stringResource(R.string.startup_custom_change), work.pickStartupFile, busy = work.importingStartup)
                    }
                }
            }
        }
    }
}

/** Reverse camera overlay: switch, permission, preview and what depends on it. */
internal fun SettingItems.reverseCamera(settings: LauncherSettings, device: SettingsDevice, onChange: ((LauncherSettings) -> LauncherSettings) -> Unit) {
    val on = settings.reverseOverlay
    val parent = R.string.settings_reverse_overlay
    item(parent, about = listOf(R.string.settings_reverse_overlay_desc)) {
        val context = LocalContext.current
        val canDraw = rememberOnResume(FloatingIsland::canDraw)
        val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SwitchRow(stringResource(parent), stringResource(R.string.settings_reverse_overlay_desc), on) { v ->
                if (v && ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                    cameraPermission.launch(Manifest.permission.CAMERA)
                }
                onChange { it.copy(reverseOverlay = v) }
            }
            if (on) {
                Column(Modifier.padding(horizontal = RowPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OverlayPermission(needed = true)
                    SettingButton(stringResource(R.string.settings_reverse_test), { ReverseOverlay.preview(context) }, icon = Icons.Rounded.PlayArrow, enabled = canDraw)
                }
            }
        }
    }
    if (device.cameraIds.size > 1) {
        item(R.string.settings_reverse_camera, parent = parent, visible = on) {
            Choice(
                stringResource(R.string.settings_reverse_camera),
                device.cameraIds.map { it to stringResource(R.string.reverse_camera_option, it) },
                settings.reverseCameraId,
                onSelect = { v -> onChange { it.copy(reverseCameraId = v) } },
            )
        }
    }
    switch(R.string.settings_reverse_hide_system, R.string.settings_reverse_hide_system_desc, settings.hideSystemReverseView, parent = parent, visible = on) { v ->
        onChange { it.copy(hideSystemReverseView = v) }
    }
    switch(R.string.settings_reverse_clean_image, R.string.settings_reverse_clean_image_desc, settings.reverseCleanImage, parent = parent, visible = on) { v ->
        onChange { it.copy(reverseCleanImage = v) }
    }
    // Applied live: drag the floating camera aside to watch the change while adjusting.
    val clean = on && settings.reverseCleanImage
    fun adjustment(title: Int, value: Float, change: LauncherSettings.(Float) -> LauncherSettings) =
        slider(title, value, 0f..1f, steps = 9, parent = R.string.settings_reverse_clean_image, visible = clean) { v -> onChange { it.change(v) } }
    adjustment(R.string.settings_reverse_brightness, settings.reverseBrightness) { copy(reverseBrightness = it) }
    adjustment(R.string.settings_reverse_contrast, settings.reverseContrast) { copy(reverseContrast = it) }
    adjustment(R.string.settings_reverse_sharpness, settings.reverseSharpness) { copy(reverseSharpness = it) }
    adjustment(R.string.settings_reverse_denoise, settings.reverseDenoise) { copy(reverseDenoise = it) }
}

/** Floating music island over other apps, and the bars that follow the music. */
internal fun SettingItems.musicIsland(settings: LauncherSettings, onChange: ((LauncherSettings) -> LauncherSettings) -> Unit) {
    val on = settings.floatingIsland
    switch(
        R.string.settings_floating_island, R.string.settings_floating_island_desc, on,
        below = {
            val context = LocalContext.current
            val canSeeFront = rememberOnResume(ForegroundSource::canRead)
            OverlayPermission(on)
            // Optional: without it the island also shows over the player app itself.
            if (on && !canSeeFront) {
                TextButton(
                    onClick = {
                        runCatching { context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.settings_floating_island_usage)) }
            }
        },
    ) { v -> onChange { it.copy(floatingIsland = v) } }
    switch(
        R.string.settings_floating_island_shrink, R.string.settings_floating_island_shrink_desc, settings.floatingIslandShrink,
        parent = R.string.settings_floating_island,
        visible = on,
    ) { v -> onChange { it.copy(floatingIslandShrink = v) } }
    item(R.string.settings_music_bars, about = listOf(R.string.settings_music_bars_desc)) {
        val context = LocalContext.current
        val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
        SwitchRow(stringResource(R.string.settings_music_bars), stringResource(R.string.settings_music_bars_desc), settings.musicReactiveBars) { v ->
            if (v && !MusicLevels.canListen(context)) micPermission.launch(Manifest.permission.RECORD_AUDIO)
            onChange { it.copy(musicReactiveBars = v) }
        }
    }
}

/** Installed version, check and install from the latest GitHub release, and the daily notice. */
internal fun SettingItems.updates(settings: LauncherSettings, device: SettingsDevice, onChange: ((LauncherSettings) -> LauncherSettings) -> Unit, work: SettingsWork) {
    item(R.string.settings_updates_check) {
        val release = work.release
        SettingBlock(stringResource(R.string.settings_updates_version, device.version)) {
            val status = work.updateStatus
            Column {
                StatusText(
                    status?.let { stringResource(it, release?.version.orEmpty()) },
                    when (status) {
                        R.string.settings_updates_available -> MaterialTheme.colorScheme.primary
                        R.string.settings_updates_error -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    Modifier.padding(bottom = 12.dp),
                )
                // One thing to do at a time: check and, once there is something new, install it.
                if (release == null) {
                    SettingButton(stringResource(R.string.settings_updates_check), work::checkForUpdate, busy = work.updating)
                } else {
                    Description(stringResource(R.string.settings_updates_keep), Modifier.padding(bottom = 12.dp))
                    Button(onClick = work::installUpdate, modifier = Modifier.heightIn(min = 48.dp).busy(work.updating)) {
                        ButtonContent(stringResource(R.string.settings_updates_install), busy = work.updating)
                    }
                }
            }
        }
    }
    switch(
        R.string.settings_updates_notify, R.string.settings_updates_notify_desc, settings.updateNotify,
        below = {
            val canNotify = rememberOnResume(UpdateNotifier::canNotify)
            val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
            if (settings.updateNotify && !canNotify && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                PermissionNeeded(stringResource(R.string.settings_updates_allow_notifications)) { permission.launch(Manifest.permission.POST_NOTIFICATIONS) }
            }
        },
    ) { v -> onChange { it.copy(updateNotify = v) } }
}
