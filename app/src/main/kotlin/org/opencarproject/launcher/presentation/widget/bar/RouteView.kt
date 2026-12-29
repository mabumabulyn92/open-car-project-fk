package org.opencarproject.launcher.presentation.widget.bar

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.service.notification.StatusBarNotification
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.first
import org.opencarproject.launcher.R
import org.opencarproject.launcher.core.pure.RouteStep
import org.opencarproject.launcher.core.util.appIcon
import org.opencarproject.launcher.core.util.dpInt
import org.opencarproject.launcher.core.util.toBoundedImageBitmap
import org.opencarproject.launcher.data.source.ForegroundSource
import org.opencarproject.launcher.data.source.LauncherNotificationListener
import org.opencarproject.launcher.presentation.widget.FloatingIsland
import org.opencarproject.launcher.presentation.widget.TurnArrow

/** What a navigation app's guidance notification says now. */
internal class BarRoute(
    val packageName: String,
    /** The same for every update of one turn. */
    val turn: String,
    val arrow: ImageBitmap?,
    /** The distance, in Google Maps and Waze. */
    val title: String,
    val text: String,
    val open: PendingIntent?,
)

/** The route being guided on the head unit; null when there is none or its notification has no text. */
@Composable
internal fun rememberBarRoute(chosen: Boolean): BarRoute? {
    val context = LocalContext.current
    val sbn by LauncherNotificationListener.navigation.collectAsStateWithLifecycle()
    return remember(chosen, sbn?.key, sbn?.postTime) { sbn?.takeIf { chosen }?.let { context.toBarRoute(it) } }
}

private fun Context.toBarRoute(sbn: StatusBarNotification): BarRoute? {
    val notification = sbn.notification
    val title = notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
    val text = notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
    if (title.isBlank() && text.isBlank()) return null
    val arrow = runCatching { notification.getLargeIcon()?.loadDrawable(this)?.toBoundedImageBitmap(dpInt(44f)) }.getOrNull()
    return BarRoute(sbn.packageName, RouteStep.id(title, text), arrow, title, text, notification.contentIntent)
}

/**
 * Calls [onNewTurn] at each new turn, not at every distance update nor for the one found at the start.
 * Not where the driver already sees it: in Home, whose island announces it, or in the navigation app
 * (which needs usage access to be known).
 */
@Composable
internal fun NewTurnEffect(route: BarRoute?, onNewTurn: () -> Unit) {
    val context = LocalContext.current
    var last by remember { mutableStateOf(route?.turn) }
    LaunchedEffect(route?.turn) {
        if (route?.turn == last) return@LaunchedEffect
        last = route?.turn
        if (route == null || FloatingIsland.launcherVisible.value) return@LaunchedEffect
        if (ForegroundSource.packages(context).first() != route.packageName) onNewTurn()
    }
}

/** Next turn: arrow (opens the navigation app), distance and instruction, left free for the tap that changes the view. */
@Composable
internal fun RouteView(route: BarRoute) {
    val context = LocalContext.current
    val open = route.open
    Row(Modifier.fillMaxSize(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        val tap = if (open == null) Modifier else Modifier.clickable(onClickLabel = stringResource(R.string.bar_route_open)) { runCatching { open.send() } }
        Box(Modifier.width(64.dp).fillMaxHeight().then(tap), contentAlignment = Alignment.Center) {
            val icon = remember(route.packageName) { context.appIcon(route.packageName, 44f) }
            if (route.arrow != null) TurnArrow(route.arrow, 44.dp) else if (icon != null) Image(icon, null, Modifier.size(44.dp))
        }
        if (route.title.isNotBlank()) {
            Text(
                route.title,
                // The distance is short; an app that puts the instruction here must not push the rest out.
                if (route.text.isBlank()) Modifier.weight(1f) else Modifier.widthIn(max = 240.dp),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (route.text.isNotBlank()) {
            Text(
                route.text,
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
