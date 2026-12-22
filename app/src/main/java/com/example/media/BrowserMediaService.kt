package com.example.media

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import com.example.MainActivity
import com.example.R

/**
 * Foreground MediaPlayback service publishing platform MediaSession & lock-screen controls
 * synced with BrowserMediaController (no extra dependencies required).
 */
class BrowserMediaService : Service() {

    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        mediaSession = MediaSession(this, "TrueSeekrMediaSession").apply {
            // Publish transport controls to Android System UI, lock screen, and Bluetooth devices.
            setFlags(
                MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or
                    MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS,
            )
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() {
                    BrowserMediaController.getInstance(this@BrowserMediaService).play()
                }

                override fun onPause() {
                    BrowserMediaController.getInstance(this@BrowserMediaService).pause()
                }

                override fun onSkipToNext() {
                    BrowserMediaController.getInstance(this@BrowserMediaService).skipNext()
                }

                override fun onSkipToPrevious() {
                    BrowserMediaController.getInstance(this@BrowserMediaService).skipPrevious()
                }

                override fun onStop() {
                    BrowserMediaController.getInstance(this@BrowserMediaService).stop()
                }

                override fun onSeekTo(pos: Long) {
                    BrowserMediaController.getInstance(this@BrowserMediaService).seekTo(pos)
                }
            })
            isActive = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val controller = BrowserMediaController.getInstance(this)
        when (intent?.action) {
            ACTION_TOGGLE -> controller.togglePlayPause()
            ACTION_PREV -> controller.skipPrevious()
            ACTION_NEXT -> controller.skipNext()
            ACTION_STOP -> {
                controller.stop()
                stopSelf()
                return START_NOT_STICKY
            }
        }

        val state = controller.state.value
        if (!state.isActive) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        updateSession(state)
        val notification = buildNotification(state)
        startForeground(NOTIFICATION_ID, notification)
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        mediaSession?.isActive = false
        mediaSession?.release()
        mediaSession = null
        super.onDestroy()
    }

    private fun updateSession(state: BrowserMediaUiState) {
        val session = mediaSession ?: return
        val metadata = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, state.title.ifBlank { getString(R.string.media_player_title) })
            .putString(MediaMetadata.METADATA_KEY_ARTIST, state.sourceHost)
            .putLong(MediaMetadata.METADATA_KEY_DURATION, state.durationMs)
            .build()
        session.setMetadata(metadata)

        val actions = PlaybackState.ACTION_PLAY or
            PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_STOP or
            (if (state.canSkipPrevious) PlaybackState.ACTION_SKIP_TO_PREVIOUS else 0L) or
            (if (state.canSkipNext) PlaybackState.ACTION_SKIP_TO_NEXT else 0L) or
            (if (state.supportsSeek) PlaybackState.ACTION_SEEK_TO else 0L)

        val pbState = when (state.status) {
            MediaPlaybackStatus.PLAYING -> PlaybackState.STATE_PLAYING
            MediaPlaybackStatus.PAUSED -> PlaybackState.STATE_PAUSED
            MediaPlaybackStatus.LOADING -> PlaybackState.STATE_BUFFERING
            MediaPlaybackStatus.ERROR -> PlaybackState.STATE_ERROR
            else -> PlaybackState.STATE_STOPPED
        }

        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(actions)
                .setState(pbState, state.positionMs, state.playbackSpeed)
                .build(),
        )
    }

    private fun buildNotification(state: BrowserMediaUiState): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPending = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val togglePending = servicePendingIntent(ACTION_TOGGLE, 1)
        val stopPending = servicePendingIntent(ACTION_STOP, 2)

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        builder
            .setSmallIcon(R.drawable.trueseekr)
            .setContentTitle(state.title.ifBlank { getString(R.string.media_player_title) })
            .setContentText(state.sourceHost.ifBlank { getString(R.string.app_name) })
            .setContentIntent(contentPending)
            .setOngoing(state.isPlaying)
            .setOnlyAlertOnce(true)
            .addAction(
                Notification.Action.Builder(
                    null,
                    getString(if (state.isPlaying) R.string.media_player_pause else R.string.media_player_play),
                    togglePending,
                ).build(),
            )
            .addAction(
                Notification.Action.Builder(
                    null,
                    getString(R.string.media_player_stop),
                    stopPending,
                ).build(),
            )

        mediaSession?.sessionToken?.let { token ->
            builder.setStyle(
                Notification.MediaStyle()
                    .setMediaSession(token)
                    .setShowActionsInCompactView(0, 1),
            )
        }
        return builder.build()
    }

    private fun servicePendingIntent(action: String, reqCode: Int): PendingIntent {
        val i = Intent(this, BrowserMediaService::class.java).apply { this.action = action }
        return PendingIntent.getService(
            this,
            reqCode,
            i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.media_player_title),
                    NotificationManager.IMPORTANCE_LOW,
                )
                nm.createNotificationChannel(ch)
            }
        }
    }

    companion object {
        const val CHANNEL_ID = "trueseekr_media_playback"
        const val NOTIFICATION_ID = 4107
        const val ACTION_SYNC = "com.example.media.ACTION_SYNC"
        const val ACTION_TOGGLE = "com.example.media.ACTION_TOGGLE"
        const val ACTION_PREV = "com.example.media.ACTION_PREV"
        const val ACTION_NEXT = "com.example.media.ACTION_NEXT"
        const val ACTION_STOP = "com.example.media.ACTION_STOP"
    }
}
