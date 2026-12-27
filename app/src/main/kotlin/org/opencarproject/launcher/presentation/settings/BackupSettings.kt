package org.opencarproject.launcher.presentation.settings

import android.content.ActivityNotFoundException
import android.net.Uri
import android.text.format.DateUtils
import androidx.annotation.StringRes
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.CoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.opencarproject.launcher.R
import org.opencarproject.launcher.core.pure.Backup
import org.opencarproject.launcher.core.pure.BackupCodec
import org.opencarproject.launcher.core.pure.BackupReading
import org.opencarproject.launcher.data.source.BackupFiles
import org.opencarproject.launcher.data.source.GpsFixes
import org.opencarproject.launcher.presentation.common.MatchSystemBarsInDialog

/** Faster than this (m/s) the car is moving: finding a file is not something to do while driving. */
private const val MovingSpeed = 2f

/** Result of the last action, with the folder it is about if the text names one. */
private class Status(@StringRes val text: Int, val arg: String = "")

/** Saves the home screen, shortcuts and settings to a file, restores them, and undoes the last restore. */
@Composable
internal fun BackupSettings(
    /** Of the whole settings screen: scrolling away must not cut a restore halfway. */
    scope: CoroutineScope,
    /** The current state as a backup. */
    current: () -> Backup,
    /** Applies a backup; false if it couldn't be saved. */
    restore: suspend (Backup) -> Boolean,
) {
    val context = LocalContext.current
    var status by remember { mutableStateOf<Status?>(null) }
    var asking by remember { mutableStateOf<Backup?>(null) }
    var canUndo by remember { mutableStateOf(BackupFiles.beforeRestore(context).exists()) }
    val moving by remember { GpsFixes.get(context).map { it.speed > MovingSpeed } }.collectAsStateWithLifecycle(false)

    fun save(uri: Uri, done: Status) {
        scope.launch {
            status = if (BackupFiles.write(context, uri, BackupCodec.encode(current()))) done else Status(R.string.backup_save_error)
        }
    }

    fun open(uri: Uri) {
        scope.launch {
            val reading = BackupFiles.read(context, uri)?.let(BackupCodec::decode) ?: BackupReading.Unreadable
            status = when (reading) {
                is BackupReading.Ok -> null
                BackupReading.Newer -> Status(R.string.backup_newer)
                BackupReading.Unreadable -> Status(R.string.backup_unreadable)
            }
            asking = (reading as? BackupReading.Ok)?.backup
        }
    }

    val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) save(uri, Status(R.string.backup_saved))
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) open(uri) }

    SettingBlock(stringResource(R.string.settings_backup), stringResource(if (moving) R.string.backup_moving else R.string.settings_backup_desc)) {
        ButtonRow {
            SettingButton(
                stringResource(R.string.backup_save),
                enabled = !moving,
                onClick = {
                    try {
                        saveAs.launch(BackupFiles.newName())
                    } catch (_: ActivityNotFoundException) {
                        // Many head units come without the system's file picker.
                        val file = BackupFiles.ownFile(context)
                        if (file == null) {
                            status = Status(R.string.backup_save_error)
                        } else {
                            save(Uri.fromFile(file), Status(R.string.backup_saved_in, file.path))
                        }
                    }
                },
            )
            SettingButton(
                stringResource(R.string.backup_restore),
                enabled = !moving,
                onClick = {
                    try {
                        // Any type: file managers don't agree on the one for .json.
                        pick.launch(arrayOf("*/*"))
                    } catch (_: ActivityNotFoundException) {
                        val file = BackupFiles.latestOwnFile(context)
                        if (file == null) {
                            status = Status(R.string.backup_none, BackupFiles.ownFile(context)?.parent.orEmpty())
                        } else {
                            open(Uri.fromFile(file))
                        }
                    }
                },
            )
            if (canUndo) {
                TextButton(
                    enabled = !moving,
                    modifier = Modifier.heightIn(min = 48.dp),
                    onClick = {
                        scope.launch {
                            val before = BackupFiles.beforeRestore(context)
                            val reading = BackupFiles.read(context, Uri.fromFile(before))?.let(BackupCodec::decode)
                            // Deleted first: a different language restarts this screen halfway.
                            before.delete()
                            canUndo = false
                            val undone = reading is BackupReading.Ok && restore(reading.backup)
                            status = Status(if (undone) R.string.backup_undone else R.string.backup_unreadable)
                        }
                    },
                ) { Text(stringResource(R.string.backup_undo)) }
            }
        }
        status?.let { Text(stringResource(it.text, it.arg), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
    }

    asking?.let { backup ->
        RestoreDialog(
            backup,
            onDismiss = { asking = null },
            onConfirm = {
                asking = null
                scope.launch {
                    // Without a way back, nothing is replaced.
                    canUndo = BackupFiles.write(context, Uri.fromFile(BackupFiles.beforeRestore(context)), BackupCodec.encode(current()))
                    val restored = canUndo && restore(backup)
                    status = Status(if (restored) R.string.backup_restored else R.string.backup_save_error)
                }
            },
        )
    }
}

/** Says what the file holds before replacing anything. */
@Composable
private fun RestoreDialog(backup: Backup, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.backup_confirm)) },
        text = {
            MatchSystemBarsInDialog()
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val date = DateUtils.formatDateTime(context, backup.createdAtMs, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_SHOW_TIME)
                val cards = backup.layout.items.size
                Text(
                    listOf(date, pluralStringResource(R.plurals.backup_cards, cards, cards), backup.appVersion).filter { it.isNotBlank() }
                        .joinToString(stringResource(R.string.separator)),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(stringResource(R.string.backup_confirm_desc))
            }
        },
        confirmButton = { Button(onClick = onConfirm, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.backup_replace)) } },
        dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.close)) } },
    )
}
