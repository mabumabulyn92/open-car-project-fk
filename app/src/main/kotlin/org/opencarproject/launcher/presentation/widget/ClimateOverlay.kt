package org.opencarproject.launcher.presentation.widget

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.opencarproject.launcher.data.embed.RootAdb
import org.opencarproject.launcher.data.source.ClimateSource
import org.opencarproject.launcher.data.source.ForegroundSource
import org.opencarproject.launcher.data.source.RootShell
import java.util.concurrent.Executors
import kotlin.math.roundToInt
import org.opencarproject.launcher.core.model.BarView
import org.opencarproject.launcher.core.model.ClimateStatus
import org.opencarproject.launcher.core.model.LauncherSettings
import org.opencarproject.launcher.core.model.ThemeMode
import org.opencarproject.launcher.core.pure.DockedStrip
import org.opencarproject.launcher.core.pure.KeyboardSpace
import org.opencarproject.launcher.presentation.common.OverlayOwner
import org.opencarproject.launcher.presentation.common.localized
import org.opencarproject.launcher.presentation.widget.bar.BottomBar
import org.opencarproject.launcher.core.ui.theme.LauncherTheme

/**
 * The climate bar floating over every app, Home included, with the same slide-up animation.
 * The window wraps the bar (zero-sized while it is hidden) and takes no focus, so the app below
 * keeps the keyboard and every touch outside the bar. Needs "display over other apps"; until then Home shows its own bar.
 *
 * Docked, it is the [BottomBar]: a full-width strip that is always shown, and `wm overscan` (through [RootAdb])
 * shrinks the area every app lays out in so nothing ends up under it. Android 10 and older only.
 * The strip is at the very bottom, below the system's buttons and the on-screen keyboard. Where nothing could be
 * reserved it covers the end of the app, and hides while the keyboard is open.
 */
object ClimateOverlay {

    /** Height of the docked strip, reserved at the bottom of the display. */
    private const val DOCKED_HEIGHT_DP = 52
    /** From the bottom of the area for apps to the popup: above Home's dock. */
    private const val POPUP_BOTTOM_DP = 104
    private const val POPUP_MARGIN_DP = 16
    private const val PREFS = "docked_bar"
    /** Times each activity takes the reserved area, so the next time it opens right. */
    private const val PREFS_APPS = "docked_bar_apps"
    /** Waits before each measure of the app that has come to the front; starting from cold, one may not answer for 10 s. */
    private val MEASURE_MS = listOf(700L, 1_500L, 3_000L, 5_000L, 10_000L)
    private const val KEY_TAKES_TWICE = "takes_twice"
    /** Waits before asking again for the area: at start-up the unit's root adb may not be listening yet. */
    private val RETRY_MS = listOf(5_000L, 15_000L, 40_000L)

    /** Root shell calls in order, off the main thread. */
    private val shell = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var reserved = false
    private val _reservedPx = MutableStateFlow(0)
    /** Pixels asked to be kept free at the bottom of the display for the docked strip. */
    val reservedPx: StateFlow<Int> = _reservedPx
    /** How many times the app in front takes the reserved area ([DockedStrip.timesTaken]). */
    private var times = 1
    private val keyboardOpen = MutableStateFlow(false)
    /** The unit takes the reserved area twice ([DockedStrip.takesTwice]). Kept between starts, as finding out resizes the apps. */
    private var takesTwice = false
    /** Whether the display area was reserved; `null` until root answers. */
    private var applied: Boolean? = null
    private var docked = false

    private val _active = MutableStateFlow(false)
    /** The overlay is up, so Home must not draw a second bar. */
    val active: StateFlow<Boolean> = _active

