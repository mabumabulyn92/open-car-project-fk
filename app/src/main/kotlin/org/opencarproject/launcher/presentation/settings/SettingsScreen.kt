package org.opencarproject.launcher.presentation.settings

import androidx.annotation.StringRes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.opencarproject.launcher.R
import org.opencarproject.launcher.core.model.GridSpec
import org.opencarproject.launcher.core.model.LauncherSettings
import org.opencarproject.launcher.core.model.StartupAnimation
import org.opencarproject.launcher.core.pure.TextSearch
import org.opencarproject.launcher.presentation.common.MatchSystemBarsInDialog
import org.opencarproject.launcher.presentation.common.SearchField

/** From this width the categories stay beside their page; below it they are a first screen of their own. */
private val WideWidth = 600.dp

/** Longer lines and controls are harder to read and reach. */
private val PageMaxWidth = 720.dp

/** Kept above a setting opened from the search, so its parent or heading is still in view. */
private val RevealMargin = 72.dp

/** How long the setting opened from the search stays marked. */
private const val REVEAL_MS = 2_500L

/** Setting a search result opens, and the name of the option that matched, if any. */
private data class Reveal(@StringRes val title: Int, val option: String?)

/**
 * Settings: categories on the left, one category's page on the right and a search box on top (on
 * narrow screens, first the categories and then the page). It opens fast because only the rows on
 * screen of one category are composed.
 *
 * [category] (null: none chosen yet) and [list], its scroll position, are hoisted so that both
 * survive closing and reopening, e.g. around "Test".
 */
@Composable
fun SettingsScreen(
    settings: LauncherSettings,
    grid: GridSpec,
    gridError: GridSpec?,
    device: SettingsDevice,
    /** The head unit's own AC popup; null without its vendor CAN app: those settings aren't listed. */
    nativeAcPopup: Boolean?,
    actions: SettingsActions,
    category: SettingsCategory?,
    onCategoryChange: (SettingsCategory?) -> Unit,
    list: LazyListState,
    onDismiss: () -> Unit,
) {
    val work = rememberSettingsWork { actions.onChange { it.copy(startupAnimation = StartupAnimation.CUSTOM) } }
    val items = settingItems(settings, grid, gridError, device, nativeAcPopup, actions, work)
    // Measured here, in the launcher's window: the dialog's own size isn't known on its first frame.
    val wide = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() } >= WideWidth

    var query by rememberSaveable { mutableStateOf("") }
    var reveal by remember { mutableStateOf<Reveal?>(null) }
    val scope = rememberCoroutineScope()

    val open = { target: SettingsCategory ->
        query = ""
        reveal = null
        // Tapping the open category again goes to its top.
        if (target == category || (wide && category == null && target == SettingsCategory.APPEARANCE)) scope.launch { list.scrollToItem(0) }
        onCategoryChange(target)
    }
    val back = {
        when {
            query.isNotEmpty() -> query = ""
            !wide && category != null -> onCategoryChange(null)
            else -> onDismiss()
        }
    }

    Dialog(
        onDismissRequest = back,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false),
    ) {
        MatchSystemBarsInDialog()
        // Of the dialog's own window, where the search box is.
        val keyboard = LocalSoftwareKeyboardController.current
        val openResult = { result: SearchResult ->
            query = ""
            keyboard?.hide()
            onCategoryChange(result.target.category)
            reveal = Reveal(result.target.title, result.option)
        }
        val title = stringResource(R.string.settings_title)
        Surface(Modifier.fillMaxSize().semantics { paneTitle = title }, color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.safeDrawingPadding()) {
                val results = searchResults(items, query)
                val search = @Composable { modifier: Modifier ->
                    SearchField(
                        query = query,
                        onQueryChange = {
                            query = it
                            reveal = null
                        },
                        placeholder = stringResource(R.string.settings_search),
                        onSubmit = { results?.firstOrNull()?.let(openResult) },
                        modifier = modifier,
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        imeAction = ImeAction.Search,
                    )
                }
                val page = @Composable { shown: SettingsCategory, modifier: Modifier ->
                    SettingsPage(shown, items, list, reveal, modifier)
                }
                if (wide) {
                    val shown = category ?: SettingsCategory.APPEARANCE
                    Header(onDismiss) { search(Modifier.weight(1f)) }
                    Row(Modifier.weight(1f)) {
                        CategoryRail(shown, open)
                        VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        if (results != null) SearchResults(results, query, openResult, Modifier.weight(1f)) else page(shown, Modifier.weight(1f))
                    }
                } else if (category != null) {
                    Header(onDismiss, onBack = back) { HeaderTitle(stringResource(category.title), Modifier.weight(1f)) }
                    page(category, Modifier.weight(1f))
                } else {
                    Header(onDismiss) { HeaderTitle(title, Modifier.weight(1f).padding(start = 12.dp)) }
                    search(Modifier.fillMaxWidth().padding(horizontal = 12.dp))
                    if (results != null) SearchResults(results, query, openResult, Modifier.weight(1f)) else CategoryList(items, open, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun Header(onClose: () -> Unit, onBack: (() -> Unit)? = null, content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) HeaderButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.nav_back), onBack)
        content()
        HeaderButton(Icons.Rounded.Close, stringResource(R.string.close), onClose)
    }
}

