package com.example.media

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.webkit.WebView
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Locale
import kotlin.math.abs

enum class MediaPlaybackStatus {
    IDLE,
    LOADING,
    PLAYING,
    PAUSED,
    ENDED,
    ERROR,
}

data class MediaQueueItem(
    val id: String,
    val title: String,
    val sourceHost: String,
    val sourceUrl: String,
    val sourceTabId: Long,
    val isVideo: Boolean = false,
    val durationMs: Long = 0L,
)

data class BrowserMediaUiState(
    val status: MediaPlaybackStatus = MediaPlaybackStatus.IDLE,
    val title: String = "",
    val sourceHost: String = "",
    val sourceUrl: String = "",
    val sourceTabId: Long? = null,
    val isVideo: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val supportsSeek: Boolean = true,
    val isDrmOrLimited: Boolean = false,
    val errorMessage: String = "",
    val queue: List<MediaQueueItem> = emptyList(),
    val currentQueueIndex: Int = -1,
    val autoDetectEnabled: Boolean = true,
    val backgroundPlaybackEnabled: Boolean = true,
    val showMiniControls: Boolean = true,
    val isExpandedSheetOpen: Boolean = false,
) {
    val isActive: Boolean
        get() = status == MediaPlaybackStatus.PLAYING ||
            status == MediaPlaybackStatus.PAUSED ||
            status == MediaPlaybackStatus.LOADING

    val isPlaying: Boolean
        get() = status == MediaPlaybackStatus.PLAYING

    val canSkipPrevious: Boolean
        get() = currentQueueIndex > 0

    val canSkipNext: Boolean
        get() = currentQueueIndex >= 0 && currentQueueIndex < queue.lastIndex

    val progressFraction: Float
        get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
}

/**
 * Tab-independent controller coordinating browser HTML5 media playback, queue state,
 * audio focus, and foreground MediaSession notifications.
 *
 * NOTE: Standard HTML5 <audio>/<video> elements are controllable via JS evaluation.
 * DRM-protected (Widevine) or restricted cross-origin iframe / custom MSE players remain
 * governed by Android WebView security boundaries.
 */
