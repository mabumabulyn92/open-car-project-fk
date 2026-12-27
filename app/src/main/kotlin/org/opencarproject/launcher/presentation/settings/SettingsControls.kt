package org.opencarproject.launcher.presentation.settings

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.opencarproject.launcher.R
import org.opencarproject.launcher.core.model.SpeedUnit
import org.opencarproject.launcher.core.pure.SpeedUnits
import org.opencarproject.launcher.presentation.widget.FloatingIsland
import org.opencarproject.launcher.presentation.widget.rememberOnResume
import kotlin.math.roundToInt

/** Width a control has inside the page; decides between segmented buttons and wrapping chips. */
internal val LocalPaneWidth = compositionLocalOf { 480.dp }

/** Name of the option a search landed on: its catalog scrolls to it. */
internal val LocalRevealedOption = compositionLocalOf<String?> { null }

/** Shape shared by the touch area, the focus ring and the search mark of a row. */
internal val RowShape = RoundedCornerShape(12.dp)

/** Side padding of every control; switches and other full-width targets fill it with their ripple. */
internal val RowPadding = 12.dp

/** How long a control keeps showing a change that isn't confirmed (e.g. a grid that doesn't fit). */
private const val UNCONFIRMED_MS = 1_000L

/** Zoom restarts the screen: several presses on its buttons are applied together after this pause. */
private const val SETTLE_MS = 800L

private class Pending<T>(val value: T)

/**
 * What a control shows and how it changes it: the new value at once, without waiting for it to be
 * saved and read back (fast taps would otherwise start from an old value). It returns to [stored]
 * when that catches up, or after a moment if the change was rejected.
 */
@Composable
internal fun <T> rememberInstant(stored: T, onChange: (T) -> Unit): Pair<T, (T) -> Unit> {
    var pending by remember { mutableStateOf<Pending<T>?>(null) }
    val latest by rememberUpdatedState(stored)
    LaunchedEffect(pending) {
        val waiting = pending ?: return@LaunchedEffect
        // Only a change that arrives now confirms it: after on and off in a row, "off" is still the
        // stored value, but the "on" on its way would show for a moment.
        withTimeoutOrNull(UNCONFIRMED_MS) { snapshotFlow { latest }.drop(1).first { it == waiting.value } }
        pending = null
    }
    val waiting = pending
    return (if (waiting != null) waiting.value else stored) to { value: T ->
        pending = Pending(value)
        onChange(value)
    }
}

/** Border while focused with keys or a rotary knob (touch doesn't focus these controls). */
@Composable
internal fun Modifier.focusRing(shape: Shape): Modifier {
    var focused by remember { mutableStateOf(false) }
    val ring = if (focused) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, shape) else Modifier
    return onFocusChanged { focused = it.isFocused }.then(ring)
}

/** A picture of something real (the navigation bar, a button): nothing to focus or read aloud. */
internal fun Modifier.pictureOnly(): Modifier = clearAndSetSemantics { }.focusProperties { canFocus = false }

/** Every setting reads the same way: title (and current [value]), description, control. */
@Composable
internal fun SettingBlock(
    title: String,
    description: String? = null,
    value: String? = null,
    heading: Boolean = false,
    /** The control says its own name and value (sliders): the title would be read twice. */
    silentTitle: Boolean = false,
    contentPadding: Dp = RowPadding,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(horizontal = RowPadding).then(
                when {
                    silentTitle -> Modifier.clearAndSetSemantics { }
                    heading -> Modifier.semantics(mergeDescendants = true) { heading() }
                    else -> Modifier
                },
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            if (value != null) {
                Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 12.dp))
            }
        }
        if (description != null) Description(description, Modifier.padding(horizontal = RowPadding).padding(top = 4.dp))
        if (content != null) {
            Spacer(Modifier.height(12.dp))
            Column(Modifier.padding(horizontal = contentPadding), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        }
    }
}

@Composable
internal fun Description(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier)
}

/** Title (and optional description) with a switch; the whole row toggles it, not only the switch. */
@Composable
internal fun SwitchRow(
    title: String,
    description: String?,
    checked: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    val (shown, change) = rememberInstant(checked, onCheckedChange)
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .focusRing(RowShape)
            .clip(RowShape)
            .toggleable(value = shown, enabled = enabled, role = Role.Switch, onValueChange = change)
            .padding(horizontal = RowPadding, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (description != null) Description(description, Modifier.padding(top = 4.dp))
        }
        Switch(checked = shown, onCheckedChange = null, enabled = enabled)
    }
}

