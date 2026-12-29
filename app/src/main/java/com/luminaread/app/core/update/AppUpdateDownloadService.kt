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
 * 应用版本更新后台保活下载服务（v3.5.0 架构加固）：
 * - 仅在开始下载时调用 1 次 `startForegroundService` 晋升前台保活，后续进度刷新全部直连
 *   `NotificationManager.notify`，彻底消除 Android 12+ / HyperOS 高频重复 `startForegroundService`
 *   导致的后台异常杀进程或进度停滞；
 * - 切后台、锁屏、继续看书期间持续下载与断点续传，通知栏静默显示实时网速、MB 体积与快捷「取消」按钮。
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
                isServiceForegroundRunning = false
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
                val apkSha256 = intent.getStringExtra(EXTRA_APK_SHA256).orEmpty()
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
                        publishedAt = publishedAt,
                        apkSha256 = apkSha256
                    )
                    promoteForeground(buildProgressNotification(this, "正在下载 LuminaRead v$version", "正在优选国内加速线路…", 0))
                    isServiceForegroundRunning = true
                    AppServices.get(applicationContext).appUpdateManager.startBackgroundDownload(
                        release = release,
                        useMirrorFallback = useMirror,
                        alreadyInService = true
                    )
                } else {
                    // Android 8+ 由 PendingIntent.getForegroundService 拉起时必须先 promoteForeground 再退出，防止 ForegroundServiceDidNotStartInTimeException
                    promoteForeground(buildProgressNotification(this, "LuminaRead 更新", "正在结束任务…", 0))
                    isServiceForegroundRunning = false
                    stopForegroundCompat()
                    stopSelf()
                }
                return START_NOT_STICKY
            }
            else -> {
                val title = intent?.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "正在下载更新" }
                val content = intent?.getStringExtra(EXTRA_CONTENT).orEmpty().ifBlank { "后台下载中…" }
                val percent = (intent?.getIntExtra(EXTRA_PERCENT, 0) ?: 0).coerceIn(0, 100)
                promoteForeground(buildProgressNotification(this, title, content, percent))
                isServiceForegroundRunning = true
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        isServiceForegroundRunning = false
        stopForegroundCompat()
        super.onDestroy()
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

    companion object {
        const val CHANNEL_ID_PROGRESS = "lumina_app_update_progress"
        const val NOTIFICATION_ID_PROGRESS = 4201

        const val ACTION_START = "com.luminaread.app.action.START_APK_DOWNLOAD"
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
        const val EXTRA_APK_SHA256 = "extra_apk_sha256"
        const val EXTRA_HTML_URL = "extra_html_url"
        const val EXTRA_NOTES = "extra_notes"
        const val EXTRA_PUBLISHED_AT = "extra_published_at"
        const val EXTRA_USE_MIRROR = "extra_use_mirror"

        @Volatile
        private var isServiceForegroundRunning: Boolean = false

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

        private fun buildProgressNotification(
            context: Context,
            title: String,
            content: String,
            percent: Int
        ): Notification {
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(AppUpdateManager.EXTRA_OPEN_UPDATE_DIALOG, true)
            }
            val contentPending = PendingIntent.getActivity(
                context,
                2101,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val cancelIntent = Intent(context, AppUpdateDownloadService::class.java).apply {
                action = ACTION_CANCEL
            }
            val cancelPending = PendingIntent.getService(
                context,
                2102,
                cancelIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            return NotificationCompat.Builder(context, CHANNEL_ID_PROGRESS)
                .setSmallIcon(R.drawable.ic_notification_lumina)
                .setContentTitle(title)
                .setContentText(content)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setProgress(100, percent.coerceIn(0, 100), percent <= 0)
                .setContentIntent(contentPending)
                .addAction(0, "取消下载", cancelPending)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build()
        }

        /**
         * 仅在开启后台下载时调用 1 次：晋升前台保活服务。
         */
        fun startForegroundTracker(context: Context, title: String, content: String, percent: Int) {
            ensureProgressChannel(context)
            val intent = Intent(context, AppUpdateDownloadService::class.java).apply {
                action = ACTION_START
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

        /**
         * 高频进度刷新：直接通过 NotificationManager 静默更新通知，避免重复触发 startForegroundService 限制。
         */
        fun updateProgress(context: Context, title: String, content: String, percent: Int) {
            ensureProgressChannel(context)
            if (!isServiceForegroundRunning) {
                startForegroundTracker(context, title, content, percent)
                return
            }
            runCatching {
                val nm = context.getSystemService(NotificationManager::class.java) ?: return
                nm.notify(
                    NOTIFICATION_ID_PROGRESS,
                    buildProgressNotification(context, title, content, percent)
                )
            }
        }

        fun stop(context: Context) {
            isServiceForegroundRunning = false
            runCatching {
                val nm = context.getSystemService(NotificationManager::class.java)
                nm?.cancel(NOTIFICATION_ID_PROGRESS)
            }
            // 使用 stopService 替代 startService(ACTION_STOP)，彻底根治 Android 12+ 后台限制导致下载完成通知永久卡死
            runCatching {
                context.stopService(Intent(context, AppUpdateDownloadService::class.java))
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
            putExtra(EXTRA_APK_SHA256, release.apkSha256)
            putExtra(EXTRA_HTML_URL, release.htmlUrl)
            putExtra(EXTRA_NOTES, release.releaseNotes)
            putExtra(EXTRA_PUBLISHED_AT, release.publishedAt)
            putExtra(EXTRA_USE_MIRROR, useMirrorFallback)
        }
    }
}
