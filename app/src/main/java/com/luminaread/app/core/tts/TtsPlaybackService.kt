package com.luminaread.app.core.tts

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.media.app.NotificationCompat.MediaStyle

/**
 * Foreground media playback service for audiobook TTS with `MediaSessionCompat`
 * notification controls (play/pause, previous/next sentence, stop).
 */
class TtsPlaybackService : Service() {

    private var mediaSession: MediaSessionCompat? = null
    private var noisyReceiverRegistered = false
    private val becomingNoisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && latestState.isPlaying) {
                actionCallback?.invoke(ACTION_PAUSE)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel(this)
        runCatching {
            ContextCompat.registerReceiver(
                this,
                becomingNoisyReceiver,
                IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            noisyReceiverRegistered = true
        }
        mediaSession = MediaSessionCompat(this, "LuminaReadTtsSession").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() {
                    actionCallback?.invoke(ACTION_PLAY)
                }

                override fun onPause() {
                    actionCallback?.invoke(ACTION_PAUSE)
                }

                override fun onSkipToNext() {
                    actionCallback?.invoke(ACTION_NEXT)
                }

                override fun onSkipToPrevious() {
                    actionCallback?.invoke(ACTION_PREV)
                }

                override fun onStop() {
                    actionCallback?.invoke(ACTION_STOP)
                }
            })
            isActive = true
        }
        activeInstance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        when (action) {
            ACTION_PLAY, ACTION_PAUSE, ACTION_NEXT, ACTION_PREV, ACTION_STOP -> {
                val cb = actionCallback
                if (cb == null) {
                    // 进程被系统回收后的僵尸通知点击：立即自我清理不挂起
                    stopForegroundAndSelf()
                    return START_NOT_STICKY
                }
                cb.invoke(action)
                if (action == ACTION_STOP) {
                    stopForegroundAndSelf()
                    return START_NOT_STICKY
                }
            }
            ACTION_UPDATE, null -> {
                val state = latestState
                val notification = buildNotification(state)
                if (state.isPlaying) {
                    runCatching {
                        val fgType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                        } else {
                            0
                        }
                        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgType)
                    }
                } else {
                    // 暂停态剥离前台锁定，允许用户在通知栏自由左滑清除，不再霸屏滑不走
                    runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH) }
                    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    nm.notify(NOTIFICATION_ID, notification)
                }
                updateMediaSession(state)
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        if (noisyReceiverRegistered) {
            runCatching { unregisterReceiver(becomingNoisyReceiver) }
            noisyReceiverRegistered = false
        }
        activeInstance = null
        mediaSession?.isActive = false
        mediaSession?.release()
        mediaSession = null
        super.onDestroy()
    }

    private fun updateFromState(state: TtsPlaybackState) {
        updateMediaSession(state)
        val notification = buildNotification(state)
        if (!state.isPlaying) {
            runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH) }
        }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, notification)
    }

    private fun updateMediaSession(state: TtsPlaybackState) {
        val session = mediaSession ?: return
        val metadata = MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, state.bookTitle.ifBlank { "阅境听书" })
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, state.chapterTitle.ifBlank { state.activeEngineLabel })
            .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_SUBTITLE, state.currentSentenceText.take(64))
            .build()
        session.setMetadata(metadata)

        val pbState = if (state.isPlaying) {
            PlaybackStateCompat.STATE_PLAYING
        } else {
            PlaybackStateCompat.STATE_PAUSED
        }
        val actions = PlaybackStateCompat.ACTION_PLAY or
            PlaybackStateCompat.ACTION_PAUSE or
            PlaybackStateCompat.ACTION_PLAY_PAUSE or
            PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
            PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
            PlaybackStateCompat.ACTION_STOP
        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(actions)
                .setState(pbState, PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, 1.0f)
                .build()
        )
    }

    private fun buildNotification(state: TtsPlaybackState): Notification {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            state.bookId?.takeIf { it.isNotBlank() }?.let { id ->
                putExtra(EXTRA_OPEN_TTS_BOOK_ID, id)
            }
        }
        val contentPi = launchIntent?.let {
            PendingIntent.getActivity(
                this,
                0,
                it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        val prevPi = serviceActionPendingIntent(ACTION_PREV, 10)
        val playPauseAction = if (state.isPlaying) ACTION_PAUSE else ACTION_PLAY
        val playPausePi = serviceActionPendingIntent(playPauseAction, 11)
        val nextPi = serviceActionPendingIntent(ACTION_NEXT, 12)
        val stopPi = serviceActionPendingIntent(ACTION_STOP, 13)

        val title = state.bookTitle.ifBlank { "阅境听书" }
        val subtitle = buildString {
            if (state.chapterTitle.isNotBlank()) append(state.chapterTitle)
            if (state.activeEngineLabel.isNotBlank()) {
                if (isNotEmpty()) append(" · ")
                append(state.activeEngineLabel)
            }
        }.ifBlank { "正在后台朗读" }

        val mediaStyle = MediaStyle()
            .setMediaSession(mediaSession?.sessionToken)
            .setShowActionsInCompactView(0, 1, 2)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setSubText(state.currentSentenceText.take(48).ifBlank { null })
            .setContentIntent(contentPi)
            .setOnlyAlertOnce(true)
            .setOngoing(state.isPlaying)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setStyle(mediaStyle)
            .addAction(android.R.drawable.ic_media_previous, "上一句", prevPi)
            .addAction(
                if (state.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (state.isPlaying) "暂停" else "播放",
                playPausePi
            )
            .addAction(android.R.drawable.ic_media_next, "下一句", nextPi)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "停止", stopPi)
            .build()
    }

    private fun serviceActionPendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, TtsPlaybackService::class.java).apply { this.action = action }
        return PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun stopForegroundAndSelf() {
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    companion object {
        const val EXTRA_OPEN_TTS_BOOK_ID = "com.luminaread.app.EXTRA_OPEN_TTS_BOOK_ID"
        const val CHANNEL_ID = "lumina_tts_playback"
        const val NOTIFICATION_ID = 4108

        const val ACTION_UPDATE = "com.luminaread.app.tts.UPDATE"
        const val ACTION_PLAY = "com.luminaread.app.tts.PLAY"
        const val ACTION_PAUSE = "com.luminaread.app.tts.PAUSE"
        const val ACTION_NEXT = "com.luminaread.app.tts.NEXT"
        const val ACTION_PREV = "com.luminaread.app.tts.PREV"
        const val ACTION_STOP = "com.luminaread.app.tts.STOP"

        @Volatile
        private var actionCallback: ((String) -> Unit)? = null

        @Volatile
        private var latestState: TtsPlaybackState = TtsPlaybackState()

        @Volatile
        private var activeInstance: TtsPlaybackService? = null

        fun bindCallback(callback: ((String) -> Unit)?) {
            actionCallback = callback
        }

        fun sync(context: Context, state: TtsPlaybackState) {
            latestState = state
            val instance = activeInstance
            if (instance != null) {
                instance.updateFromState(state)
                return
            }
            if (state.isPlaying) {
                val intent = Intent(context.applicationContext, TtsPlaybackService::class.java).apply {
                    action = ACTION_UPDATE
                }
                runCatching {
                    ContextCompat.startForegroundService(context.applicationContext, intent)
                }
            }
        }

        fun stop(context: Context) {
            val instance = activeInstance
            if (instance != null) {
                instance.stopForegroundAndSelf()
            } else {
                runCatching {
                    context.applicationContext.stopService(
                        Intent(context.applicationContext, TtsPlaybackService::class.java)
                    )
                }
            }
        }

        private fun ensureNotificationChannel(context: Context) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) != null) return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "有声听书播放控制",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "在通知栏显示听书进度与播放控制"
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }
}
