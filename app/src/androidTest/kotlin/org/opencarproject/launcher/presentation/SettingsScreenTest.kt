package org.opencarproject.launcher.presentation

import androidx.activity.ComponentActivity
import androidx.annotation.StringRes
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.opencarproject.launcher.R
import org.opencarproject.launcher.core.model.GridSpec
import org.opencarproject.launcher.core.model.LauncherSettings
import org.opencarproject.launcher.core.model.LayoutDefinition
import org.opencarproject.launcher.core.model.ThemeMode
import org.opencarproject.launcher.core.pure.Backup
import org.opencarproject.launcher.core.ui.theme.LauncherTheme
import org.opencarproject.launcher.presentation.settings.SettingsActions
import org.opencarproject.launcher.presentation.settings.SettingsCategory
import org.opencarproject.launcher.presentation.settings.SettingsDevice
import org.opencarproject.launcher.presentation.settings.SettingsScreen

/** Categories, search and quick taps of the settings, on wide screens (categories beside the page) and narrow ones. */
@RunWith(AndroidJUnit4::class)
class SettingsScreenTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private var settings by mutableStateOf(LauncherSettings())
    private var grid by mutableStateOf(GridSpec(5, 3))
    private var category by mutableStateOf<SettingsCategory?>(null)
    private var closed = false

    /** Not null: changes wait here, as with slow storage. */
    private var unsaved: MutableList<() -> Unit>? = null

    private fun text(@StringRes id: Int, vararg args: Any) = rule.activity.getString(id, *args)

    private fun show(ac: Boolean? = true) {
        rule.setContent {
            LauncherTheme {
                SettingsScreen(
                    settings = settings,
                    grid = grid,
                    gridError = null,
                    device = SettingsDevice(listOf("a" to "Maps", "b" to "Waze"), hasZLink = true, cameraIds = listOf("0", "1"), hasAccelerometer = true),
                    nativeAcPopup = ac,
                    actions = actions(),
                    category = category,
                    onCategoryChange = { category = it },
                    list = remember(category) { LazyListState() },
                    onDismiss = { closed = true },
                )
            }
        }
    }

    private fun actions() = SettingsActions(
        onChange = { change -> save { settings = change(settings) } },
        onWeatherPositionChange = {},
        onSpeedDialPositionChange = {},
        onSpeedSceneChange = { settings = settings.copy(speedScene = it) },
        onRocketKmhChange = {},
        onUltraTakeoffKmhChange = {},
        onUltraTakeoffTest = {},
        onUiScaleChange = { settings = settings.copy(uiScale = it) },
        onMenuIconScaleChange = {},
        onMotionGlowSensitivityChange = {},
        onMotionGlowSmoothnessChange = {},
        onMotionGlowTest = {},
        onElementVisibilityChange = { _, _ -> },
        onLockLayoutChange = {},
        onEditHome = {},
        onGridChange = { save { grid = it } },
        onNativeAcPopupChange = {},
        currentBackup = { Backup(LayoutDefinition(), settings, "", "", 0) },
        onRestoreBackup = { true },
    )

    private fun save(write: () -> Unit) {
        unsaved?.add(write) ?: write()
    }

    private fun search(query: String) {
        rule.onNode(hasSetTextAction()).performTextInput(query)
        rule.waitForIdle()
    }

    /** Every row of every page composes, with all the switches on: also proves that no two rows share a key. */
    @Test
    fun everyPageComposesToTheEnd() {
        settings = LauncherSettings(
            navBar = true, floatingIsland = true, reverseOverlay = true, reverseCleanImage = true, motionGlow = true, ultraTakeoff = true,
            climateBar = true, climateBarEverywhere = true, climateBarDocked = true, launcherVolumeIndicator = true,
            themeMode = ThemeMode.AUTO, speedAlert = true, weatherWarnings = true, wakeVolume = true, wakeMusic = true,
        )
        show()
        val last = mapOf(
            SettingsCategory.APPEARANCE to R.string.settings_smooth_animations,
            SettingsCategory.HOME to R.string.settings_menu_icon_size,
            SettingsCategory.BARS to R.string.settings_nav_bar_dim,
            SettingsCategory.SPEED to R.string.settings_ultra_takeoff,
            SettingsCategory.CAR to R.string.settings_startup,
            SettingsCategory.MEDIA to R.string.settings_phone_covers_top,
            SettingsCategory.GENERAL to R.string.settings_weather_attribution,
        )
        assertEquals(SettingsCategory.entries.toSet(), last.keys)
        last.forEach { (page, title) ->
            category = page
            rule.waitForIdle()
            // Sliders carry their name themselves instead of a separate text.
            val row = hasText(text(title)) or hasContentDescription(text(title))
            rule.onNode(hasScrollToIndexAction() and isVertical()).performScrollToNode(row)
            rule.onNode(row).assertIsDisplayed()
        }
    }

    @Test
    fun searchByOptionOpensItsSetting() {
        show()
        search("toyota")
        rule.onNodeWithText(text(R.string.settings_startup)).performClick()
        rule.waitForIdle()
        assertEquals(SettingsCategory.CAR, category)
        rule.onNodeWithText(text(R.string.settings_startup)).assertIsDisplayed()
        // The catalog moved to the option that matched.
        rule.onNodeWithText(text(R.string.brand_toyota)).assertIsDisplayed()
    }

    @Test
    fun searchOpensTheParentOfAHiddenSettingWithoutChangingIt() {
        show()
        search(text(R.string.settings_motion_glow_sensitivity))
        rule.onNodeWithText(text(R.string.settings_search_needs, text(R.string.settings_motion_glow)), substring = true).assertIsDisplayed()
        rule.onNode(hasSetTextAction()).performImeAction()
        rule.waitForIdle()
        assertEquals(SettingsCategory.SPEED, category)
        rule.onNodeWithText(text(R.string.settings_motion_glow)).assertIsDisplayed().assertIsOff()
        assertFalse(settings.motionGlow)
    }

    @Test
    fun settingsTheDeviceLacksAreNotFound() {
        show(ac = null)
        search(text(R.string.settings_door_alert))
        rule.onNodeWithText(text(R.string.drawer_no_results)).assertIsDisplayed()
    }

    /** The saved value arrives late; each tap must start from the number on screen. */
    @Test
    fun fastTapsOnAStepperAllCount() {
        category = SettingsCategory.HOME
        show()
        rule.onNode(hasScrollToIndexAction() and isVertical()).performScrollToNode(hasText(text(R.string.settings_grid)))
        val more = rule.onNodeWithContentDescription(text(R.string.stepper_increase, text(R.string.settings_columns)))
        repeat(3) { more.performClick() }
        rule.waitForIdle()
        assertEquals(8, grid.columns)
    }

    @Test
    fun rowsAreChangedOnTopOfColumnsNotSavedYet() {
        category = SettingsCategory.HOME
        val waiting = mutableListOf<() -> Unit>().also { unsaved = it }
        show()
        rule.onNode(hasScrollToIndexAction() and isVertical()).performScrollToNode(hasText(text(R.string.settings_grid)))
        rule.mainClock.autoAdvance = false
        listOf(R.string.settings_columns, R.string.settings_rows).forEach {
            rule.onNodeWithContentDescription(text(R.string.stepper_increase, text(it))).performClick()
            rule.mainClock.advanceTimeBy(100)
        }
        rule.runOnUiThread { waiting.forEach { it() } }
        assertEquals(GridSpec(6, 4), grid)
    }

    /** On and off in a row: the "on" that is saved in between must not show. */
    @Test
    fun switchTurnedOnAndOffDoesNotBlink() {
        val waiting = mutableListOf<() -> Unit>().also { unsaved = it }
        show()
        openPage(SettingsCategory.APPEARANCE)
        rule.mainClock.autoAdvance = false
        val row = rule.onNodeWithText(text(R.string.settings_fullscreen))
        repeat(2) {
            row.performClick()
            rule.mainClock.advanceTimeBy(100)
        }
        waiting.forEach { write ->
            rule.runOnUiThread { write() }
            rule.mainClock.advanceTimeBy(100)
            row.assertIsOff()
        }
        assertEquals(2, waiting.size)
        assertFalse(settings.fullscreen)
    }

    /** Each zoom change restarts the screen: several presses apply only their result. */
    @Test
    fun zoomPressesAreAppliedTogether() {
        show()
        openPage(SettingsCategory.APPEARANCE)
        rule.mainClock.autoAdvance = false
        val more = rule.onNodeWithContentDescription(text(R.string.stepper_increase, text(R.string.settings_ui_scale)))
        repeat(2) {
            more.performClick()
            rule.mainClock.advanceTimeBy(200)
        }
        assertEquals(1f, settings.uiScale)
        rule.mainClock.advanceTimeBy(1_000)
        assertEquals(1.1f, settings.uiScale, 0.001f)
    }

    @Test
    fun aZoomPressIsNotLostWhenLeavingAtOnce() {
        show()
        openPage(SettingsCategory.APPEARANCE)
        rule.mainClock.autoAdvance = false
        rule.onNodeWithContentDescription(text(R.string.stepper_increase, text(R.string.settings_ui_scale))).performClick()
        rule.mainClock.advanceTimeBy(100)
        rule.runOnIdle { category = SettingsCategory.GENERAL }
        // Well before the press would settle by itself.
        repeat(3) {
            rule.mainClock.advanceTimeBy(100)
            rule.waitForIdle()
        }
        assertEquals(1.05f, settings.uiScale, 0.001f)
    }

    @Test
    fun switchTogglesFromTheWholeRow() {
        show()
        openPage(SettingsCategory.APPEARANCE)
        rule.onNodeWithText(text(R.string.settings_fullscreen)).performClick()
        rule.onNodeWithText(text(R.string.settings_fullscreen)).assertIsOn()
        assertTrue(settings.fullscreen)
    }

    @Test
    fun backClearsTheSearchBeforeClosing() {
        show()
        search("zzz")
        rule.onAllNodesWithText(text(R.string.drawer_no_results)).assertCountEquals(1)
        rule.onNodeWithContentDescription(text(R.string.drawer_clear_search)).performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText(text(R.string.drawer_no_results)).assertCountEquals(0)
        assertFalse(closed)
        rule.onNodeWithContentDescription(text(R.string.close)).performClick()
        assertTrue(closed)
    }

    @Test
    fun wideScreensShowTheSelectedCategoryBesideItsPage() {
        val width = rule.activity.resources.configuration.screenWidthDp
        assumeTrue(width >= 600)
        show()
        rule.onNodeWithText(text(SettingsCategory.APPEARANCE.title)).assertIsSelected()
        rule.onNodeWithText(text(SettingsCategory.GENERAL.title)).performClick()
        rule.onNodeWithText(text(SettingsCategory.GENERAL.title)).assertIsSelected()
        rule.onNodeWithText(text(R.string.settings_language)).assertIsDisplayed()
    }

    private fun openPage(page: SettingsCategory) {
        category = page
        rule.waitForIdle()
    }

    /** The page itself, not a horizontal catalog inside it. */
    private fun isVertical() = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
}
