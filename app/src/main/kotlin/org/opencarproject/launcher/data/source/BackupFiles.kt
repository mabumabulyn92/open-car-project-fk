package org.opencarproject.launcher.data.source

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

/** Where backups are written and read: a file the user picks, or the app's own folder. */
object BackupFiles {

    /** Far more than any real backup; a wrong pick (a video) must not fill the memory. */
    private const val MAX_BYTES = 1_000_000

    /** Head unit model, to tell a restore on the same one from a new one. */
    val device: String get() = "${Build.MANUFACTURER} ${Build.MODEL}"

    fun newName(): String = "$PREFIX${LocalDate.now()}.json"

    suspend fun write(context: Context, uri: Uri, text: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            // "wt": over a longer file, the end of the old one must not remain.
            context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray()) }
        }.isSuccess
    }

    /** Null if it can't be read or is too big to be a backup. */
    suspend fun read(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openInputStream(uri)!!.use { input ->
                val bytes = ByteArray(MAX_BYTES + 1)
                var size = 0
                while (size < bytes.size) {
                    val read = input.read(bytes, size, bytes.size - size)
                    if (read < 0) break
                    size += read
                }
                if (size > MAX_BYTES) null else String(bytes, 0, size)
            }
        }.getOrNull()
    }

    /**
     * For head units without the system's file picker: the app's folder, on a USB drive or card if
     * there is one. Android deletes it with the app, so the user is told to copy the file.
     */
    fun ownFile(context: Context): File? = ownFolders(context).lastOrNull()?.let { File(it, newName()) }

    /** Latest backup in those folders. */
    fun latestOwnFile(context: Context): File? = ownFolders(context)
        .flatMap { folder -> folder.listFiles { file -> file.name.startsWith(PREFIX) && file.extension == "json" }.orEmpty().toList() }
        .maxByOrNull { it.lastModified() }

    private fun ownFolders(context: Context): List<File> = context.getExternalFilesDirs(null)
        .filterNotNull()
        .filter { Environment.getExternalStorageState(it) == Environment.MEDIA_MOUNTED }

    /** How things were before the last restore, to undo it. */
    fun beforeRestore(context: Context) = File(context.noBackupFilesDir, "before_restore.json")

    private const val PREFIX = "open-car-project-"
}