/**
 * Title + one choice. Segmented buttons while the labels fit on one line; otherwise (many options,
 * long translations, big fonts) chips that wrap. With nothing to choose, only the text explaining why.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> Choice(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    description: String? = null,
    enabled: (T) -> Boolean = { true },
) {
    if (options.none { enabled(it.first) }) {
        SettingBlock(title, description)
        return
    }
    val (shown, select) = rememberInstant(selected, onSelect)
    SettingBlock(title, description) {
        if (options.size <= 4 && fitInSegments(options.map { it.second })) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                options.forEachIndexed { index, (value, label) ->
                    val isEnabled = enabled(value)
                    SegmentedButton(
                        selected = shown == value,
                        onClick = { select(value) },
                        enabled = isEnabled,
                        shape = SegmentedButtonDefaults.itemShape(index, options.size),
                        icon = { if (!isEnabled) Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(16.dp)) else SegmentedButtonDefaults.Icon(shown == value) },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text(label, maxLines = 1) }
                }
            }
        } else {
            FlowRow(
                Modifier.selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                options.forEach { (value, label) -> ChoiceChip(label, shown == value, enabled(value)) { select(value) } }
            }
        }
    }
}

/** Whether every label fits, next to its check, in an equal share of the pane. */
@Composable
private fun fitInSegments(labels: List<String>): Boolean {
    val density = LocalDensity.current
    val style = MaterialTheme.typography.labelLarge
    val measurer = rememberTextMeasurer()
    val widest = remember(labels, density, style) { with(density) { labels.maxOf { measurer.measure(it, style).size.width }.toDp() } }
    return widest + 56.dp <= LocalPaneWidth.current / labels.size
}

@Composable
private fun ChoiceChip(label: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val content = when {
        !enabled -> colors.onSurface.copy(alpha = 0.38f)
        selected -> colors.onSecondaryContainer
        else -> colors.onSurface
    }
    val icon = if (!enabled) Icons.Rounded.Lock else Icons.Rounded.Check.takeIf { selected }
    Row(
        Modifier
            .heightIn(min = 48.dp)
            .focusRing(CircleShape)
            .clip(CircleShape)
            .background(if (selected) colors.secondaryContainer else Color.Transparent)
            .border(1.dp, if (selected) Color.Transparent else colors.outline, CircleShape)
            .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(18.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = content)
    }
}

/**
 * Title + row of picture cards (a drawn [preview] with its label), starting next to the selected one,
 * which gets a thick border. Only the cards on screen are drawn.
 */
