package org.opencarproject.launcher.presentation.navbar

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.Rect
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.opencarproject.launcher.R
import org.opencarproject.launcher.core.model.AppLanguage
import org.opencarproject.launcher.core.model.LauncherSettings
import org.opencarproject.launcher.core.pure.KeyboardSpace
import org.opencarproject.launcher.core.pure.NavBarBounds
import org.opencarproject.launcher.core.pure.NavBarMath
import org.opencarproject.launcher.core.ui.theme.LauncherTheme
import org.opencarproject.launcher.core.util.openAssistant
import org.opencarproject.launcher.data.source.LauncherNotificationListener
import org.opencarproject.launcher.data.source.SettingsDataSource
import org.opencarproject.launcher.presentation.common.OverlayOwner
import org.opencarproject.launcher.presentation.common.localized
import org.opencarproject.launcher.presentation.widget.ClimateOverlay
import org.opencarproject.launcher.presentation.widget.FloatingIsland
import org.opencarproject.launcher.presentation.widget.StartupOverlay

/** A part of the screen to cover: the system's whole bar, or only its [buttons] inside the status bar. */
internal data class NavPane(val bounds: NavBarBounds, val buttons: List<NavAction>? = null)

/**
 * Keeps [NavBar] exactly over the system's navigation bar, or over the buttons that some head units
 * have in the status bar instead, while they are on screen and the setting is on. Main thread only.
 */
internal class NavBarWindow(private val service: AccessibilityService) {

    private val wm = service.getSystemService(WindowManager::class.java)
    private val settings = MutableStateFlow(LauncherSettings())
    /** The system's buttons, none while they are hidden (a full-screen app). */
    private val panes = MutableStateFlow(emptyList<NavPane>())
    private val statusBarButtons = StatusBarButtons.find(service)
    /** The notification shade is open: it has its own controls where the status bar's buttons were. */
    private val shade = MutableStateFlow(false)

