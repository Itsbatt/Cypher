package com.cypher.music.playback

import android.util.Log
import com.cypher.music.model.AudioSourceType
import com.cypher.music.model.Track
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.PlayerConstants
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.YouTubePlayer
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.listeners.AbstractYouTubePlayerListener

/**
 * Encapsulates YouTube IFrame WebView player state, transition guards, retry logic,
 * and progress/state callbacks independently of ExoPlayer and queue orchestration.
 */
internal class IFramePlaybackController(
    private val getCurrentTrack: () -> Track?,
    private val getState: () -> PlayerState,
    private val isExoOwningAudio: () -> Boolean,
    private val getLastSeekTimestamp: () -> Long,
    private val getMasterVolume: () -> Float,
    private val onPlayingStarted: () -> Unit,
    private val onPaused: () -> Unit,
    private val onBuffering: () -> Unit,
    private val onVideoCued: () -> Unit,
    private val onEnded: () -> Unit,
    private val onPositionSeconds: (Float) -> Unit,
    private val onDurationSeconds: (Float) -> Unit,
    private val onErrorFallbackToExo: (Track, String, PlayerConstants.PlayerError) -> Unit,
    private val onLoadFailed: (Track, String) -> Unit
) {
    private var youTubePlayer: YouTubePlayer? = null
    private var attachedYouTubePlayer: YouTubePlayer? = null
    private var pendingYouTubeVideoId: String? = null
    private var pendingYouTubeStartSeconds: Float = 0f

    @Volatile
    var requestedYouTubeVideoId: String? = null
        private set

    @Volatile
    var loadedYouTubeVideoId: String? = null
        private set

    @Volatile
    var userPausedDuringLoad: Boolean = false

    @Volatile
    var hasStartedPlayingCurrentTrack: Boolean = false
        private set

    var ignoredPauseRecoveries: Int = 0
        private set

    var iframeRetryTrackId: String? = null

    @Volatile
    var lastSecondReportAt: Long = 0L
        private set

    val isAttached: Boolean
        get() = youTubePlayer != null

    fun shouldIgnorePause(): Boolean =
        TrackTransitionGuard.shouldIgnorePause(
            loadedVideoId = loadedYouTubeVideoId,
            requestedVideoId = requestedYouTubeVideoId,
            userPaused = userPausedDuringLoad
        )

    fun resetForNewTrack(videoId: String? = null) {
        userPausedDuringLoad = false
        hasStartedPlayingCurrentTrack = false
        ignoredPauseRecoveries = 0
        iframeRetryTrackId = null
        lastSecondReportAt = System.currentTimeMillis()
        if (videoId != null) {
            requestedYouTubeVideoId = videoId
            loadedYouTubeVideoId = null
        }
    }

    fun prepareVideoLoad(videoId: String) {
        requestedYouTubeVideoId = videoId
        loadedYouTubeVideoId = null
    }

    fun loadVideo(videoId: String, startPositionMs: Long) {
        requestedYouTubeVideoId = videoId
        loadedYouTubeVideoId = null
        val player = youTubePlayer
        val startSeconds = (startPositionMs / 1000f).coerceAtLeast(0f)
        val targetVol = ((getMasterVolume().takeIf { it > 0.01f } ?: 1f) * 100).toInt()
        if (player != null) {
            Log.d("AppleMusicPlayer", "Calling youTubePlayer.loadVideo($videoId, $startSeconds)")
            player.setVolume(targetVol)
            player.loadVideo(videoId, startSeconds)
        } else {
            Log.w("AppleMusicPlayer", "youTubePlayer not attached (headless/Android Auto), falling back to ExoPlayer: $videoId")
            pendingYouTubeVideoId = videoId
            pendingYouTubeStartSeconds = startSeconds
            val current = getCurrentTrack()
            if (current != null) {
                onErrorFallbackToExo(current, videoId, PlayerConstants.PlayerError.UNKNOWN)
            }
        }
    }

    fun clearPending() {
        pendingYouTubeVideoId = null
    }

    fun play() {
        youTubePlayer?.play()
    }

    fun pause() {
        youTubePlayer?.pause()
    }

    fun seekTo(positionMs: Long) {
        youTubePlayer?.seekTo(positionMs / 1000f)
    }

    fun setVolume(volumeFraction: Float) {
        youTubePlayer?.setVolume((volumeFraction.coerceIn(0f, 1f) * 100).toInt())
    }

    fun attach(ytPlayer: YouTubePlayer) {
        Log.d("AppleMusicPlayer", "attachYouTubePlayer: YouTubePlayer instance registered")
        youTubePlayer = ytPlayer

        pendingYouTubeVideoId?.let { vid ->
            Log.d("AppleMusicPlayer", "Loading pending video: $vid at ${pendingYouTubeStartSeconds}s")
            val targetVol = ((getMasterVolume().takeIf { it > 0.01f } ?: 1f) * 100).toInt()
            ytPlayer.setVolume(targetVol)
            ytPlayer.loadVideo(vid, pendingYouTubeStartSeconds)
            pendingYouTubeVideoId = null
            pendingYouTubeStartSeconds = 0f
        }

        if (attachedYouTubePlayer === ytPlayer) return
        attachedYouTubePlayer = ytPlayer

        ytPlayer.addListener(object : AbstractYouTubePlayerListener() {
            override fun onStateChange(youTubePlayer: YouTubePlayer, state: PlayerConstants.PlayerState) {
                Log.d("AppleMusicPlayer", "YouTubePlayer onStateChange: $state")
                if (getCurrentTrack()?.sourceType != AudioSourceType.YOUTUBE) return
                when (state) {
                    PlayerConstants.PlayerState.PLAYING -> {
                        hasStartedPlayingCurrentTrack = true
                        onPlayingStarted()
                    }
                    PlayerConstants.PlayerState.PAUSED -> {
                        val isSpuriousInitialPause = !userPausedDuringLoad && !hasStartedPlayingCurrentTrack
                        if (isSpuriousInitialPause || shouldIgnorePause()) {
                            Log.d(
                                "AppleMusicPlayer",
                                "PAUSED ignored (initial=$isSpuriousInitialPause, loaded=$loadedYouTubeVideoId, requested=$requestedYouTubeVideoId)"
                            )
                            if (getState().isPlaying && ignoredPauseRecoveries < 2) {
                                ignoredPauseRecoveries++
                                youTubePlayer.play()
                            }
                        } else {
                            onPaused()
                        }
                    }
                    PlayerConstants.PlayerState.BUFFERING -> onBuffering()
                    PlayerConstants.PlayerState.VIDEO_CUED -> {
                        Log.d("AppleMusicPlayer", "Video cued -> forcing play()")
                        youTubePlayer.play()
                        onVideoCued()
                    }
                    PlayerConstants.PlayerState.ENDED -> onEnded()
                    else -> {}
                }
            }

            override fun onVideoId(youTubePlayer: YouTubePlayer, videoId: String) {
                loadedYouTubeVideoId = videoId
                Log.d("AppleMusicPlayer", "YouTubePlayer loaded video id: $videoId")
            }

            override fun onError(youTubePlayer: YouTubePlayer, error: PlayerConstants.PlayerError) {
                Log.e("AppleMusicPlayer", "YouTubePlayer onError: $error")
                val failed = getCurrentTrack()
                if (failed == null) {
                    onPaused()
                    return
                }
                val videoId = failed.streamUrl.ifEmpty { failed.id }
                    .let { raw ->
                        if (raw.contains("v=")) raw.substringAfter("v=").substringBefore("&")
                        else if (raw.contains("youtu.be/")) raw.substringAfter("youtu.be/").substringBefore("?")
                        else raw
                    }
                val isEmbedBlocked = error == PlayerConstants.PlayerError.VIDEO_NOT_PLAYABLE_IN_EMBEDDED_PLAYER
                if (!isEmbedBlocked && iframeRetryTrackId != failed.id) {
                    iframeRetryTrackId = failed.id
                    Log.w("AppleMusicPlayer", "IFrame error $error; retrying once for $videoId")
                    requestedYouTubeVideoId = videoId
                    loadedYouTubeVideoId = null
                    onBuffering()
                    youTubePlayer.loadVideo(videoId, 0f)
                    return
                }
                onErrorFallbackToExo(failed, videoId, error)
            }

            override fun onCurrentSecond(youTubePlayer: YouTubePlayer, second: Float) {
                val curTrack = getCurrentTrack()
                if (curTrack?.sourceType == AudioSourceType.YOUTUBE && !isExoOwningAudio()) {
                    if (System.currentTimeMillis() - getLastSeekTimestamp() < 600L) return
                    lastSecondReportAt = System.currentTimeMillis()
                    onPositionSeconds(second)
                }
            }

            override fun onVideoDuration(youTubePlayer: YouTubePlayer, duration: Float) {
                if (getCurrentTrack()?.sourceType == AudioSourceType.YOUTUBE && duration > 0) {
                    onDurationSeconds(duration)
                }
            }
        })
    }

    fun release() {
        attachedYouTubePlayer = null
        youTubePlayer = null
    }
}