@Composable
internal fun <T> Catalog(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    description: String? = null,
    /** Handles the tap itself (`true`) instead of selecting, e.g. an option that needs a file first. */
    intercept: (T) -> Boolean = { false },
    preview: @Composable (T, Modifier) -> Unit,
) {
    val (shown, select) = rememberInstant(selected, onSelect)
    // One card before the selected one stays in view: it shows that there are more on that side.
    val list = rememberLazyListState((options.indexOfFirst { it.first == selected } - 1).coerceAtLeast(0))
    val revealed = LocalRevealedOption.current
    LaunchedEffect(revealed) {
        val index = options.indexOfFirst { it.second == revealed }
        if (index >= 0) list.scrollToItem(index)
    }
    val cardWidth = cardWidth(options.size, LocalPaneWidth.current)
    val labelLines = if (options.any { it.second.length > 15 }) 2 else 1
    SettingBlock(title, description, heading = true, contentPadding = 0.dp) {
        LazyRow(
            Modifier.selectableGroup(),
            state = list,
            contentPadding = PaddingValues(horizontal = RowPadding),
            horizontalArrangement = Arrangement.spacedBy(CardGap),
        ) {
            items(options) { (value, label) ->
                val isSelected = value == shown
                val shape = RoundedCornerShape(16.dp)
                Column(
                    Modifier
                        .width(cardWidth)
                        .focusRing(shape)
                        .clip(shape)
                        .border(if (isSelected) 3.dp else 1.dp, if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, shape)
                        .background(if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                        .selectable(isSelected, role = Role.RadioButton) { if (!intercept(value)) select(value) }
                        .padding(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    preview(value, Modifier.pictureOnly().fillMaxWidth().height(64.dp).clip(RoundedCornerShape(10.dp)))
                    Text(
                        label,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                        minLines = labelLines,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private val CardWidth = 128.dp
private val CardGap = 10.dp

/** About [CardWidth]; when not all [count] cards fit in the [pane], the last one in view is cut to show there are more. */
private fun cardWidth(count: Int, pane: Dp): Dp {
    if ((CardWidth + CardGap) * count - CardGap <= pane) return CardWidth
    val inView = (pane / (CardWidth + CardGap) - 0.5f).roundToInt().coerceAtLeast(1) + 0.5f
    return pane / inView - CardGap
}

/** A color to pick; its [name] is shown when selected and read aloud always. */
internal class ColorOption<T>(val value: T, @StringRes val name: Int, val fill: Brush) {
    constructor(value: T, name: Int, color: Color) : this(value, name, SolidColor(color))
}

/** Title with the selected color's name + swatches that wrap; [extra] goes after them. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> ColorChoice(
    title: String,
    options: List<ColorOption<T>>,
    selected: T,
    onSelect: (T) -> Unit,
    extra: (@Composable FlowRowScope.() -> Unit)? = null,
) {
    val (shown, select) = rememberInstant(selected, onSelect)
    SettingBlock(title, value = options.firstOrNull { it.value == shown }?.let { stringResource(it.name) }, heading = true) {
        FlowRow(
            Modifier.selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { option ->
                val name = stringResource(option.name)
                Swatch(
                    option.fill,
                    selected = option.value == shown,
                    Modifier
                        .focusRing(CircleShape)
                        .clip(CircleShape)
                        .selectable(option.value == shown, role = Role.RadioButton) { select(option.value) }
                        .semantics { contentDescription = name },
                )
            }
            extra?.invoke(this)
        }
    }
}

/** 48 dp color circle; the selected one gets a ring and a ✓ on a neutral disc, readable on any color. */
@Composable
internal fun Swatch(fill: Brush, selected: Boolean, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier
            .size(48.dp)
            .border(if (selected) 3.dp else 1.dp, if (selected) colors.onSurface else colors.outline, CircleShape)
            .padding(5.dp)
            .clip(CircleShape)
            .background(fill),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Box(Modifier.size(24.dp).background(colors.surface, CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Check, contentDescription = null, tint = colors.onSurface, modifier = Modifier.size(16.dp))
            }
        }
    }
}

/**
 * Title, percentage and a slider between − and + buttons (one stop per press: easier to hit in a car
 * than a point of the slider). Dragging reports the value when released. With [settle], presses are
 * applied together after a pause: for changes that restart the screen.
 */
@Composable
internal fun SliderRow(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    settle: Boolean = false,
    onChange: (Float) -> Unit,
) {
    val (shown, commit) = rememberInstant(value, onChange)
    /** Value being dragged, or pressed and waiting to settle. */
    var draft by remember { mutableStateOf<Float?>(null) }
    var presses by remember { mutableIntStateOf(0) }
    val applyDraft by rememberUpdatedState {
        draft?.let(commit)
        draft = null
    }
    if (settle) {
        LaunchedEffect(presses) {
            if (presses > 0) {
                delay(SETTLE_MS)
                applyDraft()
            }
        }
        DisposableEffect(Unit) { onDispose { applyDraft() } }
    }
    val current = draft ?: shown
    val percent = stringResource(R.string.percent, (current * 100).roundToInt())
    fun press(direction: Int) {
        val stop = (range.endInclusive - range.start) / (steps + 1)
        val index = ((current - range.start) / stop).roundToInt() + direction
        draft = (range.start + index * stop).coerceIn(range)
        if (settle) presses++ else applyDraft()
    }
    SettingBlock(title, value = percent, silentTitle = true) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StepButton(Icons.Rounded.Remove, stringResource(R.string.stepper_decrease, title), current > range.start, percent) { press(-1) }
            Slider(
                value = current,
                onValueChange = {
                    // Presses waiting to settle must not be applied in the middle of a drag.
                    presses = 0
                    draft = it
                },
                onValueChangeFinished = { if (draft != value) applyDraft() else draft = null },
                valueRange = range,
                steps = steps,
                modifier = Modifier
                    .weight(1f)
                    // A focused slider traps the up and down keys; keys and knobs use the buttons.
                    .focusProperties { canFocus = false }
                    .semantics {
                        contentDescription = title
                        stateDescription = percent
                    },
            )
            StepButton(Icons.Rounded.Add, stringResource(R.string.stepper_increase, title), current < range.endInclusive, percent) { press(1) }
        }
    }
}

/**
 * 48 dp − or + button; [state] is what it changes, read aloud with it. When not [enabled] it looks and
 * reads as such but stays focusable: at the limit, a rotary knob must not lose its place.
 */
@Composable
private fun StepButton(icon: ImageVector, description: String, enabled: Boolean, state: String? = null, onClick: () -> Unit) {
    val colors = IconButtonDefaults.filledTonalIconButtonColors()
    FilledTonalIconButton(
        onClick = { if (enabled) onClick() },
        colors = if (enabled) colors else colors.copy(containerColor = colors.disabledContainerColor, contentColor = colors.disabledContentColor),
        modifier = Modifier.focusRing(CircleShape).size(48.dp).semantics {
            if (state != null) stateDescription = state
            if (!enabled) disabled()
        },
    ) { Icon(icon, contentDescription = description) }
}

/** − value + with 48 dp buttons (in-car use). */
@Composable
internal fun Stepper(label: String, value: Int, range: IntRange, modifier: Modifier = Modifier, step: Int = 1, onChange: (Int) -> Unit) {
    val (shown, change) = rememberInstant(value, onChange)
    Row(modifier.padding(horizontal = RowPadding), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(end = 12.dp))
        StepButton(Icons.Rounded.Remove, stringResource(R.string.stepper_decrease, label), shown > range.first) { change((shown - step).coerceAtLeast(range.first)) }
        Text(
            text = "$shown",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.widthIn(min = 56.dp).semantics { liveRegion = LiveRegionMode.Polite },
            softWrap = false,
            textAlign = TextAlign.Center,
        )
        StepButton(Icons.Rounded.Add, stringResource(R.string.stepper_increase, label), shown < range.last) { change((shown + step).coerceAtMost(range.last)) }
    }
}

/** Stepper for a speed threshold, stored in km/h and shown in the chosen unit. [label] takes the unit. */
@Composable
internal fun SpeedThreshold(@StringRes label: Int, kmh: Int, unit: SpeedUnit, onChange: (Int) -> Unit) {
    val mph = SpeedUnits.usesMph(unit, androidx.compose.ui.text.intl.Locale.current.region)
    Stepper(
        stringResource(label, SpeedUnits.label(mph)),
        SpeedUnits.display(kmh.toFloat(), mph).roundToInt(),
        if (mph) 15..125 else 20..200,
        step = if (mph) 5 else 10,
        onChange = { onChange(SpeedUnits.toKmh(it.toFloat(), mph).roundToInt()) },
    )
}

/** Button of a setting, with an optional icon; while [busy] it shows progress and ignores presses, but keeps the focus. */
@Composable
internal fun SettingButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    busy: Boolean = false,
) {
    FilledTonalButton({ if (!busy) onClick() }, modifier.heightIn(min = 48.dp).busy(busy), enabled = enabled) { ButtonContent(text, icon, busy) }
}

/** Read aloud as disabled while [busy]. */
internal fun Modifier.busy(busy: Boolean): Modifier = if (busy) semantics { disabled() } else this

/** Label of a button after its icon or, while [busy], its progress. */
@Composable
internal fun ButtonContent(text: String, icon: ImageVector? = null, busy: Boolean = false) {
    if (busy) {
        CircularProgressIndicator(Modifier.size(20.dp), color = LocalContentColor.current, strokeWidth = 2.dp)
    } else if (icon != null) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
    }
    if (busy || icon != null) Spacer(Modifier.width(8.dp))
    Text(text)
}

/** Several buttons side by side, wrapping when they don't fit. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ButtonRow(content: @Composable FlowRowScope.() -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

/** What a setting that is on still lacks to work: looks like a problem, not like another button. */
@Composable
internal fun PermissionNeeded(text: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().focusRing(RoundedCornerShape(16.dp)),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
    ) {
        Row(
            Modifier.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Warning, contentDescription = null)
            Text(text, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** Opens "display over other apps" while it is [needed] and the permission is missing. */
@Composable
internal fun OverlayPermission(needed: Boolean) {
    val context = LocalContext.current
    val granted = rememberOnResume(FloatingIsland::canDraw)
    if (needed && !granted) {
        PermissionNeeded(stringResource(R.string.settings_reverse_permission)) {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
    }
}
