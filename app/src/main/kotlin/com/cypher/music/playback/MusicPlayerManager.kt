package com.cypher.music.playback

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.cypher.music.utils.DiagnosticsLog
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.LibraryResult
import androidx.media3.session.SessionError
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.cypher.music.MainActivity
import com.cypher.music.data.room.toDomain
import com.cypher.music.model.AudioSourceType
import com.cypher.music.model.Track
import com.cypher.music.service.PlaybackService
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.PlayerConstants
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.YouTubePlayer
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.listeners.AbstractYouTubePlayerListener
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class RepeatMode {
    OFF, ALL, ONE
}

enum class SleepTimerMode(val minutes: Int, val label: String) {
    OFF(0, "Desactivado"),
    MIN_15(15, "15 minutos"),
    MIN_30(30, "30 minutos"),
    MIN_45(45, "45 minutos"),
    MIN_60(60, "60 minutos"),
    END_OF_TRACK(0, "Al finalizar la canción actual")
}

data class PlayerState(
    val currentTrack: Track? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val currentPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val queue: List<Track> = emptyList(),
    val queueIndex: Int = -1,
    val isShuffle: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF
) {
    val isRepeat: Boolean
        get() = repeatMode != RepeatMode.OFF

    val progress: Float
        get() = if (durationMs > 0) (currentPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
}

@OptIn(UnstableApi::class)
class MusicPlayerManager(private val context: Context) {
    companion object {
        var activeMediaSession: MediaSession? = null
        var activeMediaLibrarySession: MediaLibrarySession? = null
        var activeInstance: MusicPlayerManager? = null

        // How long a track may stay in "loading" before it is retried, and how
        // many consecutive failures are tolerated before playback stops.
        private const val STREAM_START_DEADLINE_MS = 15000L
        private const val LOCAL_START_DEADLINE_MS = 15000L
        private const val STALL_TICKS_BEFORE_RECOVERY = 20
        private const val MAX_CONSECUTIVE_FAILURES = 3

        fun getInstance(context: Context): MusicPlayerManager {
            return activeInstance ?: synchronized(this) {
                activeInstance ?: MusicPlayerManager(context.applicationContext).also {
                    activeInstance = it
                }
            }
        }
    }

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var progressJob: Job? = null
    private var bufferingWatchdogJob: Job? = null
    private var listeningTrackerJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var fadeInJob: Job? = null
    private var exoResolveJob: Job? = null

    // Master volume when the countdown timer started, so cancelling mid-fade puts
    // back exactly what was there instead of a hard-coded value.
    private var sleepFadeBaseline: Float = 1f

    // Last value pushed by setMasterPlaybackVolume, whichever engine owns the audio.
    @Volatile
    private var lastAppliedVolume: Float = 1f

    // Load supervision: the token invalidates late timeouts from a previous track,
    // and the counters let a broken stream be retried once instead of freezing.
    @Volatile
    private var loadAttemptToken = 0
    private var consecutiveFailures = 0
    private var localRetryTrackId: String? = null
    private var iframeRetryTrackId: String? = null

    // Queue order kept while shuffle is on, so turning it off restores the playlist.
    private var shuffleBackup: List<Track>? = null

    // State only carries the position once per second: the 250 ms ticks feed the
    // dedicated progress flows and must not recompose the whole screen.
    private var lastStatePositionPushAt = 0L

    // Stall recovery for the WebView engine: a frozen clock is re-seeked once.
    private var lastStallPositionMs = -1L
    private var stalledTicks = 0
    private var stallReloadTrackId: String? = null

    // Native DSP Loudness Enhancer (ReplayGain / Loudness Normalization)
    // Disabled by default so Bluetooth A2DP/AAC/SBC codecs do not clip or lose offload.
    private val audioPrefs = context.getSharedPreferences("cypher_audio_prefs", Context.MODE_PRIVATE)
    private var loudnessEnhancer: android.media.audiofx.LoudnessEnhancer? = null
    private var isLoudnessEnhancerEnabled: Boolean = audioPrefs.getBoolean("loudness_normalization", false)
    private val _isLoudnessNormalizationEnabled = MutableStateFlow(isLoudnessEnhancerEnabled)
    val isLoudnessNormalizationEnabled: StateFlow<Boolean> = _isLoudnessNormalizationEnabled.asStateFlow()

    // Intelligent Pre-caching / Gapless Playback Map (url + resolution timestamp)
    private val streamUrlPrecacheMap = java.util.concurrent.ConcurrentHashMap<String, CachedStreamUrl>()
    private var precacheJob: Job? = null

    // Track transition guard: compares the video the IFrame reports against the
    // one we asked it to load, instead of relying on a fixed time window.
    @Volatile
    private var requestedYouTubeVideoId: String? = null
    @Volatile
    private var loadedYouTubeVideoId: String? = null

    // True when the user paused while the track was still loading.
    @Volatile
    private var userPausedDuringLoad = false

    // A spurious PAUSED during a track change must never leave the new song stopped:
    // the IFrame is nudged back into play, at most twice per track.
    private var ignoredPauseRecoveries = 0

    /** Last time the IFrame reported a playback second; drives the fallback clock. */
    private var lastSecondReportAt = 0L

    // Play-count policy: 30 s (or half of a short track) per session.
    private val playCountTracker = PlayCountTracker()

    // Native DSP Equalizer Manager
    val equalizerManager = EqualizerManager(context)

    // A song that cannot start is announced instead of vanishing silently.
    private val _playbackNotice = MutableStateFlow<String?>(null)
    val playbackNotice: StateFlow<String?> = _playbackNotice.asStateFlow()

    fun clearPlaybackNotice() {
        _playbackNotice.value = null
    }

    // Sleep Timer states
    private val _sleepTimerMode = MutableStateFlow(SleepTimerMode.OFF)
    val sleepTimerMode: StateFlow<SleepTimerMode> = _sleepTimerMode.asStateFlow()

    private val _sleepTimerRemainingSeconds = MutableStateFlow<Long?>(null)
    val sleepTimerRemainingSeconds: StateFlow<Long?> = _sleepTimerRemainingSeconds.asStateFlow()

    // Crossfade setting (0 = disabled, 2, 4, 6, 8 seconds)
    private var crossfadeSeconds: Int = 0
    private var autoplayEnabled: Boolean = true
    private var isAutoplayFetching: Boolean = false
    private val radioRepository by lazy { com.cypher.music.network.YouTubeRepository() }

    // Listening time analytics callback: (track: Track, elapsedMs: Long, isNewPlay: Boolean)
    var onListeningTimeAccumulated: ((track: Track, elapsedMs: Long, isNewPlay: Boolean) -> Unit)? = null

    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    // 120Hz Isolated Playback Progress Streams
    private val _playbackProgress = MutableStateFlow(0f)
    val playbackProgress: StateFlow<Float> = _playbackProgress.asStateFlow()

    private val _playbackPositionMs = MutableStateFlow(0L)
    val playbackPositionMs: StateFlow<Long> = _playbackPositionMs.asStateFlow()

    // Session persistence: the current track, its real position and the whole queue are
    // written on real changes (throttled while playing) so a kill or a reboot resumes
    // where the user left instead of an empty player.
    @Volatile
    private var lastSessionPersistAt = 0L
    private var pendingRestorePositionMs: Long? = null

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private fun isBluetoothOutputDevice(device: AudioDeviceInfo): Boolean {
        if (!device.isSink) return false
        return when (device.type) {
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_HEARING_AID -> true
            else -> false
        }
    }

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            if (addedDevices.any { isBluetoothOutputDevice(it) }) {
                Log.i("AppleMusicPlayer", "Bluetooth audio output connected; refreshing effects and volume")
                equalizerManager.reattach()
                if (isLoudnessEnhancerEnabled) {
                    attachLoudnessEnhancer(exoPlayer.audioSessionId)
                }
                restoreVolumeIfSilenced()
            }
        }
    }

    init {
        restoreSession()
        startListeningTracker()
        runCatching {
            audioManager?.registerAudioDeviceCallback(
                audioDeviceCallback,
                Handler(Looper.getMainLooper())
            )
        }
        scope.launch {
            while (true) {
                delay(5000)
                persistSession()
            }
        }
    }

    private fun restoreSession() {
        val restored = PlaybackSessionStore.load(context) ?: return
        val index = restored.queueIndex.coerceIn(0, (restored.queue.size - 1).coerceAtLeast(0))
        _state.value = PlayerState(
            currentTrack = restored.track,
            isPlaying = false,
            isBuffering = false,
            currentPositionMs = restored.positionMs,
            durationMs = restored.track.durationMs,
            queue = restored.queue,
            queueIndex = if (restored.queue.isEmpty()) -1 else index,
            isShuffle = restored.isShuffle,
            repeatMode = restored.repeatMode
        )
        _playbackPositionMs.value = restored.positionMs
        _playbackProgress.value = if (restored.track.durationMs > 0) {
            (restored.positionMs.toFloat() / restored.track.durationMs).coerceIn(0f, 1f)
        } else 0f
        pendingRestorePositionMs = restored.positionMs.takeIf { it > 2000L }
        isPlayingOffline = MediaCacheManager.isTrackDownloaded(context, restored.track.id)
        streamingViaExo = false
        Log.i("AppleMusicPlayer", "Restored session: '${restored.track.title}' at ${restored.positionMs}ms, queue=${restored.queue.size}")
    }

    private fun persistSession(force: Boolean = false) {
        val snapshot = _state.value
        if (snapshot.currentTrack == null) return
        val now = System.currentTimeMillis()
        if (!force && now - lastSessionPersistAt < 3000L) return
        lastSessionPersistAt = now
        runCatching {
            PlaybackSessionStore.save(
                context,
                snapshot.copy(currentPositionMs = _playbackPositionMs.value.coerceAtLeast(0L))
            )
        }
    }

    private var lastSeekTimestamp = 0L

    // 1. ExoPlayer with Persistent Streaming Cache
    private val mediaSourceFactory = MediaCacheManager.buildMediaSourceFactory(context)

    val exoPlayer: ExoPlayer = ExoPlayer.Builder(context)
        .setMediaSourceFactory(mediaSourceFactory)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .setUsage(C.USAGE_MEDIA)
                .build(),
            true
        )
        .setHandleAudioBecomingNoisy(true)
        .build()
        .apply {
            // Screen off or another app in front: hold the CPU and Wi-Fi locks while audio
            // plays, otherwise the hand-off to the next stream is frozen by Doze.
            setWakeMode(C.WAKE_MODE_NETWORK)
        }

    // 2. YouTube IFrame Player instance
    private var youTubePlayer: YouTubePlayer? = null
    private var pendingYouTubeVideoId: String? = null
    private var pendingYouTubeStartSeconds: Float = 0f
    private var attachedYouTubePlayer: YouTubePlayer? = null
    private var isPlayingOffline: Boolean = false

    // True when ExoPlayer renders a streaming track from a resolved direct URL.
    // The WebView IFrame stays on BUFFERING on several devices, so a resolved
    // stream is what actually produces audio; the IFrame is only a fallback.
    @Volatile
    private var streamingViaExo: Boolean = false

    /** True when ExoPlayer, not the IFrame, is the engine rendering the audio. */
    private val exoOwnsAudio: Boolean
        get() {
            val track = _state.value.currentTrack ?: return false
            return track.sourceType == AudioSourceType.LOCAL || isPlayingOffline || streamingViaExo
        }

    /** Sesión multimedia apuntando al PC mientras el mando está activo. */
    private val remoteMediaPlayer: RemoteMediaPlayer by lazy {
        RemoteMediaPlayer(scope, CypherConnectManager.getInstance(context))
    }
    private var sessionOnRemotePlayer = false

    private fun switchSessionToRemote(useRemote: Boolean) {
        if (useRemote == sessionOnRemotePlayer) {
            if (useRemote) ensurePlaybackService()
            return
        }
        runCatching {
            mediaLibrarySession.setPlayer(if (useRemote) remoteMediaPlayer else forwardingPlayer)
            sessionOnRemotePlayer = useRemote
            Log.i(
                "MusicPlayerManager",
                if (useRemote) "Sesión multimedia apuntando al PC" else "Sesión multimedia apuntando al teléfono"
            )
        }.onFailure {
            Log.w("MusicPlayerManager", "No se pudo cambiar el reproductor de la sesión: ${it.message}")
        }
        if (useRemote && sessionOnRemotePlayer) ensurePlaybackService()
    }

    // 3. Android System MediaSession Player Forwarder
    private val forwardingPlayer = object : ForwardingPlayer(exoPlayer) {
        override fun getDuration(): Long {
            val cur = _state.value
            return if (cur.currentTrack != null && !exoOwnsAudio) {
                cur.durationMs.coerceAtLeast(0L)
            } else {
                super.getDuration()
            }
        }

        override fun getCurrentPosition(): Long {
            val cur = _state.value
            return if (cur.currentTrack != null && !exoOwnsAudio) {
                _playbackPositionMs.value.coerceAtLeast(0L)
            } else {
                super.getCurrentPosition()
            }
        }

        override fun isPlaying(): Boolean {
            val cur = _state.value
            return if (cur.currentTrack != null && !exoOwnsAudio) {
                cur.isPlaying
            } else {
                super.isPlaying()
            }
        }

        override fun getPlaybackState(): Int {
            val cur = _state.value
            return if (cur.currentTrack != null && !exoOwnsAudio) {
                if (cur.isBuffering) Player.STATE_BUFFERING else Player.STATE_READY
            } else {
                super.getPlaybackState()
            }
        }

        override fun getPlayWhenReady(): Boolean {
            val cur = _state.value
            return if (cur.currentTrack != null && !exoOwnsAudio) {
                cur.isPlaying
            } else {
                super.getPlayWhenReady()
            }
        }

        override fun isCommandAvailable(command: Int): Boolean {
            return when (command) {
                Player.COMMAND_SEEK_TO_NEXT,
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_PREVIOUS,
                Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                Player.COMMAND_PLAY_PAUSE -> true
                else -> super.isCommandAvailable(command)
            }
        }

        override fun getAvailableCommands(): Player.Commands {
            return super.getAvailableCommands().buildUpon()
                .add(Player.COMMAND_SEEK_TO_NEXT)
                .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                .add(Player.COMMAND_SEEK_TO_PREVIOUS)
                .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                .add(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
                .add(Player.COMMAND_PLAY_PAUSE)
                .build()
        }

        override fun seekTo(positionMs: Long) {
            val cur = _state.value
            if (cur.currentTrack != null && !exoOwnsAudio) {
                val fraction = if (cur.durationMs > 0) positionMs.toFloat() / cur.durationMs else 0f
                seekToProgress(fraction)
            } else {
                super.seekTo(positionMs)
            }
        }

        override fun seekToNext() {
            playNext()
        }

        override fun seekToNextMediaItem() {
            playNext()
        }

        override fun seekToPrevious() {
            playPrevious()
        }

        override fun seekToPreviousMediaItem() {
            playPrevious()
        }

        override fun play() {
            if (pendingRestorePositionMs != null) {
                togglePlayPause()
                return
            }
            val cur = _state.value
            if (cur.currentTrack != null && !exoOwnsAudio) {
                if (!cur.isPlaying) togglePlayPause()
            } else {
                super.play()
            }
        }

        override fun pause() {
            val cur = _state.value
            if (cur.currentTrack != null && !exoOwnsAudio) {
                if (cur.isPlaying) togglePlayPause()
            } else {
                super.pause()
            }
        }
    }

    // 4. Android System MediaLibrarySession (Android Auto & MediaSession compatible)
    val mediaLibrarySession: MediaLibrarySession
    val mediaSession: MediaSession get() = mediaLibrarySession

    init {
        activeInstance = this

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val sessionActivity = PendingIntent.getActivity(
            context,
            0,
            openAppIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val libraryCallback = object : MediaLibrarySession.Callback {
            private fun createMediaItemFromTrack(t: Track): MediaItem {
                val uri = if (t.sourceType == AudioSourceType.LOCAL && !t.path.isNullOrEmpty() && File(t.path).exists()) {
                    Uri.fromFile(File(t.path))
                } else if (!t.streamUrl.isNullOrEmpty() && (t.streamUrl.startsWith("content://") || t.streamUrl.startsWith("http"))) {
                    Uri.parse(t.streamUrl)
                } else {
                    Uri.parse("cypher://track/${t.id}")
                }
                return MediaItem.Builder()
                    .setMediaId(t.id)
                    .setUri(uri)
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle(t.title)
                            .setArtist(t.artist)
                            .setAlbumTitle(t.album)
                            .setArtworkUri(if (!t.artworkUrl.isNullOrEmpty()) Uri.parse(t.artworkUrl) else null)
                            .setIsBrowsable(false)
                            .setIsPlayable(true)
                            .setFolderType(MediaMetadata.FOLDER_TYPE_NONE)
                            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                            .build()
                    ).build()
            }

            override fun onGetLibraryRoot(
                session: MediaLibrarySession,
                browser: MediaSession.ControllerInfo,
                params: MediaLibraryService.LibraryParams?
            ): ListenableFuture<LibraryResult<MediaItem>> {
                android.util.Log.e("CypherAA", ">>> onGetLibraryRoot from ${browser.packageName}")
                val rootExtras = android.os.Bundle().apply {
                    putBoolean("android.media.browse.CONTENT_STYLE_SUPPORTED", true)
                    putInt("android.media.browse.CONTENT_STYLE_BROWSABLE_HINT", 1) // List
                    putInt("android.media.browse.CONTENT_STYLE_PLAYABLE_HINT", 1) // List
                }
                val libraryParams = MediaLibraryService.LibraryParams.Builder()
                    .setExtras(rootExtras)
                    .build()
                val rootItem = MediaItem.Builder()
                    .setMediaId("root")
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle("Cypher")
                            .setIsBrowsable(true)
                            .setIsPlayable(false)
                            .setFolderType(MediaMetadata.FOLDER_TYPE_MIXED)
                            .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                            .build()
                    )
                    .build()
                return Futures.immediateFuture(LibraryResult.ofItem(rootItem, libraryParams))
            }

            override fun onSubscribe(
                session: MediaLibrarySession,
                browser: MediaSession.ControllerInfo,
                parentId: String,
                params: MediaLibraryService.LibraryParams?
            ): ListenableFuture<LibraryResult<Void>> {
                android.util.Log.e("CypherAA", ">>> onSubscribe: parentId='$parentId' from ${browser.packageName}")
                scope.launch(Dispatchers.Main) {
                    try {
                        session.notifyChildrenChanged(browser, parentId, 100, params)
                    } catch (e: Exception) {
                        // ignore
                    }
                }
                return Futures.immediateFuture(LibraryResult.ofVoid(params))
            }

            override fun onUnsubscribe(
                session: MediaLibrarySession,
                browser: MediaSession.ControllerInfo,
                parentId: String
            ): ListenableFuture<LibraryResult<Void>> {
                android.util.Log.e("CypherAA", ">>> onUnsubscribe: parentId='$parentId' from ${browser.packageName}")
                return Futures.immediateFuture(LibraryResult.ofVoid())
            }

            override fun onGetChildren(
                session: MediaLibrarySession,
                browser: MediaSession.ControllerInfo,
                parentId: String,
                page: Int,
                pageSize: Int,
                params: MediaLibraryService.LibraryParams?
            ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
                android.util.Log.e("CypherAA", ">>> onGetChildren: parentId='$parentId' page=$page pageSize=$pageSize")
                val allMatchedItems = mutableListOf<MediaItem>()
                try {
                    val roomDb = com.cypher.music.data.room.CypherDatabase.getInstance(context)

                    when (parentId) {
                        "root" -> {
                            // 1. Playlists folder tab
                            allMatchedItems.add(
                                MediaItem.Builder()
                                    .setMediaId("cat_playlists")
                                    .setMediaMetadata(
                                        MediaMetadata.Builder()
                                            .setTitle("Tus Playlists")
                                            .setSubtitle("Tus listas de reproducción")
                                            .setIsBrowsable(true)
                                            .setIsPlayable(false)
                                            .setFolderType(MediaMetadata.FOLDER_TYPE_PLAYLISTS)
                                            .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS)
                                            .build()
                                    ).build()
                            )
                            // 2. Favorites tab
                            allMatchedItems.add(
                                MediaItem.Builder()
                                    .setMediaId("cat_favorites")
                                    .setMediaMetadata(
                                        MediaMetadata.Builder()
                                            .setTitle("Canciones Favoritas")
                                            .setSubtitle("Tus temas guardados")
                                            .setIsBrowsable(true)
                                            .setIsPlayable(false)
                                            .setFolderType(MediaMetadata.FOLDER_TYPE_PLAYLISTS)
                                            .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS)
                                            .build()
                                    ).build()
                            )
                            // 3. Local music on device tab
                            allMatchedItems.add(
                                MediaItem.Builder()
                                    .setMediaId("cat_local")
                                    .setMediaMetadata(
                                        MediaMetadata.Builder()
                                            .setTitle("Música en el Dispositivo")
                                            .setSubtitle("Canciones locales del almacenamiento")
                                            .setIsBrowsable(true)
                                            .setIsPlayable(false)
                                            .setFolderType(MediaMetadata.FOLDER_TYPE_PLAYLISTS)
                                            .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS)
                                            .build()
                                    ).build()
                            )
                            // 4. Recently played tab
                            allMatchedItems.add(
                                MediaItem.Builder()
                                    .setMediaId("cat_recents")
                                    .setMediaMetadata(
                                        MediaMetadata.Builder()
                                            .setTitle("Escuchadas Recientemente")
                                            .setSubtitle("Últimas pistas reproducidas")
                                            .setIsBrowsable(true)
                                            .setIsPlayable(false)
                                            .setFolderType(MediaMetadata.FOLDER_TYPE_PLAYLISTS)
                                            .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS)
                                            .build()
                                    ).build()
                            )
                        }
                        "cat_playlists" -> {
                            val allPlaylists = com.cypher.music.data.room.dbRead {
                                roomDb.playlistDao().getAllPlaylistsWithTracks().map { it.toDomain() }
                            }
                            // Sort playlists with tracks first so empty playlists don't show at the top
                            val sortedPlaylists = allPlaylists.sortedByDescending { it.tracks.size }
                            for (pl in sortedPlaylists) {
                                val trackCount = pl.tracks.size
                                allMatchedItems.add(
                                    MediaItem.Builder()
                                        .setMediaId("pl_${pl.id}")
                                        .setMediaMetadata(
                                            MediaMetadata.Builder()
                                                .setTitle(pl.name)
                                                .setSubtitle("$trackCount canciones")
                                                .setArtworkUri(if (!pl.coverUri.isNullOrEmpty()) Uri.parse(pl.coverUri) else null)
                                                .setIsBrowsable(true)
                                                .setIsPlayable(false)
                                                .setFolderType(MediaMetadata.FOLDER_TYPE_TITLES)
                                                .setMediaType(MediaMetadata.MEDIA_TYPE_PLAYLIST)
                                                .build()
                                        ).build()
                                )
                            }
                        }
                        "cat_favorites" -> {
                            val favs = com.cypher.music.data.room.dbRead {
                                roomDb.trackDao().getFavoriteTracks().map { it.toDomain() }
                            }
                            for (t in favs) {
                                allMatchedItems.add(createMediaItemFromTrack(t))
                            }
                        }
                        "cat_local" -> {
                            try {
                                val projection = arrayOf(
                                    android.provider.MediaStore.Audio.Media._ID,
                                    android.provider.MediaStore.Audio.Media.TITLE,
                                    android.provider.MediaStore.Audio.Media.ARTIST,
                                    android.provider.MediaStore.Audio.Media.ALBUM,
                                    android.provider.MediaStore.Audio.Media.DURATION,
                                    android.provider.MediaStore.Audio.Media.ALBUM_ID,
                                    android.provider.MediaStore.Audio.Media.DATA
                                )
                                val selection = "${android.provider.MediaStore.Audio.Media.IS_MUSIC} != 0"
                                val sortOrder = "${android.provider.MediaStore.Audio.Media.TITLE} ASC"
                                val cursor = context.contentResolver.query(
                                    android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                                    projection,
                                    selection,
                                    null,
                                    sortOrder
                                )
                                cursor?.use { c ->
                                    val idCol = c.getColumnIndexOrThrow(android.provider.MediaStore.Audio.Media._ID)
                                    val titleCol = c.getColumnIndexOrThrow(android.provider.MediaStore.Audio.Media.TITLE)
                                    val artistCol = c.getColumnIndexOrThrow(android.provider.MediaStore.Audio.Media.ARTIST)
                                    val albumCol = c.getColumnIndexOrThrow(android.provider.MediaStore.Audio.Media.ALBUM)
                                    val durCol = c.getColumnIndexOrThrow(android.provider.MediaStore.Audio.Media.DURATION)
                                    val albumIdCol = c.getColumnIndexOrThrow(android.provider.MediaStore.Audio.Media.ALBUM_ID)
                                    val dataCol = c.getColumnIndexOrThrow(android.provider.MediaStore.Audio.Media.DATA)

                                    while (c.moveToNext()) {
                                        val id = c.getLong(idCol)
                                        val title = c.getString(titleCol) ?: "Pista local"
                                        val artist = c.getString(artistCol) ?: "Artista desconocido"
                                        val album = c.getString(albumCol) ?: "Álbum local"
                                        val dur = c.getLong(durCol)
                                        val albumId = c.getLong(albumIdCol)
                                        val filePath = c.getString(dataCol)
                                        val contentUri = android.content.ContentUris.withAppendedId(
                                            android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id
                                        )
                                        val artUri = android.content.ContentUris.withAppendedId(
                                            Uri.parse("content://media/external/audio/albumart"), albumId
                                        ).toString()

                                        val track = Track(
                                            id = "local_$id",
                                            title = title,
                                            artist = if (artist == "<unknown>") "Artista desconocido" else artist,
                                            album = album,
                                            durationMs = dur,
                                            artworkUrl = artUri,
                                            streamUrl = contentUri.toString(),
                                            sourceType = AudioSourceType.LOCAL,
                                            path = filePath
                                        )
                                        allMatchedItems.add(createMediaItemFromTrack(track))
                                    }
                                }
                            } catch (e: Exception) {
                                android.util.Log.e("CypherAA", "Error querying local audio", e)
                            }
                        }
                        "cat_recents" -> {
                            val recents = com.cypher.music.data.room.dbRead {
                                roomDb.recentlyPlayedDao().getRecentlyPlayed(30).map { it.toDomain() }
                            }
                            for (r in recents) {
                                val track = com.cypher.music.data.room.dbRead {
                                    roomDb.trackDao().getTrackById(r.extraId ?: r.id)?.toDomain()
                                }
                                    ?: Track(
                                        id = r.extraId ?: r.id,
                                        title = r.title,
                                        artist = r.subtitle,
                                        album = "",
                                        durationMs = 0L,
                                        artworkUrl = r.artworkUrl,
                                        streamUrl = r.streamUrl ?: "",
                                        sourceType = r.sourceType
                                    )
                                allMatchedItems.add(createMediaItemFromTrack(track))
                            }
                        }
                        else -> {
                            val plId = if (parentId.startsWith("pl_")) parentId.removePrefix("pl_") else parentId
                            val tracks = com.cypher.music.data.room.dbRead {
                                roomDb.playlistDao().getOrderedTracks(plId).map { it.toDomain() }
                            }
                            for (t in tracks) {
                                allMatchedItems.add(createMediaItemFromTrack(t))
                            }
                        }
                    }
                } catch (e: Exception) {
                    android.util.Log.e("CypherAA", "Error onGetChildren for $parentId", e)
                }

                // If non-root and non-cat_playlists category has 0 items, provide an informative placeholder
                // so Android Auto UI stops spinning and shows an empty indicator
                if (parentId != "root" && parentId != "cat_playlists" && allMatchedItems.isEmpty()) {
                    allMatchedItems.add(
                        MediaItem.Builder()
                            .setMediaId("empty_${parentId}")
                            .setMediaMetadata(
                                MediaMetadata.Builder()
                                    .setTitle("Sin canciones")
                                    .setSubtitle("Esta sección o lista no tiene canciones aún")
                                    .setIsBrowsable(false)
                                    .setIsPlayable(false)
                                    .setFolderType(MediaMetadata.FOLDER_TYPE_NONE)
                                    .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                                    .build()
                            ).build()
                    )
                }

                // Strict Media3 pagination constraint: never return more items than pageSize!
                val pagedItems = if (pageSize > 0 && pageSize != Int.MAX_VALUE) {
                    val from = (page * pageSize).coerceIn(0, allMatchedItems.size)
                    val to = (from + pageSize).coerceIn(0, allMatchedItems.size)
                    allMatchedItems.subList(from, to)
                } else {
                    allMatchedItems
                }

                android.util.Log.e("CypherAA", "<<< onGetChildren returning ${pagedItems.size} items (total ${allMatchedItems.size}) for '$parentId'")
                return Futures.immediateFuture(
                    LibraryResult.ofItemList(ImmutableList.copyOf(pagedItems), params)
                )
            }

            override fun onGetItem(
                session: MediaLibrarySession,
                browser: MediaSession.ControllerInfo,
                mediaId: String
            ): ListenableFuture<LibraryResult<MediaItem>> {
                android.util.Log.e("CypherAA", ">>> onGetItem: mediaId='$mediaId'")
                return try {
                    val roomDb = com.cypher.music.data.room.CypherDatabase.getInstance(context)
                    val plId = if (mediaId.startsWith("pl_")) mediaId.removePrefix("pl_") else mediaId
                    val matchedPlaylist = if (mediaId != "root" && !mediaId.startsWith("cat_")) {
                        com.cypher.music.data.room.dbRead {
                            roomDb.playlistDao().getPlaylistWithTracks(plId)?.toDomain()
                                ?: roomDb.playlistDao().getPlaylistWithTracks(mediaId)?.toDomain()
                        }
                    } else null

                    val item: MediaItem = when {
                        mediaId == "root" -> {
                            MediaItem.Builder()
                                .setMediaId("root")
                                .setMediaMetadata(
                                    MediaMetadata.Builder()
                                        .setTitle("Cypher")
                                        .setIsBrowsable(true)
                                        .setIsPlayable(false)
                                        .setFolderType(MediaMetadata.FOLDER_TYPE_MIXED)
                                        .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                                        .build()
                                )
                                .build()
                        }
                        mediaId == "cat_playlists" -> {
                            MediaItem.Builder()
                                .setMediaId("cat_playlists")
                                .setMediaMetadata(
                                    MediaMetadata.Builder()
                                        .setTitle("Tus Playlists")
                                        .setSubtitle("Tus listas de reproducción")
                                        .setIsBrowsable(true)
                                        .setIsPlayable(false)
                                        .setFolderType(MediaMetadata.FOLDER_TYPE_PLAYLISTS)
                                        .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS)
                                        .build()
                                ).build()
                        }
                        mediaId == "cat_favorites" -> {
                            MediaItem.Builder()
                                .setMediaId("cat_favorites")
                                .setMediaMetadata(
                                    MediaMetadata.Builder()
                                        .setTitle("Canciones Favoritas")
                                        .setSubtitle("Tus temas guardados")
                                        .setIsBrowsable(true)
                                        .setIsPlayable(false)
                                        .setFolderType(MediaMetadata.FOLDER_TYPE_PLAYLISTS)
                                        .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS)
                                        .build()
                                ).build()
                        }
                        mediaId == "cat_local" -> {
                            MediaItem.Builder()
                                .setMediaId("cat_local")
                                .setMediaMetadata(
                                    MediaMetadata.Builder()
                                        .setTitle("Música en el Dispositivo")
                                        .setSubtitle("Canciones locales del almacenamiento")
                                        .setIsBrowsable(true)
                                        .setIsPlayable(false)
                                        .setFolderType(MediaMetadata.FOLDER_TYPE_PLAYLISTS)
                                        .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS)
                                        .build()
                                ).build()
                        }
                        mediaId == "cat_recents" -> {
                            MediaItem.Builder()
                                .setMediaId("cat_recents")
                                .setMediaMetadata(
                                    MediaMetadata.Builder()
                                        .setTitle("Escuchadas Recientemente")
                                        .setSubtitle("Últimas pistas reproducidas")
                                        .setIsBrowsable(true)
                                        .setIsPlayable(false)
                                        .setFolderType(MediaMetadata.FOLDER_TYPE_PLAYLISTS)
                                        .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS)
                                        .build()
                                ).build()
                        }
                        matchedPlaylist != null -> {
                            MediaItem.Builder()
                                .setMediaId(mediaId)
                                .setMediaMetadata(
                                    MediaMetadata.Builder()
                                        .setTitle(matchedPlaylist.name)
                                        .setSubtitle("${matchedPlaylist.tracks.size} canciones")
                                        .setArtworkUri(if (!matchedPlaylist.coverUri.isNullOrEmpty()) Uri.parse(matchedPlaylist.coverUri) else null)
                                        .setIsBrowsable(true)
                                        .setIsPlayable(false)
                                        .setFolderType(MediaMetadata.FOLDER_TYPE_TITLES)
                                        .setMediaType(MediaMetadata.MEDIA_TYPE_PLAYLIST)
                                        .build()
                                ).build()
                        }
                        mediaId.startsWith("pl_") -> {
                            MediaItem.Builder()
                                .setMediaId(mediaId)
                                .setMediaMetadata(
                                    MediaMetadata.Builder()
                                        .setTitle("Playlist")
                                        .setIsBrowsable(true)
                                        .setIsPlayable(false)
                                        .setFolderType(MediaMetadata.FOLDER_TYPE_TITLES)
                                        .setMediaType(MediaMetadata.MEDIA_TYPE_PLAYLIST)
                                        .build()
                                ).build()
                        }
                        else -> {
                            val entity = com.cypher.music.data.room.dbRead {
                                roomDb.trackDao().getTrackById(mediaId)
                            }
                            if (entity != null) {
                                createMediaItemFromTrack(entity.toDomain())
                            } else {
                                MediaItem.Builder()
                                    .setMediaId(mediaId)
                                    .setMediaMetadata(
                                        MediaMetadata.Builder()
                                            .setTitle("Pista de audio")
                                            .setIsBrowsable(false)
                                            .setIsPlayable(true)
                                            .setFolderType(MediaMetadata.FOLDER_TYPE_NONE)
                                            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                                            .build()
                                    ).build()
                            }
                        }
                    }
                    Futures.immediateFuture(LibraryResult.ofItem(item, null))
                } catch (e: Exception) {
                    android.util.Log.e("CypherAA", "Error onGetItem for $mediaId", e)
                    Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_BAD_VALUE))
                }
            }

            override fun onConnect(
                session: MediaSession,
                controller: MediaSession.ControllerInfo
            ): MediaSession.ConnectionResult {
                android.util.Log.e("CypherAA", ">>> onConnect from ${controller.packageName}")
                val connectionResult = super.onConnect(session, controller)
                val availableSessionCommands = connectionResult.availableSessionCommands.buildUpon()
                    .add(androidx.media3.session.SessionCommand(androidx.media3.session.SessionCommand.COMMAND_CODE_LIBRARY_GET_LIBRARY_ROOT))
                    .add(androidx.media3.session.SessionCommand(androidx.media3.session.SessionCommand.COMMAND_CODE_LIBRARY_SUBSCRIBE))
                    .add(androidx.media3.session.SessionCommand(androidx.media3.session.SessionCommand.COMMAND_CODE_LIBRARY_UNSUBSCRIBE))
                    .add(androidx.media3.session.SessionCommand(androidx.media3.session.SessionCommand.COMMAND_CODE_LIBRARY_GET_CHILDREN))
                    .add(androidx.media3.session.SessionCommand(androidx.media3.session.SessionCommand.COMMAND_CODE_LIBRARY_GET_ITEM))
                    .add(androidx.media3.session.SessionCommand(androidx.media3.session.SessionCommand.COMMAND_CODE_LIBRARY_SEARCH))
                    .build()
                // The system media panel (Samsung One UI, Android Auto, Bluetooth) builds
                // its buttons from the commands the session exposes. Without them the
                // exported PlaybackState only carried COMMAND_SET_RATING, which is why the
                // notification had no play/pause or skip buttons on Samsung.
                val availablePlayerCommands = connectionResult.availablePlayerCommands.buildUpon()
                    .addAll(
                        Player.COMMAND_PLAY_PAUSE,
                        Player.COMMAND_SEEK_TO_NEXT,
                        Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                        Player.COMMAND_SEEK_TO_PREVIOUS,
                        Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                        Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                        Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                        Player.COMMAND_GET_TIMELINE
                    )
                    .build()
                return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                    .setAvailableSessionCommands(availableSessionCommands)
                    .setAvailablePlayerCommands(availablePlayerCommands)
                    .build()
            }

            override fun onAddMediaItems(
                mediaSession: MediaSession,
                controller: MediaSession.ControllerInfo,
                mediaItems: MutableList<MediaItem>
            ): ListenableFuture<MutableList<MediaItem>> {
                android.util.Log.e("CypherAA", ">>> onAddMediaItems: ${mediaItems.map { it.mediaId }}")
                val roomDb = com.cypher.music.data.room.CypherDatabase.getInstance(context)
                val updatedList = mediaItems.map { item ->
                    try {
                        val plId = if (item.mediaId.startsWith("pl_")) item.mediaId.removePrefix("pl_") else item.mediaId
                        val pl = com.cypher.music.data.room.dbRead {
                            roomDb.playlistDao().getPlaylistWithTracks(plId)?.toDomain()
                                ?: roomDb.playlistDao().getPlaylistWithTracks(item.mediaId)?.toDomain()
                        }
                        if (pl != null && pl.tracks.isNotEmpty()) {
                            scope.launch(Dispatchers.Main) {
                                playTrack(pl.tracks.first(), pl.tracks)
                            }
                            createMediaItemFromTrack(pl.tracks.first())
                        } else {
                            val track = com.cypher.music.data.room.dbRead {
                                roomDb.trackDao().getTrackById(item.mediaId)?.toDomain()
                            }

                            if (track != null) {
                                scope.launch(Dispatchers.Main) {
                                    val allPlaylists = com.cypher.music.data.room.dbRead {
                                roomDb.playlistDao().getAllPlaylistsWithTracks().map { it.toDomain() }
                            }
                                    val containingPlaylist = allPlaylists.firstOrNull { p ->
                                        p.tracks.any { it.id == track.id }
                                    }
                                    val queue = containingPlaylist?.tracks ?: listOf(track)
                                    playTrack(track, queue)
                                }
                                createMediaItemFromTrack(track)
                            } else {
                                item
                            }
                        }
                    } catch (e: Exception) {
                        item
                    }
                }.toMutableList()
                return Futures.immediateFuture(updatedList)
            }
        }

        mediaLibrarySession = MediaLibrarySession.Builder(context, forwardingPlayer, libraryCallback)
            .setSessionActivity(sessionActivity)
            .build()
        activeMediaSession = mediaLibrarySession
        activeMediaLibrarySession = mediaLibrarySession

        // Con el mando activo la sesión del teléfono debe enseñar lo que suena en el PC:
        // así la notificación, la pantalla de bloqueo y los botones de los auriculares
        // tienen la canción correcta y sus botones se convierten en órdenes para el PC.
        scope.launch(Dispatchers.Main) {
            kotlinx.coroutines.flow.combine(
                CypherConnectManager.getInstance(context).isRemoteActive,
                CypherConnectManager.getInstance(context).isConnected
            ) { remote, connected -> remote && connected }
                .distinctUntilChanged()
                .collect { useRemote -> switchSessionToRemote(useRemote) }
        }

        scope.launch(Dispatchers.Main) {
            try {
                mediaLibrarySession.notifyChildrenChanged("root", 0, null)
                mediaLibrarySession.notifyChildrenChanged("cat_playlists", 0, null)
                mediaLibrarySession.notifyChildrenChanged("cat_favorites", 0, null)
            } catch (e: Exception) {
                // Ignore if no controllers connected yet
            }
        }

        // Attach Equalizer and LoudnessEnhancer to initial session if available
        if (exoPlayer.audioSessionId != C.AUDIO_SESSION_ID_UNSET) {
            equalizerManager.attachAudioSession(exoPlayer.audioSessionId)
            attachLoudnessEnhancer(exoPlayer.audioSessionId)
        }

        exoPlayer.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                equalizerManager.attachAudioSession(audioSessionId)
                attachLoudnessEnhancer(audioSessionId)
            }

            override fun onPlayerError(error: PlaybackException) {
                Log.e("MusicPlayerManager", "ExoPlayer onPlayerError: ${error.errorCodeName} (${error.errorCode})", error)
                DiagnosticsLog.error(
                    "Reproducción",
                    "Error ${error.errorCodeName} (${error.errorCode}) en «${_state.value.currentTrack?.title ?: "?"}»",
                    error
                )
                val track = _state.value.currentTrack
                val is403 = error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ||
                        error.message?.contains("403") == true ||
                        error.cause?.message?.contains("403") == true
                if (track != null && is403) {
                    com.cypher.music.network.StreamingTelemetry.recordError(403, error.message, "ExoPlayer:StreamPlayback")
                    exoResolveJob?.cancel()
                    exoResolveJob = scope.launch {
                        val videoId = extractVideoId(track.streamUrl.ifEmpty { track.id })
                        val failedUrl = streamUrlPrecacheMap.remove(videoId)?.url
                        var attempt = 0
                        while (StreamUrlPolicy.shouldRetry(attempt)) {
                            if (_state.value.currentTrack?.id != track.id) return@launch
                            Log.w("MusicPlayerManager", "Refreshing expired 403 stream URL for $videoId (attempt ${attempt + 1})")
                            val freshStream = try {
                                com.cypher.music.network.streaming.StreamResolvers.resolve(videoId)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Log.e("MusicPlayerManager", "Failed to refresh 403 stream URL", e)
                                null
                            }
                            if (_state.value.currentTrack?.id != track.id) return@launch
                            val freshUrl = freshStream?.url
                            if (!freshUrl.isNullOrEmpty() && freshUrl != failedUrl) {
                                MediaCacheManager.registerStreamUserAgent(freshUrl, freshStream.userAgent)
                                val tier = com.cypher.music.network.StreamingTelemetry.lastTierFor(videoId)
                                val savedPos = _playbackPositionMs.value
                                val metadata = MediaMetadata.Builder()
                                    .setTitle(track.title)
                                    .setArtist(track.artist)
                                    .setAlbumTitle(track.album)
                                    .setArtworkUri(track.artworkUrl?.let { Uri.parse(it) })
                                    .build()
                                val mediaItem = MediaItem.Builder()
                                    .setUri(Uri.parse(freshUrl))
                                    .setMediaMetadata(metadata)
                                    .build()
                                streamingViaExo = true
                                exoPlayer.volume = 1f
                                exoPlayer.setMediaItem(mediaItem, savedPos)
                                exoPlayer.prepare()
                                exoPlayer.play()
                                Log.i("MusicPlayerManager", "Resumed with fresh URL at ${savedPos}ms (tier=$tier)")
                                streamUrlPrecacheMap[videoId] = CachedStreamUrl(freshUrl, System.currentTimeMillis())
                                return@launch
                            }
                            delay(StreamUrlPolicy.retryDelayMs(attempt))
                            attempt++
                        }
                        if (_state.value.currentTrack?.id != track.id) return@launch
                        Log.w("MusicPlayerManager", "Direct stream unavailable. Switching to official IFrame player engine.")
                        val fallbackMeta = MediaMetadata.Builder()
                            .setTitle(track.title)
                            .setArtist(track.artist)
                            .setAlbumTitle(track.album)
                            .setArtworkUri(track.artworkUrl?.let { Uri.parse(it) })
                            .build()
                        startStreamingViaIframe(track, videoId, fallbackMeta, _playbackPositionMs.value)
                    }
                } else if (track != null && streamingViaExo &&
                    track.sourceType == AudioSourceType.YOUTUBE && !isPlayingOffline
                ) {
                    // The resolved URL was rejected: drop it and hand the song to the
                    // IFrame engine instead of failing the track.
                    val videoId = extractVideoId(track.streamUrl.ifEmpty { track.id })
                    Log.w("MusicPlayerManager", "ExoPlayer stream error; IFrame fallback for $videoId")
                    streamUrlPrecacheMap.remove(videoId)
                    startStreamingViaIframe(
                        track,
                        videoId,
                        MediaMetadata.Builder()
                            .setTitle(track.title)
                            .setArtist(track.artist)
                            .setAlbumTitle(track.album)
                            .build()
                    )
                } else if (track != null) {
                    // Local / offline failures get one prepare() retry before the queue
                    // moves on, so a transient decoder or file lock error self-heals.
                    if (localRetryTrackId != track.id) {
                        localRetryTrackId = track.id
                        Log.w("MusicPlayerManager", "Retrying local playback once for '${track.title}'")
                        _state.update { it.copy(isBuffering = true) }
                        exoPlayer.prepare()
                        exoPlayer.play()
                    } else {
                        localRetryTrackId = null
                        onTrackLoadFailed(track, "ExoPlayer ${error.errorCodeName}")
                    }
                } else {
                    _state.update { it.copy(isBuffering = false, isPlaying = false) }
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (exoOwnsAudio) {
                    _state.update { it.copy(isPlaying = isPlaying) }
                    if (isPlaying) {
                        consecutiveFailures = 0
                        localRetryTrackId = null
                        startLocalProgressTracker()
                        restoreVolumeIfSilenced()
                    } else {
                        stopLocalProgressTracker()
                    }
                    PlaybackService.updateService(context)
                }
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (_state.value.currentTrack?.sourceType == AudioSourceType.YOUTUBE && !exoOwnsAudio) {
                    if (TrackTransitionGuard.shouldIgnorePause(
                            loadedVideoId = loadedYouTubeVideoId,
                            requestedVideoId = requestedYouTubeVideoId,
                            userPaused = userPausedDuringLoad
                        )
                    ) {
                        Log.d("AppleMusicPlayer", "onPlayWhenReadyChanged: skipped while the IFrame still loads $requestedYouTubeVideoId")
                        return
                    }
                    if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST ||
                        reason == Player.PLAY_WHEN_READY_CHANGE_REASON_REMOTE) {
                        if (!playWhenReady) {
                            youTubePlayer?.pause()
                            _state.update { it.copy(isPlaying = false) }
                        } else {
                            youTubePlayer?.play()
                            _state.update { it.copy(isPlaying = true) }
                        }
                    }
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (exoOwnsAudio) {
                    when (playbackState) {
                        Player.STATE_BUFFERING -> _state.update { it.copy(isBuffering = true) }
                        Player.STATE_READY -> {
                            consecutiveFailures = 0
                            localRetryTrackId = null
                            _state.update {
                                it.copy(
                                    isBuffering = false,
                                    durationMs = exoPlayer.duration.coerceAtLeast(0L)
                                )
                            }
                            precacheNextTrack()
                        }
                        Player.STATE_ENDED -> {
                            if (_sleepTimerMode.value == SleepTimerMode.END_OF_TRACK) {
                                pause()
                                setSleepTimer(SleepTimerMode.OFF)
                            } else {
                                playNext()
                            }
                        }
                        Player.STATE_IDLE -> _state.update { it.copy(isBuffering = false) }
                    }
                }
            }
        })
    }

    fun attachYouTubePlayer(ytPlayer: YouTubePlayer) {
        Log.d("AppleMusicPlayer", "attachYouTubePlayer: YouTubePlayer instance registered")
        this.youTubePlayer = ytPlayer

        pendingYouTubeVideoId?.let { vid ->
            Log.d("AppleMusicPlayer", "Loading pending video: $vid at ${pendingYouTubeStartSeconds}s")
            val targetVol = ((lastAppliedVolume.takeIf { it > 0.01f } ?: 1f) * 100).toInt()
            ytPlayer.setVolume(targetVol)
            ytPlayer.loadVideo(vid, pendingYouTubeStartSeconds)
            pendingYouTubeVideoId = null
            pendingYouTubeStartSeconds = 0f
        }

        if (attachedYouTubePlayer !== ytPlayer) {
            attachedYouTubePlayer = ytPlayer
            ytPlayer.addListener(object : AbstractYouTubePlayerListener() {
                override fun onStateChange(youTubePlayer: YouTubePlayer, state: PlayerConstants.PlayerState) {
                    Log.d("AppleMusicPlayer", "YouTubePlayer onStateChange: $state")
                    if (_state.value.currentTrack?.sourceType == AudioSourceType.YOUTUBE) {
                        when (state) {
                            PlayerConstants.PlayerState.PLAYING -> {
                                bufferingWatchdogJob?.cancel()
                                consecutiveFailures = 0
                                localRetryTrackId = null
                                _state.update { it.copy(isPlaying = true, isBuffering = false) }
                                if (!exoPlayer.isPlaying) exoPlayer.play()
                                PlaybackService.updateService(context)
                                precacheNextTrack()
                            }
                            PlayerConstants.PlayerState.PAUSED -> {
                                if (TrackTransitionGuard.shouldIgnorePause(
                                        loadedVideoId = loadedYouTubeVideoId,
                                        requestedVideoId = requestedYouTubeVideoId,
                                        userPaused = userPausedDuringLoad
                                    )
                                ) {
                                    Log.d("AppleMusicPlayer", "PAUSED ignored: IFrame still on $loadedYouTubeVideoId, requested $requestedYouTubeVideoId")
                                    // Spurious pause from the previous video teardown or from the
                                    // gap before the new one loads. Nudge the IFrame so the new
                                    // song cannot stay cued while the queue believes it plays.
                                    if (_state.value.isPlaying && ignoredPauseRecoveries < 2) {
                                        ignoredPauseRecoveries++
                                        youTubePlayer?.play()
                                    }
                                } else {
                                    bufferingWatchdogJob?.cancel()
                                    _state.update { it.copy(isPlaying = false, isBuffering = false) }
                                    if (exoPlayer.isPlaying) exoPlayer.pause()
                                    PlaybackService.updateService(context)
                                }
                            }
                            PlayerConstants.PlayerState.BUFFERING -> {
                                _state.update { it.copy(isBuffering = true) }
                            }
                            PlayerConstants.PlayerState.VIDEO_CUED -> {
                                Log.d("AppleMusicPlayer", "Video cued -> forcing play()")
                                youTubePlayer.play()
                                if (!exoPlayer.isPlaying) exoPlayer.play()
                                _state.update { it.copy(isPlaying = true) }
                            }
                            PlayerConstants.PlayerState.ENDED -> {
                                bufferingWatchdogJob?.cancel()
                                if (_sleepTimerMode.value == SleepTimerMode.END_OF_TRACK) {
                                    pause()
                                    setSleepTimer(SleepTimerMode.OFF)
                                } else {
                                    playNext()
                                }
                            }
                            else -> {}
                        }
                    }
                }

                override fun onVideoId(youTubePlayer: YouTubePlayer, videoId: String) {
                    loadedYouTubeVideoId = videoId
                    Log.d("AppleMusicPlayer", "YouTubePlayer loaded video id: $videoId")
                }

                override fun onError(youTubePlayer: YouTubePlayer, error: PlayerConstants.PlayerError) {
                    Log.e("AppleMusicPlayer", "YouTubePlayer onError: $error")
                    // Every IFrame error goes through the same path: the track is
                    // marked stopped and the queue advances, instead of only two
                    // specific error codes being handled and the rest hanging.
                    val failed = _state.value.currentTrack
                    if (failed != null) {
                        // A fresh embed sometimes answers error 2 for a video that works
                        // on the next load. Retry once before losing the song.
                        if (iframeRetryTrackId != failed.id) {
                            iframeRetryTrackId = failed.id
                            val videoId = extractVideoId(failed.streamUrl.ifEmpty { failed.id })
                            Log.w("AppleMusicPlayer", "IFrame error $error; retrying once for $videoId")
                            requestedYouTubeVideoId = videoId
                            loadedYouTubeVideoId = null
                            _state.update { it.copy(isBuffering = true) }
                            youTubePlayer?.loadVideo(videoId, 0f)
                            return
                        }
                        onTrackLoadFailed(failed, "IFrame error: $error")
                    } else {
                        bufferingWatchdogJob?.cancel()
                        _state.update { it.copy(isBuffering = false, isPlaying = false) }
                    }
                }

                override fun onCurrentSecond(youTubePlayer: YouTubePlayer, second: Float) {
                    val curTrack = _state.value.currentTrack
                    if (curTrack?.sourceType == AudioSourceType.YOUTUBE && !exoOwnsAudio) {
                        if (System.currentTimeMillis() - lastSeekTimestamp < 600L) {
                            return
                        }
                        val pos = (second * 1000).toLong().coerceAtLeast(0L)
                        lastSecondReportAt = System.currentTimeMillis()
                        _playbackPositionMs.value = pos
                        val dur = _state.value.durationMs
                        val frac = if (dur > 0) (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f) else 0f
                        _playbackProgress.value = frac
                        _state.update { it.copy(currentPositionMs = pos) }

                        checkVolumeTransitions(pos, dur)
                        if (dur > 0 && (dur - pos) in 1000L..25000L) {
                            precacheNextTrack()
                        }
                    }
                }

                override fun onVideoDuration(youTubePlayer: YouTubePlayer, duration: Float) {
                    if (_state.value.currentTrack?.sourceType == AudioSourceType.YOUTUBE && duration > 0) {
                        _state.update { it.copy(durationMs = (duration * 1000).toLong()) }
                    }
                }
            })
        }
    }

    private fun startListeningTracker() {
        listeningTrackerJob?.cancel()
        // 5. Effective Listening Time Tracker
        listeningTrackerJob = scope.launch(Dispatchers.Default) {
            var lastTick = System.currentTimeMillis()
            while (isActive) {
                delay(1000)
                val now = System.currentTimeMillis()
                val curState = _state.value
                val track = curState.currentTrack
                if (curState.isPlaying && !curState.isBuffering && track != null) {
                    val elapsed = (now - lastTick).coerceIn(0L, 2500L)
                    if (elapsed > 0) {
                        val countPlay = playCountTracker.onTick(
                            trackId = track.id,
                            positionMs = curState.currentPositionMs,
                            durationMs = curState.durationMs,
                            elapsedMs = elapsed
                        )
                        withContext(Dispatchers.Main) {
                            onListeningTimeAccumulated?.invoke(track, elapsed, countPlay)
                        }
                    }

                    // Some WebView builds never deliver onCurrentSecond while audio actually
                    // plays. Only advance the fallback clock when the player is already in
                    // PLAYING state (never force isPlaying=true while still loading).
                    if (track.sourceType == AudioSourceType.YOUTUBE && !exoOwnsAudio &&
                        !userPausedDuringLoad && now - lastSecondReportAt > 1500L
                    ) {
                        val dur = curState.durationMs
                        val advanced = curState.currentPositionMs + elapsed
                        val bounded = if (dur > 0) advanced.coerceAtMost(dur) else advanced
                        lastSecondReportAt = now
                        _playbackPositionMs.value = bounded
                        _state.update { it.copy(currentPositionMs = bounded) }
                        if (dur > 0) {
                            _playbackProgress.value = (bounded.toFloat() / dur).coerceIn(0f, 1f)
                        }
                    }

                    // YouTube audio lives in the WebView: if its clock stops moving
                    // while we believe it is playing, recover or skip the track.
                    if (track.sourceType == AudioSourceType.YOUTUBE && !exoOwnsAudio) {
                        val position = curState.currentPositionMs
                        if (position == lastStallPositionMs) {
                            stalledTicks++
                            if (stalledTicks >= STALL_TICKS_BEFORE_RECOVERY) {
                                stalledTicks = 0
                                withContext(Dispatchers.Main) {
                                    recoverFromStall(track, position)
                                }
                            }
                        } else {
                            lastStallPositionMs = position
                            stalledTicks = 0
                        }
                    } else {
                        lastStallPositionMs = -1L
                        stalledTicks = 0
                    }
                }
                lastTick = now
            }
        }
    }

    private fun extractVideoId(raw: String): String {
        return raw.removePrefix("yt_")
            .substringAfterLast("v=")
            .substringAfterLast("/")
            .substringBefore("?")
            .substringBefore("&")
            .trim()
    }

    private fun isVoiceCallActive(): Boolean {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager ?: return false
        return am.mode == android.media.AudioManager.MODE_IN_CALL ||
            am.mode == android.media.AudioManager.MODE_IN_COMMUNICATION
    }

    private fun precacheNextTrack() {
        if (isVoiceCallActive()) return
        val q = _state.value.queue
        val curIdx = _state.value.queueIndex
        val nextIdx = curIdx + 1
        if (nextIdx !in q.indices) return
        val nextTrack = q[nextIdx]
        if (nextTrack.sourceType == AudioSourceType.YOUTUBE) {
            val videoId = extractVideoId(nextTrack.streamUrl.ifEmpty { nextTrack.id })
            if (com.cypher.music.network.streaming.YouTubeStreamResolver.isTemporarilyBlocked(videoId)) return
            val cached = streamUrlPrecacheMap[videoId]
            val hasFreshUrl = cached != null &&
                StreamUrlPolicy.isFresh(cached.resolvedAtMs, System.currentTimeMillis())
            if (videoId.isNotEmpty() && !hasFreshUrl) {
                precacheJob?.cancel()
                precacheJob = scope.launch(Dispatchers.IO) {
                    try {
                        // Let the active track resolve and start buffering first without contention.
                        delay(3000L)
                        Log.d("AppleMusicPlayer", "Gapless Pre-cache: Resolving next track stream: '${nextTrack.title}' ($videoId)")
                        val resolved = com.cypher.music.network.streaming.StreamResolvers.resolve(videoId)
                        val url = resolved?.url
                        if (!url.isNullOrEmpty()) {
                            MediaCacheManager.registerStreamUserAgent(url, resolved.userAgent)
                            streamUrlPrecacheMap[videoId] = CachedStreamUrl(url, System.currentTimeMillis())
                            MediaCacheManager.prefetchStreamChunk(context, url)
                            Log.i("AppleMusicPlayer", "Gapless Pre-cache: Stream + 512KB buffer ready for $videoId (tier=${com.cypher.music.network.StreamingTelemetry.lastTierFor(videoId)})")
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        // A newer track replaced this pre-cache: not a failure.
                        throw e
                    } catch (e: Exception) {
                        Log.w("AppleMusicPlayer", "Gapless Pre-cache failed for $videoId", e)
                    }
                }
            }
        }
    }

    /**
     * Waits for an actual playback start. Returns true when the track is really
     * playing, the user paused, or a newer load replaced this one.
     */
    private suspend fun awaitTrackStart(token: Int, timeoutMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (token != loadAttemptToken) return true
            val snapshot = _state.value
            if (snapshot.isPlaying && !snapshot.isBuffering) return true
            // Advancing audio means the start already happened, even if the IFrame
            // never reported PLAYING (some WebView builds skip that event).
            if (snapshot.currentPositionMs > 1000L) return true
            if (userPausedDuringLoad) return true
            delay(200)
        }
        return false
    }

    /**
     * Single failure path for every engine: mark the track stopped (never playing),
     * record it once, and move the queue forward so one bad stream cannot freeze
     * playback. Three failures in a row stop the queue instead of looping forever.
     */
    private fun onTrackLoadFailed(track: Track, reason: String) {
        Log.e("AppleMusicPlayer", "Playback failed for '${track.title}': $reason")
        _playbackNotice.value = "No se pudo reproducir «${track.title}». Se pasa a la siguiente."
        com.cypher.music.network.StreamingTelemetry.recordError(-1, reason, "PlaybackLoad")
        bufferingWatchdogJob?.cancel()
        _state.update { it.copy(isBuffering = false, isPlaying = false) }
        PlaybackService.updateService(context)

        consecutiveFailures++
        if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) {
            Log.e("AppleMusicPlayer", "Stopping after $consecutiveFailures consecutive failures")
            consecutiveFailures = 0
            return
        }

        val queue = _state.value
        val hasNext = queue.repeatMode != RepeatMode.OFF || queue.queueIndex + 1 < queue.queue.size
        if (!hasNext) return
        scope.launch {
            delay(600)
            val now = _state.value
            if (now.currentTrack?.id == track.id && !now.isPlaying) playNext()
        }
    }

    /**
     * The WebView clock freezing while the UI believes it is playing is the
     * "plays a part and stops" case. Re-seek once, then hand over to the failure
     * path so the queue keeps moving.
     */
    private fun recoverFromStall(track: Track, positionMs: Long) {
        if (stallReloadTrackId == track.id) {
            stallReloadTrackId = null
            onTrackLoadFailed(track, "playback clock stalled at ${positionMs}ms")
            return
        }
        stallReloadTrackId = track.id
        val videoId = extractVideoId(track.streamUrl.ifEmpty { track.id })
        Log.w("AppleMusicPlayer", "Playback clock stalled at ${positionMs}ms; reloading $videoId")
        requestedYouTubeVideoId = videoId
        loadedYouTubeVideoId = null
        _state.update { it.copy(isBuffering = true) }
        youTubePlayer?.loadVideo(videoId, (positionMs / 1000f).coerceAtLeast(0f))
    }

    fun playTrack(
        track: Track,
        newQueue: List<Track> = listOf(track),
        startPositionMs: Long = 0L
    ) {
        pendingRestorePositionMs = null
        val index = newQueue.indexOfFirst { it.id == track.id }.let { if (it == -1) 0 else it }
        val safeStartMs = startPositionMs.coerceAtLeast(0L)

        Log.d("AppleMusicPlayer", "playTrack: '${track.title}' (${track.sourceType}) startAt=${safeStartMs}ms")
        userPausedDuringLoad = false
        ignoredPauseRecoveries = 0
        playCountTracker.startSession(track.id)

        _playbackPositionMs.value = safeStartMs
        _playbackProgress.value = if (track.durationMs > 0 && safeStartMs > 0L) {
            (safeStartMs.toFloat() / track.durationMs.toFloat()).coerceIn(0f, 1f)
        } else 0f

        val previousQueueIds = _state.value.queue.map { it.id }
        _state.update {
            it.copy(
                currentTrack = track,
                queue = newQueue,
                queueIndex = index,
                isBuffering = true,
                isPlaying = true,
                currentPositionMs = safeStartMs,
                durationMs = track.durationMs
            )
        }
        persistSession(force = true)

        // Cancel any previous pre-cache or stream resolution so it doesn't contend with the new track.
        precacheJob?.cancel()
        exoResolveJob?.cancel()

        stallReloadTrackId = null
        lastStallPositionMs = -1L
        stalledTicks = 0
        lastSecondReportAt = System.currentTimeMillis()
        iframeRetryTrackId = null
        lastStatePositionPushAt = 0L
        if (newQueue.map { it.id } != previousQueueIds) shuffleBackup = null

        // Load supervisor. The old watchdog forced "isPlaying" after four seconds,
        // which is how the UI ended up showing playback that had never started: the
        // IFrame stayed cued, no ENDED event arrived, and the queue froze. Now the
        // buffering state only ends on a real PLAYING/READY event; if the start
        // never happens the track is reloaded once and then skipped honestly.
        val loadToken = ++loadAttemptToken
        bufferingWatchdogJob?.cancel()
        bufferingWatchdogJob = scope.launch {
            val streaming = track.sourceType == AudioSourceType.YOUTUBE && !isPlayingOffline
            val deadline = if (streaming) STREAM_START_DEADLINE_MS else LOCAL_START_DEADLINE_MS
            val started = awaitTrackStart(loadToken, deadline)
            if (!started && !userPausedDuringLoad && loadToken == loadAttemptToken) {
                if (streaming) {
                    // A slow network is not a broken engine. While ExoPlayer is still
                    // loading, keep it: swapping engines here cut the sound of songs
                    // that only needed a few more seconds.
                    val stillLoading = streamingViaExo &&
                        exoPlayer.playerError == null &&
                        exoPlayer.playbackState == Player.STATE_BUFFERING &&
                        exoPlayer.isLoading
                    if (stillLoading) {
                        Log.i(
                            "AppleMusicPlayer",
                            "'${track.title}' still loading after ${deadline}ms; keeping the current engine"
                        )
                        return@launch
                    }
                    // The engine is stopped, idle or failed: one retry with the
                    // IFrame engine, then skip the song honestly.
                    val videoId = extractVideoId(track.streamUrl.ifEmpty { track.id })
                    if (iframeRetryTrackId != track.id) {
                        iframeRetryTrackId = track.id
                        Log.w(
                            "AppleMusicPlayer",
                            "No start event for '${track.title}' in ${deadline}ms; retrying with the IFrame engine"
                        )
                        streamUrlPrecacheMap.remove(videoId)
                        startStreamingViaIframe(
                            track,
                            videoId,
                            MediaMetadata.Builder()
                                .setTitle(track.title)
                                .setArtist(track.artist)
                                .setAlbumTitle(track.album)
                                .setArtworkUri(track.artworkUrl?.let { Uri.parse(it) })
                                .build(),
                            _playbackPositionMs.value
                        )
                    } else {
                        Log.w("AppleMusicPlayer", "No start event for '${track.title}' after both engines")
                        onTrackLoadFailed(track, "stream did not start in ${deadline}ms")
                    }
                } else {
                    Log.w("AppleMusicPlayer", "Playback did not start in ${deadline}ms; retrying '${track.title}' once")
                    _state.update { it.copy(isBuffering = true) }
                    exoPlayer.prepare()
                    exoPlayer.play()
                    val localStarted = awaitTrackStart(loadToken, deadline)
                    if (!localStarted && !userPausedDuringLoad && loadToken == loadAttemptToken) {
                        onTrackLoadFailed(track, "playback did not start in ${deadline * 2}ms")
                    }
                }
            }
        }

        // Update Android MediaSession Metadata
        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .setAlbumTitle(track.album)
            .setArtworkUri(track.artworkUrl?.let { Uri.parse(it) })
            .build()

        try {
            // Check if track is downloaded in the private offline vault
            val offlineFile = MediaCacheManager.getOfflineTrackFile(context, track.id)
            val isDownloaded = offlineFile != null && offlineFile.exists() && offlineFile.length() > 10000
            isPlayingOffline = isDownloaded

            if (PlaybackOutputPolicy.usesExoPlayer(track.sourceType == AudioSourceType.LOCAL, isPlayingOffline)) {
                youTubePlayer?.pause()
                startLocalProgressTracker()

                exoPlayer.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                        .setUsage(C.USAGE_MEDIA)
                        .build(),
                    true
                )
                // The silent carrier used for streaming sets ExoPlayer volume to 0.
                // Restore it here, otherwise offline/local tracks stay muted while the
                // UI keeps advancing (the downloaded-track silence bug).
                exoPlayer.volume = 1f
                exoPlayer.repeatMode = Player.REPEAT_MODE_OFF
                val fileUri = if (isPlayingOffline && offlineFile != null) Uri.fromFile(offlineFile) else Uri.parse(track.streamUrl)
                val mediaItem = MediaItem.Builder()
                    .setUri(fileUri)
                    .setMediaMetadata(metadata)
                    .build()

                if (safeStartMs > 0L) {
                    exoPlayer.setMediaItem(mediaItem, safeStartMs)
                } else {
                    exoPlayer.setMediaItem(mediaItem)
                }
                exoPlayer.prepare()
                exoPlayer.play()
                Log.i("AppleMusicPlayer", "Playing '${track.title}' via ExoPlayer (offlineVault=$isPlayingOffline)")
                ensurePlaybackService()
                startFadeIn()
            } else {
                stopLocalProgressTracker()
                // Start the foreground service immediately while the app is still in the
                // foreground from the user's tap; waiting 10s for stream resolution causes
                // ForegroundServiceStartNotAllowedException if the user locks the screen.
                ensurePlaybackService()
                val videoId = extractVideoId(track.streamUrl.ifEmpty { track.id })
                requestedYouTubeVideoId = videoId
                loadedYouTubeVideoId = null
                Log.d("AppleMusicPlayer", "Target YouTube videoId: $videoId")
                // Streams are rendered by ExoPlayer from a resolved direct URL: the
                // WebView IFrame hangs on BUFFERING on several devices, which left the
                // app showing a playing song while only the silent carrier advanced.
                startStreamingViaExo(track, videoId, loadToken, metadata, safeStartMs)
            }
        } catch (e: Exception) {
            Log.e("AppleMusicPlayer", "Error in playTrack", e)
            _state.update { it.copy(isBuffering = false) }
        }
    }

    /**
     * Starts the foreground service once the engine already has a media item, so media3
     * posts its notification (and calls startForeground) with real metadata instead of
     * racing the five second foreground-service deadline while a stream URL resolves.
     */
    private fun ensurePlaybackService() {
        if (PlaybackService.isRunning) return
        try {
            androidx.core.content.ContextCompat.startForegroundService(
                context,
                Intent(context, PlaybackService::class.java)
            )
        } catch (e: Exception) {
            Log.w("AppleMusicPlayer", "Could not start PlaybackService", e)
        }
    }

    /**
     * Switching from a downloaded track to a stream leaves the local file loaded on
     * ExoPlayer while the new URL is resolved, so the previous song keeps sounding
     * under the loading state. This is what made a downloaded track keep playing after
     * skipping to one that was not downloaded, especially when skipping quickly.
     * Silence both engines up front; the new media item replaces the old one when ready.
     */
    private fun silencePreviousAudio() {
        try {
            youTubePlayer?.pause()
            if (exoPlayer.isPlaying || exoPlayer.playWhenReady) {
                exoPlayer.pause()
                Log.d("AppleMusicPlayer", "Previous audio paused while the next track loads")
            }
        } catch (e: Exception) {
            Log.w("AppleMusicPlayer", "Could not pause the previous audio", e)
        }
    }

    /**
     * Plays a YouTube track with ExoPlayer from a direct stream URL, falling back to
     * the official IFrame engine only when no URL can be resolved.
     */
    private fun startStreamingViaExo(
        track: Track,
        videoId: String,
        token: Int,
        metadata: MediaMetadata,
        startPositionMs: Long = 0L
    ) {
        streamingViaExo = false
        pendingYouTubeVideoId = null
        exoResolveJob?.cancel()
        // Resolution can take seconds on a slow network, so stop the old engine before
        // waiting: the previous track must not keep playing under the new one.
        silencePreviousAudio()
        exoResolveJob = scope.launch {
            val cached = streamUrlPrecacheMap[videoId]
            val cachedUrl = cached
                ?.takeIf { StreamUrlPolicy.isFresh(it.resolvedAtMs, System.currentTimeMillis()) }
                ?.url
            val resolved = if (cachedUrl != null) null else try {
                withContext(Dispatchers.IO) {
                    kotlinx.coroutines.withTimeoutOrNull(10_000L) {
                        com.cypher.music.network.streaming.StreamResolvers.resolve(videoId)
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("AppleMusicPlayer", "Could not resolve a direct stream for $videoId", e)
                null
            }
            val directUrl = cachedUrl ?: resolved?.url
            if (token != loadAttemptToken || userPausedDuringLoad) return@launch
            if (directUrl.isNullOrBlank()) {
                Log.w("AppleMusicPlayer", "No direct stream for $videoId; using the IFrame engine")
                startStreamingViaIframe(track, videoId, metadata, startPositionMs)
                return@launch
            }
            MediaCacheManager.registerStreamUserAgent(directUrl, resolved?.userAgent)
            streamUrlPrecacheMap[videoId] = CachedStreamUrl(directUrl, System.currentTimeMillis())
            youTubePlayer?.pause()
            streamingViaExo = true
            exoPlayer.setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                true
            )
            exoPlayer.volume = 1f
            exoPlayer.repeatMode = Player.REPEAT_MODE_OFF
            val item = MediaItem.Builder()
                .setUri(Uri.parse(directUrl))
                .setMediaMetadata(metadata)
                .build()
            if (startPositionMs > 0L) {
                exoPlayer.setMediaItem(item, startPositionMs)
            } else {
                exoPlayer.setMediaItem(item)
            }
            exoPlayer.prepare()
            exoPlayer.play()
            ensurePlaybackService()
            startLocalProgressTracker()
            Log.i(
                "AppleMusicPlayer",
                "Playing '${track.title}' via ExoPlayer (stream, tier=" +
                    "${com.cypher.music.network.StreamingTelemetry.lastTierFor(videoId)})"
            )
            startFadeIn()
        }
    }

    /**
     * The official IFrame engine: a silent ExoPlayer carrier for the media session
     * plus the WebView player. Used only when a direct stream cannot be resolved.
     */
    private fun startStreamingViaIframe(
        track: Track,
        videoId: String,
        metadata: MediaMetadata,
        startPositionMs: Long = 0L
    ) {
        exoResolveJob?.cancel()
        streamingViaExo = false
        requestedYouTubeVideoId = videoId
        loadedYouTubeVideoId = null
        try {
            // The silent carrier keeps the media session alive while the WebView makes
            // the sound. It MUST NOT request audio focus (handleAudioFocus = false),
            // otherwise ExoPlayer steals focus from the WebView and causes an infinite
            // PLAYING -> PAUSED -> BUFFERING stutter loop.
            exoPlayer.setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                false
            )
            exoPlayer.volume = 0f
            exoPlayer.repeatMode = Player.REPEAT_MODE_ONE
            val silentUri = Uri.parse("android.resource://${context.packageName}/${com.cypher.music.R.raw.silence}")
            val activeItem = MediaItem.Builder()
                .setMediaId(track.id)
                .setUri(silentUri)
                .setMediaMetadata(metadata)
                .build()
            exoPlayer.setMediaItem(activeItem)
            exoPlayer.prepare()
            exoPlayer.play()
            ensurePlaybackService()
        } catch (e: Exception) {
            Log.w("AppleMusicPlayer", "Failed to start silent carrier in ExoPlayer", e)
        }

        val player = youTubePlayer
        val startSeconds = (startPositionMs / 1000f).coerceAtLeast(0f)
        val targetVol = ((lastAppliedVolume.takeIf { it > 0.01f } ?: 1f) * 100).toInt()
        if (player != null) {
            Log.d("AppleMusicPlayer", "Calling youTubePlayer.loadVideo($videoId, $startSeconds)")
            player.setVolume(targetVol)
            player.loadVideo(videoId, startSeconds)
        } else {
            Log.w("AppleMusicPlayer", "youTubePlayer not attached yet, queued as pending: $videoId")
            pendingYouTubeVideoId = videoId
            pendingYouTubeStartSeconds = startSeconds
        }
    }

    fun togglePlayPause() {
        val restoredPosition = pendingRestorePositionMs
        if (restoredPosition != null) {
            // A restored session has state but no engine loaded, so toggling would play
            // silence. Start the track and land on the saved position instead.
            val restoredTrack = _state.value.currentTrack ?: return
            pendingRestorePositionMs = null
            val restoredQueue = _state.value.queue.ifEmpty { listOf(restoredTrack) }
            playTrack(restoredTrack, restoredQueue, startPositionMs = restoredPosition)
            return
        }
        val track = _state.value.currentTrack ?: return
        if (exoOwnsAudio) {
            if (exoPlayer.isPlaying) {
                exoPlayer.pause()
            } else {
                exoPlayer.play()
            }
        } else {
            if (_state.value.isPlaying) {
                userPausedDuringLoad = true
                youTubePlayer?.pause()
                if (exoPlayer.isPlaying) exoPlayer.pause()
                _state.update { it.copy(isPlaying = false) }
            } else {
                userPausedDuringLoad = false
                youTubePlayer?.play()
                if (!exoPlayer.isPlaying) exoPlayer.play()
                _state.update { it.copy(isPlaying = true) }
            }
        }
        PlaybackService.updateService(context)
    }

    /**
     * Resumes what the player is already showing: a session restored from the last
     * run (state without engine) or a track the user paused. Used by the
     * "Continuar última sesión" launcher shortcut, so it reuses [togglePlayPause]
     * instead of duplicating the restore-then-seek dance.
     */
    fun resumeLastSession() {
        if (!_state.value.isPlaying) togglePlayPause()
    }

    fun pause() {
        if (exoOwnsAudio) {
            exoPlayer.pause()
        } else {
            userPausedDuringLoad = true
            youTubePlayer?.pause()
            if (exoPlayer.isPlaying) exoPlayer.pause()
            _state.update { it.copy(isPlaying = false) }
        }
        PlaybackService.updateService(context)
    }

    /**
     * Handles ACTION_AUDIO_BECOMING_NOISY (cable unplugged / Bluetooth disconnected).
     *
     * Local and offline playback is paused by ExoPlayer itself through
     * setHandleAudioBecomingNoisy(true), so this only stops the YouTube IFrame engine,
     * whose audio bypasses ExoPlayer. Guarded to avoid duplicate pauses and service
     * updates when nothing is actually playing.
     */
    fun pauseForHeadphoneDisconnect() {
        val snapshot = _state.value
        val track = snapshot.currentTrack ?: return
        if (!snapshot.isPlaying) return
        if (exoOwnsAudio) return

        youTubePlayer?.pause()
        if (exoPlayer.isPlaying) exoPlayer.pause()
        _state.update { it.copy(isPlaying = false) }
        PlaybackService.updateService(context)
    }

    fun seekToProgress(fraction: Float) {
        val track = _state.value.currentTrack ?: return
        val clampedFrac = fraction.coerceIn(0f, 1f)
        val targetMs = (_state.value.durationMs * clampedFrac).toLong()
        lastSeekTimestamp = System.currentTimeMillis()
        _playbackPositionMs.value = targetMs
        _playbackProgress.value = clampedFrac
        _state.update { it.copy(currentPositionMs = targetMs) }

        if (exoOwnsAudio) {
            exoPlayer.seekTo(targetMs)
        } else {
            youTubePlayer?.seekTo(targetMs / 1000f)
        }
    }

    fun playNext() {
        val q = _state.value.queue
        if (q.isEmpty()) return
        if (_state.value.repeatMode == RepeatMode.ONE) {
            val cur = _state.value.currentTrack ?: return
            playTrack(cur, q)
            return
        }
        val nextIdx = if (_state.value.queueIndex + 1 < q.size) {
            _state.value.queueIndex + 1
        } else if (_state.value.repeatMode == RepeatMode.ALL) {
            0
        } else {
            val lastTrack = _state.value.currentTrack ?: q.lastOrNull()
            if (autoplayEnabled && lastTrack != null && !isAutoplayFetching) {
                extendQueueWithAutoplay(lastTrack)
                return
            }
            // End of the queue: stop honestly. Returning here used to leave the UI
            // showing "playing" forever after the last track finished.
            bufferingWatchdogJob?.cancel()
            youTubePlayer?.pause()
            if (exoPlayer.isPlaying) exoPlayer.pause()
            _playbackProgress.value = 1f
            _state.update { it.copy(isPlaying = false, isBuffering = false) }
            PlaybackService.updateService(context)
            persistSession(force = true)
            return
        }
        playTrack(q[nextIdx], q)
    }

    fun setAutoplayEnabled(enabled: Boolean) {
        autoplayEnabled = enabled
    }

    /**
     * Starts immediate playback of [seedTrack] and populates the queue in the background
     * with ~25 dynamically related YouTube Music radio tracks (`RDAMVM`).
     */
    fun startRadio(seedTrack: Track) {
        playTrack(seedTrack, listOf(seedTrack))
        scope.launch {
            val radioTracks = runCatching {
                radioRepository.fetchRadioTracks(
                    seedTrack = seedTrack,
                    excludeIds = setOf(seedTrack.id),
                    limit = 25
                )
            }.getOrDefault(emptyList())

            if (radioTracks.isEmpty()) {
                kotlinx.coroutines.withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(
                        context,
                        "No se encontraron pistas similares para la radio.",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
                return@launch
            }

            val currentSnapshot = _state.value
            if (currentSnapshot.currentTrack?.id == seedTrack.id) {
                val mergedQueue = buildList {
                    addAll(currentSnapshot.queue)
                    val existingIds = currentSnapshot.queue.map { it.id }.toHashSet()
                    for (candidate in radioTracks) {
                        if (existingIds.add(candidate.id)) add(candidate)
                    }
                }
                _state.update { it.copy(queue = mergedQueue) }
                precacheNextTrack()
                persistSession(force = true)
                kotlinx.coroutines.withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(
                        context,
                        "Radio iniciada: ${radioTracks.size} canciones añadidas a la cola",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    private fun extendQueueWithAutoplay(seedTrack: Track) {
        isAutoplayFetching = true
        _state.update { it.copy(isBuffering = true) }
        scope.launch {
            try {
                val existingIds = _state.value.queue.map { it.id }.toSet()
                val additions = runCatching {
                    radioRepository.fetchRadioTracks(
                        seedTrack = seedTrack,
                        excludeIds = existingIds,
                        limit = 15
                    )
                }.getOrDefault(emptyList())

                if (additions.isNotEmpty()) {
                    val currentQueue = _state.value.queue
                    val nextStartIndex = currentQueue.size
                    val extended = currentQueue + additions
                    _state.update { it.copy(queue = extended, queueIndex = nextStartIndex) }
                    playTrack(extended[nextStartIndex], extended)
                } else {
                    bufferingWatchdogJob?.cancel()
                    youTubePlayer?.pause()
                    if (exoPlayer.isPlaying) exoPlayer.pause()
                    _playbackProgress.value = 1f
                    _state.update { it.copy(isPlaying = false, isBuffering = false) }
                    PlaybackService.updateService(context)
                    persistSession(force = true)
                }
            } finally {
                isAutoplayFetching = false
            }
        }
    }

    fun playPrevious() {
        val q = _state.value.queue
        if (q.isEmpty()) return
        if (_state.value.currentPositionMs > 3000L) {
            seekToProgress(0f)
            return
        }
        val currentIndex = _state.value.queueIndex
        if (currentIndex <= 0 && _state.value.repeatMode != RepeatMode.ALL) {
            // Start of the queue: restart it instead of wrapping to the last song, so
            // previous and next stop at the same boundary.
            seekToProgress(0f)
            return
        }
        val prevIdx = if (currentIndex - 1 >= 0) currentIndex - 1 else q.size - 1
        playTrack(q[prevIdx], q)
    }

    fun toggleShuffle() {
        val nextShuffle = !_state.value.isShuffle
        val q = _state.value.queue
        val curTrack = _state.value.currentTrack
        if (nextShuffle && q.size > 2 && curTrack != null) {
            shuffleBackup = q
            val remaining = q.filter { it.id != curTrack.id }.shuffled()
            val newQ = listOf(curTrack) + remaining
            _state.update { it.copy(isShuffle = true, queue = newQ, queueIndex = 0) }
        } else if (!nextShuffle) {
            // Turning shuffle off returns the queue to the order the user had.
            val backup = shuffleBackup
            shuffleBackup = null
            if (backup != null && backup.isNotEmpty()) {
                val restoredIndex = backup.indexOfFirst { it.id == curTrack?.id }.coerceAtLeast(0)
                _state.update {
                    it.copy(isShuffle = false, queue = backup, queueIndex = restoredIndex)
                }
            } else {
                _state.update { it.copy(isShuffle = false) }
            }
        } else {
            _state.update { it.copy(isShuffle = nextShuffle) }
        }
        PlaybackService.updateService(context)
        persistSession(force = true)
    }

    fun toggleRepeat() {
        val nextMode = when (_state.value.repeatMode) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
        _state.update { it.copy(repeatMode = nextMode) }
        PlaybackService.updateService(context)
        persistSession(force = true)
    }

    /** Same song from the same source, so a local file never shadows a YouTube track. */
    fun isTrackInQueue(track: Track): Boolean =
        _state.value.queue.any { it.id == track.id && it.sourceType == track.sourceType }

    /** Adds the song right after the current one. Returns false when it is already queued. */
    fun enqueueNext(track: Track): Boolean {
        if (isTrackInQueue(track)) return false
        val q = _state.value.queue.toMutableList()
        val insertIdx = if (_state.value.queueIndex >= 0) _state.value.queueIndex + 1 else 0
        q.add(insertIdx.coerceAtMost(q.size), track)
        _state.update { it.copy(queue = q) }
        PlaybackService.updateService(context)
        persistSession(force = true)
        return true
    }

    /** Appends at the end of the queue. Returns false when it is already queued. */
    fun addToQueue(track: Track): Boolean {
        if (isTrackInQueue(track)) return false
        val q = _state.value.queue.toMutableList()
        q.add(track)
        _state.update { it.copy(queue = q) }
        PlaybackService.updateService(context)
        persistSession(force = true)
        return true
    }

    /** Empties the queue but keeps playing the current song. Library and files untouched. */
    fun clearQueue() {
        val current = _state.value.currentTrack
        val remaining = if (current != null) listOf(current) else emptyList()
        _state.update {
            it.copy(queue = remaining, queueIndex = if (remaining.isEmpty()) -1 else 0)
        }
        PlaybackService.updateService(context)
        persistSession(force = true)
    }

    fun removeFromQueue(index: Int) {
        val snapshot = _state.value
        val q = snapshot.queue.toMutableList()
        if (index !in q.indices) return
        val wasCurrent = index == snapshot.queueIndex
        q.removeAt(index)
        if (wasCurrent) {
            if (q.isEmpty()) {
                bufferingWatchdogJob?.cancel()
                youTubePlayer?.pause()
                if (exoPlayer.isPlaying) exoPlayer.pause()
                _playbackProgress.value = 0f
                _playbackPositionMs.value = 0L
                _state.update {
                    it.copy(queue = emptyList(), queueIndex = -1, isPlaying = false, isBuffering = false)
                }
                PlaybackService.updateService(context)
                persistSession(force = true)
                return
            }
            // Removing the playing song must jump to the next one instead of leaving the
            // player pointing at an item that no longer exists.
            val nextIndex = index.coerceAtMost(q.size - 1)
            _state.update { it.copy(queue = q, queueIndex = nextIndex) }
            playTrack(q[nextIndex], q)
            return
        }
        val newIdx = when {
            index < snapshot.queueIndex -> snapshot.queueIndex - 1
            else -> snapshot.queueIndex
        }
        _state.update {
            it.copy(queue = q, queueIndex = newIdx.coerceIn(-1, (q.size - 1).coerceAtLeast(-1)))
        }
        PlaybackService.updateService(context)
        persistSession(force = true)
    }

    fun moveQueueItem(from: Int, to: Int) {
        val q = _state.value.queue.toMutableList()
        if (from !in q.indices || to !in q.indices || from == to) return
        val moved = q.removeAt(from)
        q.add(to, moved)
        val current = _state.value.queueIndex
        val newIndex = when {
            current == from -> to
            from < current && to >= current -> current - 1
            from > current && to <= current -> current + 1
            else -> current
        }
        _state.update { it.copy(queue = q, queueIndex = newIndex.coerceIn(0, (q.size - 1).coerceAtLeast(0))) }
        PlaybackService.updateService(context)
        persistSession(force = true)
    }

    fun jumpToQueueIndex(index: Int) {
        val q = _state.value.queue
        if (index in q.indices) {
            playTrack(q[index], q)
        }
    }

    // Master volume setter handling both Local ExoPlayer and YouTube WebView. The
    // applied value is remembered because the IFrame player exposes no volume getter.
    fun setMasterPlaybackVolume(volume: Float, rememberAsUserVolume: Boolean = true) {
        val clamped = volume.coerceIn(0f, 1f)
        if (rememberAsUserVolume) {
            lastAppliedVolume = clamped
        }
        // Local files, downloads and streams rendered by ExoPlayer share one volume
        // knob; only the IFrame fallback needs the WebView volume instead.
        if (exoOwnsAudio) {
            exoPlayer.volume = clamped
        } else {
            youTubePlayer?.setVolume((clamped * 100).toInt())
        }
    }

    fun setCrossfadeDuration(seconds: Int) {
        crossfadeSeconds = seconds
    }

    /**
     * Fraction the countdown sleep timer is currently applying, or null when no
     * timer is inside its fade window. The crossfade ramp and the fade-in must not
     * fight it: they would push the volume back up mid-fade.
     */
    private fun sleepTimerFadeFraction(): Float? {
        val mode = _sleepTimerMode.value
        if (mode == SleepTimerMode.OFF || mode == SleepTimerMode.END_OF_TRACK) return null
        val remaining = _sleepTimerRemainingSeconds.value ?: return null
        val fraction = SleepFade.volumeFraction(remaining)
        return fraction.takeIf { it < 1f }
    }

    /**
     * A cancelled fade ramp, a silent carrier or an old volume write could leave the
     * player near zero while the queue says it plays. Put the user's volume back.
     */
    private fun restoreVolumeIfSilenced() {
        if (sleepTimerFadeFraction() != null) return
        if (fadeInJob?.isActive == true) return
        if (!exoOwnsAudio) return
        if (lastAppliedVolume <= 0.01f) return
        if (kotlin.math.abs(exoPlayer.volume - lastAppliedVolume) < 0.01f) return
        Log.w(
            "AppleMusicPlayer",
            "Volumen restaurado a %.2f (estaba en %.2f)".format(lastAppliedVolume, exoPlayer.volume)
        )
        setMasterPlaybackVolume(lastAppliedVolume)
    }

    private fun startFadeIn() {
        fadeInJob?.cancel()
        // A track starting inside the sleep fade keeps the faded volume instead of
        // jumping to full: the timer is still running.
        sleepTimerFadeFraction()?.let { fraction ->
            setMasterPlaybackVolume(sleepFadeBaseline * fraction)
            return
        }
        val targetVol = lastAppliedVolume.takeIf { it > 0.01f } ?: 1f
        if (crossfadeSeconds <= 0) {
            setMasterPlaybackVolume(targetVol)
            return
        }
        fadeInJob = scope.launch {
            setMasterPlaybackVolume(0f, rememberAsUserVolume = false)
            val steps = (crossfadeSeconds * 10).coerceAtLeast(10)
            val stepDelay = (crossfadeSeconds * 1000L) / steps
            for (i in 0..steps) {
                val vol = (i.toFloat() / steps) * targetVol
                setMasterPlaybackVolume(vol, rememberAsUserVolume = false)
                delay(stepDelay)
            }
            setMasterPlaybackVolume(targetVol)
        }
    }

    private fun checkVolumeTransitions(currentPosMs: Long, totalDurationMs: Long) {
        if (totalDurationMs <= 0) return
        // The countdown timer owns the volume once its fade window starts.
        if (sleepTimerFadeFraction() != null) return
        val remainingMs = totalDurationMs - currentPosMs

        // Check Sleep Timer "Al finalizar la canción" fade-out (last 10s)
        if (_sleepTimerMode.value == SleepTimerMode.END_OF_TRACK) {
            if (remainingMs in 0..10000L) {
                val fade = (remainingMs / 10000f).coerceIn(0f, 1f)
                setMasterPlaybackVolume(fade, rememberAsUserVolume = false)
                return
            }
        }

        // Check Crossfade ramp down
        if (crossfadeSeconds > 0) {
            val crossfadeMs = crossfadeSeconds * 1000L
            if (remainingMs in 0..crossfadeMs) {
                val fade = (remainingMs.toFloat() / crossfadeMs.toFloat()).coerceIn(0f, 1f)
                setMasterPlaybackVolume(fade, rememberAsUserVolume = false)
            }
        }
    }

    fun setSleepTimer(mode: SleepTimerMode) {
        val previousMode = _sleepTimerMode.value
        val hadCountdown = previousMode != SleepTimerMode.OFF &&
            previousMode != SleepTimerMode.END_OF_TRACK
        sleepTimerJob?.cancel()

        if (mode == SleepTimerMode.OFF) {
            // Cancelling, possibly mid-fade: put the volume back where it started.
            setMasterPlaybackVolume(sleepFadeBaseline)
            if (previousMode != SleepTimerMode.OFF) {
                Log.i(
                    "AppleMusicPlayer",
                    "Sleep timer cancelled: volumen restaurado a %.2f".format(sleepFadeBaseline)
                )
            }
        } else {
            // A second timer started while the first was fading would otherwise save
            // a half-faded value as its baseline.
            sleepFadeBaseline = if (hadCountdown) {
                sleepFadeBaseline
            } else {
                lastAppliedVolume.takeIf { it > 0.01f } ?: currentMasterVolume()
            }
            setMasterPlaybackVolume(sleepFadeBaseline)
        }
        _sleepTimerMode.value = mode

        when (mode) {
            SleepTimerMode.OFF -> {
                _sleepTimerRemainingSeconds.value = null
            }
            SleepTimerMode.END_OF_TRACK -> {
                _sleepTimerRemainingSeconds.value = null
            }
            else -> {
                val totalSeconds = mode.minutes * 60L
                val baseline = sleepFadeBaseline
                sleepTimerJob = scope.launch {
                    var remaining = totalSeconds
                    while (remaining > 0 && isActive) {
                        _sleepTimerRemainingSeconds.value = remaining
                        delay(1000)
                        remaining--
                        // Gradual 30 s ramp before pausing, on the same master volume
                        // the fade-in uses, so it also covers downloads.
                        val fraction = SleepFade.volumeFraction(remaining)
                        if (fraction < 1f) {
                            setMasterPlaybackVolume(baseline * fraction)
                            Log.i(
                                "AppleMusicPlayer",
                                "Sleep fade: ${remaining}s restantes, volumen %.2f"
                                    .format(baseline * fraction)
                            )
                        }
                    }
                    // Stop playback and restore the volume the timer found.
                    setMasterPlaybackVolume(0f)
                    pause()
                    setMasterPlaybackVolume(baseline)
                    _sleepTimerMode.value = SleepTimerMode.OFF
                    _sleepTimerRemainingSeconds.value = null
                }
            }
        }
    }

    /**
     * Master volume the player is applying right now (1.0 unless a fade is running).
     * Used as the baseline the sleep fade returns to.
     */
    private fun currentMasterVolume(): Float = lastAppliedVolume

    private fun startLocalProgressTracker() {
        progressJob?.cancel()
        progressJob = scope.launch {
            while (isActive) {
                if (exoOwnsAudio && exoPlayer.isPlaying) {
                    val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                    val dur = exoPlayer.duration.coerceAtLeast(0L)
                    _playbackPositionMs.value = pos
                    val frac = if (dur > 0) (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f) else 0f
                    _playbackProgress.value = frac
                    val now = System.currentTimeMillis()
                    if (now - lastStatePositionPushAt >= 1000L) {
                        lastStatePositionPushAt = now
                        _state.update { it.copy(currentPositionMs = pos) }
                    }

                    checkVolumeTransitions(pos, dur)
                    if (dur > 0 && (dur - pos) in 1000L..25000L) {
                        precacheNextTrack()
                    }
                }
                delay(250)
            }
        }
    }

    private fun stopLocalProgressTracker() {
        progressJob?.cancel()
        progressJob = null
    }

    fun attachLoudnessEnhancer(sessionId: Int) {
        try {
            loudnessEnhancer?.release()
            loudnessEnhancer = null
            if (!isLoudnessEnhancerEnabled) return
            if (sessionId != C.AUDIO_SESSION_ID_UNSET && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.KITKAT) {
                val enhancer = android.media.audiofx.LoudnessEnhancer(sessionId)
                enhancer.setTargetGain(300) // +3 dB gentle boost without clipping Bluetooth codecs
                enhancer.enabled = true
                loudnessEnhancer = enhancer
                Log.d("MusicPlayerManager", "Attached LoudnessEnhancer to audioSessionId: $sessionId")
            }
        } catch (e: Exception) {
            Log.w("MusicPlayerManager", "Could not attach LoudnessEnhancer", e)
        }
    }

    fun setLoudnessEnhancerEnabled(enabled: Boolean) {
        isLoudnessEnhancerEnabled = enabled
        audioPrefs.edit().putBoolean("loudness_normalization", enabled).apply()
        _isLoudnessNormalizationEnabled.value = enabled
        if (enabled) {
            attachLoudnessEnhancer(exoPlayer.audioSessionId)
        } else {
            try {
                loudnessEnhancer?.enabled = false
                loudnessEnhancer?.release()
            } catch (e: Exception) {
                Log.w("MusicPlayerManager", "Error releasing LoudnessEnhancer", e)
            }
            loudnessEnhancer = null
        }
    }

    fun release() {
        runCatching { audioManager?.unregisterAudioDeviceCallback(audioDeviceCallback) }
        sleepTimerJob?.cancel()
        fadeInJob?.cancel()
        listeningTrackerJob?.cancel()
        bufferingWatchdogJob?.cancel()
        stopLocalProgressTracker()
        equalizerManager.release()
        loudnessEnhancer?.release()
        loudnessEnhancer = null
        attachedYouTubePlayer = null
        youTubePlayer = null
        if (activeInstance == this) activeInstance = null
        if (activeMediaLibrarySession == mediaLibrarySession) activeMediaLibrarySession = null
        if (activeMediaSession == mediaSession) activeMediaSession = null
        mediaLibrarySession.release()
        exoPlayer.release()
        scope.cancel()
    }
}
