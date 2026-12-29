package org.opencarproject.launcher.core.pure

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AmbientRestTest {
    private fun rests(idleMs: Long, playing: Boolean = false, smooth: Boolean = false) =
        AmbientRest.rests(nowMs = 100_000 + idleMs, lastUseMs = 100_000, playing = playing, smooth = smooth)

    @Test
    fun `rests only after a while without use`() {
        assertFalse(rests(0))
        assertFalse(rests(AmbientRest.AFTER_MS - 1))
        assertTrue(rests(AmbientRest.AFTER_MS))
    }

    @Test
    fun `music and smooth animations keep it going`() {
        assertFalse(rests(AmbientRest.AFTER_MS * 10, playing = true))
        assertFalse(rests(AmbientRest.AFTER_MS * 10, smooth = true))
    }
}
