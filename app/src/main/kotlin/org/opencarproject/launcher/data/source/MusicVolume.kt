package org.opencarproject.launcher.data.source

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import androidx.core.content.ContextCompat

/**
 * The volume of what the speakers play: the stereo's own on QF head units ([StereoVolume]), otherwise
 * Android's music stream. Everything here but [listen] may wait for another process.
 */
class MusicVolume(context: Context) {

    private val app = context.applicationContext
    private val audio = app.getSystemService(AudioManager::class.java)
    private val stereo = StereoVolume.get() != null

    val max: Int = if (stereo) StereoVolume.MAX else audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)

    /** Null when the stereo doesn't answer. */
    fun get(): Int? = if (stereo) StereoVolume.get() else audio.getStreamVolume(AudioManager.STREAM_MUSIC)

    fun set(level: Int) {
        val clamped = level.coerceIn(0, max)
        // No FLAG_SHOW_UI: our own control replaces the system panel.
        if (stereo) StereoVolume.set(clamped) else runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, clamped, 0) }
    }

    /** Calls [onChange] on the main thread at every change, from the knob, the steering wheel or an app. Returns how to stop. */
    fun listen(onChange: () -> Unit): () -> Unit {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) = onChange()
        }
        // ponytail: recent Android versions no longer send VOLUME_CHANGED_ACTION to apps; QF units
        // use their firmware broadcast. Observe Settings.System volumes if other units need it.
        // Exported: both come from other processes (the firmware app, the audio service). A forged
        // one is harmless, since the level is always read back from the source.
        ContextCompat.registerReceiver(app, receiver, IntentFilter(if (stereo) StereoVolume.ACTION_CHANGED else ACTION_ANDROID), ContextCompat.RECEIVER_EXPORTED)
        return { runCatching { app.unregisterReceiver(receiver) } }
    }

    private companion object {
        /** Hidden SDK constant; the broadcast is receivable. */
        const val ACTION_ANDROID = "android.media.VOLUME_CHANGED_ACTION"
    }
}
