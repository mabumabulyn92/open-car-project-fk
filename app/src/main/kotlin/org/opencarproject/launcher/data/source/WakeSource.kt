package org.opencarproject.launcher.data.source

import android.content.Context
import android.media.AudioManager
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.opencarproject.launcher.core.pure.WakeRoutine.Sleep
import org.opencarproject.launcher.core.pure.WakeRoutine.Wake

/** Remembers when the screen went off, even if the unit closes the launcher while asleep, and what the last waking was. */
class WakeSource(private val context: Context) {

    private val prefs = context.getSharedPreferences("wake", Context.MODE_PRIVATE)

    val bootCount: Int get() = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)

    val now: Long get() = SystemClock.elapsedRealtime()

    val screenOn: Boolean get() = context.getSystemService(PowerManager::class.java).isInteractive

    /** Any app's sound, also without access to its media session. */
    val playing: Boolean get() = context.getSystemService(AudioManager::class.java).isMusicActive

    var sleep: Sleep
        get() = Sleep(
            bootCount = if (prefs.contains(BOOT)) prefs.getInt(BOOT, 0) else null,
            offAtMs = if (prefs.contains(OFF_AT)) prefs.getLong(OFF_AT, 0) else null,
        )
        // Written at once: the unit may cut the power right after turning the screen off.
        set(value) = prefs.edit(commit = true) {
            value.bootCount?.let { putInt(BOOT, it) } ?: remove(BOOT)
            value.offAtMs?.let { putLong(OFF_AT, it) } ?: remove(OFF_AT)
        }

    /** Records [wake] for [report]. */
    fun record(wake: Wake) {
        val at = System.currentTimeMillis()
        prefs.edit { putString(LAST, wake.name).putLong(LAST_AT, at) }
        latest.value = Report(wake, at)
    }

    /** The last waking noticed and when (wall clock); null if there has been none. */
    val report: StateFlow<Report?>
        get() {
            if (latest.value == null) {
                val wake = Wake.entries.firstOrNull { it.name == prefs.getString(LAST, null) }
                if (wake != null) latest.value = Report(wake, prefs.getLong(LAST_AT, 0))
            }
            return latest
        }

    data class Report(val wake: Wake, val atMs: Long)

    private companion object {
        const val BOOT = "boot_count"
        const val OFF_AT = "off_at"
        const val LAST = "last_wake"
        const val LAST_AT = "last_wake_at"
        val latest = MutableStateFlow<Report?>(null)
    }
}
