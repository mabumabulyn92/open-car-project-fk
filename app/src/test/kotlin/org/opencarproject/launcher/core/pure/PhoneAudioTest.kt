package org.opencarproject.launcher.core.pure

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneAudioTest {

    @Test
    fun `the receiver app and Bluetooth audio belong to the phone`() {
        for (name in listOf("com.zjinnova.zlink", "com.android.bluetooth", "com.google.android.bluetooth", "com.microntek.bluetooth", "com.example.BluetoothMusic")) {
            assertTrue(name, PhoneAudio.isFromPhone(name))
        }
    }

    @Test
    fun `players installed on the head unit are its own`() {
        for (name in listOf("com.spotify.music", "org.videolan.vlc", "com.google.android.apps.youtube.music", "com.zjinnovation.player", "")) {
            assertFalse(name, PhoneAudio.isFromPhone(name))
        }
    }
}
