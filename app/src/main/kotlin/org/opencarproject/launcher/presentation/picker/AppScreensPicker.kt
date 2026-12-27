package org.opencarproject.launcher.presentation.picker

import android.content.ComponentName
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.opencarproject.launcher.R
import org.opencarproject.launcher.core.model.CatalogItem
import org.opencarproject.launcher.core.model.CatalogItemKind
import org.opencarproject.launcher.core.pure.AppScreen
import org.opencarproject.launcher.data.source.AppScreensSource
import org.opencarproject.launcher.presentation.common.MatchSystemBarsInDialog
import org.opencarproject.launcher.presentation.common.rememberAppIcon

/** Shortcuts to a screen inside an app: pick the app, try its screens and give the good one a name. */
@Composable
internal fun AppScreensPicker(catalog: List<CatalogItem>, onSelect: (CatalogItem) -> Unit, onBack: () -> Unit, onClose: () -> Unit) {
    val apps = remember(catalog) { catalog.filter { it.kind == CatalogItemKind.APP }.distinctBy { it.packageName } }
    var packageName by rememberSaveable { mutableStateOf<String?>(null) }
    val app = apps.firstOrNull { it.packageName == packageName }
    val back = { if (app == null) onBack() else packageName = null }
    BackHandler(onBack = back)
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = back) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.nav_back))
            }
            Text(
                if (app == null) stringResource(R.string.screens_pick_app) else stringResource(R.string.screens_of, app.title),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            )
            IconButton(onClick = onClose) {
                Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.close))
            }
        }
        if (app == null) {
            CatalogGrid(apps, onSelect = { packageName = it.packageName }, modifier = Modifier.padding(top = 12.dp))
        } else {
            Screens(app, onSelect)
        }
    }
}

@Composable
private fun Screens(app: CatalogItem, onSelect: (CatalogItem) -> Unit) {
    val context = LocalContext.current
    val screens by produceState<List<AppScreen>?>(null, app.packageName) { value = AppScreensSource.of(context, app.packageName) }
    var naming by remember { mutableStateOf<AppScreen?>(null) }
    // Screens that refused to open when tried.
    var failed by remember { mutableStateOf(emptySet<String>()) }
    val list = screens
    when {
        list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        list.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.screens_none), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        else -> LazyColumn(Modifier.fillMaxSize()) {
            item {
                Text(
                    stringResource(R.string.screens_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
            items(list, key = { it.key }) { screen ->
                ScreenRow(
                    screen = screen,
                    failed = screen.key in failed,
                    onTry = { if (!open(context, screen.key)) failed = failed + screen.key },
                    onAdd = { naming = screen },
                )
            }
        }
    }
    naming?.let { screen ->
        NameDialog(
            initial = screen.title,
            onDismiss = { naming = null },
            onConfirm = { name ->
                naming = null
                onSelect(CatalogItem(CatalogItemKind.APP, screen.key, name, app.packageName, screen.technicalName))
            },
        )
    }
}

@Composable
private fun ScreenRow(screen: AppScreen, failed: Boolean, onTry: () -> Unit, onAdd: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        val icon = rememberAppIcon(screen.key)
        Box(Modifier.size(40.dp)) { icon?.let { Image(it, contentDescription = null, modifier = Modifier.fillMaxSize()) } }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(screen.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (failed) stringResource(R.string.screens_failed) else screen.technicalName,
                style = MaterialTheme.typography.bodyMedium,
                color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                // The end of a class name is what tells it apart.
                overflow = TextOverflow.StartEllipsis,
            )
        }
        Spacer(Modifier.width(12.dp))
        FilledTonalButton(onClick = onTry, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.screens_try)) }
        Spacer(Modifier.width(8.dp))
        Button(onClick = onAdd, enabled = !failed, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.screens_add)) }
    }
}

@Composable
private fun NameDialog(initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.screens_name)) },
        text = {
            MatchSystemBarsInDialog()
            OutlinedTextField(name, onValueChange = { name = it.take(MAX_NAME) }, singleLine = true)
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name.trim()) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.screens_add)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

private const val MAX_NAME = 40

private fun open(context: Context, key: String): Boolean = runCatching {
    context.startActivity(AppScreensSource.intentFor(context, ComponentName.unflattenFromString(key)!!))
}.isSuccess
