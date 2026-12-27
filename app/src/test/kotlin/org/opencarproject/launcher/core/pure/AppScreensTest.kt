package org.opencarproject.launcher.core.pure

import org.junit.Assert.assertEquals
import org.junit.Test

class AppScreensTest {

    @Test
    fun `class names read as words`() {
        assertEquals("Offline Maps", AppScreens.words("com.maps.ui.OfflineMapsActivity"))
        assertEquals("GPS Status", AppScreens.words("com.maps.GPSStatus"))
        assertEquals("Wifi Settings", AppScreens.words("com.android.settings.Settings\$WifiSettingsActivity"))
        assertEquals("Activity", AppScreens.words("com.maps.Activity"))
        assertEquals("car mode", AppScreens.words("car_mode"))
    }

    @Test
    fun `a screen's own label wins, unless it says nothing`() {
        val screens = AppScreens.named(
            "Maps",
            listOf(
                "maps/maps.SettingsActivity" to "Settings",
                "maps/maps.OfflineActivity" to "Maps",
                "maps/maps.VoiceActivity" to "",
                "maps/maps.OneActivity" to "Same",
                "maps/maps.TwoActivity" to "Same",
            ),
        )
        assertEquals(listOf("Offline", "One", "Settings", "Two", "Voice"), screens.map { it.title })
        assertEquals("maps.OfflineActivity", screens.first().technicalName)
    }
}