@Composable
private fun HeaderTitle(text: String, modifier: Modifier) {
    Text(text, style = MaterialTheme.typography.titleLarge, modifier = modifier.semantics { heading() })
}

@Composable
private fun HeaderButton(icon: ImageVector, description: String, onClick: () -> Unit) {
    IconButton(onClick, Modifier.focusRing(CircleShape).size(56.dp)) {
        Icon(icon, contentDescription = description, modifier = Modifier.size(28.dp))
    }
}

/** Categories beside their page; the selected one is a filled row with a bar in the primary color. */
@Composable
private fun CategoryRail(selected: SettingsCategory, onSelect: (SettingsCategory) -> Unit) {
    val initialFocus = remember { FocusRequester() }
    // With keys or a rotary knob, start on the category instead of the search box and its keyboard.
    LaunchedEffect(Unit) { runCatching { initialFocus.requestFocus() } }
    // On short screens the categories scroll: the selected one is always in view.
    val inView = remember { BringIntoViewRequester() }
    LaunchedEffect(selected) { inView.bringIntoView() }
    Column(
        Modifier
            .width(216.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .focusGroup()
            .selectableGroup(),
    ) {
        SettingsCategory.entries.forEach { category ->
            val isSelected = category == selected
            val colors = MaterialTheme.colorScheme
            Row(
                (if (isSelected) Modifier.focusRequester(initialFocus).bringIntoViewRequester(inView) else Modifier)
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .focusRing(RowShape)
                    .clip(RowShape)
                    .background(if (isSelected) colors.secondaryContainer else colors.surface)
                    .selectable(isSelected, role = Role.Tab) { onSelect(category) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(4.dp, 24.dp).background(if (isSelected) colors.primary else colors.surface, CircleShape))
                CategoryLabel(
                    category,
                    iconTint = if (isSelected) colors.onSecondaryContainer else colors.onSurfaceVariant,
                    textColor = if (isSelected) colors.onSecondaryContainer else colors.onSurface,
                    weight = if (isSelected) FontWeight.SemiBold else null,
                )
            }
        }
    }
}

@Composable
private fun CategoryLabel(
    category: SettingsCategory,
    iconTint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    textColor: Color = MaterialTheme.colorScheme.onSurface,
    weight: FontWeight? = null,
    summary: String? = null,
) {
    Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(category.icon, contentDescription = null, tint = iconTint)
        Column {
            Text(stringResource(category.title), style = MaterialTheme.typography.bodyLarge, color = textColor, fontWeight = weight)
            if (summary != null) {
                Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** First screen on narrow displays: the categories with a hint of what each one has. */
@Composable
private fun CategoryList(items: List<SettingItem>, onOpen: (SettingsCategory) -> Unit, modifier: Modifier = Modifier) {
    val separator = stringResource(R.string.separator)
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(12.dp).focusGroup()) {
        SettingsCategory.entries.forEach { category ->
            val names = items.filter { it.category == category && it.parent == null }.take(3).map { stringResource(it.title) }
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 72.dp)
                    .focusRing(RowShape)
                    .clip(RowShape)
                    .clickable(role = Role.Button) { onOpen(category) },
                contentAlignment = Alignment.CenterStart,
            ) { CategoryLabel(category, summary = names.joinToString(separator)) }
        }
    }
}

/** One category's settings. Groups are apart from each other and dependent settings go under their parent. */
@Composable
private fun SettingsPage(category: SettingsCategory, items: List<SettingItem>, list: LazyListState, reveal: Reveal?, modifier: Modifier) {
    val rows = items.filter { it.category == category && it.visible }
    val name = stringResource(category.title)
    val density = LocalDensity.current
    val focus = remember { FocusRequester() }
    var marked by remember { mutableStateOf<Int?>(null) }
    /** Row with the focus since the search opened it. */
    var landed by remember(reveal) { mutableStateOf(reveal?.title) }
    LaunchedEffect(reveal) {
        marked = null
        val index = rows.indexOfFirst { it.title == reveal?.title }
        if (index < 0) return@LaunchedEffect
        marked = reveal?.title
        list.scrollToItem(index, if (index == 0) 0 else -with(density) { RevealMargin.roundToPx() })
        runCatching { focus.requestFocus() }
        delay(REVEAL_MS)
        marked = null
    }
    ShowFirstDependent(category, rows, list)
    BoxWithConstraints(modifier.semantics { paneTitle = name }) {
        val width = minOf(maxWidth, PageMaxWidth) - RowPadding * 4
        LazyColumn(Modifier.fillMaxSize().focusGroup(), state = list, contentPadding = PaddingValues(start = RowPadding, end = RowPadding, top = 16.dp, bottom = 32.dp)) {
            itemsIndexed(rows, key = { _, item -> item.title }) { index, item ->
                SettingRow(
                    item,
                    previous = rows.getOrNull(index - 1),
                    marked = marked == item.title,
                    // It stays focusable after the mark is gone, until the user moves on: losing the
                    // focus earlier would send keys and TalkBack elsewhere.
                    focus = focus.takeIf { landed == item.title },
                    onLeave = { landed = null },
                    option = reveal?.option.takeIf { reveal?.title == item.title },
                    width = width,
                    modifier = Modifier.animateItem(
                        fadeInSpec = tween(120, delayMillis = 80),
                        placementSpec = tween(160),
                        fadeOutSpec = tween(60),
                    ),
                )
            }
        }
    }
}

/** A switch or choice at the bottom edge that opens options below it: brings the first one into view. */
@Composable
private fun ShowFirstDependent(category: SettingsCategory, rows: List<SettingItem>, list: LazyListState) {
    val titles = rows.map { it.title }
    val shown = remember(category) { mutableStateOf(titles) }
    val margin = with(LocalDensity.current) { 96.dp.toPx() }
    LaunchedEffect(category, titles) {
        val before = shown.value
        shown.value = titles
        val first = rows.firstOrNull { it.nested && it.title !in before && it.parent in before } ?: return@LaunchedEffect
        if (rows.any { it.parent == first.parent && it.title in before }) return@LaunchedEffect
        val layout = list.layoutInfo
        val row = layout.visibleItemsInfo.firstOrNull { it.key == first.title }
        val hidden = if (row == null) margin else (row.offset + row.size - layout.viewportEndOffset).toFloat()
        // Never past the parent: it is what the user has just touched.
        val room = layout.visibleItemsInfo.firstOrNull { it.key == first.parent }?.offset?.toFloat() ?: return@LaunchedEffect
        val distance = minOf(hidden, margin, room)
        if (distance > 0f) list.animateScrollBy(distance, tween(200))
    }
}

@Composable
private fun SettingRow(
    item: SettingItem,
    previous: SettingItem?,
    marked: Boolean,
    focus: FocusRequester?,
    onLeave: () -> Unit,
    option: String?,
    width: Dp,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val newGroup = previous != null && previous.group != item.group
    Column(modifier.widthIn(max = PageMaxWidth).fillMaxWidth()) {
        if (newGroup) HorizontalDivider(Modifier.padding(horizontal = RowPadding, vertical = 20.dp), color = colors.outlineVariant)
        if (item.heading != null && previous?.group != item.group) {
            Text(
                stringResource(item.heading),
                style = MaterialTheme.typography.titleSmall,
                color = colors.primary,
                modifier = Modifier.padding(horizontal = RowPadding).padding(bottom = 12.dp).semantics { heading() },
            )
        }
        val gap = when {
            previous == null || newGroup -> 0.dp
            item.nested -> 12.dp
            else -> 20.dp
        }
        // A line joins the dependent settings to the one they depend on.
        val nesting = if (item.nested) {
            Modifier.drawBehind {
                val x = 16.dp.toPx()
                drawLine(colors.outlineVariant, Offset(x, 0f), Offset(x, size.height), strokeWidth = 2.dp.toPx())
            }.padding(start = 20.dp)
        } else {
            Modifier
        }
        Box(nesting.padding(top = gap)) {
            val title = item.name(LocalResources.current)
            Box(
                Modifier
                    .then(if (focus != null) Modifier.landing(focus, title, onLeave) else Modifier)
                    .then(if (marked) Modifier.border(2.dp, colors.primary, RowShape) else Modifier)
                    .padding(vertical = 4.dp),
            ) {
                CompositionLocalProvider(
                    LocalPaneWidth provides if (item.nested) width - 20.dp else width,
                    LocalRevealedOption provides option,
                    content = item.content,
                )
            }
        }
    }
}

/** Holds the focus of the row a search opened, visible with keys or a rotary knob, until it moves on ([onLeave]). */
@Composable
private fun Modifier.landing(focus: FocusRequester, name: String, onLeave: () -> Unit): Modifier {
    var focused by remember { mutableStateOf(false) }
    val keys = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    val ring = if (focused && keys) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RowShape) else Modifier
    return focusRequester(focus)
        .onFocusChanged {
            if (focused && !it.isFocused) onLeave()
            focused = it.isFocused
        }
        .focusable()
        .semantics { contentDescription = name }
        .then(ring)
}

