package org.opencarproject.launcher.presentation.assist

import android.content.Context
import android.graphics.PixelFormat
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.WbTwilight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.opencarproject.launcher.R
import org.opencarproject.launcher.core.model.AssistAlert
import org.opencarproject.launcher.core.model.DriverAssist
import org.opencarproject.launcher.core.model.LauncherSettings
import org.opencarproject.launcher.core.pure.SpeedUnits
import org.opencarproject.launcher.core.pure.assist.AssistEngine
import org.opencarproject.launcher.core.ui.theme.LauncherTheme
import org.opencarproject.launcher.presentation.common.OverlayOwner
import org.opencarproject.launcher.presentation.common.localized
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Card of a driver assist over any app: a big icon and two short lines, readable at a glance. It
 * leaves by itself, or with a tap. The window only exists while there is something to show.
 */
object AssistOverlay {

    private const val EXIT_MS = 400L
    private const val WINDOW_WIDTH_DP = 596
    private const val TOP_DP = 72

    private val alert = MutableStateFlow<AssistAlert?>(null)
    private var view: ComposeView? = null
    private var owner: OverlayOwner? = null
    private var timer: Job? = null
    private val scope = MainScope()

    /** Replaces whatever is showing. False if Android doesn't allow drawing over other apps. */
    fun show(app: Context, settings: LauncherSettings, next: AssistAlert): Boolean {
        if (!Settings.canDrawOverlays(app)) return false
        // A new window each time follows the language, the theme and the units.
        remove(app)
        if (!add(app, settings)) return false
        alert.value = next
        dismissAfter(app, AssistEngine.SPEAKING_MS - EXIT_MS)
        return true
    }

    private fun dismissAfter(app: Context, ms: Long) {
        timer?.cancel()
        timer = scope.launch {
            delay(ms)
            alert.value = null
            delay(EXIT_MS)
            remove(app)
        }
    }

    private fun add(app: Context, settings: LauncherSettings): Boolean {
        val density = app.resources.displayMetrics.density
        val params = WindowManager.LayoutParams(
            // Explicit: Android squeezes WRAP_CONTENT windows to its preferred dialog width on small screens.
            (WINDOW_WIDTH_DP * density).roundToInt().coerceAtMost(app.resources.displayMetrics.widthPixels),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            // Not FLAG_NOT_TOUCHABLE: Android 12+ fades such windows to 80% (touch occlusion rules).
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            // Below the top bar, where the speedometer is. Not padding: it would swallow the touches there.
            y = (TOP_DP * density).roundToInt()
        }
        val mph = SpeedUnits.usesMph(settings.speedUnit, Locale.getDefault().country)
        val lifecycle = OverlayOwner()
        val compose = ComposeView(app.localized(settings.appLanguage)).apply {
            setViewTreeLifecycleOwner(lifecycle)
            setViewTreeSavedStateRegistryOwner(lifecycle)
            setContent {
                val current by alert.collectAsStateWithLifecycle()
                LauncherTheme(themeMode = settings.themeMode, accent = settings.accentColor) {
                    AssistCard(current, mph) { dismissAfter(app, 0) }
                }
            }
        }
        if (runCatching { app.getSystemService(WindowManager::class.java).addView(compose, params) }.isFailure) {
            lifecycle.destroy()
            return false
        }
        view = compose
        owner = lifecycle
        lifecycle.resume()
        return true
    }

    private fun remove(app: Context) {
        timer?.cancel(); timer = null
        alert.value = null
        view?.let { runCatching { app.getSystemService(WindowManager::class.java).removeView(it) } }
        owner?.destroy()
        view = null; owner = null
    }
}

@Composable
internal fun AssistCard(alert: AssistAlert?, mph: Boolean, onDismiss: () -> Unit) {
    // The last alert stays drawn while the card slides out.
    val shown = remember { arrayOfNulls<AssistAlert>(1) }
    if (alert != null) shown[0] = alert
    val visible = remember { MutableTransitionState(false) }
    visible.targetState = alert != null
    AnimatedVisibility(visible, enter = slideInVertically { -it } + fadeIn(), exit = slideOutVertically { -it } + fadeOut()) {
        val current = shown[0] ?: return@AnimatedVisibility
        val urgent = current.assist <= DriverAssist.SPEED
        val colors = MaterialTheme.colorScheme
        Surface(
            onClick = onDismiss,
            // Room for the shadow.
            modifier = Modifier
                .padding(16.dp)
                .fillMaxWidth()
                .semantics { liveRegion = LiveRegionMode.Assertive },
            shape = RoundedCornerShape(28.dp),
            color = if (urgent) colors.errorContainer else colors.surfaceContainerHigh,
            contentColor = if (urgent) colors.onErrorContainer else colors.onSurface,
            shadowElevation = 12.dp,
        ) {
            Row(
                Modifier.padding(horizontal = 28.dp, vertical = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                Icon(iconOf(current), contentDescription = null, Modifier.size(64.dp), tint = if (urgent) colors.onErrorContainer else colors.primary)
                Column(Modifier.weight(1f)) {
                    Text(stringResource(titleOf(current)), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
                    Text(detailOf(current, mph), style = MaterialTheme.typography.titleLarge)
                }
            }
        }
    }
}

/** The road with a hump, as on the traffic sign. */
private val BumpIcon: ImageVector by lazy {
    ImageVector.Builder("Bump", 24.dp, 24.dp, 24f, 24f).apply {
        path(stroke = SolidColor(Color.Black), strokeLineWidth = 2.4f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
            moveTo(2f, 17f)
            horizontalLineTo(5.5f)
            curveTo(8.5f, 17f, 8.5f, 8.5f, 12f, 8.5f)
            curveTo(15.5f, 8.5f, 15.5f, 17f, 18.5f, 17f)
            horizontalLineTo(22f)
        }
    }.build()
}

private fun iconOf(alert: AssistAlert): ImageVector = when (alert.assist) {
    // Not an arrow: over a navigation app it would read as "turn here".
    DriverAssist.CURVE -> Icons.Rounded.WarningAmber
    DriverAssist.BUMP -> BumpIcon
    DriverAssist.SPEED -> Icons.Rounded.Speed
    DriverAssist.HEADLIGHTS -> Icons.Rounded.WbTwilight
    DriverAssist.BREAK -> Icons.Rounded.LocalCafe
}

@StringRes
private fun titleOf(alert: AssistAlert): Int = when (alert.assist) {
    DriverAssist.CURVE -> if (alert.left) R.string.assist_curve_left else R.string.assist_curve_right
    DriverAssist.BUMP -> R.string.assist_bump_title
    DriverAssist.SPEED -> R.string.assist_speed_title
    DriverAssist.HEADLIGHTS -> R.string.assist_headlights_title
    DriverAssist.BREAK -> R.string.assist_break_title
}

@Composable
private fun detailOf(alert: AssistAlert, mph: Boolean): String {
    val speed = stringResource(R.string.assist_speed_value, SpeedUnits.display(alert.kmh.toFloat(), mph).roundToInt(), SpeedUnits.label(mph))
    return when (alert.assist) {
        DriverAssist.CURVE -> stringResource(R.string.assist_curve_detail, speed)
        DriverAssist.BUMP -> stringResource(R.string.assist_bump_detail)
        DriverAssist.SPEED -> stringResource(R.string.assist_speed_detail, speed)
        DriverAssist.HEADLIGHTS -> stringResource(R.string.assist_headlights_detail)
        DriverAssist.BREAK -> stringResource(R.string.assist_break_detail, alert.minutes / 60, alert.minutes % 60)
    }
}
