package dev.tsnetandroid

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/**
 * Optional foreground service that keeps the embedded node alive while the
 * app is in the background. Android requires a visible notification for
 * foreground services; the title/text come from [TsnetClient.Config].
 *
 * The service itself owns no node state — [TsnetClient] starts/stops it
 * alongside the Go node when `Config.foregroundService` is true. It is
 * declared in the library manifest, so consumers need no extra setup
 * beyond requesting POST_NOTIFICATIONS on Android 13+ if they want the
 * notification to be visible.
 */
class TsnetForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val title = intent?.getStringExtra(EXTRA_TITLE) ?: "Tailscale"
        val text = intent?.getStringExtra(EXTRA_TEXT)
            ?: "Embedded Tailscale node is running"

        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID, "Tailscale connection",
                NotificationManager.IMPORTANCE_LOW,
            ).apply { setShowBadge(false) }
        )

        val notification: Notification =
            NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(title)
                .setContentText(text)
                .setOngoing(true)
                .setShowWhen(false)
                .setOnlyAlertOnce(true)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build()

        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(
                NOTIFICATION_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        return START_STICKY
    }

    companion object {
        private const val CHANNEL_ID = "tsnet"
        private const val NOTIFICATION_ID = 0x7473 // "ts"
        private const val EXTRA_TITLE = "dev.tsnetandroid.TITLE"
        private const val EXTRA_TEXT = "dev.tsnetandroid.TEXT"

        fun start(context: Context, title: String, text: String) {
            val intent = Intent(context, TsnetForegroundService::class.java)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_TEXT, text)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, TsnetForegroundService::class.java))
        }
    }
}
