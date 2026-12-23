package com.example.media

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import com.example.MainActivity
import com.example.R

/**
 * Android 13+ builds system media controls from MediaSession playback actions rather than
 * the custom Notification.Action list. Keep the three transport controls available; the
 * controller uses its in-app queue first and page-native YouTube controls as a fallback.
 */
internal object BrowserMediaSessionActionPolicy {
    fun actionsFor(state: BrowserMediaUiState): Long =
        PlaybackState.ACTION_PLAY or
            PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SKIP_TO_PREVIOUS or
            PlaybackState.ACTION_SKIP_TO_NEXT or
            (if (state.supportsSeek) PlaybackState.ACTION_SEEK_TO else 0L)
}

/**
 * Foreground MediaPlayback service publishing platform MediaSession & lock-screen controls
 * synced with BrowserMediaController (no extra dependencies required).
 */
class BrowserMediaService : Service() {

    private var mediaSession: MediaSession? = null
    private var playbackWakeLock: PowerManager.WakeLock? = null
    private var playbackWifiLock: WifiManager.WifiLock? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        mediaSession = MediaSession(this, "TrueSeekrMediaSession").apply {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                @Suppress("DEPRECATION")
                setFlags(
                    MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or
                        MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS,
                )
            }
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
                releasePlaybackLocks()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
        }

        val state = controller.state.value
        if (!state.isActive) {
            releasePlaybackLocks()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        syncPlaybackLocks(keepAwake = state.isPlaying)
        updateSession(state)
        val notification = buildNotification(state)
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            START_STICKY
        } catch (err: Throwable) {
            Log.w(TAG, "Unable to start media foreground service", err)
            releasePlaybackLocks()
            stopSelf()
            START_NOT_STICKY
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        releasePlaybackLocks()
        mediaSession?.isActive = false
        mediaSession?.release()
        mediaSession = null
        super.onDestroy()
    }

    /** WebView HTML5 playback is not backed by Media3, so hold CPU & Wi-Fi locks only while playing. */
    private fun syncPlaybackLocks(keepAwake: Boolean) {
        if (keepAwake) {
            val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
            if (powerManager != null) {
                val wakeLock = playbackWakeLock ?: powerManager.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "$packageName:BrowserMediaPlayback",
                ).apply {
                    setReferenceCounted(false)
                }.also { playbackWakeLock = it }
                if (!wakeLock.isHeld) {
                    runCatching { wakeLock.acquire(WAKE_LOCK_TIMEOUT_MS) }
                        .onFailure { err -> Log.w(TAG, "Failed to acquire playback WakeLock", err) }
                }
            }
            val wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            if (wifiManager != null) {
                val wifiMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    @Suppress("DEPRECATION")
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                val wifiLock = playbackWifiLock ?: wifiManager.createWifiLock(
                    wifiMode,
                    "$packageName:BrowserMediaWifi",
                ).apply {
                    setReferenceCounted(false)
                }.also { playbackWifiLock = it }
                if (!wifiLock.isHeld) {
                    runCatching { wifiLock.acquire() }
                        .onFailure { err -> Log.w(TAG, "Failed to acquire playback WifiLock", err) }
                }
            }
        } else {
            releasePlaybackLocks()
        }
    }

    private fun releasePlaybackLocks() {
        playbackWakeLock?.let { lock ->
            if (lock.isHeld) {
                runCatching { lock.release() }
                    .onFailure { err -> Log.w(TAG, "Failed to release playback WakeLock", err) }
            }
        }
        playbackWifiLock?.let { lock ->
            if (lock.isHeld) {
                runCatching { lock.release() }
                    .onFailure { err -> Log.w(TAG, "Failed to release playback WifiLock", err) }
            }
        }
    }

    private fun updateSession(state: BrowserMediaUiState) {
        val session = mediaSession ?: return
        val metadata = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, state.title.ifBlank { getString(R.string.media_player_title) })
            .putString(MediaMetadata.METADATA_KEY_ARTIST, state.sourceHost)
            .putLong(MediaMetadata.METADATA_KEY_DURATION, state.durationMs)
            .build()
        session.setMetadata(metadata)

        val actions = BrowserMediaSessionActionPolicy.actionsFor(state)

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

        val previousPending = servicePendingIntent(ACTION_PREV, 1)
        val togglePending = servicePendingIntent(ACTION_TOGGLE, 2)
        val nextPending = servicePendingIntent(ACTION_NEXT, 3)

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        builder
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setSmallIcon(R.drawable.trueseekr)
            .setContentTitle(state.title.ifBlank { getString(R.string.media_player_title) })
            .setContentText(state.sourceHost.ifBlank { getString(R.string.app_name) })
            .setContentIntent(contentPending)
            .setDeleteIntent(servicePendingIntent(ACTION_STOP, 4))
            .setOngoing(state.isPlaying)
            .setOnlyAlertOnce(true)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, android.R.drawable.ic_media_previous),
                    getString(R.string.media_player_prev),
                    previousPending,
                ).build(),
            )
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(
                        this,
                        if (state.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                    ),
                    getString(if (state.isPlaying) R.string.media_player_pause else R.string.media_player_play),
                    togglePending,
                ).build(),
            )
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, android.R.drawable.ic_media_next),
                    getString(R.string.media_player_next),
                    nextPending,
                ).build(),
            )
        mediaSession?.sessionToken?.let { token ->
            builder.setStyle(
                Notification.MediaStyle()
                    .setMediaSession(token)
                    .setShowActionsInCompactView(0, 1, 2),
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
        private const val TAG = "BrowserMediaService"
        private const val WAKE_LOCK_TIMEOUT_MS = 4L * 60L * 60L * 1000L
        const val CHANNEL_ID = "trueseekr_media_playback"
        const val NOTIFICATION_ID = 4107
        const val ACTION_SYNC = "com.example.media.ACTION_SYNC"
        const val ACTION_TOGGLE = "com.example.media.ACTION_TOGGLE"
        const val ACTION_PREV = "com.example.media.ACTION_PREV"
        const val ACTION_NEXT = "com.example.media.ACTION_NEXT"
        const val ACTION_STOP = "com.example.media.ACTION_STOP"
    }
}