    private val settings = MutableStateFlow(LauncherSettings())
    /** The docked bar is up with the player among its views: nothing else has to repeat that music. */
    val showsPlayer: Flow<Boolean> =
        combine(_active, settings) { up, s -> up && s.climateBarDocked && BarView.PLAYER in s.barViews }.distinctUntilChanged()
    private var scope: CoroutineScope? = null
    private var view: ComposeView? = null
    private var owner: OverlayOwner? = null
    private var keyboardProbe: View? = null
    private var popup: View? = null
    private val popUps = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** The climate changed and the docked bar keeps showing something else: the change slides up above it. */
    internal fun popUp() { popUps.tryEmit(Unit) }

    /** Follows the settings: called on every change from process start. */
    fun apply(context: Context, next: LauncherSettings) {
        val app = context.applicationContext
        settings.value = next
        if (!(next.climateBar && next.climateBarEverywhere)) {
            scope?.cancel(); scope = null
            hide(app)
            return
        }
        if (scope != null && docked == next.climateBarDocked) return
        scope?.cancel(); hide(app)
        docked = next.climateBarDocked
        // Retry each time Home comes or goes: the permission may have been granted meanwhile.
        scope = MainScope().apply { launch { FloatingIsland.launcherVisible.collect { show(app) } } }
    }

    fun canDraw(context: Context) = Settings.canDrawOverlays(context)

    private fun show(app: Context) {
        if (view != null || !canDraw(app)) return
        val wm = app.getSystemService(WindowManager::class.java)
        val heightPx = (DOCKED_HEIGHT_DP * app.resources.displayMetrics.density).roundToInt()
        val p = WindowManager.LayoutParams(
            if (docked) WindowManager.LayoutParams.MATCH_PARENT else WindowManager.LayoutParams.WRAP_CONTENT,
            if (docked) heightPx else WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            // Not FLAG_NOT_TOUCHABLE: Android 12+ fades such windows to 80% (touch occlusion rules).
            // Docked: no limits, so [place] can push it into the overscan strip.
            // ALT_FOCUSABLE_IM with NOT_FOCUSABLE: still no focus, but the window stays behind the keyboard,
            // which Android otherwise puts right above the app being typed in, so under every overlay.
            // LAYOUT_IN_SCREEN: the keyboard shrinks the area below it, and would push the bar up.
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                if (docked) WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS else 0,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            if (docked) place(this, heightPx, displayPx = 0)
        }
        val lifecycle = OverlayOwner().also { owner = it }
        val compose = composeView(app, lifecycle) { current ->
            // The docked strip is always black, so it always uses the dark palette for its text.
            LauncherTheme(themeMode = if (docked) ThemeMode.DARK else current.themeMode, accent = current.accentColor) {
                if (docked) {
                    BottomBar(current)
                } else {
                    // Same place as on Home; the padding keeps the slide inside the window.
                    Box(Modifier.padding(bottom = POPUP_BOTTOM_DP.dp)) { ClimateBar() }
                }
            }
        }
        if (runCatching { wm.addView(compose, p) }.isFailure) return lifecycle.destroy()
        view = compose
        if (docked) {
            popup = addPopup(app, wm, lifecycle)
            var displayPx = 0
            val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            takesTwice = prefs.getBoolean(KEY_TAKES_TWICE, false)
            fun update() {
                if (view !== compose) return
                if (applied == true && !takesTwice && lostReserved(compose)) {
                    takesTwice = true
                    prefs.edit().putBoolean(KEY_TAKES_TWICE, true).apply()
                    reserve(app, heightPx, onDone = ::update)
                }
                place(p, heightPx, displayPx)
                runCatching { wm.updateViewLayout(compose, p) }
            }
            reserve(app, heightPx, onDone = ::update)
            // Each app gets the reservation that makes it end at the bar. Only where one can be made.
            if (canReserve) scope?.launch {
                fun use(next: Int) {
                    if (view !== compose || next == times) return
                    times = next
                    reserve(app, heightPx, onDone = ::update)
                }
                val known = app.getSharedPreferences(PREFS_APPS, Context.MODE_PRIVATE)
                combine(ForegroundSource.resumed(app), FloatingIsland.launcherResumed, keyboardOpen) { activity, home, keyboard ->
                    // Home takes it once, whatever it embeds, and so does the keyboard, which any app may show.
                    activity.takeUnless { home || keyboard }
                }.distinctUntilChanged().collectLatest { activity ->
                    // Once until measured: an empty band is better than covered buttons.
                    use(activity?.let { known.getInt(it, 1) } ?: 1)
                    if (activity == null) return@collectLatest
                    // More than once, as the app may still be starting; and always, as an update may change it.
                    for (wait in MEASURE_MS) {
                        delay(wait)
                        val px = _reservedPx.value
                        if (applied != true || displayPx == 0) continue
                        val tree = withContext(Dispatchers.IO) { ForegroundSource.viewTree(app, activity) } ?: continue
                        if (px != _reservedPx.value) continue
                        val taken = DockedStrip.timesTaken(tree, displayPx, px) ?: continue
                        if (taken != known.getInt(activity, 1)) known.edit().putInt(activity, taken).apply()
                        use(taken)
                    }
                }
            }
            keyboardProbe = addKeyboardProbe(app, wm) { open, display ->
                keyboardOpen.value = open
                // In its own area it is below the keyboard, and hiding it would leave a gap.
                compose.visibility = if (open && applied != true) View.INVISIBLE else View.VISIBLE
                // Rotating the display moves its end, and so does a unit that takes the reserved area from it.
                if (display != displayPx) { displayPx = display; update() }
            }
        }
        lifecycle.resume()
        _active.value = true
    }