class BrowserMediaController(
    context: Context? = null,
) {
    private val appContext = context?.applicationContext
    private val audioManager = appContext?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var focusRequest: AudioFocusRequest? = null
    private var webViewProvider: ((Long) -> WebView?)? = null
    @Volatile
    private var backgroundPlaybackRequested = false

    private val _state = MutableStateFlow(BrowserMediaUiState())
    val state: StateFlow<BrowserMediaUiState> = _state.asStateFlow()

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS -> if (_state.value.isPlaying) {
                pause()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                val current = _state.value
                // Some Android builds deliver a transient focus change while the launcher is
                // taking over. Do not translate that lifecycle transition into a WebView pause
                // when the user explicitly enabled background playback.
                if (current.isPlaying &&
                    !(backgroundPlaybackRequested && current.backgroundPlaybackEnabled)
                ) {
                    pause()
                }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                // Intentionally do not auto-resume without user action unless needed
            }
        }
    }

    fun attachWebViewProvider(provider: (Long) -> WebView?) {
        webViewProvider = provider
    }

    fun openExpandedSheet() {
        _state.update { it.copy(isExpandedSheetOpen = true) }
    }

    fun closeExpandedSheet() {
        _state.update { it.copy(isExpandedSheetOpen = false) }
    }

    /** Called while the Activity is still visible, immediately before the user leaves the app. */
    fun onHostActivityLeaving() {
        val current = _state.value
        if (current.isPlaying && current.backgroundPlaybackEnabled) {
            backgroundPlaybackRequested = true
            requestAudioFocus()
            syncService()
        }
    }

    /** Clears the background guard only after the browser Activity is visible again. */
    fun onHostActivityReturned() {
        backgroundPlaybackRequested = false
    }

    fun applyPreferences(
        autoDetect: Boolean,
        backgroundPlayback: Boolean,
        showMiniControls: Boolean,
    ) {
        _state.update {
            it.copy(
                autoDetectEnabled = autoDetect,
                backgroundPlaybackEnabled = backgroundPlayback,
                showMiniControls = showMiniControls,
            )
        }
        syncService()
    }

    fun onMediaDetected(
        tabId: Long,
        title: String,
        sourceUrl: String,
        sourceHost: String,
        isVideo: Boolean,
        isPlaying: Boolean,
        positionMs: Long,
        durationMs: Long,
        isDrmOrLimited: Boolean = false,
    ) {
        if (!_state.value.autoDetectEnabled) return
        val previous = _state.value
        // Preserve a playing source when another tab only exposes a paused preview.
        if (previous.isPlaying && previous.sourceTabId != null && previous.sourceTabId != tabId && !isPlaying) return
        if (isPlaying && previous.isPlaying && previous.sourceTabId != null && previous.sourceTabId != tabId) {
            evalOnTab(previous.sourceTabId, mediaElementCommand("m.pause();"))
        }
        val cleanTitle = title.trim().ifBlank { sourceHost.ifBlank { "Media" } }
        val preserveBackgroundPlayback = backgroundPlaybackRequested &&
            previous.backgroundPlaybackEnabled &&
            previous.isPlaying &&
            previous.sourceTabId == tabId &&
            previous.sourceUrl == sourceUrl &&
            !isPlaying
        val newStatus = if (isPlaying || preserveBackgroundPlayback) {
            MediaPlaybackStatus.PLAYING
        } else {
            MediaPlaybackStatus.PAUSED
        }
        if (isPlaying && (!previous.isPlaying || previous.sourceTabId != tabId)) requestAudioFocus()

        _state.update { cur ->
            val itemId = "$tabId|$sourceUrl"
            val updatedQueue = if (cur.queue.none { it.id == itemId }) {
                (cur.queue + MediaQueueItem(
                    id = itemId,
                    title = cleanTitle,
                    sourceHost = sourceHost,
                    sourceUrl = sourceUrl,
                    sourceTabId = tabId,
                    isVideo = isVideo,
                    durationMs = durationMs.coerceAtLeast(0L),
                )).takeLast(30)
            } else {
                cur.queue.map { item ->
                    if (item.id == itemId) {
                        item.copy(
                            title = cleanTitle,
                            durationMs = durationMs.coerceAtLeast(item.durationMs),
                        )
                    } else {
                        item
                    }
                }
            }
            val queueIdx = updatedQueue.indexOfFirst { it.id == itemId }
            cur.copy(
                status = if (
                    preserveBackgroundPlayback &&
                    cur.sourceTabId == tabId &&
                    cur.sourceUrl == sourceUrl
                ) MediaPlaybackStatus.PLAYING else newStatus,
                title = cleanTitle,
                sourceHost = sourceHost,
                sourceUrl = sourceUrl,
                sourceTabId = tabId,
                isVideo = isVideo,
                // Hidden-page probes can briefly report an old/zero position as well as paused.
                positionMs = if (preserveBackgroundPlayback) {
                    maxOf(cur.positionMs, positionMs.coerceAtLeast(0L))
                } else {
                    positionMs.coerceAtLeast(0L)
                },
                durationMs = durationMs.coerceAtLeast(0L),
                supportsSeek = durationMs > 0L && !isDrmOrLimited,
                isDrmOrLimited = isDrmOrLimited,
                errorMessage = "",
                queue = updatedQueue,
                currentQueueIndex = queueIdx,
            )
        }
        if (previous.status != _state.value.status ||
            previous.sourceTabId != _state.value.sourceTabId ||
            previous.title != _state.value.title ||
            abs(previous.positionMs - _state.value.positionMs) >= 4_000L ||
            previous.durationMs != _state.value.durationMs
        ) syncService()
    }

    /** Stops advertising playback only when a missing media element is confirmed in the foreground. */
    fun onMediaUnavailable(tabId: Long) {
        val current = _state.value
        if (current.sourceTabId != tabId || !current.isActive) return

        // WebView/YouTube can temporarily stop exposing its media element as Android backgrounds
        // the Activity. Keep the source and MediaSession so the lock-screen Resume action remains
        // available; a later user-initiated play can still target the retained WebView.
        if (backgroundPlaybackRequested && current.backgroundPlaybackEnabled) {
            // A backgrounded WebView can temporarily stop answering DOM probes while its HTML5
            // media pipeline continues playing. Do not publish PAUSED or release audio focus here:
            // the foreground media service must retain PLAYING state and its playback wake lock
            // until the Activity returns and a real foreground probe can confirm playback state.
            syncService()
            return
        }

        abandonAudioFocus()
        _state.update {
            it.copy(
                status = MediaPlaybackStatus.ENDED,
                sourceTabId = null,
                positionMs = 0L,
                durationMs = 0L,
                supportsSeek = false,
            )
        }
        syncService()
    }

    fun play() {
        val cur = _state.value
        val tabId = cur.sourceTabId ?: return
        requestAudioFocus()
        evalOnTab(tabId, mediaElementCommand("m.play().catch(function(){});"))
        _state.update { it.copy(status = MediaPlaybackStatus.PLAYING, errorMessage = "") }
        syncService()
    }

    fun pause() {
        val cur = _state.value
        val tabId = cur.sourceTabId
        if (tabId != null) {
            evalOnTab(tabId, mediaElementCommand("m.pause();"))
        }
        _state.update {
            if (it.status == MediaPlaybackStatus.PLAYING || it.status == MediaPlaybackStatus.LOADING) {
                it.copy(status = MediaPlaybackStatus.PAUSED)
            } else {
                it
            }
        }
        syncService()
    }

    fun togglePlayPause() {
        if (_state.value.isPlaying) pause() else play()
    }

    fun seekTo(positionMs: Long) {
        val cur = _state.value
        val clamped = if (cur.durationMs > 0L) positionMs.coerceIn(0L, cur.durationMs) else positionMs.coerceAtLeast(0L)
        val tabId = cur.sourceTabId
        if (tabId != null && cur.supportsSeek) {
            val sec = clamped / 1000.0
            evalOnTab(tabId, mediaElementCommand("if(isFinite(m.duration)){m.currentTime=$sec;}"))
        }
        _state.update { it.copy(positionMs = clamped) }
        syncService()
    }

    fun setSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        val tabId = _state.value.sourceTabId
        if (tabId != null) {
            evalOnTab(tabId, mediaElementCommand("m.playbackRate=$clamped;"))
        }
        _state.update { it.copy(playbackSpeed = clamped) }
    }

    fun skipNext() {
        val cur = _state.value
        if (!cur.canSkipNext) return
        val nextIdx = cur.currentQueueIndex + 1
        playQueueItemAt(nextIdx)
    }

    fun skipPrevious() {
        val cur = _state.value
        if (!cur.canSkipPrevious) return
        val prevIdx = cur.currentQueueIndex - 1
        playQueueItemAt(prevIdx)
    }

    fun playQueueItemAt(index: Int) {
        val cur = _state.value
        val item = cur.queue.getOrNull(index) ?: return
        _state.update {
            it.copy(
                title = item.title,
                sourceHost = item.sourceHost,
                sourceUrl = item.sourceUrl,
                sourceTabId = item.sourceTabId,
                isVideo = item.isVideo,
                positionMs = 0L,
                durationMs = item.durationMs,
                currentQueueIndex = index,
                status = MediaPlaybackStatus.PLAYING,
                errorMessage = "",
            )
        }
        play()
    }

    fun setError(message: String) {
        _state.update {
            it.copy(
                status = MediaPlaybackStatus.ERROR,
                errorMessage = message.take(200),
            )
        }
        syncService()
    }

    fun stop() {
        backgroundPlaybackRequested = false
        val tabId = _state.value.sourceTabId
        if (tabId != null) {
            evalOnTab(tabId, mediaElementCommand("m.pause();"))
        }
        abandonAudioFocus()
        _state.update {
            it.copy(
                status = MediaPlaybackStatus.IDLE,
                title = "",
                sourceHost = "",
                sourceUrl = "",
                sourceTabId = null,
                positionMs = 0L,
                durationMs = 0L,
                errorMessage = "",
                isExpandedSheetOpen = false,
            )
        }
        syncService()
    }

    private fun mediaElementCommand(command: String): String = """
        (function(){
            var list=Array.prototype.slice.call(document.querySelectorAll('video,audio'));
            var m=list.find(function(x){return !x.paused&&!x.ended;})||
                  list.find(function(x){return x.readyState>0&&!!(x.currentSrc||x.src);})||list[0];
            if(m){try{$command}catch(e){}}
        })();
    """.trimIndent()

    private fun evalOnTab(tabId: Long, script: String) {
        val view = webViewProvider?.invoke(tabId) ?: return
        view.post {
            try {
                view.evaluateJavascript(script, null)
            } catch (_: Throwable) {
            }
        }
    }

    private fun requestAudioFocus() {
        val am = audioManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build(),
                    )
                    .setOnAudioFocusChangeListener(focusChangeListener)
                    .build()
                    .also { focusRequest = it }
                am.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(focusChangeListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
            }
        } catch (_: Throwable) {
        }
    }

    private fun abandonAudioFocus() {
        val am = audioManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                focusRequest?.let { am.abandonAudioFocusRequest(it) }
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(focusChangeListener)
            }
        } catch (_: Throwable) {
        }
    }

    private fun syncService() {
        val ctx = appContext ?: return
        val cur = _state.value
        try {
            val intent = Intent(ctx, BrowserMediaService::class.java)
            if (cur.isActive && cur.backgroundPlaybackEnabled) {
                intent.action = BrowserMediaService.ACTION_SYNC
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    ctx.startForegroundService(intent)
                } else {
                    ctx.startService(intent)
                }
            } else {
                ctx.stopService(intent)
            }
        } catch (_: Throwable) {
        }
    }

    companion object {
        val SPEED_OPTIONS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)

        @Volatile
        private var sharedInstance: BrowserMediaController? = null

        fun getInstance(context: Context): BrowserMediaController {
            return sharedInstance ?: synchronized(this) {
                sharedInstance ?: BrowserMediaController(context).also { sharedInstance = it }
            }
        }

        fun formatTimeMs(ms: Long): String {
            val totalSec = (ms.coerceAtLeast(0L)) / 1000L
            val h = totalSec / 3600L
            val m = (totalSec % 3600L) / 60L
            val s = totalSec % 60L
            return if (h > 0L) {
                String.format(Locale.US, "%d:%02d:%02d", h, m, s)
            } else {
                String.format(Locale.US, "%d:%02d", m, s)
            }
        }

        /**
         * JavaScript snippet injected on demand to inspect the active page's primary HTML5
         * <video>/<audio> element. Does not bypass DRM or cross-origin iframe security boundaries.
         */
        fun buildProbeScript(): String = """
            (function(){
                var list=Array.prototype.slice.call(document.querySelectorAll('video,audio'));
                if(!list.length) return JSON.stringify({found:false});
                var playing=list.filter(function(x){return !x.paused&&!x.ended;});
                var ready=list.filter(function(x){return x.readyState>0||!!(x.currentSrc||x.src);});
                // Prefer audible active video first (including MSE/blob-backed YouTube video),
                // then other active media, then a ready video/audio element.
                var el=playing.find(function(x){return x.tagName.toLowerCase()==='video'&&!x.muted;})||
                       playing.find(function(x){return !x.muted;})||
                       playing[0]||
                       ready.find(function(x){return x.tagName.toLowerCase()==='video';})||
                       ready[0]||list[0];
                if(!el) return JSON.stringify({found:false});
                var dur=isFinite(el.duration)?Math.round(el.duration*1000):0;
                var pos=isFinite(el.currentTime)?Math.round(el.currentTime*1000):0;
                var sessionTitle='';
                try {
                    sessionTitle=navigator.mediaSession&&navigator.mediaSession.metadata
                        ?(navigator.mediaSession.metadata.title||''):'';
                } catch(e) {}
                return JSON.stringify({
                    found:true,
                    isVideo:el.tagName.toLowerCase()==='video',
                    playing:!el.paused&&!el.ended,
                    title:sessionTitle||document.title||'',
                    posMs:pos,
                    durMs:dur,
                    readyState:el.readyState||0,
                    networkState:el.networkState||0,
                    currentSrc:el.currentSrc||el.src||'',
                    muted:!!el.muted,
                    drm:!!el.mediaKeys,
                    mediaCount:list.length
                });
            })();
        """.trimIndent()
    }
}
