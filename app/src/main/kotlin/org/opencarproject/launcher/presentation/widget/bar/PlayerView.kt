package org.opencarproject.launcher.presentation.widget.bar

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.opencarproject.launcher.R
import org.opencarproject.launcher.core.util.appIcon
import org.opencarproject.launcher.data.source.MediaSessionSource
import org.opencarproject.launcher.data.source.NowPlaying
import org.opencarproject.launcher.presentation.widget.openPlayer

/**
 * The head unit's own music: cover (opens the player app), title and artist, and the controls, which
 * stay in place whatever the title. The text is left free for the tap that changes the view.
 */
@Composable
internal fun PlayerView(track: NowPlaying) {
    val context = LocalContext.current
    val art = remember(track.art, track.packageName) { track.art?.asImageBitmap() ?: context.appIcon(track.packageName, 44f) }
    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        val openLabel = stringResource(R.string.floating_island_open)
        Box(Modifier.width(52.dp).fillMaxHeight().clickable { openPlayer(context, track) }, contentAlignment = Alignment.Center) {
            if (art != null) {
                Image(art, openLabel, Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
            }
        }
        Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
            Text(
                track.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                track.artist,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        ControlButton(Icons.Rounded.SkipPrevious, R.string.media_previous) { MediaSessionSource.ownController?.transportControls?.skipToPrevious() }
        if (track.isPlaying) {
            ControlButton(Icons.Rounded.Pause, R.string.media_pause) { MediaSessionSource.ownController?.transportControls?.pause() }
        } else {
            ControlButton(Icons.Rounded.PlayArrow, R.string.media_play) { MediaSessionSource.ownController?.transportControls?.play() }
        }
        ControlButton(Icons.Rounded.SkipNext, R.string.media_next) { MediaSessionSource.ownController?.transportControls?.skipToNext() }
    }
}

/** As tall as the bar and wider than tall: easy to hit while driving. */
@Composable
internal fun ControlButton(icon: ImageVector, description: Int, width: Dp = 64.dp, onClick: () -> Unit) {
    Box(Modifier.width(width).fillMaxHeight().clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, stringResource(description), Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onSurface)
    }
}

/** Whether [PlayerView] would draw both the same; the cover is a new bitmap in every report of the player. */
internal fun looksTheSame(a: NowPlaying?, b: NowPlaying?): Boolean {
    if (a == null || b == null) return a == b
    if (a.packageName != b.packageName || a.title != b.title || a.artist != b.artist || a.isPlaying != b.isPlaying) return false
    val cover = a.art
    return cover === b.art || (cover != null && b.art != null && cover.sameAs(b.art))
}
