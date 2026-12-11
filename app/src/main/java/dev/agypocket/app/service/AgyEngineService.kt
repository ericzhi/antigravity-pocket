package dev.agypocket.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import dev.agypocket.app.MainActivity

/**
 * Lightweight foreground service inspired by dsh-go's DshService:
 * gives the local engine a better chance to survive background restrictions, without
 * guaranteeing that Android or HyperOS will keep its process or network alive.
 */
class AgyEngineService : Service() {

    companion object {
        private const val CHANNEL_ID = "agy_engine_channel"
        private const val NOTIFICATION_ID = 1001
        private const val EXTRA_STATUS = "status_text"

        fun start(context: Context, statusText: String = "Antigravity 本地引擎运行中") {
            val intent = Intent(context, AgyEngineService::class.java).apply {
                putExtra(EXTRA_STATUS, statusText)
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, AgyEngineService::class.java))
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) { stopSelf(startId); return START_NOT_STICKY }
        val status = intent.getStringExtra(EXTRA_STATUS) ?: "Antigravity 本地引擎运行中"
        ensureChannel()
        startForeground(NOTIFICATION_ID, buildNotification(status))
        return START_NOT_STICKY
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Antigravity 引擎保活",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "帮助本地引擎在切到后台时继续运行"
                setShowBadge(false)
            }
            mgr.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(statusText: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setContentTitle("Antigravity Pocket")
            .setContentText(statusText)
            .setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setOngoing(true)
            .setContentIntent(pi)
            .build()
    }
}
