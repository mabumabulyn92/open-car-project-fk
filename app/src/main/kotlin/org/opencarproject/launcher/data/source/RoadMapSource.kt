package org.opencarproject.launcher.data.source

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.opencarproject.launcher.core.pure.assist.RoadMap
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import kotlin.coroutines.coroutineContext

/** The map in use, if any, and what is being done about getting one. */
data class RoadMapState(val map: RoadMap? = null, val sizeBytes: Long = 0, val downloading: Boolean = false)

/**
 * The road map of the country (speed bumps and curves from OpenStreetMap), made every month by
 * `.github/workflows/road-map.yml`. The whole country is downloaded, so the request says nothing
 * about where the car is, and it is used from the saved file: the network is only needed to get it and to renew it.
 */
object RoadMapSource {

    // ponytail: Mexico only; a country setting when there is a second map to choose.
    private const val URL_MX = "https://github.com/maldos23/open-car-project/releases/download/road-map/MX.roads"
    private const val RENEW_AFTER_DAYS = 30
    private const val DAY_MS = 86_400_000L
    private const val RETRY_MS = 5 * 60_000L

    /** Far above any country; only so that a wrong file can't fill the storage. */
    private const val MAX_BYTES = 100_000_000L

    private val _state = MutableStateFlow(RoadMapState())
    val state: StateFlow<RoadMapState> = _state

    /** One file, whoever touches it. */
    private val lock = Mutex()

    private fun file(context: Context) = File(context.noBackupFilesDir, "MX.roads")

    /** Loads the saved map and keeps it up to date until cancelled. Without a network it goes on with what there is. */
    suspend fun follow(context: Context) {
        val file = file(context)
        lock.withLock { load(file) }
        while (true) {
            val age = System.currentTimeMillis() / DAY_MS - (state.value.map?.epochDay ?: 0)
            // A clock that is wrong (no battery) only costs asking for the date of the published one.
            if (age in 0..RENEW_AFTER_DAYS) {
                delay(DAY_MS)
                continue
            }
            // At once when the internet is back; some networks work without Android ever saying so.
            withTimeoutOrNull(RETRY_MS) { NetworkEvents.internetAvailable(context).first() }
            delay(if (lock.withLock { renew(file) }) DAY_MS else RETRY_MS)
        }
    }

    /** Stops using the map and frees its space. */
    suspend fun delete(context: Context) = lock.withLock {
        withContext(Dispatchers.IO) {
            file(context).delete()
            part(file(context)).delete()
        }
        _state.value = RoadMapState()
    }

    private suspend fun load(file: File) = withContext(Dispatchers.IO) {
        _state.update { it.copy(map = open(file), sizeBytes = file.length()) }
    }

    private suspend fun renew(file: File): Boolean {
        _state.update { it.copy(downloading = true) }
        return try {
            if (download(URL_MX, file, state.value.map?.epochDay ?: -1)) load(file)
            true
        } catch (_: IOException) {
            false
        } finally {
            _state.update { it.copy(downloading = false) }
        }
    }

    /** Being downloaded; it stays behind if the car is turned off meanwhile, until the next attempt. */
    private fun part(target: File) = File(target.path + ".part")

    internal fun open(file: File): RoadMap? = runCatching {
        RandomAccessFile(file, "r").use { RoadMap.open(it.channel.map(FileChannel.MapMode.READ_ONLY, 0, it.length())) }
    }.getOrNull()

    /**
     * Replaces [target] with the map at [url] unless it is the one of [epochDay]: false then, having read only
     * its header. An older one is accepted: it is how a bad map gets corrected. [target] is untouched until the new one is complete and valid.
     */
    @Throws(IOException::class)
    internal suspend fun download(url: String, target: File, epochDay: Int): Boolean = withContext(Dispatchers.IO) {
        val part = part(target)
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 30_000
        // Android's own names the model of the device.
        connection.setRequestProperty("User-Agent", "open-car-project")
        try {
            connection.inputStream.use { input ->
                val header = ByteArray(RoadMap.HEADER).also { DataInputStream(input).readFully(it) }
                val size = RoadMap.sizeOf(ByteBuffer.wrap(header)) ?: throw IOException("not a road map")
                if (size > MAX_BYTES) throw IOException("too big: $size")
                if (RoadMap.epochDayOf(ByteBuffer.wrap(header)) == epochDay) return@withContext false
                part.outputStream().use { out ->
                    out.write(header)
                    val buffer = ByteArray(64 * 1024)
                    var written = header.size.toLong()
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        written += read
                        if (written > size) throw IOException("longer than it says")
                        out.write(buffer, 0, read)
                    }
                    out.fd.sync()
                }
            }
            if (open(part) == null) throw IOException("incomplete or damaged")
            coroutineContext.ensureActive()
            if (!part.renameTo(target)) throw IOException("not saved")
            true
        } finally {
            part.delete()
            connection.disconnect()
        }
    }
}
