package org.opencarproject.launcher.data.source

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import android.os.Process
import dadb.AdbShellPacket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import org.opencarproject.launcher.core.pure.DockedStrip
import org.opencarproject.launcher.core.pure.ForegroundApp
import org.opencarproject.launcher.data.embed.RootAdb
import kotlin.concurrent.thread

/** The app in front, read from usage events; needs "usage access" (else always `null`). */
object ForegroundSource {

    private const val POLL_MS = 1_000L
    private const val RECONNECT_MS = 10_000L
    /** How far back the first read looks for the app already in front. */
    private const val LOOKBACK_MS = 60 * 60_000L

    fun canRead(context: Context): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java)
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    // ponytail: polls once a second only while collected; a listener API for this doesn't exist.
    fun packages(context: Context): Flow<String?> = flow {
        val usage = context.getSystemService(UsageStatsManager::class.java)
        var current: String? = null
        var since = System.currentTimeMillis() - LOOKBACK_MS
        while (true) {
            if (canRead(context)) {
                val now = System.currentTimeMillis()
                current = ForegroundApp.latest(read(usage, since, now), current)
                since = now
            } else {
                current = null
            }
            emit(current)
            delay(POLL_MS)
        }
    }.distinctUntilChanged().flowOn(Dispatchers.IO)

    /** The view tree of [activity], as [resumed] gives it; `null` without root adb. Blocking; an app that is busy may not answer. */
    fun viewTree(context: Context, activity: String): String? =
        runCatching { RootAdb.connect(context, this).shell("timeout 2 dumpsys activity '$activity' | sed '/android:id\\/content/q'").output }
            .onFailure { RootAdb.reset(this) }.getOrNull()

    /**
     * The activity in front, as `package/class`, without that permission nor polling, from the system's own events through root adb.
     * `null` while they can't be read.
     */
    fun resumed(context: Context): Flow<String?> = callbackFlow {
        val owner = Any()
        val reader = thread(name = "resumed-app") {
            while (isActive) {
                runCatching {
                    // -T 1: the last event, which is the app already in front, and then each new one.
                    RootAdb.connect(context, owner).openShell("logcat -b events -v raw -T 1 -s am_set_resumed_activity").use { stream ->
                        val lines = StringBuilder()
                        while (true) {
                            val packet = stream.read()
                            if (packet is AdbShellPacket.Exit) break
                            lines.append(packet.payload.decodeToString())
                            while (true) {
                                val end = lines.indexOf("\n")
                                if (end < 0) break
                                DockedStrip.resumedActivity(lines.substring(0, end))?.let { trySend(it) }
                                lines.delete(0, end + 1)
                            }
                        }
                    }
                }
                RootAdb.reset(owner)
                trySend(null)
                runCatching { Thread.sleep(RECONNECT_MS) }
            }
            RootAdb.reset(owner)
        }
        awaitClose { reader.interrupt(); thread { RootAdb.reset(owner) } }
    }.conflate().distinctUntilChanged()

    private fun read(usage: UsageStatsManager, from: Long, to: Long): Sequence<Pair<Int, String>> {
        val events = runCatching { usage.queryEvents(from, to) }.getOrNull() ?: return emptySequence()
        val e = UsageEvents.Event()
        return generateSequence { if (events.getNextEvent(e)) e.eventType to e.packageName else null }
    }
}
