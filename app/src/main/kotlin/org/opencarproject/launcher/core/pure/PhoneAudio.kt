package org.opencarproject.launcher.core.pure

/**
 * Tells a phone's audio from the head unit's own players by the package of its media session. The phone's
 * music may come from the Android Auto / CarPlay receiver app or from the Bluetooth audio service.
 * ponytail: known names only (ZLink; AOSP's, Google's and other makers' Bluetooth packages).
 */
object PhoneAudio {

    private const val RECEIVER_PREFIX = "com.zjinnova."

    fun isFromPhone(packageName: String): Boolean =
        packageName.startsWith(RECEIVER_PREFIX) || packageName.contains("bluetooth", ignoreCase = true)
}
