package com.ouruniverse.twohearts

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat

/**
 * Native remote-agent lifecycle foundation.
 *
 * This service currently provides an explicit, user-started foreground lifecycle only.
 * It does not expose a network listener or remote-control API yet.
 */
class NativeRemoteAgentService : Service() {
    override fun onCreate() {
        super.onCreate()
        isRunning = true
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                isRunning = false
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
        }
        startForeground(NOTIFICATION_ID, buildNotification())
        isRunning = true
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Deyandary Remote Access",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Menunjukkan bahwa layanan perangkat Deyandary sedang aktif."
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("Deyandary Device Agent aktif")
            .setContentText("Perangkat siap untuk tahap pairing. Belum menerima kendali jarak jauh.")
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()

    companion object {
        const val ACTION_START = "com.ouruniverse.twohearts.remote.START"
        const val ACTION_STOP = "com.ouruniverse.twohearts.remote.STOP"
        private const val CHANNEL_ID = "deyandary_remote_agent"
        private const val NOTIFICATION_ID = 8201

        @Volatile
        var isRunning: Boolean = false
            private set

        fun start(context: Context) {
            val intent = Intent(context, NativeRemoteAgentService::class.java).setAction(ACTION_START)
            androidx.core.content.ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, NativeRemoteAgentService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }
    }
}
