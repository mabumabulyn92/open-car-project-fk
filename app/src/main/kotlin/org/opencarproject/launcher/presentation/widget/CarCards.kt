package org.opencarproject.launcher.presentation.widget

import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.clickable
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.opencarproject.launcher.R
import org.opencarproject.launcher.core.pure.DialMath
import org.opencarproject.launcher.data.source.ObdSource
import org.opencarproject.launcher.presentation.common.TurnSignal
import org.opencarproject.launcher.presentation.common.label

// ponytail: scale of a common petrol engine; a setting if diesels or sports cars ask for theirs.
private const val RpmScaleEnd = 8000
private const val RpmRedline = 6500
private const val SweepStart = 135f
private const val Sweep = 270f

/** Tachometer module: the engine speed the car reports, whatever the speed source is. */
@Composable
fun TachometerCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val reading by remember { ObdSource.readings(context) }.collectAsStateWithLifecycle()
    val rpm = reading?.rpm ?: return ObdMessage(R.string.obd_searching, modifier)
    // Read only while drawing: the needle redraws without recomposing.
    val shown = animateFloatAsState(rpm.toFloat(), tween(150), label = "rpm")
    val track = MaterialTheme.colorScheme.surfaceVariant
    val fill = MaterialTheme.colorScheme.primary
    val red = MaterialTheme.colorScheme.error
    val description = stringResource(R.string.tachometer_reading, rpm)
    Box(modifier.fillMaxSize().padding(12.dp).clearAndSetSemantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.aspectRatio(1f)) {
            val width = size.minDimension * 0.09f
            val corner = Offset(width / 2, width / 2)
            val arc = Size(size.width - width, size.height - width)
            val redline = Sweep * RpmRedline / RpmScaleEnd
            drawArc(track, SweepStart, redline, false, corner, arc, style = Stroke(width))
            drawArc(red.copy(alpha = 0.4f), SweepStart + redline, Sweep - redline, false, corner, arc, style = Stroke(width))
            val color = if (shown.value >= RpmRedline) red else fill
            drawArc(color, SweepStart, Sweep * DialMath.fraction(shown.value, RpmScaleEnd), false, corner, arc, style = Stroke(width, cap = StrokeCap.Butt))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("$rpm", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
            Text(stringResource(R.string.tachometer_unit), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

/** Car status module: turn signals at the sides, gear lever in the middle and the brake under it. */
@Composable
fun CarStatusCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val reading by remember { ObdSource.readings(context) }.collectAsStateWithLifecycle()
    val signals by remember { ObdSource.signals(context) }.collectAsStateWithLifecycle(null)
    val lever by remember { ObdSource.lever(context) }.collectAsStateWithLifecycle(null)
    val now = signals ?: return ObdMessage(if (reading?.signalsUnsupported == true) R.string.car_status_unsupported else R.string.obd_searching, modifier)
    val idle = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
    Row(modifier.fillMaxSize().padding(12.dp), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
        TurnSignal(now, right = false, size = 56.dp, idle = idle)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(lever?.let { stringResource(it.label) } ?: "–", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
            Text(
                stringResource(R.string.car_status_brake),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (now.brake) MaterialTheme.colorScheme.error else idle,
                maxLines = 1,
                // Unlit, it says nothing: a screen reader must not announce a brake nobody is pressing.
                modifier = if (now.brake) Modifier else Modifier.clearAndSetSemantics { },
            )
        }
        TurnSignal(now, right = true, size = 56.dp, idle = idle)
    }
}

/** What the modules show without data; tapping it asks for the permission if that is what is missing. */
@Composable
private fun ObdMessage(@StringRes text: Int, modifier: Modifier) {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(ObdSource.hasPermission(context)) }
    LifecycleResumeEffect(Unit) {
        granted = ObdSource.hasPermission(context)
        onPauseOrDispose { }
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        granted = ObdSource.hasPermission(context)
    }
    val tap = if (granted) Modifier else Modifier.clickable { request.launch(ObdSource.permissions) }
    Box(modifier.fillMaxSize().then(tap).padding(16.dp), contentAlignment = Alignment.Center) {
        Text(
            stringResource(if (granted) text else R.string.speed_source_obd_permission),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
