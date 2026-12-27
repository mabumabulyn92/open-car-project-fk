package org.opencarproject.launcher.core.pure

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class SunPositionTest {

    private fun at(utc: String) = Instant.parse(utc).epochSecond

    @Test
    fun `at noon on the june solstice the sun is overhead at the tropic`() {
        assertEquals(90.0, SunPosition.elevationDegrees(at("2026-06-21T12:02:00Z"), 23.44, 0.0), 0.6)
    }

    @Test
    fun `equinox noon height is 90 minus the latitude`() {
        assertEquals(50.0, SunPosition.elevationDegrees(at("2026-03-20T12:07:00Z"), 40.0, 0.0), 0.6)
    }

    @Test
    fun `mexico city sets around 18_05 local time in late december`() {
        // UTC-6: 17:45 local is still day, 18:25 is night.
        assertTrue(SunPosition.isUp(at("2026-12-27T23:45:00Z"), 19.4, -99.1))
        assertFalse(SunPosition.isUp(at("2026-12-28T00:25:00Z"), 19.4, -99.1))
    }

    @Test
    fun `southern and eastern places follow their own clock`() {
        // Sydney, UTC+11 in January: 14:00 and 23:00 local.
        assertTrue(SunPosition.isUp(at("2026-01-10T03:00:00Z"), -33.9, 151.2))
        assertFalse(SunPosition.isUp(at("2026-01-10T12:00:00Z"), -33.9, 151.2))
    }

    @Test
    fun `polar summers and winters never change`() {
        for (hour in 0..23) {
            val h = "%02d".format(hour)
            assertTrue(SunPosition.isUp(at("2026-06-21T$h:00:00Z"), 69.6, 18.9))
            assertFalse(SunPosition.isUp(at("2026-12-21T$h:00:00Z"), 69.6, 18.9))
        }
    }
}
