package org.opencarproject.launcher.data.source

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.opencarproject.launcher.core.model.AssistMemory
import java.io.File
import java.io.FileNotFoundException

/**
 * What the driver assists remember between trips. It holds places the car goes through, so it lives
 * outside the backups: it never leaves the device.
 */
class AssistStore(context: Context) {

    private val file = AtomicFile(File(context.noBackupFilesDir, "driver_assists.json"))
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    /** Whatever can't be read starts from scratch: the assists learn again. */
    suspend fun load(): AssistMemory = withContext(Dispatchers.IO) {
        lock.withLock {
            try {
                json.decodeFromString<AssistMemory>(file.readFully().decodeToString())
            } catch (_: FileNotFoundException) {
                AssistMemory()
            } catch (e: Exception) {
                // Not the message: it quotes the file, and with it places.
                Log.w(TAG, "unreadable memory, starting over: ${e.javaClass.simpleName}")
                AssistMemory()
            }
        }
    }

    suspend fun save(memory: AssistMemory) = withContext(Dispatchers.IO) {
        lock.withLock {
            val out = runCatching { file.startWrite() }.getOrNull() ?: return@withLock
            try {
                out.write(json.encodeToString(memory).encodeToByteArray())
                file.finishWrite(out)
            } catch (e: Exception) {
                Log.w(TAG, "memory not saved", e)
                file.failWrite(out)
            }
        }
    }

    private companion object {
        const val TAG = "OCP.Assist"

        /** One file, whoever opens it (the running assists, or "Forget learned places"). */
        val lock = Mutex()
    }
}