    private fun composeView(app: Context, lifecycle: OverlayOwner, content: @Composable (LauncherSettings) -> Unit) =
        ComposeView(app.localized(settings.value.appLanguage)).apply {
            setViewTreeLifecycleOwner(lifecycle)
            setViewTreeSavedStateRegistryOwner(lifecycle)
            setContent {
                val current by settings.collectAsStateWithLifecycle()
                content(current)
            }
        }

    /** A window of its own, as large as the popup (zero-sized while it is hidden): around it, every touch reaches the app. */
    private fun addPopup(app: Context, wm: WindowManager, lifecycle: OverlayOwner): View? {
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            // Where the undocked bar slides up; taller than the strip, so clear of it whatever was reserved.
            y = ((POPUP_BOTTOM_DP - POPUP_MARGIN_DP) * app.resources.displayMetrics.density).roundToInt()
        }
        val compose = composeView(app, lifecycle) { current ->
            LauncherTheme(themeMode = current.themeMode, accent = current.accentColor) {
                val status by ClimateSource.status.collectAsStateWithLifecycle()
                var visible by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) {
                    popUps.collectLatest {
                        visible = true
                        delay(CLIMATE_SHOW_MS)
                        visible = false
                    }
                }
                ClimatePopup(visible, (status as? ClimateStatus.Ready)?.state, margin = POPUP_MARGIN_DP.dp)
            }
        }
        return compose.takeIf { runCatching { wm.addView(it, p) }.isSuccess }
    }

    /** The whole strip, divided by the times it is taken: apps end exactly at the reserved area, so with less their last rows would be under it. */
    private fun reservePx(heightPx: Int) = DockedStrip.reserve(heightPx, if (takesTwice) 2 else times)

    private fun reserve(app: Context, heightPx: Int, attempt: Int = 0, onDone: () -> Unit) {
        val strip = view
        // Changing an area that is already reserved, the bar stays as it is meanwhile.
        if (attempt == 0 && applied != true) applied = null
        reserved = true
        val px = reservePx(heightPx)
        _reservedPx.value = px
        // Only the first time through `su`, which may ask the driver.
        overscan(app, "0,0,0,$px", su = attempt == 0) { done ->
            // An answer that arrives after a newer request, or once hidden, no longer counts.
            if (!reserved || view !== strip || _reservedPx.value != px) return@overscan
            applied = done
            onDone()
            val wait = RETRY_MS.getOrNull(attempt)
            if (!done && wait != null && canReserve) {
                main.postDelayed({ if (reserved && view === strip && _reservedPx.value == px) reserve(app, heightPx, attempt + 1, onDone) }, wait)
            }
        }
    }

    /** Overlays are laid out above the overscan strip and the buttons (FLAG_LAYOUT_IN_OVERSCAN is ignored for them). */
    private fun place(p: WindowManager.LayoutParams, heightPx: Int, displayPx: Int) {
        val px = reservePx(heightPx)
        // From the bottom it would depend on the buttons' height and move with each reservation; from the top it is exact.
        val fromTop = applied == true && displayPx > 0
        p.gravity = (if (fromTop) Gravity.TOP else Gravity.BOTTOM) or Gravity.CENTER_HORIZONTAL
        p.y = when {
            fromTop -> displayPx + (if (takesTwice) px else 0) - heightPx
            // Nothing was reserved: over the app, but whole.
            applied == false -> 0
            else -> -px
        }
    }

    /** Compares the display's size now with the panel's own, which `wm overscan` never changes. */
    @Suppress("DEPRECATION")
    private fun lostReserved(view: View): Boolean {
        val display = view.display ?: return false
        val size = Point().also(display::getRealSize)
        return DockedStrip.takesTwice(size.x, size.y, display.mode.physicalWidth, display.mode.physicalHeight, _reservedPx.value)
    }

    /**
     * Overlays get no keyboard callbacks, but the visible part of one laid out as normal content ends
     * at the keyboard: an invisible full-height 1 px column tells when it opens and closes.
     * A keyboard in full-screen (extract) mode takes no space, so it is not detected.
     */
    private fun addKeyboardProbe(app: Context, wm: WindowManager, onChange: (open: Boolean, displayPx: Int) -> Unit): View? {
        val p = WindowManager.LayoutParams(
            1,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            alpha = 0f
        }
        val probe = View(app)
        probe.viewTreeObserver.addOnGlobalLayoutListener {
            @Suppress("DEPRECATION")
            val displayPx = Point().also { probe.display?.getRealSize(it) }.y
            // Not the view's height: depending on the system bars Android shrinks the window or only its visible part.
            val visible = Rect().also(probe::getWindowVisibleDisplayFrame)
            val open = KeyboardSpace.isKeyboardOpen(displayPx, visible.height())
            // Posted: the change belongs to another window, not to this layout pass.
            probe.post { if (keyboardProbe === probe) onChange(open, displayPx) }
        }
        return probe.takeIf { runCatching { wm.addView(it, p) }.isSuccess }
    }

    private fun hide(app: Context) {
        val wm = app.getSystemService(WindowManager::class.java)
        listOfNotNull(view, popup, keyboardProbe).forEach { runCatching { wm.removeView(it) } }
        keyboardProbe = null; popup = null
        owner?.destroy()
        view = null; owner = null
        times = 1; keyboardOpen.value = false
        if (reserved) {
            reserved = false; applied = null
            _reservedPx.value = 0
            overscan(app, "reset")
        }
        _active.value = false
    }

    /** `wm overscan` was removed in Android 11. */
    private val canReserve = Build.VERSION.SDK_INT <= Build.VERSION_CODES.Q

    /** Without root the bar still shows, it just covers the app. */
    private fun overscan(app: Context, area: String, su: Boolean = true, onDone: (Boolean) -> Unit = {}) = shell.execute {
        val command = "wm overscan $area"
        val done = canReserve && (
            runCatching { RootAdb.connect(app, this).shell(command).exitCode == 0 }.onFailure { RootAdb.reset(this) }.getOrDefault(false) ||
                su && RootShell.run(app, command)
            )
        main.post { onDone(done) }
    }
}