    private val state = MutableStateFlow(NavBarState())
    private val shown = MutableStateFlow(false)
    /** The lock screen decides which buttons it allows: the system's own are left in view. */
    private val locked = MutableStateFlow(false)
    private val screen = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) = checkLock()
    }

    private var scope: CoroutineScope? = null
    private var probe: View? = null
    private val windows = mutableListOf<Window>()
    private var language: AppLanguage? = null

    fun start() {
        val filter = IntentFilter(Intent.ACTION_USER_PRESENT).apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        ContextCompat.registerReceiver(service, screen, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        checkLock()
        scope = MainScope().apply {
            launch { LauncherNotificationListener.notifications.collect { all -> state.update { it.copy(unread = all.size) } } }
            launch { FloatingIsland.launcherVisible.collect { home -> state.update { it.copy(homeInFront = home) } } }
            launch { StatusBarTouch.relay(service) }
            launch { ClimateOverlay.reservedPx.collect { probe?.let(::measure) } }
            launch { SettingsDataSource(service).settingsFlow.collect { settings.value = it } }
            launch {
                combine(settings, panes, locked, StartupOverlay.covering, shade) { s, p, locked, covered, shade ->
                    s to p.takeUnless { locked || covered || (shade && statusBarButtons != null) }.orEmpty()
                }.collectLatest { (s, p) ->
                    if (s.navBar) addProbe() else removeProbe()
                    if (s.navBar && p.isNotEmpty()) show(p, s.appLanguage) else leave()
                }
            }
        }
    }

    fun stop() {
        if (scope != null) service.unregisterReceiver(screen)
        scope?.cancel(); scope = null
        removeProbe()
        hide()
    }

    fun onShade(open: Boolean) { shade.value = open }

    private fun checkLock() {
        locked.value = service.getSystemService(KeyguardManager::class.java).isKeyguardLocked
    }

    private fun show(panes: List<NavPane>, language: AppLanguage) {
        // The language is read from the view's context, so a new one needs new views.
        if (this.language != language || windows.map { it.buttons } != panes.map { it.buttons }) hide()
        this.language = language
        shown.value = true
        panes.forEachIndexed { index, pane ->
            val b = pane.bounds
            val p = LayoutParams(
                b.width, b.height,
                LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                // In display coordinates, over the system's bar; never takes the keyboard from the app.
                LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_LAYOUT_IN_SCREEN or LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT,
            ).apply { gravity = Gravity.TOP or Gravity.START; x = b.x; y = b.y }
            val current = windows.getOrNull(index)
            if (current != null) runCatching { wm.updateViewLayout(current.view, p) }
            // All or none: half of the buttons replaced would be worse than the system's own.
            else if (!add(pane, p, language)) return hide()
        }
    }

    private fun add(pane: NavPane, p: LayoutParams, language: AppLanguage): Boolean {
        val lifecycle = OverlayOwner()
        val compose = ComposeView(service.localized(language)).apply {
            setViewTreeLifecycleOwner(lifecycle)
            setViewTreeSavedStateRegistryOwner(lifecycle)
            setContent {
                val current by settings.collectAsStateWithLifecycle()
                val now by state.collectAsStateWithLifecycle()
                // Starts hidden so that the first frame already slides in.
                val visible = remember { MutableTransitionState(false) }.apply { targetState = shown.collectAsStateWithLifecycle().value }
                // From the edge of the screen its bar is at.
                val side = if (pane.buttons == null) 1 else -1
                LauncherTheme(themeMode = current.themeMode, accent = current.accentColor) {
                    AnimatedVisibility(
                        visible,
                        enter = slideInVertically(tween(ENTER_MS)) { it * side } + fadeIn(tween(ENTER_MS)),
                        exit = slideOutVertically(tween(EXIT_MS)) { it * side } + fadeOut(tween(EXIT_MS)),
                    ) {
                        // Rounded, to look like buttons over an app whose status bar has another color.
                        val shape = if (pane.buttons == null) Modifier else Modifier.clip(RoundedCornerShape(24.dp))
                        NavBar(current, now, ::perform, shape, pane.buttons)
                    }
                }
            }
        }
        if (runCatching { wm.addView(compose, p) }.isFailure) {
            lifecycle.destroy()
            return false
        }
        windows += Window(pane.buttons, compose, lifecycle)
        lifecycle.resume()
        return true
    }

    /** Slides out; the app that hid the system's bar already gets every touch. */
    private suspend fun leave() {
        if (windows.isEmpty()) return
        shown.value = false
        windows.forEach {
            val p = it.view.layoutParams as LayoutParams
            p.flags = p.flags or LayoutParams.FLAG_NOT_TOUCHABLE
            runCatching { wm.updateViewLayout(it.view, p) }
        }
        delay(EXIT_MS.toLong())
        hide()
    }

    private fun hide() {
        windows.forEach {
            runCatching { wm.removeView(it.view) }
            it.owner.destroy()
        }
        windows.clear()
        language = null
    }

    private fun perform(command: NavCommand) {
        when (command) {
            NavCommand.BACK -> service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            NavCommand.HOME -> service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
            NavCommand.RECENTS -> service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
            NavCommand.SPLIT_SCREEN -> service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN)
            // Recents twice, as a double tap on Android's own button: opens the app used before.
            NavCommand.PREVIOUS_APP -> scope?.launch {
                service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
                delay(RECENTS_TWICE_MS)
                service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
            }
            NavCommand.NOTIFICATIONS -> service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
            NavCommand.QUICK_SETTINGS -> service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)
            NavCommand.ASSISTANT -> if (!service.openAssistant()) {
                Toast.makeText(service, service.localized(settings.value.appLanguage).getString(R.string.nav_no_assistant), Toast.LENGTH_SHORT).show()
            }
        }
    }

    /**
     * An invisible 1 px column laid out as normal app content: the system bars and the keyboard
     * shrink its visible area, which is how the bar's place is known without reading the screen.
     */
    private fun addProbe() {
        if (probe != null) return
        val p = LayoutParams(
            1, LayoutParams.MATCH_PARENT,
            LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCHABLE or LayoutParams.FLAG_ALT_FOCUSABLE_IM,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            @Suppress("DEPRECATION")
            softInputMode = LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            alpha = 0f
        }
        val v = View(service)
        // Posted: the change belongs to another window, not to this layout pass.
        v.viewTreeObserver.addOnGlobalLayoutListener { v.post { if (probe === v) measure(v) } }
        if (runCatching { wm.addView(v, p) }.isSuccess) probe = v
    }

    private fun measure(v: View) {
        // The device can lock with the screen on, which sends no broadcast.
        checkLock()
        @Suppress("DEPRECATION")
        val display = Point().also { v.display?.getRealSize(it) ?: return }
        val apps = Rect().also(v::getWindowVisibleDisplayFrame)
        val barHeight = systemBarHeight()
        val bottom = NavBarMath.usableBottom(display.y, apps.bottom, ClimateOverlay.reservedPx.value, barHeight)
        val tallest = (MAX_BAR_DP * service.resources.displayMetrics.density).toInt()
        val keyboard = KeyboardSpace.isKeyboardOpen(display.y, apps.height()) || NavBarMath.hasKeyboard(bottom - apps.bottom, barHeight, tallest)
        state.update { it.copy(keyboardOpen = keyboard) }
        // The keyboard sits above the bar, which stays where it was.
        if (keyboard) return
        val bar = if (usesGestures()) null else NavBarMath.bounds(display.x, bottom, apps.left, apps.right, apps.bottom)
        panes.value = if (bar != null) listOf(NavPane(bar)) else statusBarButtons?.panes(display.x, apps.top).orEmpty()
    }

    /** Android's own dimension for the bar at the bottom; 0 if the firmware dropped it. */
    @SuppressLint("DiscouragedApi", "InternalInsetResource") // No public API before Android 11.
    private fun systemBarHeight(): Int {
        val res = service.resources
        val landscape = res.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        return listOfNotNull("navigation_bar_height_landscape".takeIf { landscape }, "navigation_bar_height")
            .map { res.getIdentifier(it, "dimen", "android") }.firstOrNull { it != 0 }?.let(res::getDimensionPixelSize) ?: 0
    }

    /** With gesture navigation (Android 10+) there are no buttons to replace, only a thin handle. */
    private fun usesGestures() = Settings.Secure.getInt(service.contentResolver, "navigation_mode", 0) == NAV_MODE_GESTURES

    private fun removeProbe() {
        probe?.let { runCatching { wm.removeView(it) } }
        probe = null
        panes.value = emptyList()
    }

    private class Window(val buttons: List<NavAction>?, val view: ComposeView, val owner: OverlayOwner)

    private companion object {
        const val NAV_MODE_GESTURES = 2
        /** Taller than any bar, for firmware that dropped the dimension. */
        const val MAX_BAR_DP = 96
        const val ENTER_MS = 220
        const val EXIT_MS = 140
        const val RECENTS_TWICE_MS = 250L
    }
}
