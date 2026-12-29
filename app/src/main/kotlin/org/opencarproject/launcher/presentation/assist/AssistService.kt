package org.opencarproject.launcher.presentation.assist

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import org.opencarproject.launcher.R
import org.opencarproject.launcher.presentation.LauncherActivity

/**
 * Keeps [DriverAssists] and the speed of the docked bar alive with GPS and sensors while another app
 * is in front: Android cuts both to apps in the background without a foreground service.
 */
class AssistService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.settings_assists), NotificationManager.IMPORTANCE_MIN),
        )
        val open = PendingIntent.getActivity(this, 0, Intent(this, LauncherActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.assist_running))
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
        // Android refuses it if Home was left, or the location permission taken away, a moment ago.
        runCatching { ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type) }
            .onSuccess { DriverAssists.start(applicationContext) }
            .onFailure {
                Log.w("OCP.Assist", "not allowed in the foreground", it)
                stopSelf()
            }
        // Restarted by the system it would have no GPS: Home starts it again.
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        DriverAssists.stop()
        super.onDestroy()
    }

    private companion object {
        const val CHANNEL = "driver_assists"
        const val NOTIFICATION_ID = 7002
    }
}
