package com.luminaread.app.core.source

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.luminaread.app.MainActivity
import com.luminaread.app.R

/**
 * 离线下载与打包前台保活服务：
 * 切后台或锁屏时保持协程不断流，并在通知栏显示实时章节进度与快捷取消按钮。
 */
class DownloadForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                onCancelCallback?.invoke()
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_STOP -> {
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                val title = intent?.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "离线下载任务" }
                val content = intent?.getStringExtra(EXTRA_CONTENT).orEmpty()
                val current = intent?.getIntExtra(EXTRA_CURRENT, 0) ?: 0
                val total = intent?.getIntExtra(EXTRA_TOTAL, 0) ?: 0
                val notification = buildNotification(title, content, current, total)
                runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        startForeground(
                            NOTIFICATION_ID,
                            notification,
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                        )
                    } else {
                        startForeground(NOTIFICATION_ID, notification)
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopForegroundCompat()
        super.onDestroy()
    }

    private fun stopForegroundCompat() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    "离线书籍下载",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "显示离线缓存章节与打包导出进度"
                    setShowBadge(false)
                }
                nm.createNotificationChannel(ch)
            }
        }
    }

    private fun buildNotification(
        title: String,
        content: String,
        current: Int,
        total: Int
    ): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPi = PendingIntent.getActivity(
            this,
            2001,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val cancelIntent = Intent(this, DownloadForegroundService::class.java).apply {
            action = ACTION_CANCEL
        }
        val cancelPi = PendingIntent.getService(
            this,
            2002,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_lumina)
            .setContentTitle(title)
            .setContentText(content.ifBlank { "准备中..." })
            .setContentIntent(contentPi)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .addAction(0, "取消", cancelPi)
        if (total > 0) {
            builder.setProgress(total, current.coerceIn(0, total), false)
        } else {
            builder.setProgress(0, 0, true)
        }
        return builder.build()
    }

    companion object {
        private const val CHANNEL_ID = "lumina_offline_download"
        private const val NOTIFICATION_ID = 4102
        private const val ACTION_UPDATE = "com.luminaread.app.action.DOWNLOAD_UPDATE"
        private const val ACTION_STOP = "com.luminaread.app.action.DOWNLOAD_STOP"
        private const val ACTION_CANCEL = "com.luminaread.app.action.DOWNLOAD_CANCEL"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_CONTENT = "content"
        private const val EXTRA_CURRENT = "current"
        private const val EXTRA_TOTAL = "total"

        @Volatile
        private var onCancelCallback: (() -> Unit)? = null

        @Volatile
        private var lastPushMs: Long = 0L

        fun bindCancelCallback(callback: () -> Unit) {
            onCancelCallback = callback
        }

        fun updateProgress(
            context: Context,
            title: String,
            content: String,
            current: Int,
            total: Int,
            force: Boolean = false
        ) {
            val now = System.currentTimeMillis()
            if (!force && now - lastPushMs < 650L && current < total) return
            lastPushMs = now
            val intent = Intent(context, DownloadForegroundService::class.java).apply {
                action = ACTION_UPDATE
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_CONTENT, content)
                putExtra(EXTRA_CURRENT, current)
                putExtra(EXTRA_TOTAL, total)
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
            lastPushMs = 0L
            // 使用 stopService 避免 Android 8-14 后台 startService 限制与 ForegroundServiceDidNotStartInTimeException
            runCatching { context.stopService(Intent(context, DownloadForegroundService::class.java)) }
        }
    }
}
