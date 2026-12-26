package com.luminaread.app.core.update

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
import com.luminaread.app.viewmodel.AppServices

/**
 * 应用版本更新后台保活下载服务：
 * - 切后台、锁屏、继续看书期间持续下载 APK 不断流；
 * - 通知栏静默刷新实时进度与 MB 体积，附带快捷「取消」按钮；
 * - 也可直接响应「发现新版本」推送通知上的「后台下载」动作按钮。
 */
class AppUpdateDownloadService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureProgressChannel(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                AppServices.get(applicationContext).appUpdateManager.cancelBackgroundDownload()
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_STOP -> {
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START_FROM_NOTIFICATION -> {
                val version = intent.getStringExtra(EXTRA_VERSION).orEmpty()
                val tag = intent.getStringExtra(EXTRA_TAG).orEmpty().ifBlank { "v$version" }
                val apkUrl = intent.getStringExtra(EXTRA_APK_URL).orEmpty()
                val apkName = intent.getStringExtra(EXTRA_APK_NAME).orEmpty()
                val apkSize = intent.getLongExtra(EXTRA_APK_SIZE, 0L)
                val htmlUrl = intent.getStringExtra(EXTRA_HTML_URL).orEmpty()
                val notes = intent.getStringExtra(EXTRA_NOTES).orEmpty()
                val publishedAt = intent.getStringExtra(EXTRA_PUBLISHED_AT).orEmpty()
                val useMirror = intent.getBooleanExtra(EXTRA_USE_MIRROR, true)
                if (apkUrl.isNotBlank()) {
                    val release = AppReleaseInfo(
                        versionName = version,
                        tagName = tag,
                        releaseNotes = notes,
                        htmlUrl = htmlUrl,
                        apkDownloadUrl = apkUrl,
                        apkFileName = apkName,
                        apkSizeBytes = apkSize,
                        publishedAt = publishedAt
                    )
                    promoteForeground(buildProgressNotification("正在下载 LuminaRead v$version", "准备连接镜像…", 0))
                    AppServices.get(applicationContext).appUpdateManager.startBackgroundDownload(
                        release = release,
                        useMirrorFallback = useMirror,
                        alreadyInService = true
                    )
                } else {
                    stopForegroundCompat()
                    stopSelf()
                }
                return START_NOT_STICKY
            }
            else -> {
                val title = intent?.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "正在下载更新" }
                val content = intent?.getStringExtra(EXTRA_CONTENT).orEmpty().ifBlank { "后台下载中…" }
                val percent = (intent?.getIntExtra(EXTRA_PERCENT, 0) ?: 0).coerceIn(0, 100)
                promoteForeground(buildProgressNotification(title, content, percent))
            }
        }
        return START_NOT_STICKY
    }

    private fun promoteForeground(notification: Notification) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID_PROGRESS,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(NOTIFICATION_ID_PROGRESS, notification)
            }
        }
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

    private fun buildProgressNotification(
        title: String,
        content: String,
        percent: Int
    ): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(AppUpdateManager.EXTRA_OPEN_UPDATE_DIALOG, true)
        }
        val contentPending = PendingIntent.getActivity(
            this,
            2101,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val cancelIntent = Intent(this, AppUpdateDownloadService::class.java).apply {
            action = ACTION_CANCEL
        }
        val cancelPending = PendingIntent.getService(
            this,
            2102,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID_PROGRESS)
            .setSmallIcon(R.drawable.ic_notification_lumina)
            .setContentTitle(title)
            .setContentText(content)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setProgress(100, percent, percent <= 0)
            .setContentIntent(contentPending)
            .addAction(0, "取消下载", cancelPending)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    companion object {
        const val CHANNEL_ID_PROGRESS = "lumina_app_update_progress"
        const val NOTIFICATION_ID_PROGRESS = 4201

        const val ACTION_UPDATE = "com.luminaread.app.action.UPDATE_APK_PROGRESS"
        const val ACTION_START_FROM_NOTIFICATION = "com.luminaread.app.action.START_APK_FROM_NOTIF"
        const val ACTION_CANCEL = "com.luminaread.app.action.CANCEL_APK_DOWNLOAD"
        const val ACTION_STOP = "com.luminaread.app.action.STOP_APK_DOWNLOAD"

        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_CONTENT = "extra_content"
        const val EXTRA_PERCENT = "extra_percent"
        const val EXTRA_VERSION = "extra_version"
        const val EXTRA_TAG = "extra_tag"
        const val EXTRA_APK_URL = "extra_apk_url"
        const val EXTRA_APK_NAME = "extra_apk_name"
        const val EXTRA_APK_SIZE = "extra_apk_size"
        const val EXTRA_HTML_URL = "extra_html_url"
        const val EXTRA_NOTES = "extra_notes"
        const val EXTRA_PUBLISHED_AT = "extra_published_at"
        const val EXTRA_USE_MIRROR = "extra_use_mirror"

        fun ensureProgressChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(NotificationManager::class.java) ?: return
                if (nm.getNotificationChannel(CHANNEL_ID_PROGRESS) == null) {
                    val ch = NotificationChannel(
                        CHANNEL_ID_PROGRESS,
                        "应用更新后台下载",
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description = "显示新版本安装包的后台下载进度"
                        setShowBadge(false)
                    }
                    nm.createNotificationChannel(ch)
                }
            }
        }

        fun updateProgress(context: Context, title: String, content: String, percent: Int) {
            val intent = Intent(context, AppUpdateDownloadService::class.java).apply {
                action = ACTION_UPDATE
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_CONTENT, content)
                putExtra(EXTRA_PERCENT, percent)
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
                val intent = Intent(context, AppUpdateDownloadService::class.java).apply {
                    action = ACTION_STOP
                }
                context.startService(intent)
            }
        }

        fun buildStartFromNotificationIntent(
            context: Context,
            release: AppReleaseInfo,
            useMirrorFallback: Boolean
        ): Intent = Intent(context, AppUpdateDownloadService::class.java).apply {
            action = ACTION_START_FROM_NOTIFICATION
            putExtra(EXTRA_VERSION, release.versionName)
            putExtra(EXTRA_TAG, release.tagName)
            putExtra(EXTRA_APK_URL, release.apkDownloadUrl)
            putExtra(EXTRA_APK_NAME, release.apkFileName)
            putExtra(EXTRA_APK_SIZE, release.apkSizeBytes)
            putExtra(EXTRA_HTML_URL, release.htmlUrl)
            putExtra(EXTRA_NOTES, release.releaseNotes)
            putExtra(EXTRA_PUBLISHED_AT, release.publishedAt)
            putExtra(EXTRA_USE_MIRROR, useMirrorFallback)
        }
    }
}