/** A setting found: [target] is the row to open, its nearest visible parent while [item] is hidden. */
private class SearchResult(val item: SettingItem, val option: String?, val target: SettingItem)

/** Settings matching [query] in the current language, best first; null without a search. */
@Composable
private fun searchResults(items: List<SettingItem>, query: String): List<SearchResult>? {
    if (query.isBlank()) return null
    val searchable = items.filter { it.searchable }
    val resources = LocalResources.current
    // Normalizing every text is the slow part: once per search, not per key.
    val entries = remember(LocalConfiguration.current, searchable.map { it.title }) {
        searchable.map { item ->
            TextSearch.Entry(
                item.name(resources),
                (listOfNotNull(item.category.title, item.heading, item.parent) + item.about).map(resources::getString),
                item.options.map(resources::getString) + item.optionNames,
            )
        }
    }
    val byTitle = items.associateBy { it.title }
    return TextSearch.search(entries, query).map { hit ->
        val item = searchable[hit.index]
        SearchResult(item, hit.option, target = generateSequence(item) { byTitle[it.parent] }.firstOrNull { it.visible } ?: item)
    }
}

/** Text only: opening one goes to the real setting, among its own. */
@Composable
private fun SearchResults(results: List<SearchResult>, query: String, onOpen: (SearchResult) -> Unit, modifier: Modifier) {
    val name = stringResource(R.string.settings_search)
    Box(modifier.fillMaxSize().semantics { paneTitle = name }) {
        if (results.isEmpty()) {
            Text(
                stringResource(R.string.drawer_no_results),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 48.dp).semantics { liveRegion = LiveRegionMode.Polite },
            )
            return@Box
        }
        // The best match is on top again after every key.
        val list = remember(query) { LazyListState() }
        val keyboard = LocalSoftwareKeyboardController.current
        val dragged by list.interactionSource.collectIsDraggedAsState()
        LaunchedEffect(dragged) { if (dragged) keyboard?.hide() }
        LazyColumn(state = list, contentPadding = PaddingValues(12.dp)) {
            items(results, key = { it.item.title }) { result ->
                Column(
                    Modifier
                        .widthIn(max = PageMaxWidth)
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .focusRing(RowShape)
                        .clip(RowShape)
                        .clickable(role = Role.Button) { onOpen(result) }
                        .padding(horizontal = RowPadding, vertical = 8.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(result.item.name(LocalResources.current), style = MaterialTheme.typography.bodyLarge)
                    Text(resultPlace(result), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** Where the setting is and why it was found: "Car · **Toyota**", or what it depends on while hidden. */
@Composable
private fun resultPlace(result: SearchResult): AnnotatedString {
    val separator = stringResource(R.string.separator)
    val category = stringResource(result.item.category.title)
    if (result.target !== result.item) {
        return AnnotatedString(category + separator + stringResource(R.string.settings_search_needs, result.target.name(LocalResources.current)))
    }
    val within = (result.item.parent ?: result.item.heading)?.let { stringResource(it) }
    return buildAnnotatedString {
        append(listOfNotNull(category, within).joinToString(separator))
        if (result.option != null) {
            append(separator)
            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)) { append(result.option) }
        }
    }
}
