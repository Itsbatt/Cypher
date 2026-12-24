package com.cypher.desktop.app

import com.cypher.desktop.core.DailyStat
import com.cypher.desktop.core.LibraryData
import com.cypher.desktop.core.LyricDoc
import com.cypher.desktop.core.Lyrics
import com.cypher.desktop.core.ImportPlan
import com.cypher.desktop.core.MatchQuality
import com.cypher.desktop.core.normalizeAccent
import com.cypher.desktop.core.MusicHit
import com.cypher.desktop.core.ParseIssue
import com.cypher.desktop.core.PlaylistPlan
import com.cypher.desktop.core.RemoteTrack
import com.cypher.desktop.core.SpotifyCsv
import com.cypher.desktop.core.SpotifyImportApply
import com.cypher.desktop.core.SpotifyMatcher
import com.cypher.desktop.core.SpotifyRow
import com.cypher.desktop.core.SpotifyZip
import com.cypher.desktop.core.YouTubeApiException
import com.cypher.desktop.core.YouTubeData
import com.cypher.desktop.core.YouTubeImport
import com.cypher.desktop.core.YouTubePlaylistSummary
import com.cypher.desktop.core.Playlist
import com.cypher.desktop.core.RecentSearch
import com.cypher.desktop.core.Scanner
import com.cypher.desktop.core.ShareCode.SharedTrack
import com.cypher.desktop.core.Storage
import com.cypher.desktop.core.Track
import com.cypher.desktop.core.videoKey
import com.cypher.desktop.core.YouTubeMusic
import com.cypher.shared.stats.ListeningRow as KnownRow
import com.cypher.shared.stats.StatsSync
import com.cypher.desktop.player.AudioPlayer
import com.cypher.desktop.player.YouTubeEmbed
import com.cypher.desktop.player.YouTubeWindow
import com.cypher.desktop.importers.YouTubeMusicAccount
import com.cypher.desktop.importers.YouTubeMusicSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/** Filas que llegaron de otro equipo: se guardan aparte para no reenviarlas. */
private const val SYNC_STAT_PREFIX = "sync:"

enum class Screen { HOME, LIBRARY, FAVORITES, PLAYLISTS, STATS, WRAPPED, DOWNLOADS, ONLINE, IMPORT, SETTINGS }

enum class LibrarySection { ALBUMS, SONGS }

enum class SortMode(val label: String) {
    TITLE("Título"), ARTIST("Artista"), ALBUM("Álbum"), ADDED("Añadidas"), DURATION("Duración")
}

/**
 * A YouTube song playing inside the embedded browser. It replaces the download path: the
 * video streams itself and only the position comes back to the app.
 */
data class EmbedSession(
    val videoId: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val artworkUrl: String? = null
)

data class UpdateState(
    val checking: Boolean = false,
    val available: com.cypher.desktop.core.AvailableUpdate? = null,
    val downloading: Boolean = false,
    val progress: Float = 0f,
    val error: String? = null,
    val isMsi: Boolean = false,
    val isPortable: Boolean = false,
    val bannerDismissed: Boolean = false
)

/** Where the tray menu opens, in screen pixels. */
data class TrayMenuAnchor(val x: Int, val y: Int)

data class UiState(
    val data: LibraryData = LibraryData(),
    /** The rename dialog is open (first run uses the same one). */
    val profileSetup: Boolean = false,
    /** Result of the last backup import, shown in Ajustes until the next one. */
    val backupNotice: String? = null,
    val screen: Screen = Screen.HOME,
    val selectedPlaylistId: String? = null,
    val query: String = "",
    val scanning: Boolean = false,
    val scanFound: Int = 0,
    val notice: String? = null,
    val librarySection: LibrarySection = LibrarySection.SONGS,
    val albumFilter: String? = null,
    val artistFilter: String? = null,
    val artistBrowseId: String? = null,
    val sort: SortMode = SortMode.TITLE,
    val queue: List<String> = emptyList(),
    val queueIndex: Int = -1,
    val downloadCandidates: List<Track> = emptyList(),
    val scanningDownloads: Boolean = false,
    val onlineQuery: String = "",
    val onlineHits: List<MusicHit> = emptyList(),
    val onlineArtistHits: List<com.cypher.desktop.core.YouTubeArtistHit> = emptyList(),
    val onlineBusy: Boolean = false,
    val onlineStatus: String? = null,
    val ytDlpAvailable: Boolean = false,
    val onlineQueue: List<MusicHit> = emptyList(),
    val onlineIndex: Int = -1,
    val onlineListName: String? = null,
    val onlineLink: String = "",
    val onlineSaving: Boolean = false,
    val onlineSaved: Int = 0,
    val onlineTotal: Int = 0,
    /** Share string shown in the playlist QR dialog; null when it is closed. */
    val playlistShare: String? = null,
    val playlistShareName: String? = null,
    /** The in-app file picker, already configured by whichever screen opened it. */
    val filePicker: com.cypher.desktop.ui.FilePickerConfig? = null,
    /** The expanded library flyout next to the icon rail. Driven by hover, pinned by click. */
    val libraryPanelOpen: Boolean = false,
    /** The search dropdown under the top bar. */
    val searchOpen: Boolean = false,
    /** The info panel on the right; collapsible to give the centre more room. */
    val rightPanelOpen: Boolean = true,
    /** LETRAS / COLA — the two tabs of the info panel. */
    val rightPanelTab: String = "LETRAS",
    /** The immersive cover + lyrics screen, opened from the panel or the player. */
    val playerExpanded: Boolean = false,
    /** YOUTUBE / SPOTIFY in the import screen. */
    val importTab: String = "YOUTUBE",
    val importBusy: Boolean = false,
    val importStatus: String? = null,
    val spotifyPlan: ImportPlan? = null,
    val spotifySelected: Set<String> = emptySet(),
    val youtubePlan: YouTubeImport.Plan? = null,
    /** True when a playlist from the same link already exists locally. */
    val youtubeExisting: Boolean = false,
    /** Playlists of the signed-in Google account, from the official Data API. */
    val youtubeLibrary: List<YouTubePlaylistSummary> = emptyList(),
    val youtubeLibraryBusy: Boolean = false,
    /** Independent Google consent for YouTube read-only. */
    val youtubeConnected: Boolean = false,
    val youtubeConnecting: Boolean = false,
    val youtubeEmail: String? = null,
    /** Non-null while a YouTube song plays through the embedded player. */
    val embed: EmbedSession? = null,
    /** Set when Chromium could not start, so the YouTube screen can explain why. */
    val ytSetupIssue: com.cypher.desktop.player.YouTubeSetupIssue? = null,
    /** The song that could not open; Retry replays it once Chromium is available. */
    val ytPending: EmbedSession? = null,
    val fullscreenKaraoke: Boolean = false,
    val lyricCardDialogTrack: Track? = null,
    val sleepTimerMinutes: Int? = null,
    val sleepTimerRemainingSeconds: Int? = null,
    val connectServerDialogOpen: Boolean = false,
    val editingTrackMetadataId: String? = null,
    /** Último estado reportado por el móvil conectado vía Cypher Connect. */
    val connectedPhone: com.cypher.desktop.connect.PhoneStatus? = null,
    /** True cuando el PC actúa como mando remoto del móvil (estilo Spotify Connect). */
    val remotePhoneActive: Boolean = false,
    /** Non-null while the tray menu window is open. */
    val trayMenu: TrayMenuAnchor? = null,
    val radioLoading: Boolean = false,
    val updateState: UpdateState = UpdateState(
        isMsi = com.cypher.desktop.core.DesktopUpdater.isMsiInstalled(),
        isPortable = com.cypher.desktop.core.Storage.isPortable
    )
) {
    val currentTrackId: String? get() = queue.getOrNull(queueIndex)
    val isPhoneConnected: Boolean
        get() = connectedPhone != null && (System.currentTimeMillis() - connectedPhone.updatedAt) < 15_000L
    val isControllingPhone: Boolean
        get() = remotePhoneActive && isPhoneConnected
}

/**
 * Single owner of the library document. Every mutation persists with an atomic write, so
 * the app keeps working offline and never depends on the account to remember anything.
 */
class AppState {

    companion object {
        val EQUALIZER_PRESETS = mapOf(
            "FLAT" to listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
            "BASS_BOOST" to listOf(7.0f, 6.0f, 4.5f, 2.0f, 0f, 0f, 0f, 0f, 0f, 0f),
            "ROCK" to listOf(4.5f, 3.5f, 2.0f, -1.0f, -2.0f, -1.0f, 2.0f, 4.0f, 4.5f, 5.0f),
            "POP" to listOf(-1.5f, 1.0f, 3.0f, 4.0f, 3.5f, 1.5f, -1.0f, -1.5f, -1.0f, -1.0f),
            "VOCAL" to listOf(-3.0f, -2.0f, 0f, 2.5f, 4.0f, 4.0f, 3.0f, 1.5f, 0f, -2.0f),
            "ELECTRONIC" to listOf(5.0f, 4.5f, 2.0f, 0f, -2.0f, 2.0f, 1.0f, 2.5f, 4.0f, 4.5f)
        )
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(
        UiState(
            data = Storage.load().let { data ->
                // Repair a theme that arrived without alpha instead of rendering
                // invisible controls until the user picks an accent again.
                data.copy(preferences = data.preferences.copy(accent = normalizeAccent(data.preferences.accent)))
            }
        )
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    // The audio engine starts on the first play, so the library and its tests never
    // depend on JavaFX being available.
    val player = AudioPlayer()
    val playback = player.state
    /** Real Windows media session; silently unavailable outside Windows. */
    private val smtc = com.cypher.desktop.player.SmtcBridge()
    val trayBridge = com.cypher.desktop.ui.SystemTrayBridge()
    private val globalHotkeys = com.cypher.desktop.player.GlobalHotkeys()
    val connectServer = com.cypher.desktop.connect.ConnectServer(this, _state.value.data.preferences.connectServerPort)
    var onRestoreWindow: (() -> Unit)? = null
    var onExitRequested: (() -> Unit)? = null

    private var remoteJob: Job? = null
    private var embedJob: Job? = null
    private var resolveJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var searchOnlineJob: Job? = null
    private var sleepAtSongEnd: Boolean = false
    /** YouTube Music cookie session (same InnerTube mechanism as Android). */
    private var youtubeSession: YouTubeMusicSession? = null

    private var playStartedAt: Long = 0
    private var playStartedTrack: Track? = null

    init {
        YouTubeMusicAccount.loadSession()?.let { saved ->
            youtubeSession = saved
            _state.update {
                it.copy(
                    youtubeConnected = true,
                    youtubeEmail = saved.email ?: "Cuenta de YouTube Music"
                )
            }
        }
        val prefs = _state.value.data.preferences
        player.normalizeVolume = prefs.normalizeVolume
        player.replayGain = prefs.replayGain
        player.crossfadeSeconds = prefs.crossfadeSeconds
        player.equalizerEnabled = prefs.equalizerEnabled
        player.equalizerGains = prefs.equalizerGains
        player.bassBoost = prefs.bassBoost
        com.cypher.desktop.player.DiscordRpc.enabled = prefs.discordRpc
        com.cypher.desktop.player.DiscordRpc.customClientId = prefs.discordClientId

        // System Tray integration
        trayBridge.onPlayPause = { togglePlayback() }
        trayBridge.onNext = { playNext() }
        trayBridge.onPrevious = { playPrevious() }
        trayBridge.onRestore = { onRestoreWindow?.invoke() }
        trayBridge.onExit = { onExitRequested?.invoke() }
        // Right click asks the window to draw the menu: the native popup cannot use the
        // colours the user picked.
        trayBridge.onMenuRequested = { x, y ->
            _state.update { it.copy(trayMenu = TrayMenuAnchor(x, y)) }
        }
        trayBridge.onVolumeUp = {
            if (_state.value.data.preferences.trayVolumeScroll) {
                val v = (_state.value.data.preferences.volume + 0.05f).coerceIn(0f, 1f)
                setVolume(v)
            }
        }
        trayBridge.onVolumeDown = {
            if (_state.value.data.preferences.trayVolumeScroll) {
                val v = (_state.value.data.preferences.volume - 0.05f).coerceIn(0f, 1f)
                setVolume(v)
            }
        }
        trayBridge.initialize()

        // Global hotkeys (Ctrl+Alt+Space, Ctrl+Alt+Arrows)
        globalHotkeys.onPlayPause = { togglePlayback() }
        globalHotkeys.onNext = { playNext() }
        globalHotkeys.onPrevious = { playPrevious() }
        globalHotkeys.onVolumeUp = {
            val v = (_state.value.data.preferences.volume + 0.05f).coerceIn(0f, 1f)
            setVolume(v)
        }
        globalHotkeys.onVolumeDown = {
            val v = (_state.value.data.preferences.volume - 0.05f).coerceIn(0f, 1f)
            setVolume(v)
        }
        if (prefs.globalHotkeys) {
            globalHotkeys.start()
        }

        player.onFinished = {
            if (sleepAtSongEnd) {
                sleepAtSongEnd = false
                _state.update { it.copy(sleepTimerMinutes = null, sleepTimerRemainingSeconds = null) }
                player.stop()
            } else {
                playNext(auto = true)
            }
        }
        player.onCrossfadeTriggered = {
            if (!sleepAtSongEnd && hasNextForAutoAdvance()) {
                playNext(auto = true)
            }
        }
        player.onPlaybackError = { failedTrack, _ ->
            scope.launch {
                val streamCacheDir = Storage.dataDir.resolve("stream-cache").toString()
                if (failedTrack.path.startsWith(streamCacheDir)) {
                    runCatching { File(failedTrack.path).delete() }
                }
                if (canFallbackToYtDlp(failedTrack)) {
                    lastFallbackTrackId = failedTrack.id
                    fallbackToYouTube(failedTrack)
                }
            }
        }
        YouTubeEmbed.onEnded = {
            scope.launch {
                if (sleepAtSongEnd) {
                    sleepAtSongEnd = false
                    _state.update { it.copy(sleepTimerMinutes = null, sleepTimerRemainingSeconds = null) }
                    player.stop()
                } else {
                    playNext(auto = true)
                }
            }
        }
        // A real file taking over means the embed is no longer the source of sound.
        player.onLocalPlay = {
            if (_state.value.embed != null) {
                YouTubeEmbed.command("pause")
                _state.update { it.copy(embed = null) }
            }
        }
        // Windows media keys and the system flyout drive the same queue as the app.
        smtc.onPlay = {
            if (!player.state.value.playing && !player.hasActiveEngine()) {
                togglePlayback()
            } else {
                player.resume()
            }
        }
        smtc.onPause = {
            if (remoteJob?.isActive == true && player.state.value.playing) {
                remoteJob?.cancel()
                YouTubeMusic.cancelActive()
                player.stop()
                _state.update { it.copy(notice = null) }
            } else {
                player.pause()
            }
        }
        smtc.onNext = { playNext() }
        smtc.onPrevious = { playPrevious() }
        smtc.onSeek = { ms ->
            val total = playback.value.durationMs
            if (total > 0) player.seek((ms.toFloat() / total).coerceIn(0f, 1f))
        }
        scope.launch {
            playback.collect { state ->
                smtc.update(state.track, state.playing, state.stopped, state.error != null, state.positionMs, state.durationMs)
                com.cypher.desktop.player.DiscordRpc.update(state.track, state.playing, state.positionMs, state.durationMs)
                trayBridge.updateTooltip(state.track, state.playing)
            }
        }
        _state.update { it.copy(ytDlpAvailable = YouTubeMusic.binary(it.data.preferences.ytDlpPath) != null) }
        if (_state.value.data.preferences.connectServerPort > 0) {
            connectServer.start()
        }
        if (com.cypher.desktop.core.DesktopUpdater.isMsiInstalled()) {
            checkForUpdates()
        }
        restorePlaybackSession()
        scope.launch {
            while (true) {
                kotlinx.coroutines.delay(5_000L)
                if (playback.value.playing) persistPlaybackSession()
            }
        }
    }

    /** Called when the window closes so Windows drops the media session. */
    fun shutdown() {
        persistPlaybackSession(force = true)
        sleepTimerJob?.cancel()
        connectServer.close()
        globalHotkeys.close()
        trayBridge.close()
        com.cypher.desktop.player.DiscordRpc.close()
        YouTubeWindow.close()
        smtc.close()
        // Both engines: JavaFX media and libVLC (when it was used for this session).
        player.release()
    }

    // --------------------------------------------------------------- plumbing

    private fun mutate(block: (LibraryData) -> LibraryData) {
        _state.update { ui ->
            val next = block(ui.data)
            Storage.save(next)
            ui.copy(data = next)
        }
    }

    fun snapshot(): LibraryData = _state.value.data

    /** Imports the phone's ZIP (or its JSON) and reports what was added. */
    fun importBackup(file: java.io.File) {
        runCatching { com.cypher.desktop.core.BackupImport.import(file, _state.value.data) }
            .onSuccess { (merged, summary) ->
                mutate { merged }
                _state.update {
                    it.copy(
                        backupNotice = if (summary.isEmpty) {
                            "«${summary.source}» no traía nada nuevo."
                        } else {
                            "«${summary.source}»: ${summary.playlists} playlists, ${summary.tracks} canciones, ${summary.favorites} favoritos."
                        }
                    )
                }
            }
            .onFailure { error ->
                _state.update { it.copy(backupNotice = "No se pudo importar: ${error.message}") }
            }
    }

    // ---------------------------------------------------------------- profile

    fun closeTrayMenu() = _state.update { if (it.trayMenu == null) it else it.copy(trayMenu = null) }

    fun openProfileSetup() = _state.update { it.copy(profileSetup = true) }

    fun closeProfileSetup() = _state.update { it.copy(profileSetup = false) }

    /**
     * Stores the local display name and optional avatar. "Ahora no" is remembered too, so
     * the welcome screen appears once instead of on every start.
     */
    fun saveProfileName(name: String) = saveProfile(name)

    fun saveProfile(name: String, avatarFile: File? = null, clearAvatar: Boolean = false) {
        val trimmed = name.trim().take(24)
        val nextAvatar = when {
            clearAvatar -> {
                deleteUnusedProfileAvatars(keepPath = null)
                null
            }
            avatarFile != null -> copyProfileAvatar(avatarFile) ?: snapshot().profile.avatarPath
            else -> snapshot().profile.avatarPath
        }
        mutate { data ->
            data.copy(
                profile = data.profile.copy(
                    displayName = trimmed.ifBlank { "Cypher" },
                    avatarPath = nextAvatar
                ),
                profileUpdatedAt = System.currentTimeMillis(),
                profileSetupDone = true
            )
        }
        closeProfileSetup()
    }

    fun setProfileAvatar(file: File?) {
        val nextAvatar = if (file == null) {
            deleteUnusedProfileAvatars(keepPath = null)
            null
        } else {
            copyProfileAvatar(file) ?: return
        }
        mutate { data ->
            data.copy(
                profile = data.profile.copy(avatarPath = nextAvatar),
                profileUpdatedAt = System.currentTimeMillis()
            )
        }
        _state.update {
            it.copy(notice = if (nextAvatar == null) "Foto de perfil eliminada" else "Foto de perfil actualizada")
        }
    }

    private fun copyProfileAvatar(file: File): String? {
        val avatarsDir = Storage.dataDir.resolve("profile-avatars")
        runCatching { java.nio.file.Files.createDirectories(avatarsDir) }
        val extension = file.extension.ifBlank { "png" }.lowercase()
        val target = avatarsDir.resolve("avatar-${System.currentTimeMillis()}.$extension")
        val copied = runCatching {
            java.nio.file.Files.copy(
                file.toPath(), target,
                java.nio.file.StandardCopyOption.REPLACE_EXISTING
            )
            target.toString()
        }.getOrNull() ?: return null
        deleteUnusedProfileAvatars(keepPath = copied)
        return copied
    }

    private fun deleteUnusedProfileAvatars(keepPath: String?) {
        val avatarsDir = Storage.dataDir.resolve("profile-avatars").toFile()
        if (!avatarsDir.isDirectory) return
        avatarsDir.listFiles()?.forEach { candidate ->
            if (candidate.absolutePath != keepPath) {
                runCatching { candidate.delete() }
            }
        }
    }

    /** Test and demo hook: replaces the whole document and persists it. */
    fun replaceLibrary(block: (LibraryData) -> LibraryData) = mutate(block)

    fun select(screen: Screen) = _state.update {
        it.copy(screen = screen, query = "", selectedPlaylistId = null, albumFilter = null, artistFilter = null)
    }

    fun openPlaylist(id: String) = _state.update {
        it.copy(screen = Screen.PLAYLISTS, selectedPlaylistId = id)
    }

    fun setQuery(query: String) = _state.update { it.copy(query = query) }

    fun openSearch() = _state.update { it.copy(searchOpen = true) }

    fun closeSearch() = _state.update { it.copy(searchOpen = false) }

    fun setLibraryPanel(open: Boolean) = _state.update { it.copy(libraryPanelOpen = open) }

    fun toggleRightPanel() = _state.update { it.copy(rightPanelOpen = !it.rightPanelOpen) }

    fun setRightPanelTab(tab: String) = _state.update { it.copy(rightPanelTab = tab, rightPanelOpen = true) }

    /** The full-window cover and lyrics screen. Closing it never stops playback. */
    fun expandPlayer() = _state.update { it.copy(playerExpanded = true) }

    fun collapsePlayer() {
        _state.update { it.copy(playerExpanded = false) }
    }

    fun toggleExpandedPlayer() = _state.update { it.copy(playerExpanded = !it.playerExpanded) }

    // ------------------------------------------------------- recent searches

    /** Keeps the history short and free of duplicates; newest first. */
    private fun LibraryData.withRecent(entry: RecentSearch): LibraryData =
        copy(
            recentSearches = (listOf(entry) + recentSearches.filterNot { it.key == entry.key }).take(12)
        )

    fun recordQuerySearch(query: String) {
        val clean = query.trim()
        if (clean.isEmpty()) return
        mutate { data ->
            data.withRecent(
                RecentSearch(
                    key = "q:${clean.lowercase()}",
                    query = clean,
                    title = clean,
                    subtitle = "Búsqueda",
                    kind = "QUERY",
                    at = System.currentTimeMillis()
                )
            )
        }
    }

    fun recordEntitySearch(kind: String, id: String) {
        val data = _state.value.data
        val (title, subtitle, artwork) = when (kind) {
            "PLAYLIST" -> {
                val playlist = data.playlist(id) ?: return
                Triple(playlist.name, "Lista · ${data.profile.displayName}", playlist.artwork)
            }
            "ALBUM" -> Triple(id, "Álbum", null)
            "ARTIST" -> Triple(id, "Artista", null)
            else -> {
                val view = viewOfData(data, id) ?: return
                Triple(view.first, view.second, view.third)
            }
        }
        mutate { it.withRecent(RecentSearch("$kind:$id", title = title, subtitle = subtitle, kind = kind, targetId = id, artwork = artwork, at = System.currentTimeMillis())) }
    }

    private fun viewOfData(data: LibraryData, id: String): Triple<String, String, String?>? {
        data.track(id)?.let { return Triple(it.title, "Canción · ${it.artist}", it.artwork) }
        return null
    }

    fun removeRecentSearch(key: String) = mutate { data ->
        data.copy(recentSearches = data.recentSearches.filterNot { it.key == key })
    }

    fun clearRecentSearches() = mutate { it.copy(recentSearches = emptyList()) }

    /** Runs a stored entry again: a query fills the field, an entity opens in its screen. */
    fun openRecentSearch(entry: com.cypher.desktop.core.RecentSearch) {
        when (entry.kind) {
            "QUERY" -> _state.update { it.copy(query = entry.query, searchOpen = true) }
            "PLAYLIST" -> {
                openPlaylist(entry.targetId ?: return)
                _state.update { it.copy(searchOpen = false) }
            }
            "ALBUM" -> {
                _state.update { it.copy(screen = Screen.LIBRARY, librarySection = LibrarySection.ALBUMS, albumFilter = entry.targetId) }
                _state.update { it.copy(searchOpen = false) }
            }
            "ARTIST" -> {
                _state.update { it.copy(artistFilter = entry.targetId, artistBrowseId = null, searchOpen = false) }
            }
            else -> {
                entry.targetId?.let { playQueue(listOf(it)) }
                _state.update { it.copy(searchOpen = false) }
            }
        }
    }

    // ------------------------------------------------------------ appearance

    fun setBackgroundMode(mode: String) = mutate { data ->
        data.copy(preferences = data.preferences.copy(backgroundMode = mode))
    }

    fun setLyricsSize(size: String) = mutate { data ->
        data.copy(preferences = data.preferences.copy(lyricsSize = size))
    }

    fun setLyricsAnimation(animation: String) = mutate { data ->
        data.copy(preferences = data.preferences.copy(lyricsAnimation = animation))
    }

    fun setLyricsShader(shader: String) = mutate { data ->
        data.copy(preferences = data.preferences.copy(lyricsShader = shader))
    }

    fun setLyricsLineSpacing(spacing: String) = mutate { data ->
        data.copy(preferences = data.preferences.copy(lyricsLineSpacing = spacing))
    }

    fun setLyricsAlign(align: String) = mutate { data ->
        data.copy(preferences = data.preferences.copy(lyricsAlign = align))
    }

    fun setLyricsColor(color: String) = mutate { data ->
        data.copy(preferences = data.preferences.copy(lyricsColor = color))
    }

    fun setLyricsInactiveOpacity(opacity: Float) = mutate { data ->
        data.copy(preferences = data.preferences.copy(lyricsInactiveOpacity = opacity.coerceIn(0.15f, 0.9f)))
    }

    fun setBackgroundImage(path: String?) = mutate { data ->
        data.copy(preferences = data.preferences.copy(backgroundImage = path, backgroundMode = if (path == null) "ORIGINAL" else "IMAGE"))
    }

    fun setBackgroundBlur(radius: Int) = mutate { data ->
        data.copy(preferences = data.preferences.copy(backgroundBlur = radius.coerceIn(0, 40)))
    }

    fun setBackgroundDim(value: Float) = mutate { data ->
        data.copy(preferences = data.preferences.copy(backgroundDim = value.coerceIn(0f, 0.85f)))
    }

    fun setBackgroundOpacity(value: Float) = mutate { data ->
        data.copy(preferences = data.preferences.copy(backgroundOpacity = value.coerceIn(0.15f, 1f)))
    }

    fun setBackgroundFit(fit: String) = mutate { data ->
        data.copy(preferences = data.preferences.copy(backgroundFit = fit))
    }
    fun setSort(sort: SortMode) = _state.update { it.copy(sort = sort) }
    fun setLibrarySection(section: LibrarySection) = _state.update {
        it.copy(librarySection = section, albumFilter = null, artistFilter = null, artistBrowseId = null)
    }
    fun openAlbum(name: String) = _state.update { it.copy(albumFilter = name) }
    fun openArtist(name: String, browseId: String? = null) = _state.update {
        it.copy(artistFilter = name, artistBrowseId = browseId)
    }
    fun clearFilter() = _state.update { it.copy(albumFilter = null, artistFilter = null, artistBrowseId = null) }
    fun dismissNotice() = _state.update { it.copy(notice = null) }

    // ---------------------------------------------------------------- library

    fun scanFolder(folder: File) {
        if (!folder.isDirectory) {
            _state.update { it.copy(notice = "Esa carpeta no existe.") }
            return
        }
        Storage.backup("prescan")
        _state.update { it.copy(scanning = true, scanFound = 0) }
        scope.launch {
            val found = Scanner.scan(folder) { count -> _state.update { it.copy(scanFound = count) } }
            mutate { data ->
                val byPath = data.tracks.associateBy { it.path }
                val merged = found.map { track ->
                    val previous = byPath[track.path]
                    if (previous == null) track
                    else track.copy(
                        addedAt = previous.addedAt,
                        updatedAt = maxOf(previous.updatedAt, track.updatedAt)
                    )
                }
                DataMutations.reconcileTracks(
                    data.copy(tracks = merged, libraryFolder = folder.absolutePath, lastScanAt = System.currentTimeMillis())
                )
            }
            _state.update { it.copy(scanning = false, notice = "${found.size} pistas en la biblioteca") }
        }
    }

    /** Adds/replaces tracks by id. Used by scans and by tests; never deletes others. */
    fun importTracks(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        mutate { data ->
            val byId = data.tracks.associateBy { it.id }.toMutableMap()
            tracks.forEach { byId[it.id] = it }
            DataMutations.reconcileTracks(data.copy(tracks = byId.values.toList()))
        }
    }

    /**
     * Handles files or folders dropped onto the desktop window:
     * - `.cypherpack` -> imports portable backup
     * - `.zip` / `.csv` / `.json` -> analyzes Spotify export or JSON backup
     * - directories -> scans folder into library
     * - audio files -> reads metadata, adds to library, and starts playing them
     */
    fun handleDroppedFiles(files: List<File>) {
        if (files.isEmpty()) return
        val packs = files.filter { it.isFile && it.extension.equals("cypherpack", ignoreCase = true) }
        packs.forEach { importCypherPack(it) }

        val folders = files.filter { it.isDirectory }
        folders.firstOrNull()?.let { scanFolder(it) }

        val spotifyFiles = files.filter {
            it.isFile && it.extension.lowercase() in setOf("csv", "zip")
        }
        if (spotifyFiles.isNotEmpty()) {
            select(Screen.IMPORT)
            analyzeSpotifyFiles(spotifyFiles)
        }

        val audioExtensions = setOf("mp3", "m4a", "flac", "wav", "ogg", "opus", "aac", "webm", "wma")
        val audioFiles = files.filter { it.isFile && it.extension.lowercase() in audioExtensions }
        if (audioFiles.isNotEmpty()) {
            scope.launch {
                val scanned = withContext(Dispatchers.IO) {
                    audioFiles.mapNotNull { Scanner.read(it) }
                }
                if (scanned.isNotEmpty()) {
                    importTracks(scanned)
                    playQueue(scanned.map { it.id })
                    _state.update { it.copy(notice = "Reproduciendo ${scanned.size} pista(s) arrastrada(s)") }
                }
            }
        }
    }

    suspend fun rescan(): Int = withContext(Dispatchers.IO) {
        val folder = _state.value.data.libraryFolder?.let(::File) ?: return@withContext 0
        val found = Scanner.scan(folder)
        mutate { DataMutations.reconcileTracks(it.copy(tracks = found, lastScanAt = System.currentTimeMillis())) }
        found.size
    }

    // -------------------------------------------------------------- downloads

    /**
     * A downloads folder is just another place to read music from. Nothing is moved or
     * copied: files stay where the user already has them, and only their metadata is read.
     */
    fun scanDownloads(folder: File) {
        if (!folder.isDirectory) {
            _state.update { it.copy(notice = "Esa carpeta no existe.") }
            return
        }
        _state.update { it.copy(scanningDownloads = true) }
        scope.launch {
            val found = Scanner.scan(folder)
            val known = snapshot().tracks.map { it.path }.toSet()
            val candidates = found.filterNot { it.path in known }
            mutate { it.copy(downloadsFolder = folder.absolutePath) }
            _state.update {
                it.copy(
                    scanningDownloads = false,
                    downloadCandidates = candidates,
                    notice = if (candidates.isEmpty()) "No hay archivos nuevos en esa carpeta."
                    else "${candidates.size} archivos listos para añadir"
                )
            }
        }
    }

    fun importDownload(track: Track) {
        importTracks(listOf(track))
        _state.update { it.copy(downloadCandidates = it.downloadCandidates.filterNot { c -> c.id == track.id }) }
    }

    fun importAllDownloads() {
        val pending = _state.value.downloadCandidates
        if (pending.isEmpty()) return
        importTracks(pending)
        _state.update { it.copy(downloadCandidates = emptyList(), notice = "${pending.size} pistas añadidas a la biblioteca") }
    }

    // ------------------------------------------------- playlists (mobile parity)

    /**
     * A playlist cover is just an image the user picks; it is copied inside the profile so
     * the playlist keeps it even if the original file moves, like Android does with SAF.
     */
    /** Opens the app's own picker: no grey Swing dialog anywhere in the UI. */
    fun openFilePicker(config: com.cypher.desktop.ui.FilePickerConfig) {
        _state.update { it.copy(filePicker = config) }
    }

    fun closeFilePicker() {
        _state.update { it.copy(filePicker = null) }
    }

    fun setPlaylistCover(playlistId: String, file: java.io.File?) {
        val covers = Storage.dataDir.resolve("playlist-covers")
        runCatching { java.nio.file.Files.createDirectories(covers) }
        val previous = snapshot().playlist(playlistId)?.artwork
        val next: String? = if (file == null) null else {
            val extension = file.extension.ifBlank { "png" }.lowercase()
            val target = covers.resolve("$playlistId.$extension")
            runCatching {
                java.nio.file.Files.copy(
                    file.toPath(), target,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING
                )
                target.toString()
            }.getOrNull() ?: return
        }
        if (previous != null && previous != next && previous.startsWith(covers.toString())) {
            runCatching { java.nio.file.Files.deleteIfExists(java.nio.file.Path.of(previous)) }
        }
        mutate { data ->
            data.copy(
                playlists = data.playlists.map { playlist ->
                    if (playlist.id != playlistId) playlist
                    else playlist.copy(artwork = next, updatedAt = System.currentTimeMillis())
                }
            )
        }
        _state.update { it.copy(notice = if (next == null) "Portada quitada" else "Portada actualizada") }
    }

    /**
     * Downloads every song that only exists as a YouTube reference and swaps the reference
     * for the downloaded file, so the playlist keeps playing from disk afterwards.
     */
    fun downloadPlaylist(playlistId: String) {
        val current = _state.value
        if (current.onlineSaving) return
        val playlist = current.data.playlist(playlistId) ?: return
        val pending = playlist.trackIds.mapNotNull { current.data.remoteTrack(it) }
            .filter { it.source == "YOUTUBE" && it.available && it.videoKey().isNotBlank() }
        if (pending.isEmpty()) {
            _state.update { it.copy(notice = "Esa playlist ya está descargada.") }
            return
        }
        val folder = current.data.downloadsFolder?.let(::File)
            ?: File(System.getProperty("user.home"), "Music")
        Storage.backup("predownload")
        _state.update { it.copy(onlineSaving = true, onlineSaved = 0, onlineTotal = pending.size) }
        scope.launch {
            var done = 0
            for (remote in pending) {
                _state.update {
                    it.copy(onlineStatus = "Descargando «${remote.title}» (${done + 1}/${pending.size})…")
                }
                val result = runCatching {
                    YouTubeMusic.download(remote.videoKey(), folder, current.data.preferences.ytDlpPath)
                }
                val file = result.getOrNull()
                if (file == null) continue
                val scanned = runCatching { Scanner.read(file) }.getOrNull()
                val local = Track(
                    id = "yt:${remote.videoKey()}:${file.lastModified()}",
                    title = remote.title,
                    artist = remote.artist,
                    album = remote.album.ifBlank { "Cypher" },
                    durationMs = scanned?.durationMs?.takeIf { it > 0 } ?: remote.durationMs,
                    path = file.absolutePath,
                    artwork = remote.artworkUrl,
                    addedAt = file.lastModified(),
                    updatedAt = file.lastModified()
                )
                importTracks(listOf(local))
                mutate { data ->
                    data.copy(
                        playlists = data.playlists.map { entry ->
                            if (entry.id != playlistId) entry
                            else entry.copy(
                                trackIds = entry.trackIds.map { if (it == remote.id) local.id else it }.distinct(),
                                updatedAt = System.currentTimeMillis()
                            )
                        }
                    )
                }
                done++
                _state.update { it.copy(onlineSaved = done) }
            }
            _state.update {
                it.copy(
                    onlineSaving = false,
                    onlineTotal = 0,
                    onlineStatus = null,
                    notice = "«${playlist.name}»: $done de ${pending.size} descargadas"
                )
            }
        }
    }

    /** Deletes the audio behind this playlist and drops the local copies from the library. */
    fun removePlaylistDownloads(playlistId: String) {
        val current = _state.value
        val playlist = current.data.playlist(playlistId) ?: return
        val localIds = playlist.trackIds.filter { current.data.track(it) != null }.toSet()
        if (localIds.isEmpty()) {
            _state.update { it.copy(notice = "Esa playlist no tiene descargas.") }
            return
        }
        localIds.forEach { id ->
            current.data.track(id)?.path?.let { path ->
                runCatching { java.nio.file.Files.deleteIfExists(java.nio.file.Path.of(path)) }
            }
        }
        mutate { data ->
            data.copy(
                tracks = data.tracks.filterNot { it.id in localIds },
                playlists = data.playlists.map { entry ->
                    if (entry.id != playlistId) entry
                    else entry.copy(trackIds = entry.trackIds.filterNot { it in localIds })
                }
            )
        }
        _state.update { it.copy(notice = "Descargas de «${playlist.name}» eliminadas") }
    }

    /** Builds the cypher://p2p share string and opens the QR dialog. */
    fun openPlaylistShare(playlistId: String) {
        val data = snapshot()
        val playlist = data.playlist(playlistId) ?: return
        val tracks = playlist.trackIds.mapNotNull { id ->
            data.track(id)?.let { SharedTrack(it.title, it.artist, it.album, it.durationMs, null, "LOCAL") }
                ?: data.remoteTrack(id)?.let {
                    SharedTrack(
                        it.title, it.artist, it.album, it.durationMs,
                        it.videoId.ifBlank { null }, it.source
                    )
                }
        }
        val code = com.cypher.desktop.core.ShareCode.encode(
            com.cypher.desktop.core.ShareCode.Payload(playlist.name, playlist.description, tracks)
        )
        _state.update { it.copy(playlistShare = code, playlistShareName = playlist.name) }
    }

    fun closePlaylistShare() {
        _state.update { it.copy(playlistShare = null, playlistShareName = null) }
    }

    /** Adds a playlist from a pasted code; its songs join the library as references. */
    fun importSharedPlaylist(code: String) {
        val data = snapshot()
        val payload = runCatching { com.cypher.desktop.core.ShareCode.decode(code) }.getOrElse { error ->
            _state.update { it.copy(notice = "Código no válido: ${error.message}") }
            return
        }
        val playlist = com.cypher.desktop.core.ShareCode.toPlaylist(payload, data)
        val remote = payload.tracks.filter { it.videoId != null }.mapNotNull { shared ->
            val id = "yt_${shared.videoId}"
            if (data.remoteTrack(id) != null) null else RemoteTrack(
                id = id,
                videoId = shared.videoId.orEmpty(),
                title = shared.title,
                artist = shared.artist,
                album = shared.album,
                durationMs = shared.durationMs,
                source = "YOUTUBE"
            )
        }
        val ids = (playlist.trackIds + remote.map { it.id }).distinct()
        val missing = remote.filterNot { incoming -> data.remoteTracks.any { it.id == incoming.id } }
        mutate {
            it.copy(
                remoteTracks = it.remoteTracks + missing,
                playlists = it.playlists + playlist.copy(trackIds = ids)
            )
        }
        _state.update { it.copy(notice = "«${playlist.name}» añadida: ${ids.size} canciones") }
    }

    // ------------------------------------------------------- youtube music

    fun setOnlineQuery(query: String) = _state.update { it.copy(onlineQuery = query) }

    /** Drops "(Official Video)", "[Lyrics]" and similar tags from a pasted title. */
    private fun cleanSearchQuery(query: String): String {
        val builder = StringBuilder()
        var depth = 0
        for (character in query) {
            when {
                character == '(' || character == '[' -> depth++
                (character == ')' || character == ']') && depth > 0 -> depth--
                depth == 0 -> builder.append(character)
            }
        }
        val junk = setOf("official", "video", "audio", "lyrics", "letra", "hd", "4k", "remaster", "remastered")
        return builder.toString()
            .replace(',', ' ')
            .replace('-', ' ')
            .split(' ')
            .map { it.trim() }
            .filter { it.isNotEmpty() && it.lowercase() !in junk }
            .joinToString(" ")
    }

    fun searchOnline() {
        // Collapse the whitespace pasted from YouTube titles: ytsearch treats it as noise.
        val query = _state.value.onlineQuery.trim().split(' ')
            .filter { it.isNotEmpty() }
            .joinToString(" ")
        if (query.isEmpty()) return
        searchOnlineJob?.cancel()
        _state.update { it.copy(onlineBusy = true, onlineQuery = query, onlineStatus = "Buscando «$query»…") }
        searchOnlineJob = scope.launch {
            val configured = _state.value.data.preferences.ytDlpPath
            val artistsDeferred = async {
                runCatching { com.cypher.desktop.core.YouTubeArtistClient.searchArtists(query, limit = 4) }
                    .getOrDefault(emptyList())
            }
            val first = runCatching {
                withContext(Dispatchers.IO) {
                    YouTubeMusic.search(query, limit = 20, configured = configured)
                }
            }
            var hits = first.getOrDefault(emptyList())
            var failure = first.exceptionOrNull()?.message

            if (hits.isEmpty() && first.isSuccess && isActive) {
                // YouTube Music finds the song, not the upload, once the tags are gone.
                val cleaned = cleanSearchQuery(query)
                if (cleaned.isNotEmpty() && cleaned != query) {
                    val retry = runCatching {
                        withContext(Dispatchers.IO) {
                            YouTubeMusic.search(cleaned, limit = 20, configured = configured)
                        }
                    }
                    hits = retry.getOrDefault(emptyList())
                    failure = retry.exceptionOrNull()?.message
                }
            }

            val artistHits = artistsDeferred.await()
            if (!isActive) return@launch
            // ytsearch lists the same upload under several ids.
            val unique = hits.distinctBy { it.videoId }
            _state.update { current ->
                current.copy(
                    onlineBusy = false,
                    // A failed search must not wipe the list the user is looking at.
                    onlineHits = if (unique.isEmpty() && failure != null) current.onlineHits else unique,
                    onlineArtistHits = if (artistHits.isNotEmpty() || failure == null) artistHits else current.onlineArtistHits,
                    onlineListName = null,
                    onlineStatus = when {
                        failure != null -> "No se pudo buscar: $failure"
                        unique.isEmpty() -> "Sin resultados para «$query»."
                        else -> "${unique.size} resultados para «$query»"
                    }
                )
            }
        }
    }

    fun setOnlineLink(link: String) = _state.update { it.copy(onlineLink = link) }

    /** Loads a YouTube Music playlist/album URL into the list, without resolving streams. */
    fun loadOnlinePlaylist() {
        val link = _state.value.onlineLink.trim()
        if (link.isEmpty()) return
        _state.update { it.copy(onlineBusy = true, onlineStatus = "Leyendo la playlist…") }
        scope.launch {
            val result = runCatching { YouTubeMusic.playlist(link, _state.value.data.preferences.ytDlpPath) }
            val list = result.getOrNull()
            if (list == null) {
                _state.update {
                    it.copy(
                        onlineBusy = false,
                        onlineStatus = "No se pudo abrir la playlist: ${result.exceptionOrNull()?.message ?: "error desconocido"}"
                    )
                }
                return@launch
            }
            val plan = YouTubeImport.plan(list)
            val exists = _state.value.data.playlists.any {
                it.origin == "YOUTUBE" && it.sourceUrl == plan.sourceKey
            }
            _state.update {
                it.copy(
                    onlineBusy = false,
                    onlineHits = list.hits,
                    onlineListName = list.title,
                    youtubePlan = plan,
                    youtubeExisting = exists,
                    onlineStatus = if (plan.unavailable > 0) {
                        "${list.hits.size} canciones en «${list.title}» · ${plan.unavailable} no disponibles"
                    } else {
                        "${list.hits.size} canciones en «${list.title}»"
                    }
                )
            }
        }
    }

    /** Plays one result and keeps the visible list as the streaming queue. */
    fun playOnline(hit: MusicHit) {
        val visible = _state.value.onlineHits
        val index = visible.indexOfFirst { it.videoId == hit.videoId }.coerceAtLeast(0)
        if (isControllingPhone()) {
            val list = visible.ifEmpty { listOf(hit) }
            sendHitsToPhone(list, index)
            return
        }
        _state.update {
            it.copy(onlineQueue = visible.ifEmpty { listOf(hit) }, onlineIndex = index)
        }
        startOnline(index)
    }

    /** Plays a track handed off over LAN from Cypher Android (`play_track`). */
    fun playRemoteHandoff(
        videoId: String,
        title: String,
        artist: String,
        durationMs: Long,
        artwork: String?,
        positionMs: Long = 0L
    ) {
        val hit = MusicHit(
            videoId = videoId,
            title = title,
            artist = artist,
            durationMs = durationMs,
            thumbnail = artwork
        )
        _state.update {
            it.copy(onlineQueue = listOf(hit), onlineIndex = 0)
        }
        startOnline(0, initialPositionMs = positionMs)
    }

    /** Reproduce en este PC una lista que llega del móvil (playlist o cola del teléfono). */
    fun playRemoteList(hits: List<MusicHit>, startIndex: Int = 0, listName: String? = "Cypher móvil") {
        if (hits.isEmpty()) return
        playOnlineList(hits, startIndex, listName)
    }

    /**
     * Reproduce una lista del móvil que puede traer canciones sin vídeo de YouTube
     * (archivos locales del teléfono). Primero se arranca lo que ya tiene vídeo; si hay
     * huecos, el PC busca cada uno por título y artista y mantiene el orden original.
     */
    fun playRemoteRequests(
        requests: List<com.cypher.desktop.connect.RemoteTrackRequest>,
        startIndex: Int = 0,
        listName: String? = "Cypher móvil"
    ) {
        if (requests.isEmpty()) return
        val playable = requests.mapNotNull { it.toHitOrNull() }
        if (playable.size == requests.size) {
            playOnlineList(playable, startIndex, listName)
            return
        }
        val label = listName ?: "la lista"
        _state.update { it.copy(onlineBusy = true, onlineStatus = "Buscando en YouTube Music «$label»…") }
        scope.launch {
            val hits = ArrayList<MusicHit>(requests.size)
            var playIndex = 0
            var missing = 0
            withContext(Dispatchers.IO) {
                val configured = snapshot().preferences.ytDlpPath
                for ((position, request) in requests.withIndex()) {
                    val hit = request.toHitOrNull() ?: runCatching {
                        YouTubeMusic.search(request.query, limit = 1, configured = configured).firstOrNull()
                    }.getOrNull()?.let { found ->
                        MusicHit(
                            videoId = found.videoId,
                            title = request.title.ifBlank { found.title },
                            artist = request.artist.ifBlank { found.artist },
                            durationMs = request.durationMs.takeIf { it > 0 } ?: found.durationMs,
                            thumbnail = request.artwork ?: found.thumbnail
                        )
                    }
                    if (hit == null) {
                        missing++
                        continue
                    }
                    if (position == startIndex) playIndex = hits.size
                    hits.add(hit)
                }
            }
            if (hits.isEmpty()) {
                _state.update {
                    it.copy(
                        onlineBusy = false,
                        onlineStatus = "No se encontró ninguna canción de «$label» en YouTube Music."
                    )
                }
                return@launch
            }
            _state.update { it.copy(onlineBusy = false) }
            playOnlineList(hits, playIndex, listName)
            if (missing > 0) {
                _state.update {
                    it.copy(notice = "$missing canciones de «$label» no están en YouTube Music")
                }
            }
        }
    }

    private fun com.cypher.desktop.connect.RemoteTrackRequest.toHitOrNull(): MusicHit? {
        if (videoId.isBlank()) return null
        return MusicHit(
            videoId = videoId,
            title = title,
            artist = artist,
            durationMs = durationMs,
            thumbnail = artwork
        )
    }

    /**
     * Añade al final (o justo después) una canción que llega del móvil, sin cortar lo que
     * suena. Devuelve false cuando el PC no puede mezclarla con su cola actual.
     */
    fun addRemoteToQueue(
        videoId: String,
        title: String,
        artist: String,
        durationMs: Long = 0L,
        artwork: String? = null,
        next: Boolean = false,
        query: String = ""
    ): Boolean {
        val id = videoId.trim()
        // Un archivo local del teléfono no trae vídeo: el PC busca su equivalente.
        if (id.isEmpty()) {
            val text = query.trim().ifBlank {
                listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")
            }
            if (text.isBlank()) return false
            scope.launch {
                val found = withContext(Dispatchers.IO) {
                    runCatching {
                        YouTubeMusic.search(text, limit = 1, configured = snapshot().preferences.ytDlpPath)
                            .firstOrNull()
                    }.getOrNull()
                }
                if (found == null) {
                    _state.update { it.copy(notice = "No se encontró «$text» en YouTube Music.") }
                } else {
                    addRemoteToQueue(found.videoId, found.title, found.artist, found.durationMs, found.thumbnail, next)
                }
            }
            return true
        }
        val hit = MusicHit(videoId = id, title = title, artist = artist, durationMs = durationMs, thumbnail = artwork)
        val ui = _state.value
        if (ui.onlineQueue.isNotEmpty()) {
            if (ui.onlineQueue.any { it.videoId == id }) return true
            val list = ui.onlineQueue.toMutableList()
            val at = if (next) (ui.onlineIndex + 1).coerceIn(0, list.size) else list.size
            list.add(at, hit)
            val index = when {
                next && at <= ui.onlineIndex -> ui.onlineIndex + 1
                else -> ui.onlineIndex
            }
            _state.update {
                it.copy(
                    onlineQueue = list,
                    onlineIndex = index,
                    notice = if (next) "Se reproducirá a continuación" else "Añadida a la cola"
                )
            }
            return true
        }
        // Suena un archivo de la biblioteca local: su cola usa ids de la biblioteca y no
        // admite vídeos de YouTube. Se convierte la canción en la cola viva sin cortarla.
        val playing = playback.value.track
        if (ui.queue.isEmpty() && playing != null && (playing.id.startsWith("yt:") || playing.id.startsWith("yt_"))) {
            val current = MusicHit(
                videoId = playing.id.removePrefix("yt:").removePrefix("yt_"),
                title = playing.title,
                artist = playing.artist,
                durationMs = playing.durationMs,
                thumbnail = playing.artwork
            )
            // Solo hay una canción en la cola viva: al añadir otra, "al final" y "a
            // continuación" son el mismo sitio.
            _state.update {
                it.copy(queue = emptyList(), queueIndex = -1, onlineQueue = listOf(current, hit), onlineIndex = 0,
                    notice = "Añadida a la cola")
            }
            return true
        }
        _state.update {
            it.copy(notice = "El PC está reproduciendo tu biblioteca local; envía la canción para sonar en el PC.")
        }
        return false
    }

    /** Busca en YouTube lo que suena en el móvil y lo pone aquí. Sirve para archivos locales. */
    fun playRemoteQuery(query: String) {
        val text = query.trim()
        if (text.isBlank()) return
        _state.update { it.copy(onlineBusy = true, onlineStatus = "Buscando «$text»…") }
        scope.launch {
            val result = runCatching {
                YouTubeMusic.search(text, limit = 5, configured = _state.value.data.preferences.ytDlpPath)
            }
            val hit = result.getOrDefault(emptyList()).firstOrNull()
            if (hit == null) {
                _state.update { it.copy(onlineBusy = false, onlineStatus = "No se encontró «$text» en YouTube Music.") }
                return@launch
            }
            _state.update { it.copy(onlineBusy = false) }
            playOnlineList(listOf(hit), 0, "Cypher móvil")
        }
    }

    /**
     * Radio a partir de la canción que el usuario tocó en el móvil. Se genera y suena en
     * el PC: en modo remoto el teléfono no debe reproducir nada por su cuenta.
     */
    fun playRemoteRadio(videoId: String, title: String, artist: String) {
        val text = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")
        val label = title.ifBlank { text }
        _state.update { it.copy(onlineBusy = true, onlineStatus = "Preparando la radio de «$label»…") }
        scope.launch {
            val configured = snapshot().preferences.ytDlpPath
            val seed = videoId.takeIf { it.isNotBlank() } ?: withContext(Dispatchers.IO) {
                runCatching { YouTubeMusic.search(text, limit = 1, configured = configured).firstOrNull() }.getOrNull()
            }?.videoId
            if (seed.isNullOrBlank()) {
                _state.update {
                    it.copy(onlineBusy = false, onlineStatus = "No se encontró «$label» en YouTube Music.")
                }
                return@launch
            }
            val rawHits = withContext(Dispatchers.IO) {
                runCatching { YouTubeMusic.radio(seed, limit = 25, configured = configured) }
                    .getOrDefault(emptyList())
            }
            val hits = withContext(Dispatchers.Default) {
                com.cypher.shared.recommendations.RecommendationDiversifier.diversifyRecommendations(
                    candidates = rawHits,
                    idOf = { it.videoId },
                    artistOf = { it.artist },
                    seedArtist = artist,
                    seedId = seed,
                    maxPerArtist = 2,
                    limit = 25
                )
            }
            if (hits.isEmpty()) {
                _state.update {
                    it.copy(onlineBusy = false, onlineStatus = "No hay radio para «$label» en YouTube Music.")
                }
                return@launch
            }
            _state.update { it.copy(onlineBusy = false) }
            playOnlineList(hits, 0, "Radio · $label")
        }
    }

    /** Reordena la cola del PC desde el mando del móvil. */
    fun moveQueue(from: Int, to: Int) {
        if (isControllingPhone()) {
            connectServer.enqueuePhoneCommand("queue_move", from = from, to = to)
            return
        }
        val current = _state.value
        if (from !in current.queue.indices || to !in current.queue.indices || from == to) return
        val q = current.queue.toMutableList()
        val item = q.removeAt(from)
        q.add(to, item)
        val activeIndex = when {
            current.queueIndex == from -> to
            from < current.queueIndex && to >= current.queueIndex -> current.queueIndex - 1
            from > current.queueIndex && to <= current.queueIndex -> current.queueIndex + 1
            else -> current.queueIndex
        }
        _state.update { it.copy(queue = q, queueIndex = activeIndex) }
    }

    // ---- cola online (lo que suena desde YouTube, incluido lo que manda el móvil)

    fun playOnlineIndex(index: Int) {
        val ui = _state.value
        if (index !in ui.onlineQueue.indices) return
        _state.update { it.copy(onlineIndex = index) }
        startOnline(index)
    }

    fun removeOnlineFromQueue(index: Int) {
        val ui = _state.value
        if (index !in ui.onlineQueue.indices) return
        val list = ui.onlineQueue.toMutableList()
        val wasCurrent = index == ui.onlineIndex
        list.removeAt(index)
        if (list.isEmpty()) {
            _state.update { it.copy(onlineQueue = emptyList(), onlineIndex = -1) }
            return
        }
        val nextIndex = when {
            index < ui.onlineIndex -> ui.onlineIndex - 1
            wasCurrent -> ui.onlineIndex.coerceAtMost(list.lastIndex)
            else -> ui.onlineIndex
        }
        _state.update { it.copy(onlineQueue = list, onlineIndex = nextIndex) }
        if (wasCurrent) startOnline(nextIndex)
    }

    fun moveOnlineQueue(from: Int, to: Int) {
        val ui = _state.value
        if (from !in ui.onlineQueue.indices || to !in ui.onlineQueue.indices || from == to) return
        val list = ui.onlineQueue.toMutableList()
        val item = list.removeAt(from)
        list.add(to, item)
        val activeIndex = when {
            ui.onlineIndex == from -> to
            from < ui.onlineIndex && to >= ui.onlineIndex -> ui.onlineIndex - 1
            from > ui.onlineIndex && to <= ui.onlineIndex -> ui.onlineIndex + 1
            else -> ui.onlineIndex
        }
        _state.update { it.copy(onlineQueue = list, onlineIndex = activeIndex) }
    }

    /** Deja solo la canción que suena, sin cortarla. */
    fun clearOnlineQueue() {
        val ui = _state.value
        val current = ui.onlineQueue.getOrNull(ui.onlineIndex)
        if (current == null) {
            _state.update { it.copy(onlineQueue = emptyList(), onlineIndex = -1) }
        } else {
            _state.update { it.copy(onlineQueue = listOf(current), onlineIndex = 0) }
        }
    }

    /** Starts the whole visible list: search results or a loaded playlist. */
    fun playOnlineAll() {
        val hits = _state.value.onlineHits
        if (hits.isEmpty()) return
        _state.update { it.copy(onlineQueue = hits, onlineIndex = 0) }
        startOnline(0)
    }

    fun playOnlineList(hits: List<MusicHit>, startIndex: Int = 0, listName: String? = null) {
        if (hits.isEmpty()) return
        val idx = startIndex.coerceIn(0, hits.lastIndex)
        if (isControllingPhone()) {
            sendHitsToPhone(hits, idx)
            return
        }
        _state.update { it.copy(onlineQueue = hits, onlineIndex = idx, onlineListName = listName) }
        startOnline(idx)
    }

    /**
     * Downloads the audio and plays it with the local engine. It is the fallback for the
     * songs YouTube will not embed, and it is exactly what the app did before the iframe.
     */
    private fun playDownloaded(videoId: String, title: String, artist: String, durationMs: Long, artwork: String? = null) {
        val resolvedArtwork = artwork?.takeIf { it.isNotBlank() } ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    YouTubeMusic.cachedAudio(videoId, snapshot().preferences.ytDlpPath) { step ->
                        _state.update { it.copy(notice = "$step «$title»") }
                    }
                }
            }
            val audio = result.getOrNull()
            if (audio == null) {
                _state.update {
                    it.copy(notice = "No se pudo reproducir «$title»: ${result.exceptionOrNull()?.message ?: "error"}")
                }
                return@launch
            }
            val track = Track(
                id = "yt:$videoId",
                title = title,
                artist = artist,
                album = "Cypher",
                durationMs = durationMs,
                path = audio.absolutePath,
                artwork = resolvedArtwork
            )
            player.play(track)
            _state.update { it.copy(notice = null) }
        }
    }

    private fun startOnline(index: Int, initialPositionMs: Long = 0L) {
        pendingRestoreSession = null
        lastFallbackTrackId = null
        val hit = _state.value.onlineQueue.getOrNull(index) ?: return
        _state.update {
            it.copy(
                queue = emptyList(),
                queueIndex = -1,
                onlineBusy = false,
                onlineIndex = index,
                onlineStatus = "Sonando: ${hit.title}"
            )
        }
        // Native direct stream with zero lag and no separate window
        playNativeStream(hit.videoId, hit.title, hit.artist, hit.durationMs, hit.thumbnail, initialPositionMs = initialPositionMs)
    }

    private fun advanceOnline(auto: Boolean) {
        val current = _state.value
        if (current.onlineQueue.isEmpty()) return
        if (current.data.preferences.repeat == "ONE" && auto) {
            startOnline(current.onlineIndex.coerceAtLeast(0))
            return
        }
        var next = current.onlineIndex + 1
        if (next > current.onlineQueue.lastIndex) {
            if (current.data.preferences.repeat == "ALL" || !auto) next = 0
            else if (current.data.preferences.autoplay) {
                extendWithAutoplay()
                return
            } else {
                player.stop()
                return
            }
        }
        startOnline(next)
    }

    /** Downloads the audio into the downloads folder (or ~/Music) and adds it to the library. */
    fun downloadOnline(hit: MusicHit) {
        val folder = _state.value.data.downloadsFolder?.let(::File)
            ?: File(System.getProperty("user.home"), "Music")
        _state.update { it.copy(onlineBusy = true, onlineStatus = "Descargando «${hit.title}»…") }
        Storage.backup("predownload")
        scope.launch {
            val result = runCatching { YouTubeMusic.download(hit.videoId, folder, _state.value.data.preferences.ytDlpPath) }
            val file = result.getOrNull()
            if (file == null) {
                _state.update {
                    it.copy(
                        onlineBusy = false,
                        onlineStatus = "No se pudo descargar: ${result.exceptionOrNull()?.message ?: "error desconocido"}"
                    )
                }
                return@launch
            }
            val scanned = runCatching { Scanner.read(file) }.getOrNull()
            val fallback = Track(
                id = "yt:${hit.videoId}:${file.lastModified()}",
                title = hit.title,
                artist = hit.artist,
                album = "Cypher",
                durationMs = hit.durationMs,
                path = file.absolutePath,
                addedAt = file.lastModified(),
                updatedAt = file.lastModified()
            )
            // yt-dlp's tags can come empty ("Artista desconocido"); the search result is
            // the better source for the display name, while the file keeps its real tags.
            val track = (scanned ?: fallback).copy(
                title = hit.title.ifBlank { scanned?.title.orEmpty() },
                artist = hit.artist.ifBlank { scanned?.artist ?: fallback.artist },
                durationMs = scanned?.durationMs?.takeIf { it > 0 } ?: hit.durationMs
            )
            importTracks(listOf(track))
            mutate { it.copy(downloadsFolder = folder.absolutePath) }
            _state.update {
                it.copy(
                    onlineBusy = false,
                    onlineStatus = "Descargada y añadida: ${file.name}",
                    notice = "${track.title} añadida desde YouTube Music"
                )
            }
        }
    }

    /**
     * Saves the loaded YouTube Music list as a local playlist: each song is downloaded,
     * imported and added in order. Stoppable, one download at a time.
     */
    fun saveOnlinePlaylist(limit: Int = Int.MAX_VALUE, folder: File? = null) {
        val current = _state.value
        if (current.onlineHits.isEmpty() || current.onlineSaving) return
        val hits = current.onlineHits.take(limit)
        val title = current.onlineListName?.takeIf { it.isNotBlank() } ?: "Playlist de YouTube Music"
        val target = folder ?: current.data.downloadsFolder?.let(::File)
            ?: File(System.getProperty("user.home"), "Music")
        val playlistId = createPlaylist(title, "Importada de YouTube Music") ?: return
        Storage.backup("predownload")
        _state.update {
            it.copy(
                onlineSaving = true,
                onlineSaved = 0,
                onlineTotal = hits.size,
                onlineStatus = "Guardando «$title» (0/${hits.size})…"
            )
        }
        scope.launch {
            var done = 0
            var skipped = 0
            for (hit in hits) {
                if (!_state.value.onlineSaving) break
                _state.update { it.copy(onlineStatus = "Descargando ${done + 1}/${hits.size}: ${hit.title}") }
                val file = runCatching {
                    YouTubeMusic.download(hit.videoId, target, _state.value.data.preferences.ytDlpPath)
                }.getOrNull()
                if (file == null) {
                    skipped++
                    continue
                }
                val scanned = runCatching { Scanner.read(file) }.getOrNull()
                val base = scanned ?: Track(
                    id = "yt:${hit.videoId}:${file.lastModified()}",
                    title = hit.title,
                    artist = hit.artist,
                    album = title,
                    durationMs = hit.durationMs,
                    path = file.absolutePath,
                    addedAt = file.lastModified(),
                    updatedAt = file.lastModified()
                )
                val track = base.copy(
                    title = hit.title.ifBlank { base.title },
                    artist = hit.artist.ifBlank { base.artist },
                    album = title,
                    artwork = hit.thumbnail ?: base.artwork,
                    durationMs = base.durationMs.takeIf { it > 0 } ?: hit.durationMs
                )
                importTracks(listOf(track))
                addToPlaylist(playlistId, track.id)
                if (done == 0 && hit.thumbnail != null) setPlaylistArtwork(playlistId, hit.thumbnail)
                done++
                _state.update { it.copy(onlineSaved = done) }
            }
            if (done == 0) {
                // An empty playlist would be noise: nothing could be downloaded.
                deletePlaylist(playlistId)
                _state.update {
                    it.copy(onlineSaving = false, onlineStatus = "No se pudo descargar ninguna canción de «$title»")
                }
                return@launch
            }
            mutate { it.copy(downloadsFolder = target.absolutePath) }
            _state.update {
                it.copy(
                    onlineSaving = false,
                    onlineStatus = when {
                        done == hits.size -> "Playlist guardada: $done canciones en «$title»"
                        skipped > 0 -> "Playlist guardada con $done de ${hits.size}: $skipped no se pudieron descargar"
                        else -> "Guardado detenido: $done de ${hits.size} canciones"
                    }
                )
            }
        }
    }

    fun stopOnlineSave() {
        _state.update { it.copy(onlineSaving = false, onlineStatus = "Deteniendo la descarga…") }
    }

    private fun setPlaylistArtwork(playlistId: String, artwork: String) {
        mutate { data ->
            data.copy(playlists = data.playlists.map { if (it.id == playlistId) it.copy(artwork = artwork) else it })
        }
    }

    fun installYtDlp() {
        _state.update { it.copy(onlineBusy = true, onlineStatus = "Descargando yt-dlp…") }
        scope.launch {
            val result = runCatching { YouTubeMusic.install() }
            val file = result.getOrNull()
            if (file == null) {
                _state.update {
                    it.copy(
                        onlineBusy = false,
                        onlineStatus = "No se pudo instalar yt-dlp: ${result.exceptionOrNull()?.message ?: "error desconocido"}"
                    )
                }
                return@launch
            }
            mutate { it.copy(preferences = it.preferences.copy(ytDlpPath = file.absolutePath)) }
            _state.update {
                it.copy(onlineBusy = false, ytDlpAvailable = true, onlineStatus = "yt-dlp instalado y listo.")
            }
        }
    }

    fun setYtDlpPath(path: String?) {
        val file = path?.let(::File)
        if (file == null || !file.isFile) {
            _state.update { it.copy(onlineStatus = "Ese archivo no existe.") }
            return
        }
        mutate { it.copy(preferences = it.preferences.copy(ytDlpPath = file.absolutePath)) }
        _state.update { it.copy(ytDlpAvailable = true, onlineStatus = "yt-dlp listo: ${file.name}") }
    }

    // --------------------------------------------------------------- playback

    /** Starts a queue. Repeat/shuffle are honoured by [playNext]. */
    fun playQueue(ids: List<String>, startIndex: Int = 0) {
        val clean = ids.distinct()
        if (clean.isEmpty()) return
        val index = startIndex.coerceIn(0, clean.lastIndex)
        if (isControllingPhone()) {
            sendTrackIdsToPhone(clean, index)
            return
        }
        _state.update { it.copy(queue = clean, queueIndex = index, onlineQueue = emptyList(), onlineIndex = -1) }
        startTrack(clean[index])
    }

    fun play(track: Track) = playQueue(listOf(track.id))

    fun addToQueue(trackId: String) {
        if (isControllingPhone()) {
            payloadForTrackId(trackId)?.let { p ->
                connectServer.enqueuePhoneCommand(
                    action = "queue_add_track",
                    videoId = p.videoId.takeIf { it.isNotBlank() },
                    query = p.query.takeIf { it.isNotBlank() },
                    title = p.title,
                    artist = p.artist,
                    album = p.album,
                    artwork = p.artwork,
                    durationMs = p.durationMs,
                    next = false
                )
                _state.update { it.copy(notice = "Añadida a la cola del móvil") }
            }
            return
        }
        val current = _state.value
        if (current.queue.isEmpty()) {
            playQueue(listOf(trackId))
            return
        }
        val nextQueue = if (current.queue.contains(trackId)) current.queue else current.queue + trackId
        _state.update { it.copy(queue = nextQueue, notice = "Añadida a la cola") }
    }

    fun removeFromQueue(index: Int) {
        if (isControllingPhone()) {
            connectServer.enqueuePhoneCommand("queue_remove", index.toString())
            return
        }
        val current = _state.value
        if (index !in current.queue.indices) return
        val updated = current.queue.toMutableList()
        updated.removeAt(index)
        if (updated.isEmpty()) {
            _state.update { it.copy(queue = emptyList(), queueIndex = -1) }
            return
        }
        val wasCurrent = index == current.queueIndex
        val nextIndex = when {
            index < current.queueIndex -> current.queueIndex - 1
            wasCurrent -> current.queueIndex.coerceAtMost(updated.lastIndex)
            else -> current.queueIndex
        }
        _state.update { it.copy(queue = updated, queueIndex = nextIndex) }
        if (wasCurrent) {
            startTrack(updated[nextIndex])
        }
    }

    fun clearQueue() {
        if (isControllingPhone()) {
            connectServer.enqueuePhoneCommand("queue_clear")
            _state.update { it.copy(notice = "Cola del móvil limpiada") }
            return
        }
        val current = _state.value
        if (current.queue.isEmpty()) return
        val activeId = current.queue.getOrNull(current.queueIndex)
        if (current.queue.size > 1 && activeId != null) {
            _state.update { it.copy(queue = listOf(activeId), queueIndex = 0, notice = "Cola limpiada") }
        } else {
            _state.update { it.copy(queue = emptyList(), queueIndex = -1, notice = "Cola vacía") }
        }
    }

    fun playNext(trackId: String) {
        if (isControllingPhone()) {
            payloadForTrackId(trackId)?.let { p ->
                connectServer.enqueuePhoneCommand(
                    action = "queue_add_track",
                    videoId = p.videoId.takeIf { it.isNotBlank() },
                    query = p.query.takeIf { it.isNotBlank() },
                    title = p.title,
                    artist = p.artist,
                    album = p.album,
                    artwork = p.artwork,
                    durationMs = p.durationMs,
                    next = true
                )
                _state.update { it.copy(notice = "Se reproducirá a continuación en el móvil") }
            }
            return
        }
        val current = _state.value
        if (current.queue.isEmpty()) {
            playQueue(listOf(trackId))
            return
        }
        val q = current.queue.toMutableList()
        q.remove(trackId)
        val insertAt = (current.queueIndex + 1).coerceIn(0, q.size)
        q.add(insertAt, trackId)
        _state.update { it.copy(queue = q, notice = "Se reproducirá a continuación") }
    }

    fun playPlaylist(playlistId: String, shuffled: Boolean = false) {
        val data = snapshot()
        val playlist = data.playlist(playlistId) ?: return
        // Local files and imported YouTube references play from the same queue; only
        // true gaps (an unavailable video) are skipped.
        val ids = playlist.trackIds.filter { id ->
            data.track(id) != null ||
                data.remoteTrack(id)?.let { it.source == "YOUTUBE" && it.available } == true
        }
        if (ids.isEmpty()) {
            _state.update { it.copy(notice = "Esa playlist no tiene canciones que se puedan reproducir.") }
            return
        }
        playQueue(if (shuffled) ids.shuffled() else ids)
    }

    @Volatile
    private var lastFallbackTrackId: String? = null

    internal fun canFallbackToYtDlp(track: Track): Boolean {
        if (track.id == lastFallbackTrackId) return false
        val streamCacheDir = Storage.dataDir.resolve("stream-cache").toString()
        if (track.path.startsWith(streamCacheDir)) return false
        return track.title.isNotBlank() ||
            track.artist.isNotBlank() ||
            track.id.startsWith("yt:") ||
            track.id.startsWith("yt_")
    }

    /** Last resort: local file missing or unplayable, so look the same song up and stream it via yt-dlp. */
    private fun fallbackToYouTube(track: Track) {
        lastFallbackTrackId = track.id
        _state.update {
            it.copy(
                onlineBusy = true,
                notice = "Buscando «${track.title}» en YouTube Music (yt-dlp)…"
            )
        }
        scope.launch {
            val directVideoId = when {
                track.id.startsWith("yt:") -> track.id.removePrefix("yt:").substringBefore(':')
                track.id.startsWith("yt_") -> track.id.removePrefix("yt_").substringBefore(':')
                else -> null
            }?.takeIf { it.length == 11 }
            if (directVideoId != null) {
                _state.update { it.copy(onlineBusy = false) }
                playNativeStream(directVideoId, track.title, track.artist, track.durationMs, track.artwork, customTrackId = track.id)
                return@launch
            }
            val query = listOf(track.title, track.artist).filter { it.isNotBlank() }.joinToString(" ")
            val result = runCatching { YouTubeMusic.search(query, limit = 5, configured = _state.value.data.preferences.ytDlpPath) }
            val hit = result.getOrDefault(emptyList()).firstOrNull()
            if (hit == null) {
                _state.update {
                    it.copy(
                        onlineBusy = false,
                        notice = "«${track.title}» no se pudo reproducir ni encontrar con yt-dlp."
                    )
                }
                delay(1500)
                playNext(auto = true)
                return@launch
            }
            _state.update { it.copy(onlineBusy = false) }
            playNativeStream(hit.videoId, track.title, track.artist, track.durationMs, track.artwork ?: hit.thumbnail, customTrackId = track.id)
        }
    }

    private fun startTrack(trackId: String, initialPositionMs: Long = 0L) {
        pendingRestoreSession = null
        lastFallbackTrackId = null
        flushListening()
        val data = snapshot()
        val track = data.track(trackId)
        if (track == null) {
            val remote = data.remoteTrack(trackId)
            if (remote != null && remote.source == "YOUTUBE") {
                startRemoteYouTube(remote)
                return
            }
            if (remote != null && (remote.title.isNotBlank() || remote.artist.isNotBlank())) {
                fallbackToYouTube(
                    Track(
                        id = remote.id,
                        title = remote.title,
                        artist = remote.artist,
                        album = remote.album,
                        durationMs = remote.durationMs,
                        path = "",
                        artwork = remote.artworkUrl
                    )
                )
                return
            }
            if (remote != null) {
                _state.update {
                    it.copy(
                        notice = "«${remote.title}» vino de Spotify y aún no tiene una versión reproducible. " +
                            "Búscala en YouTube Music o elige otra coincidencia."
                    )
                }
                return
            }
            _state.update { it.copy(notice = "Esa canción ya no está en la biblioteca.") }
            return
        }
        // A library entry can survive its file (moved, deleted, another PC). Instead of a
        // dead click, the same song is streamed from YouTube Music.
        if (!track.path.startsWith("http") && !java.io.File(track.path).isFile) {
            fallbackToYouTube(track)
            return
        }
        playStartedAt = System.currentTimeMillis()
        playStartedTrack = track
        player.play(track, initialPositionMs = initialPositionMs)
        mutate { data ->
            data.copy(recent = (listOf(track.id) + data.recent.filterNot { it == track.id }).take(24))
        }
        registerPlay(track)
    }

    /** Adds the elapsed listening time of the current track to today's rollup. */
    fun flushListening() {
        val track = playStartedTrack ?: return
        val elapsed = (System.currentTimeMillis() - playStartedAt).coerceAtLeast(0)
        playStartedTrack = null
        if (elapsed < 2_000) return
        val day = java.time.LocalDate.now().toString()
        val now = System.currentTimeMillis()
        mutate { data ->
            val existing = data.stats.firstOrNull { it.day == day && it.trackId == track.id }
            val stat = if (existing == null) {
                DailyStat(day, track.id, elapsed, 0, track.title, track.artist, track.album, track.artwork, now)
            } else {
                existing.copy(
                    listenDurationMs = existing.listenDurationMs + elapsed,
                    title = track.title,
                    artist = track.artist,
                    album = track.album,
                    lastListenedAt = now
                )
            }
            val stats = data.stats.filterNot { it.day == day && it.trackId == track.id } + stat
            val next = data.copy(stats = stats)
            next
        }
    }

    /**
     * A favorite from the phone can carry a stream URL. Desktop plays it if it is still
     * valid; an expired URL surfaces as a playback error instead of a silent click.
     */
    fun playNext(auto: Boolean = false) {
        if (!auto && isControllingPhone()) {
            connectServer.enqueuePhoneCommand("next")
            return
        }
        val current = _state.value
        if (current.queue.isEmpty()) {
            // A YouTube Music queue streams item by item; the library queue stays untouched.
            if (current.onlineQueue.isNotEmpty() && current.onlineIndex >= 0) advanceOnline(auto)
            return
        }
        val repeat = current.data.preferences.repeat
        if (repeat == "ONE" && auto) {
            startTrack(current.queue.getOrElse(current.queueIndex) { return })
            return
        }
        var nextIndex = current.queueIndex + 1
        if (nextIndex > current.queue.lastIndex) {
            if (repeat == "ALL" || !auto) nextIndex = 0
            else if (current.data.preferences.autoplay) {
                extendWithAutoplay()
                return
            } else {
                player.stop()
                flushListening()
                return
            }
        }
        _state.update { it.copy(queueIndex = nextIndex) }
        startTrack(current.queue[nextIndex])
    }

    fun playPrevious() {
        if (isControllingPhone()) {
            connectServer.enqueuePhoneCommand("previous")
            return
        }
        val current = _state.value
        if (current.queue.isEmpty()) {
            if (current.onlineQueue.isNotEmpty() && current.onlineIndex >= 0) {
                startOnline((current.onlineIndex - 1).coerceAtLeast(0))
            }
            return
        }
        flushListening()
        val index = if (current.queueIndex <= 0) current.queue.lastIndex else current.queueIndex - 1
        _state.update { it.copy(queueIndex = index) }
        startTrack(current.queue[index])
    }

    private var autoplayJob: kotlinx.coroutines.Job? = null
    private var preMuteVolume: Float = 0.8f

    fun toggleAutoplay() {
        mutate { it.copy(preferences = it.preferences.copy(autoplay = !it.preferences.autoplay)) }
    }

    fun seekDeltaMs(deltaMs: Long) {
        if (isControllingPhone()) {
            val phone = _state.value.connectedPhone ?: return
            val dur = phone.durationMs
            if (dur <= 0L) return
            val target = (phone.positionMs + deltaMs).coerceIn(0L, dur)
            seek(target.toFloat() / dur.toFloat())
            return
        }
        val pb = playback.value
        val dur = pb.durationMs
        if (pb.track == null || dur <= 0L) return
        val target = (pb.positionMs + deltaMs).coerceIn(0L, dur)
        seek(target.toFloat() / dur.toFloat())
    }

    fun toggleMute() {
        val currentVol = if (isControllingPhone()) {
            _state.value.connectedPhone?.volume ?: 0.8f
        } else {
            snapshot().preferences.volume
        }
        if (currentVol > 0.01f) {
            preMuteVolume = currentVol
            setVolume(0f)
        } else {
            setVolume(preMuteVolume.coerceIn(0.1f, 1f))
        }
    }

    private fun hasNextForAutoAdvance(): Boolean {
        val current = _state.value
        val repeat = current.data.preferences.repeat
        if (current.queue.isNotEmpty()) {
            return repeat != "OFF" || current.queueIndex < current.queue.lastIndex || current.data.preferences.autoplay
        }
        if (current.onlineQueue.isNotEmpty() && current.onlineIndex >= 0) {
            return repeat != "OFF" || current.onlineIndex < current.onlineQueue.lastIndex || current.data.preferences.autoplay
        }
        return false
    }

    private fun extendWithAutoplay() {
        if (autoplayJob?.isActive == true) return
        val seed = playback.value.track ?: run {
            player.stop()
            flushListening()
            return
        }
        autoplayJob?.cancel()
        autoplayJob = scope.launch {
            _state.update { it.copy(onlineBusy = true, onlineStatus = "Buscando canciones similares…") }
            val configured = snapshot().preferences.ytDlpPath
            val vid = when {
                seed.id.startsWith("yt:") -> seed.id.removePrefix("yt:")
                seed.id.startsWith("yt_") -> seed.id.removePrefix("yt_")
                else -> withContext(Dispatchers.IO) {
                    YouTubeMusic.search("${seed.artist} ${seed.title}", limit = 1, configured = configured)
                        .firstOrNull()?.videoId
                }
            }
            if (vid.isNullOrBlank()) {
                _state.update { it.copy(onlineBusy = false) }
                player.stop()
                flushListening()
                return@launch
            }
            val existingVids = _state.value.onlineQueue.map { it.videoId }.toSet() + vid
            val rawHits = withContext(Dispatchers.IO) {
                YouTubeMusic.radio(vid, limit = 15, configured = configured)
                    .filterNot { it.videoId in existingVids }
            }
            val radioHits = withContext(Dispatchers.Default) {
                com.cypher.shared.recommendations.RecommendationDiversifier.diversifySequence(
                    tracks = rawHits,
                    idOf = { it.videoId },
                    artistOf = { it.artist },
                    seedArtist = seed.artist,
                    maxPerArtist = 2
                )
            }
            if (radioHits.isEmpty()) {
                _state.update { it.copy(onlineBusy = false) }
                player.stop()
                flushListening()
                return@launch
            }
            val currentOnline = _state.value.onlineQueue
            val nextStart = currentOnline.size
            _state.update {
                it.copy(
                    queue = emptyList(),
                    queueIndex = -1,
                    onlineQueue = currentOnline + radioHits,
                    onlineIndex = nextStart,
                    onlineBusy = false,
                    onlineStatus = "Autoplay · ${radioHits.first().title}"
                )
            }
            startOnline(nextStart)
        }
    }

    /**
     * Deja la reproducción en el estado pedido en vez de invertirla. El mando usa "play"
     * y "pause", que antes se enviaban como "toggle": pedir play pausaba la canción.
     */
    fun setPlaying(playing: Boolean) {
        if (playback.value.playing == playing) return
        togglePlayback()
    }

    @Volatile
    private var pendingRestoreSession: com.cypher.desktop.core.SavedPlaybackSession? = null

    private fun restorePlaybackSession() {
        val session = com.cypher.desktop.core.PlaybackSessionStore.load() ?: return
        val track = session.track ?: return
        val data = snapshot()
        val validQueue = session.queue.filter { data.track(it) != null || data.remoteTrack(it) != null }
        val safeQueueIndex = if (validQueue.isNotEmpty()) {
            session.queueIndex.coerceIn(0, validQueue.lastIndex)
        } else -1
        val safeOnlineIndex = if (session.onlineQueue.isNotEmpty()) {
            session.onlineIndex.coerceIn(0, session.onlineQueue.lastIndex)
        } else -1
        pendingRestoreSession = session.copy(
            queue = validQueue,
            queueIndex = safeQueueIndex,
            onlineIndex = safeOnlineIndex
        )
        _state.update {
            it.copy(
                queue = validQueue,
                queueIndex = safeQueueIndex,
                onlineQueue = session.onlineQueue.map { h ->
                    MusicHit(
                        videoId = h.videoId,
                        title = h.title,
                        artist = h.artist,
                        durationMs = h.durationMs,
                        thumbnail = h.thumbnail
                    )
                },
                onlineIndex = safeOnlineIndex,
                onlineListName = session.onlineListName
            )
        }
        player.restorePreview(track, session.positionMs, session.durationMs)
    }

    private fun persistPlaybackSession(force: Boolean = false) {
        val pb = playback.value
        val track = pb.track ?: pendingRestoreSession?.track ?: return
        val ui = _state.value
        val session = com.cypher.desktop.core.SavedPlaybackSession(
            track = track,
            queue = ui.queue,
            queueIndex = ui.queueIndex,
            onlineQueue = ui.onlineQueue.take(150).map { h ->
                com.cypher.desktop.core.SavedOnlineHit(
                    videoId = h.videoId,
                    title = h.title,
                    artist = h.artist,
                    durationMs = h.durationMs,
                    thumbnail = h.thumbnail
                )
            },
            onlineIndex = ui.onlineIndex,
            onlineListName = ui.onlineListName,
            positionMs = pb.positionMs.coerceAtLeast(0L),
            durationMs = pb.durationMs.coerceAtLeast(track.durationMs),
            savedAt = System.currentTimeMillis()
        )
        if (force) {
            com.cypher.desktop.core.PlaybackSessionStore.save(session)
        } else {
            scope.launch(Dispatchers.IO) {
                com.cypher.desktop.core.PlaybackSessionStore.save(session)
            }
        }
    }

    fun togglePlayback() {
        if (isControllingPhone()) {
            connectServer.enqueuePhoneCommand("toggle")
            return
        }
        val restored = pendingRestoreSession
        if (restored != null && _state.value.embed == null) {
            pendingRestoreSession = null
            when {
                restored.queue.isNotEmpty() && restored.queueIndex in restored.queue.indices -> {
                    startTrack(restored.queue[restored.queueIndex], initialPositionMs = restored.positionMs)
                }
                restored.onlineQueue.isNotEmpty() && restored.onlineIndex in restored.onlineQueue.indices -> {
                    startOnline(restored.onlineIndex, initialPositionMs = restored.positionMs)
                }
                restored.track != null -> {
                    player.play(restored.track, initialPositionMs = restored.positionMs)
                }
            }
            return
        }
        val embed = _state.value.embed
        if (embed != null) {
            YouTubeEmbed.command("toggle")
            player.external(YouTubeEmbed.positionMs, embed.durationMs, !YouTubeEmbed.playing)
            return
        }
        if (remoteJob?.isActive == true && player.state.value.playing) {
            remoteJob?.cancel()
            YouTubeMusic.cancelActive()
            player.stop()
            _state.update { it.copy(notice = null) }
            return
        }
        if (!player.state.value.playing && !player.hasActiveEngine()) {
            val ui = _state.value
            when {
                ui.queue.isNotEmpty() && ui.queueIndex in ui.queue.indices -> {
                    startTrack(ui.queue[ui.queueIndex], initialPositionMs = player.state.value.positionMs)
                }
                ui.onlineQueue.isNotEmpty() && ui.onlineIndex in ui.onlineQueue.indices -> {
                    startOnline(ui.onlineIndex, initialPositionMs = player.state.value.positionMs)
                }
                else -> {
                    val currentTrack = player.state.value.track
                    if (currentTrack != null) {
                        player.play(currentTrack, initialPositionMs = player.state.value.positionMs)
                    } else {
                        snapshot().tracks.firstOrNull()?.let { playQueue(listOf(it.id)) }
                    }
                }
            }
            return
        }
        if (_state.value.queue.isEmpty()) {
            // A stream from YouTube Music has no queue: it toggles like any other track.
            if (player.state.value.track != null) player.toggle()
            else snapshot().tracks.firstOrNull()?.let { playQueue(listOf(it.id)) }
            return
        }

        player.toggle()
    }

    fun seek(fraction: Float) {
        if (isControllingPhone()) {
            connectServer.enqueuePhoneCommand("seek", fraction.coerceIn(0f, 1f).toString())
            return
        }
        val embed = _state.value.embed
        if (embed != null) {
            val total = YouTubeEmbed.durationMs.takeIf { it > 0 } ?: embed.durationMs
            YouTubeEmbed.command("seek:${(total * fraction.coerceIn(0f, 1f)).toLong()}")
            return
        }
        val restored = pendingRestoreSession
        if (restored != null && _state.value.embed == null && restored.track != null) {
            val dur = restored.durationMs.takeIf { it > 0L } ?: restored.track.durationMs
            val targetMs = (dur * fraction.coerceIn(0f, 1f)).toLong().coerceAtLeast(0L)
            pendingRestoreSession = restored.copy(positionMs = targetMs)
            player.restorePreview(restored.track, targetMs, dur)
            return
        }
        player.seek(fraction)
    }

    /**
     * Plays YouTube Music streams directly and natively with JavaFX MediaPlayer.
     * Caches high-quality AAC/M4A/MP4 audio locally for instant subsequent replays,
     * eliminates CEF/Chromium popups, UI freezes and audio latency.
     */
    private fun playNativeStream(
        videoId: String,
        title: String,
        artist: String,
        durationMs: Long,
        artwork: String? = null,
        customTrackId: String? = null,
        initialPositionMs: Long = 0L
    ) {
        val resolvedArtwork = artwork?.takeIf { it.isNotBlank() } ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
        val trackId = customTrackId ?: "yt:$videoId"
        val track = Track(
            id = trackId,
            title = title,
            artist = artist,
            album = "Cypher",
            durationMs = durationMs,
            path = "stream:$videoId",
            artwork = resolvedArtwork
        )
        player.preview(track, 0, durationMs)
        _state.update { it.copy(embed = null, notice = "Cargando audio de «$title»…", ytSetupIssue = null, ytPending = null) }

        remoteJob?.cancel()
        // A skipped song leaves yt-dlp running in the background: it keeps downloading into
        // the cache and holds memory. Kill it before starting the next one, except if
        // preBufferNext is already downloading this exact videoId.
        YouTubeMusic.cancelActive(exceptVideoId = videoId)
        remoteJob = scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    YouTubeMusic.cachedAudio(videoId, snapshot().preferences.ytDlpPath) { step ->
                        _state.update { it.copy(notice = "$step «$title»") }
                    }
                }
            }
            val audio = result.getOrNull()
            if (audio == null || !audio.isFile || audio.length() == 0L) {
                // The song was skipped while downloading: say nothing about it.
                if (!isActive) return@launch
                val err = result.exceptionOrNull()?.message ?: "Error al obtener audio"
                // Stopping with the real reason beats skipping: a broken yt-dlp used to
                // walk the whole queue and leave the user with no idea why.
                player.stop()
                _state.update { it.copy(notice = "No se pudo reproducir «$title»: $err") }
                return@launch
            }
            if (!isActive) return@launch

            val playableTrack = track.copy(path = audio.absolutePath)
            playStartedAt = System.currentTimeMillis()
            playStartedTrack = playableTrack
            player.play(playableTrack, initialPositionMs)
            _state.update { it.copy(notice = null) }

            mutate { data ->
                data.copy(recent = (listOf(playableTrack.id) + data.recent.filterNot { it == playableTrack.id }).take(24))
            }
            registerPlay(playableTrack)

            preBufferNext()
        }
    }

    private fun preBufferNext() {
        val current = _state.value
        val nextId: String? = when {
            current.queue.isNotEmpty() && current.queueIndex in 0 until current.queue.lastIndex -> current.queue[current.queueIndex + 1]
            current.onlineQueue.isNotEmpty() && current.onlineIndex in 0 until current.onlineQueue.lastIndex -> current.onlineQueue[current.onlineIndex + 1].videoId
            else -> null
        }
        if (nextId != null) {
            val videoKey = when {
                nextId.startsWith("yt:") -> nextId.removePrefix("yt:")
                nextId.length == 11 -> nextId
                else -> snapshot().remoteTrack(nextId)?.videoKey()
            }
            if (videoKey != null && videoKey.isNotBlank()) {
                scope.launch(Dispatchers.IO) {
                    runCatching {
                        YouTubeMusic.cachedAudio(videoKey, snapshot().preferences.ytDlpPath)
                    }
                }
            }
        }
    }

    private fun playEmbed(videoId: String, title: String, artist: String, durationMs: Long, artwork: String? = null) {
        playNativeStream(videoId, title, artist, durationMs, artwork)
    }

    /** Replays the song that failed to open, after the diagnostic card asked for it. */
    fun retryYouTube() {
        val pending = _state.value.ytPending ?: return
        _state.update { it.copy(ytSetupIssue = null) }
        playEmbed(pending.videoId, pending.title, pending.artist, pending.durationMs, pending.artworkUrl)
    }

    fun dismissYouTubeIssue() {
        _state.update { it.copy(ytSetupIssue = null, ytPending = null) }
    }

    fun checkForUpdates() {
        val current = _state.value.updateState
        if (!current.isMsi || current.checking || current.downloading) return
        _state.update { it.copy(updateState = it.updateState.copy(checking = true, error = null)) }
        scope.launch {
            val available = com.cypher.desktop.core.DesktopUpdater.checkForUpdates()
            _state.update {
                it.copy(
                    updateState = it.updateState.copy(
                        checking = false,
                        available = available,
                        error = null,
                        bannerDismissed = if (available != null) false else it.updateState.bannerDismissed
                    )
                )
            }
            if (available != null) {
                _state.update {
                    it.copy(notice = "Nueva versión disponible: Cypher PC ${available.version}. Entra en Ajustes para actualizar.")
                }
            }
        }
    }

    fun dismissUpdateBanner() {
        _state.update { it.copy(updateState = it.updateState.copy(bannerDismissed = true)) }
    }

    fun installUpdate() {
        val update = _state.value.updateState.available ?: return
        if (_state.value.updateState.downloading) return
        _state.update { it.copy(updateState = it.updateState.copy(downloading = true, progress = 0f, error = null)) }
        scope.launch {
            val result = com.cypher.desktop.core.DesktopUpdater.downloadAndInstallMsi(update) { progress ->
                _state.update { it.copy(updateState = it.updateState.copy(progress = progress)) }
            }
            result.onFailure { error ->
                _state.update {
                    it.copy(
                        updateState = it.updateState.copy(
                            downloading = false,
                            error = error.message ?: "Fallo al descargar la actualización"
                        )
                    )
                }
            }
        }
    }

    fun setVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        if (isControllingPhone()) {
            connectServer.enqueuePhoneCommand("volume", clamped.toString())
            _state.update { s -> s.copy(connectedPhone = s.connectedPhone?.copy(volume = clamped)) }
            return
        }
        player.setVolume(clamped)
        mutate { it.copy(preferences = it.preferences.copy(volume = clamped)) }
    }

    fun setDiscordRpc(enabled: Boolean) {
        com.cypher.desktop.player.DiscordRpc.enabled = enabled
        mutate { it.copy(preferences = it.preferences.copy(discordRpc = enabled)) }
    }

    fun setDiscordClientId(id: String?) {
        com.cypher.desktop.player.DiscordRpc.customClientId = id?.takeIf { it.isNotBlank() }
        mutate { it.copy(preferences = it.preferences.copy(discordClientId = id?.takeIf { it.isNotBlank() })) }
    }

    fun setMinimizeToTray(enabled: Boolean) =
        mutate { it.copy(preferences = it.preferences.copy(minimizeToTray = enabled)) }

    fun setGlobalHotkeys(enabled: Boolean) {
        if (enabled) globalHotkeys.start() else globalHotkeys.close()
        mutate { it.copy(preferences = it.preferences.copy(globalHotkeys = enabled)) }
    }

    fun setNormalizeVolume(enabled: Boolean) {
        player.normalizeVolume = enabled
        mutate { it.copy(preferences = it.preferences.copy(normalizeVolume = enabled)) }
    }

    fun setCrossfadeSeconds(seconds: Int) {
        val s = seconds.coerceIn(0, 6)
        player.crossfadeSeconds = s
        mutate { it.copy(preferences = it.preferences.copy(crossfadeSeconds = s)) }
    }

    fun setReplayGain(enabled: Boolean) {
        player.replayGain = enabled
        mutate { it.copy(preferences = it.preferences.copy(replayGain = enabled)) }
    }

    fun setEqualizerEnabled(enabled: Boolean) {
        player.equalizerEnabled = enabled
        mutate { it.copy(preferences = it.preferences.copy(equalizerEnabled = enabled)) }
    }

    fun setEqualizerPreset(preset: String) {
        val gains = EQUALIZER_PRESETS[preset] ?: player.equalizerGains
        player.equalizerGains = gains
        mutate { it.copy(preferences = it.preferences.copy(equalizerPreset = preset, equalizerGains = gains)) }
    }

    fun setEqualizerGain(index: Int, gain: Float) {
        val current = _state.value.data.preferences.equalizerGains.toMutableList()
        if (index in current.indices) {
            current[index] = gain.coerceIn(-12f, 12f)
            player.equalizerGains = current
            mutate { it.copy(preferences = it.preferences.copy(equalizerPreset = "CUSTOM", equalizerGains = current)) }
        }
    }

    fun setBassBoost(level: Float) {
        val coerced = level.coerceIn(0f, 1f)
        player.bassBoost = coerced
        mutate { it.copy(preferences = it.preferences.copy(bassBoost = coerced)) }
    }

    fun setTrayVolumeScroll(enabled: Boolean) {
        mutate { it.copy(preferences = it.preferences.copy(trayVolumeScroll = enabled)) }
    }

    fun setConnectServerPort(port: Int) {
        mutate { it.copy(preferences = it.preferences.copy(connectServerPort = port)) }
    }

    fun setSleepTimer(minutes: Int?) {
        sleepTimerJob?.cancel()
        sleepAtSongEnd = false
        player.sleepTimerFade = 1.0f

        if (minutes == null) {
            _state.update { it.copy(sleepTimerMinutes = null, sleepTimerRemainingSeconds = null) }
            return
        }

        if (minutes == 0) {
            sleepAtSongEnd = true
            _state.update { it.copy(sleepTimerMinutes = 0, sleepTimerRemainingSeconds = null) }
            return
        }

        val totalSeconds = minutes * 60
        _state.update { it.copy(sleepTimerMinutes = minutes, sleepTimerRemainingSeconds = totalSeconds) }

        sleepTimerJob = scope.launch {
            var rem = totalSeconds
            while (rem > 0) {
                delay(1000L)
                rem--
                _state.update { it.copy(sleepTimerRemainingSeconds = rem) }

                if (rem <= 30) {
                    player.sleepTimerFade = (rem / 30f).coerceIn(0f, 1f)
                }
            }
            player.pause()
            player.sleepTimerFade = 1.0f
            _state.update { it.copy(sleepTimerMinutes = null, sleepTimerRemainingSeconds = null) }
        }
    }

    fun startRadio(seedTrack: Track) {
        scope.launch {
            _state.update { it.copy(radioLoading = true, notice = "Iniciando radio basada en «${seedTrack.title}»…") }
            val videoId = if (seedTrack.id.startsWith("yt:")) {
                seedTrack.id.removePrefix("yt:")
            } else {
                withContext(Dispatchers.IO) {
                    YouTubeMusic.search("${seedTrack.artist} ${seedTrack.title}", limit = 1).firstOrNull()?.videoId
                }
            }

            if (videoId.isNullOrBlank()) {
                _state.update { it.copy(radioLoading = false, notice = "No se pudo encontrar la radio para esta canción.") }
                return@launch
            }

            val rawHits = withContext(Dispatchers.IO) {
                YouTubeMusic.radio(videoId, limit = 25, configured = _state.value.data.preferences.ytDlpPath)
            }
            val hits = withContext(Dispatchers.Default) {
                com.cypher.shared.recommendations.RecommendationDiversifier.diversifyRecommendations(
                    candidates = rawHits,
                    idOf = { it.videoId },
                    artistOf = { it.artist },
                    seedArtist = seedTrack.artist,
                    seedId = videoId,
                    maxPerArtist = 2,
                    limit = 25
                )
            }
            if (hits.isEmpty()) {
                _state.update { it.copy(radioLoading = false, notice = "No se pudieron obtener canciones recomendadas.") }
                return@launch
            }

            val seedHit = MusicHit(
                videoId = videoId,
                title = seedTrack.title,
                artist = seedTrack.artist,
                durationMs = seedTrack.durationMs,
                thumbnail = seedTrack.artwork
            )

            val fullQueue = listOf(seedHit) + hits
            _state.update {
                it.copy(
                    onlineHits = fullQueue,
                    onlineQueue = fullQueue,
                    onlineIndex = 0,
                    radioLoading = false,
                    notice = "Radio iniciada: ${hits.size + 1} canciones añadidas a la cola."
                )
            }
            playOnline(seedHit)
        }
    }

    fun exportCypherPack(targetFile: File): Boolean {
        return runCatching {
            com.cypher.desktop.core.CypherPack.export(
                data = snapshot(),
                targetFile = targetFile,
                onStatus = { s -> _state.update { it.copy(notice = s) } }
            )
            _state.update { it.copy(notice = "Biblioteca exportada exitosamente a ${targetFile.name}") }
            true
        }.getOrElse {
            _state.update { ui -> ui.copy(notice = "Error al exportar paquete: ${it.message}") }
            false
        }
    }

    fun importCypherPack(file: File, merge: Boolean = true): Boolean {
        return runCatching {
            val updated = com.cypher.desktop.core.CypherPack.importPack(
                file = file,
                current = snapshot(),
                merge = merge,
                onStatus = { s -> _state.update { it.copy(notice = s) } }
            )
            mutate { updated }
            _state.update { it.copy(notice = "Paquete ${file.name} restaurado correctamente.") }
            true
        }.getOrElse {
            _state.update { ui -> ui.copy(notice = "Error al restaurar paquete: ${it.message}") }
            false
        }
    }

    fun setFullscreenKaraoke(enabled: Boolean) {
        _state.update { it.copy(fullscreenKaraoke = enabled) }
    }

    fun openLyricCardDialog(track: Track) {
        _state.update { it.copy(lyricCardDialogTrack = track) }
    }

    fun closeLyricCardDialog() {
        _state.update { it.copy(lyricCardDialogTrack = null) }
    }

    @Volatile
    private var pendingMobileHandoff: com.cypher.desktop.connect.MobileHandoffPayload? = null
    private val mobileHandoffSeq = java.util.concurrent.atomic.AtomicLong(0L)

    fun currentMobileHandoff(): com.cypher.desktop.connect.MobileHandoffPayload? = pendingMobileHandoff

    fun ackMobileHandoff(id: Long) {
        if (pendingMobileHandoff?.handoffId == id) {
            pendingMobileHandoff = null
        }
    }

    /** Queues the currently active PC track + position so a connected Cypher Android app picks it up. */
    fun sendCurrentTrackToPhone() {
        val pb = playback.value
        val track = pb.track
        if (track == null) {
            _state.update { it.copy(notice = "No hay ninguna canción activa para enviar al móvil") }
            return
        }
        val vid = when {
            track.id.startsWith("yt:") -> track.id.removePrefix("yt:").substringBefore(":")
            track.id.startsWith("yt_") -> track.id.removePrefix("yt_").substringBefore(":")
            else -> null
        }
        val handoffId = mobileHandoffSeq.incrementAndGet()
        pendingMobileHandoff = com.cypher.desktop.connect.MobileHandoffPayload(
            handoffId = handoffId,
            videoId = vid,
            title = track.title,
            artist = track.artist,
            album = track.album,
            artwork = track.artwork,
            durationMs = pb.durationMs.coerceAtLeast(track.durationMs),
            positionMs = pb.positionMs.coerceAtLeast(0L)
        )
        if (pb.playing) player.pause()
        _state.update { it.copy(notice = "Enviando «${track.title}» al móvil en el segundo ${(pb.positionMs / 1000L)}s…") }
    }

    fun openConnectServerDialog() {
        _state.update { it.copy(connectServerDialogOpen = true) }
    }

    fun closeConnectServerDialog() {
        _state.update { it.copy(connectServerDialogOpen = false) }
    }

    fun openTrackMetadataEditor(trackId: String) {
        _state.update { it.copy(editingTrackMetadataId = trackId) }
    }

    fun closeTrackMetadataEditor() {
        _state.update { it.copy(editingTrackMetadataId = null) }
    }

    /** Updates track metadata, cover artwork and `.lrc` lyrics locally (and tags on disk for local files). */
    fun updateTrackMetadata(
        trackId: String,
        title: String,
        artist: String,
        album: String,
        artwork: String?,
        lrcText: String
    ) {
        val now = System.currentTimeMillis()
        val localFile = snapshot().track(trackId)?.path?.let(::File)?.takeIf { it.isFile }
        mutate { data ->
            val updatedTracks = data.tracks.map { t ->
                if (t.id == trackId) {
                    t.copy(
                        title = title.ifBlank { t.title },
                        artist = artist,
                        album = album,
                        artwork = artwork ?: t.artwork,
                        updatedAt = now
                    )
                } else t
            }
            val updatedRemote = data.remoteTracks.map { r ->
                if (r.id == trackId) {
                    r.copy(
                        title = title.ifBlank { r.title },
                        artist = artist,
                        album = album,
                        artworkUrl = artwork ?: r.artworkUrl,
                        updatedAt = now
                    )
                } else r
            }
            val updatedLyrics = if (lrcText.isNotBlank()) {
                val synced = com.cypher.shared.lyrics.LrcParser.isSynced(lrcText)
                val doc = LyricDoc(
                    trackId = trackId,
                    lrc = lrcText,
                    source = if (synced) "SYNCED" else "LOCAL",
                    synced = synced,
                    fetchedAt = now,
                    updatedAt = now
                )
                data.lyrics.filterNot { it.trackId == trackId } + doc
            } else {
                data.lyrics
            }
            data.copy(tracks = updatedTracks, remoteTracks = updatedRemote, lyrics = updatedLyrics)
        }
        if (localFile != null) {
            scope.launch {
                runCatching {
                    val audio = org.jaudiotagger.audio.AudioFileIO.read(localFile)
                    val tag = audio.tagOrCreateAndSetDefault
                    if (title.isNotBlank()) tag.setField(org.jaudiotagger.tag.FieldKey.TITLE, title)
                    if (artist.isNotBlank()) tag.setField(org.jaudiotagger.tag.FieldKey.ARTIST, artist)
                    if (album.isNotBlank()) tag.setField(org.jaudiotagger.tag.FieldKey.ALBUM, album)
                    audio.commit()
                }
            }
        }
        _state.update { it.copy(notice = "Metadatos guardados") }
    }

    // ---- Control remoto del móvil desde el PC (Cypher Connect bidireccional)

    @Volatile
    private var controlPhoneActivatedAt: Long = 0L
    @Volatile
    private var waitingForPhoneSwitchAck: Boolean = false
    private var phoneWatchdogJob: Job? = null

    fun isControllingPhone(): Boolean = _state.value.isControllingPhone

    fun onPhoneStatusReceived(status: com.cypher.desktop.connect.PhoneStatus) {
        val now = System.currentTimeMillis()
        val stamped = status.copy(updatedAt = now)
        if (!stamped.isControllingPc) {
            waitingForPhoneSwitchAck = false
        }
        _state.update { current ->
            // Exclusión mutua: si el móvil pasó a controlar el PC, el PC suelta el mando del móvil.
            // Si acabamos de pedir al móvil que suelte el PC, ignoramos paquetes en vuelo antiguos
            // hasta recibir su primera confirmación (o pasados 3.5 s).
            val ignoreInFlight = waitingForPhoneSwitchAck && (now - controlPhoneActivatedAt) < 3_500L
            val nextControl = if (stamped.isControllingPc && !ignoreInFlight) false else current.remotePhoneActive
            current.copy(connectedPhone = stamped, remotePhoneActive = nextControl)
        }
        // Watchdog reactivo: si el móvil deja de reportar durante 16 s, el PC vuelve
        // automáticamente a modo local para nunca quedarse bloqueado sin poder reproducir.
        phoneWatchdogJob?.cancel()
        phoneWatchdogJob = scope.launch {
            kotlinx.coroutines.delay(16_000L)
            _state.update { cur ->
                val last = cur.connectedPhone?.updatedAt ?: 0L
                if (System.currentTimeMillis() - last >= 15_000L) {
                    cur.copy(connectedPhone = null, remotePhoneActive = false)
                } else {
                    cur
                }
            }
        }
    }

    fun setControlPhoneActive(active: Boolean) {
        val ui = _state.value
        if (active) {
            if (!ui.isPhoneConnected) {
                _state.update { it.copy(notice = "No hay ningún móvil conectado por Cypher Connect") }
                return
            }
            controlPhoneActivatedAt = System.currentTimeMillis()
            waitingForPhoneSwitchAck = ui.connectedPhone?.isControllingPc == true
            if (playback.value.playing) {
                if (ui.embed != null) {
                    YouTubeEmbed.command("pause")
                    player.external(YouTubeEmbed.positionMs, ui.embed.durationMs, false)
                } else {
                    player.pause()
                }
            }
            connectServer.enqueuePhoneCommand("set_remote_active", "false")
            val name = ui.connectedPhone?.deviceName?.ifBlank { "Cypher Móvil" } ?: "Cypher Móvil"
            _state.update { it.copy(remotePhoneActive = true, notice = "Controlando $name") }
        } else {
            controlPhoneActivatedAt = 0L
            waitingForPhoneSwitchAck = false
            _state.update { it.copy(remotePhoneActive = false, notice = "Reproduciendo en este ordenador") }
        }
    }

    /** Trae al PC la canción que suena en el móvil, pausa el móvil y desactiva el modo mando. */
    fun pullTrackFromPhoneToPc() {
        val phone = _state.value.connectedPhone
        if (phone == null || !_state.value.isPhoneConnected || phone.title.isBlank()) {
            _state.update { it.copy(notice = "No hay ninguna canción activa en el móvil") }
            return
        }
        if (phone.playing) {
            connectServer.enqueuePhoneCommand("pause")
        }
        _state.update { it.copy(remotePhoneActive = false) }
        val vid = phone.videoId?.trim().orEmpty()
        if (vid.isNotBlank()) {
            playRemoteHandoff(vid, phone.title, phone.artist.ifBlank { "Cypher Móvil" }, phone.durationMs, phone.artwork, phone.positionMs)
        } else {
            val query = listOf(phone.artist, phone.title).filter { it.isNotBlank() }.joinToString(" ")
            if (query.isNotBlank()) playRemoteQuery(query)
        }
        _state.update { it.copy(notice = "Reproduciendo «${phone.title}» en este ordenador") }
    }

    fun playPhoneQueueIndex(index: Int) {
        if (!isControllingPhone()) return
        connectServer.enqueuePhoneCommand("play_queue", index.toString())
    }

    private fun extractVideoId(id: String): String =
        com.cypher.desktop.connect.ConnectPhonePayloadBuilder.extractVideoId(id)

    private fun payloadForTrackId(trackId: String): com.cypher.desktop.connect.PhoneTrackPayload? =
        com.cypher.desktop.connect.ConnectPhonePayloadBuilder.payloadForTrackId(snapshot(), trackId)

    private fun sendTrackIdsToPhone(ids: List<String>, startIndex: Int) {
        val payloads = ids.take(100).mapNotNull { payloadForTrackId(it) }
        if (payloads.isEmpty()) return
        val safeStart = startIndex.coerceIn(0, payloads.lastIndex)
        connectServer.enqueuePhoneCommand(
            action = "play_tracks",
            tracks = payloads,
            startIndex = safeStart
        )
    }

    private fun sendHitsToPhone(hits: List<MusicHit>, startIndex: Int) {
        val payloads = com.cypher.desktop.connect.ConnectPhonePayloadBuilder.payloadsForHits(hits)
        if (payloads.isEmpty()) return
        connectServer.enqueuePhoneCommand(
            action = "play_tracks",
            tracks = payloads,
            startIndex = startIndex.coerceIn(0, payloads.lastIndex)
        )
    }

    fun toggleShuffle() {
        if (isControllingPhone()) {
            connectServer.enqueuePhoneCommand("shuffle")
            return
        }
        val enabled = !_state.value.data.preferences.shuffle
        mutate { it.copy(preferences = it.preferences.copy(shuffle = enabled)) }
        val queue = _state.value.queue
        if (enabled && queue.isNotEmpty()) {
            val current = queue.getOrNull(_state.value.queueIndex)
            val shuffled = queue.shuffled().let { list ->
                if (current == null) list else listOf(current) + list.filterNot { it == current }
            }
            _state.update { it.copy(queue = shuffled, queueIndex = 0) }
        }
    }

    fun cycleRepeat() {
        if (isControllingPhone()) {
            connectServer.enqueuePhoneCommand("repeat")
            return
        }
        val order = listOf("OFF", "ALL", "ONE")
        val next = order[(order.indexOf(_state.value.data.preferences.repeat).coerceAtLeast(0) + 1) % order.size]
        mutate { it.copy(preferences = it.preferences.copy(repeat = next)) }
    }

    // ------------------------------------------------- escuchas compartidas

    /**
     * Filas de escucha de este equipo, listas para entregarlas al móvil por Cypher Connect.
     * El PC no las muestra: aquí solo se guardan y se envían.
     */
    fun exportListeningRows(): List<KnownRow> =
        snapshot().stats
            .filterNot { it.trackId.startsWith(SYNC_STAT_PREFIX) }
            // La misma canción puede estar dos veces en la biblioteca local (dos archivos
            // con igual título y artista). Al móvil tiene que llegar una sola fila por
            // canción y día: dos filas con la misma clave se restaban entre sí y las horas
            // del Wrapped salían mal.
            .groupBy { stat -> stat.day + "|" + StatsSync.trackKey(stat.trackId, stat.title, stat.artist) }
            .map { (_, rows) ->
                val first = rows.first()
                KnownRow(
                    device = "pc",
                    day = first.day,
                    trackKey = StatsSync.trackKey(first.trackId, first.title, first.artist),
                    title = first.title,
                    artist = first.artist,
                    album = first.album,
                    artworkUrl = first.artworkUrl ?: rows.firstNotNullOfOrNull { it.artworkUrl },
                    listenDurationMs = rows.sumOf { it.listenDurationMs },
                    playCount = rows.sumOf { it.playCount },
                    lastListenedAt = rows.maxOf { it.lastListenedAt }
                )
            }
            .sortedBy { it.day }

    private fun registerPlay(track: Track) {
        val now = System.currentTimeMillis()
        val day = java.time.LocalDate.now().toString()
        mutate { data ->
            val existing = data.stats.firstOrNull { it.day == day && it.trackId == track.id }
            val stat = if (existing == null) {
                DailyStat(day, track.id, 0, 1, track.title, track.artist, track.album, track.artwork, now)
            } else {
                existing.copy(playCount = existing.playCount + 1, lastListenedAt = now, title = track.title, artist = track.artist)
            }
            val stats = data.stats.filterNot { it.day == day && it.trackId == track.id } + stat
            val next = data.copy(stats = stats)
            next
        }
    }

    // -------------------------------------------------------------- favorites

    fun toggleFavorite(trackId: String) {
        val now = System.currentTimeMillis()
        mutate { data ->
            val isFav = data.favorites.contains(trackId)
            val favorites = if (isFav) data.favorites - trackId else listOf(trackId) + data.favorites
            data.copy(favorites = favorites)
        }
    }

    // ---------------------------------------------------------------- imports

    fun notify(message: String) = _state.update { it.copy(notice = message) }

    fun setImportTab(tab: String) = _state.update { it.copy(importTab = tab, importStatus = null) }

    fun toggleSpotifyPlaylist(sourceKey: String) = _state.update { ui ->
        val selected = if (sourceKey in ui.spotifySelected) ui.spotifySelected - sourceKey
        else ui.spotifySelected + sourceKey
        ui.copy(spotifySelected = selected)
    }

    fun cancelImport() = _state.update {
        it.copy(importBusy = false, importStatus = null, spotifyPlan = null, spotifySelected = emptySet())
    }

    /**
     * Reads CSV files and/or ZIPs chosen by the user and builds a preview. Nothing is
     * saved here: the library only changes when the user confirms.
     */
    fun analyzeSpotifyFiles(files: List<File>) {
        if (files.isEmpty()) return
        _state.update { it.copy(importBusy = true, importStatus = "Leyendo ${files.size} archivo(s)…", spotifyPlan = null) }
        scope.launch {
            val outcome = runCatching {
                val issues = mutableListOf<ParseIssue>()
                val rows = mutableListOf<SpotifyRow>()
                files.forEach { file ->
                    val bytes = runCatching { file.readBytes() }.getOrElse { error ->
                        issues += ParseIssue(file.name, "No se pudo leer: ${error.message ?: "error desconocido"}")
                        return@forEach
                    }
                    if (file.name.lowercase().endsWith(".zip")) {
                        val zip = SpotifyZip.inspect(bytes)
                        issues += zip.issues
                        zip.csvs.forEach { csv ->
                            val parsed = SpotifyCsv.parseFile(csv.name, csv.bytes)
                            parsed.error?.let { issues += ParseIssue(csv.name, it) }
                            rows += parsed.rows
                        }
                    } else {
                        val parsed = SpotifyCsv.parseFile(file.name, bytes)
                        parsed.error?.let { issues += ParseIssue(file.name, it) }
                        rows += parsed.rows
                    }
                }
                SpotifyMatcher.plan(rows, snapshot(), issues, files.map { it.name }) to issues
            }
            val plan = outcome.getOrNull()?.first
            if (plan == null) {
                _state.update {
                    it.copy(
                        importBusy = false,
                        importStatus = "No se pudo analizar: ${outcome.exceptionOrNull()?.message ?: "archivo no válido"}"
                    )
                }
                return@launch
            }
            _state.update {
                it.copy(
                    importBusy = false,
                    spotifyPlan = plan,
                    spotifySelected = plan.playlists.map { playlist -> playlist.sourceKey }.toSet(),
                    importStatus = if (plan.songs == 0) {
                        "No se encontraron canciones. " + (plan.issues.firstOrNull()?.message ?: "Revisa las columnas del CSV.")
                    } else {
                        "${plan.playlists.size} lista(s) · ${plan.songs} canciones · ${plan.recognized} reconocidas"
                    }
                )
            }
            // Same behaviour as Android: the CSV preview fills its own gaps, instead of
            // waiting for a second click that most people never find.
            if (plan.unmatched > 0 && YouTubeMusic.binary(snapshot().preferences.ytDlpPath) != null) {
                resolveSpotifyWithYouTube()
            }
        }
    }

    /** Opens YouTube Music login in embedded Chromium (works for any account, same as Android). */
    fun connectYouTube() {
        if (_state.value.youtubeConnecting) return
        _state.update { it.copy(youtubeConnecting = true, importStatus = null) }
        scope.launch {
            val result = runCatching {
                YouTubeMusicAccount.signIn()
            }
            result.onSuccess { session ->
                youtubeSession = session
                _state.update {
                    it.copy(
                        youtubeConnecting = false,
                        youtubeConnected = true,
                        youtubeEmail = session.email ?: "Cuenta de YouTube Music",
                        importStatus = "Sesión de YouTube Music iniciada. Pulsa «Cargar mis playlists»."
                    )
                }
            }.onFailure { error ->
                _state.update {
                    it.copy(
                        youtubeConnecting = false,
                        importStatus = "No se pudo iniciar sesión en YouTube Music: ${error.message ?: "error desconocido"}"
                    )
                }
            }
        }
    }

    fun disconnectYouTube() {
        youtubeSession = null
        YouTubeMusicAccount.clearSession()
        _state.update {
            it.copy(youtubeConnected = false, youtubeEmail = null, youtubeLibrary = emptyList(), youtubePlan = null)
        }
    }

    private fun activeYouTubeSession(): YouTubeMusicSession? {
        val current = youtubeSession ?: YouTubeMusicAccount.loadSession()?.also { youtubeSession = it }
        return current?.takeIf { it.isLoggedIn }
    }

    /** A dead session reads as disconnected, never as an account with no playlists. */
    private fun handleYouTubeSessionLost(message: String) {
        youtubeSession = null
        YouTubeMusicAccount.clearSession()
        _state.update {
            it.copy(
                youtubeConnected = false,
                youtubeEmail = null,
                youtubeConnecting = false,
                youtubeLibraryBusy = false,
                importBusy = false,
                youtubeLibrary = emptyList(),
                importStatus = message
            )
        }
        notify(message)
    }

    fun loadYouTubeLibrary() {
        if (_state.value.importBusy) return
        val session = activeYouTubeSession()
        if (session == null) {
            _state.update { it.copy(youtubeConnected = false, youtubeEmail = null) }
            notify("Inicia sesión en YouTube Music para ver tus playlists.")
            return
        }
        _state.update {
            it.copy(
                youtubeLibraryBusy = true,
                // A refresh replaces the account's list; it never mixes it with the old one.
                youtubeLibrary = emptyList(),
                youtubePlan = null,
                onlineHits = emptyList(),
                onlineListName = null,
                importStatus = "Cargando tus playlists de YouTube Music…"
            )
        }
        scope.launch {
            val result = runCatching {
                YouTubeMusicAccount.fetchUserPlaylists(session) { loaded ->
                    _state.update { it.copy(importStatus = "Cargando tus playlists de YouTube Music… $loaded") }
                }
            }
            val lists = result.getOrNull()
            if (lists == null) {
                val error = result.exceptionOrNull()
                if (error is YouTubeApiException && (error.status == 401 || error.status == 403)) {
                    handleYouTubeSessionLost("La sesión de YouTube Music caducó. Vuelve a iniciar sesión.")
                } else {
                    _state.update {
                        it.copy(
                            youtubeLibraryBusy = false,
                            importStatus = "No se pudieron cargar tus playlists: ${error?.message ?: "error desconocido"}"
                        )
                    }
                }
                return@launch
            }
            _state.update {
                it.copy(
                    youtubeLibraryBusy = false,
                    youtubeLibrary = lists,
                    importStatus = if (lists.isEmpty())
                        "La cuenta no tiene playlists visibles. Crea una en YouTube Music o vuelve a iniciar sesión."
                    else "${lists.size} playlists en tu cuenta de YouTube Music"
                )
            }
        }
    }

    /** Reads one account playlist and shows it in the import preview. */
    fun previewYouTubeAccountPlaylist(summary: YouTubePlaylistSummary) {
        if (_state.value.importBusy) return
        val session = activeYouTubeSession()
        if (session == null) {
            notify("Inicia sesión en YouTube Music para importar esta playlist.")
            return
        }
        _state.update {
            it.copy(
                importBusy = true,
                youtubePlan = null,
                onlineHits = emptyList(),
                importStatus = "Leyendo «${summary.title}»…"
            )
        }
        scope.launch {
            val result = runCatching {
                YouTubeMusicAccount.fetchPlaylistTracks(session, summary.id) { loaded ->
                    _state.update {
                        it.copy(importStatus = "Leyendo «${summary.title}»… $loaded canciones")
                    }
                }
            }
            val hits = result.getOrNull()
            if (hits == null) {
                val error = result.exceptionOrNull()
                if (error is YouTubeApiException && (error.status == 401 || error.status == 403)) {
                    handleYouTubeSessionLost("La sesión de YouTube Music caducó. Vuelve a iniciar sesión.")
                    return@launch
                }
                _state.update {
                    it.copy(
                        importBusy = false,
                        importStatus = "No se pudo leer «${summary.title}»: ${error?.message ?: "error desconocido"}"
                    )
                }
                return@launch
            }
            if (hits.isEmpty()) {
                _state.update {
                    it.copy(importBusy = false, importStatus = "«${summary.title}» no tiene canciones visibles.")
                }
                return@launch
            }
            val list = YouTubeData.toMusicList(summary, hits)
            val plan = YouTubeImport.plan(list)
            val exists = _state.value.data.playlists.any {
                it.origin == "YOUTUBE" && it.sourceUrl == plan.sourceKey
            }
            _state.update {
                it.copy(
                    importBusy = false,
                    importTab = "YOUTUBE",
                    youtubePlan = plan,
                    youtubeExisting = exists,
                    onlineHits = hits,
                    onlineListName = summary.title,
                    importStatus = "${hits.size} canciones en «${summary.title}» · listo para importar"
                )
            }
        }
    }

    /** Imports and merges all YouTube Music playlists from the signed-in account. */
    fun importAllYouTubeLibrary() {
        if (_state.value.importBusy) return
        val session = activeYouTubeSession()
        if (session == null) {
            notify("Inicia sesión en YouTube Music para importar tu biblioteca.")
            return
        }
        _state.update {
            it.copy(
                importBusy = true,
                youtubePlan = null,
                importStatus = "Importando toda tu biblioteca de YouTube Music…"
            )
        }
        scope.launch {
            val playlists = _state.value.youtubeLibrary.ifEmpty {
                runCatching { YouTubeMusicAccount.fetchUserPlaylists(session) }.getOrElse { error ->
                    if (error is YouTubeApiException && (error.status == 401 || error.status == 403)) {
                        handleYouTubeSessionLost("La sesión de YouTube Music caducó. Vuelve a iniciar sesión.")
                    } else {
                        _state.update {
                            it.copy(
                                importBusy = false,
                                importStatus = "No se pudo leer tu biblioteca: ${error.message ?: "error desconocido"}"
                            )
                        }
                    }
                    return@launch
                }
            }
            if (playlists.isEmpty()) {
                _state.update {
                    it.copy(importBusy = false, importStatus = "No se encontraron playlists en tu cuenta de YouTube Music.")
                }
                return@launch
            }

            _state.update { it.copy(youtubeLibrary = playlists) }
            var totalTracks = 0
            var importedCount = 0
            var failedCount = 0

            for ((index, summary) in playlists.withIndex()) {
                _state.update {
                    it.copy(
                        importStatus = "Importando biblioteca (${index + 1}/${playlists.size}): «${summary.title}»…"
                    )
                }
                val hits = runCatching {
                    YouTubeMusicAccount.fetchPlaylistTracks(session, summary.id)
                }.getOrElse { error ->
                    if (error is YouTubeApiException && (error.status == 401 || error.status == 403)) {
                        handleYouTubeSessionLost("La sesión de YouTube Music caducó. Vuelve a iniciar sesión.")
                        return@launch
                    }
                    failedCount++
                    emptyList()
                }
                if (hits.isNotEmpty()) {
                    val list = YouTubeData.toMusicList(summary, hits)
                    val plan = YouTubeImport.plan(list)
                    mutate { data ->
                        YouTubeImport.apply(data, plan, updateExisting = true).data
                    }
                    totalTracks += hits.size
                    importedCount++
                }
            }

            val finalMsg = buildString {
                append("Biblioteca importada: $importedCount playlists ($totalTracks canciones)")
                if (failedCount > 0) append(" · $failedCount fallaron")
            }
            _state.update {
                it.copy(
                    importBusy = false,
                    importStatus = finalMsg
                )
            }
            notify(finalMsg)
        }
    }

    /** Stops a long YouTube matching pass without discarding the preview. */
    fun stopImportResolve() = _state.update { it.copy(importBusy = false) }

    /**
     * One YouTube search per row, with the same scoring as the Android importer: several
     * results per query, a shorter query when the first finds nothing, and no live/remix
     * swap. Returns null instead of a dubious song.
     */
    private suspend fun bestHitFor(
        row: SpotifyRow,
        used: Set<String>,
        configured: String?
    ): Pair<MusicHit, MatchQuality>? {
        for (query in SpotifyMatcher.queries(row.title, row.artist)) {
            val hits = runCatching {
                YouTubeMusic.search(query, limit = 8, configured = configured)
            }.getOrNull().orEmpty()
            val usable = hits.filter { it.videoId.length == 11 && it.videoId !in used }
            if (usable.isEmpty()) continue
            val byId = usable.associateBy { "yt_${it.videoId}" }
            val pool = usable.map { hit ->
                SpotifyMatcher.Candidate("yt_${hit.videoId}", hit.title, hit.artist, hit.durationMs)
            }
            val picked = SpotifyMatcher.pick(row, pool) ?: continue
            val hit = byId[picked.first.id] ?: continue
            return hit to picked.second
        }
        return null
    }

    /**
     * Resolves the rows that were not in the library by searching YouTube Music for
     * "title artist". Only a plausible result is kept: a live/remix mismatch is never
     * accepted, and everything stays in the preview until the user confirms.
     */
    fun resolveSpotifyWithYouTube() {
        val ui = _state.value
        val plan = ui.spotifyPlan ?: return
        if (ui.importBusy) return
        val pending = plan.pendingYoutube()
        if (pending.isEmpty()) {
            notify("No quedan canciones sin coincidencia.")
            return
        }
        if (YouTubeMusic.binary(ui.data.preferences.ytDlpPath) == null) {
            notify("Falta yt-dlp: instálalo desde YouTube Music para buscar coincidencias.")
            return
        }
        _state.update {
            it.copy(importBusy = true, importStatus = "Buscando 0/${pending.size} en YouTube Music…")
        }
        val ytDlp = snapshot().preferences.ytDlpPath
        resolveJob = scope.launch {
            var current = plan
            var done = 0
            var found = 0
            val usedVideos = mutableMapOf<String, String>()
            for (entry in pending) {
                if (!_state.value.importBusy || _state.value.spotifyPlan == null) break
                val chosen = bestHitFor(entry.row, usedVideos.keys.toSet(), ytDlp)
                done++
                if (chosen != null) {
                    val (hit, quality) = chosen
                    usedVideos[hit.videoId] = entry.key
                    val id = "yt_${hit.videoId}"
                    val remote = RemoteTrack(
                        id = id,
                        videoId = hit.videoId,
                        title = hit.title,
                        artist = hit.artist.ifBlank { entry.row.artist },
                        album = "Cypher",
                        durationMs = hit.durationMs,
                        artworkUrl = hit.thumbnail,
                        source = "YOUTUBE",
                        available = true,
                        isrc = entry.row.isrc,
                        confidence = quality.name,
                        matchedTrackId = id,
                        updatedAt = System.currentTimeMillis()
                    )
                    current = current.repoint(
                        entry.key, id, quality, remote,
                        if (quality == MatchQuality.MEDIUM) "Coincidencia en YouTube Music" else "Resultado de YouTube para revisar"
                    )
                    found++
                }
                _state.update {
                    it.copy(importStatus = "Buscando $done/${pending.size} en YouTube Music · $found encontradas")
                }
            }
            val remaining = current.pendingYoutube().size
            _state.update {
                it.copy(
                    importBusy = false,
                    spotifyPlan = current,
                    importStatus = "$found coincidencias en YouTube Music · $remaining siguen sin coincidencia. " +
                        "Revisa las dudosas antes de importar."
                )
            }
        }
    }

    fun confirmSpotifyImport(updateExisting: Boolean) {
        val ui = _state.value
        val plan = ui.spotifyPlan ?: return
        if (plan.songs == 0) return
        Storage.backup("pre-spotify-import")
        var created = 0
        var updated = 0
        var songs = 0
        mutate { data ->
            val result = SpotifyImportApply.apply(data, plan, updateExisting, ui.spotifySelected)
            created = result.created.size
            updated = result.updated.size
            songs = result.created.sumOf { it.trackIds.size } + result.updated.sumOf { it.trackIds.size }
            result.data
        }
        val message = buildString {
            if (created > 0) append("$created lista(s) importada(s)")
            if (updated > 0) { if (isNotEmpty()) append(" · "); append("$updated actualizada(s)") }
            append(" · $songs canciones")
            if (ui.spotifyPlan.unmatched > 0) append(" · ${ui.spotifyPlan.unmatched} sin coincidencia conservadas")
        }
        _state.update { it.copy(spotifyPlan = null, importStatus = message, notice = message) }
    }

    fun confirmYoutubeImport(updateExisting: Boolean) {
        val plan = _state.value.youtubePlan ?: return
        Storage.backup("pre-yt-import")
        var playlistId: String? = null
        var unavailable = 0
        mutate { data ->
            val result = YouTubeImport.apply(data, plan, updateExisting)
            playlistId = result.playlist.id
            unavailable = plan.unavailable
            result.data
        }
        val message = buildString {
            append("«${plan.name}» importada · ${plan.total} canciones")
            if (unavailable > 0) append(" · $unavailable no disponibles en YouTube")
        }
        _state.update {
            it.copy(
                youtubePlan = null,
                onlineStatus = message,
                notice = message,
                screen = Screen.PLAYLISTS,
                selectedPlaylistId = playlistId,
                importStatus = message
            )
        }
    }

    /** Saves LRC text against a stable song id; an older document never overwrites a newer one. */
    fun saveLyrics(trackId: String, lrc: String, source: String = "LOCAL"): Boolean {
        if (trackId.isBlank() || lrc.isBlank()) return false
        val now = System.currentTimeMillis()
        val doc = LyricDoc(trackId = trackId, lrc = lrc.trimEnd(), source = source, synced = Lyrics.isSynced(lrc), updatedAt = now)
        mutate { data ->
            val existing = data.lyric(trackId)
            if (existing != null && existing.updatedAt > now) return@mutate data
            data.copy(lyrics = data.lyrics.filterNot { it.trackId == trackId } + doc)
        }
        return true
    }

    fun importLyricsFile(file: File, trackId: String): String {
        val text = runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
            ?: return "No se pudo leer ${file.name}."
        if (Lyrics.fromText(text).isEmpty()) return "${file.name} no tiene marcas de tiempo LRC."
        return if (saveLyrics(trackId, text, "IMPORTED")) "Letra añadida: ${file.name}" else "No se pudo guardar la letra."
    }

    /** Plays a YouTube song referenced by a playlist: audio is cached, the id never changes. */
    private fun startRemoteYouTube(remote: RemoteTrack) {
        val videoKey = remote.videoKey()
        if (!remote.available || videoKey.isBlank()) {
            player.stop()
            _state.update { it.copy(notice = "«${remote.title}» ya no está disponible en YouTube Music.") }
            return
        }
        remoteJob?.cancel()
        playNativeStream(videoKey, remote.title, remote.artist, remote.durationMs, remote.artworkUrl, customTrackId = remote.id)
    }

    // -------------------------------------------------------------- playlists

    fun hasPlaylistName(name: String): Boolean {
        val clean = YouTubeImport.normalizeName(name)
        if (clean.isEmpty()) return false
        return _state.value.data.playlists.any { YouTubeImport.normalizeName(it.name) == clean }
    }

    fun createPlaylist(name: String, description: String = ""): String? {
        val clean = name.trim()
        if (clean.isEmpty()) return null
        if (hasPlaylistName(clean)) {
            notify("Ya existe una playlist con el nombre «$clean».")
            return null
        }
        val now = System.currentTimeMillis()
        val playlist = Playlist(UUID.randomUUID().toString(), clean, description.trim(), emptyList(), now, now)
        mutate { data ->
            val next = data.copy(playlists = data.playlists + playlist)
            next
        }
        return playlist.id
    }

    fun saveOnlineAlbumToPlaylist(
        playlistId: String?,
        newPlaylistName: String?,
        albumTitle: String,
        hits: List<MusicHit>
    ) {
        if (hits.isEmpty()) return
        val now = System.currentTimeMillis()
        mutate { data ->
            val newRemotes = hits.mapNotNull { hit ->
                val id = "yt_${hit.videoId}"
                if (data.remoteTrack(id) != null) null else RemoteTrack(
                    id = id,
                    videoId = hit.videoId,
                    title = hit.title,
                    artist = hit.artist,
                    album = albumTitle,
                    durationMs = hit.durationMs,
                    artworkUrl = hit.thumbnail,
                    source = "YOUTUBE"
                )
            }
            val trackIds = hits.map { "yt_${it.videoId}" }
            val updatedPlaylists = if (playlistId != null) {
                data.playlists.map { pl ->
                    if (pl.id != playlistId) pl else pl.copy(
                        trackIds = (pl.trackIds + trackIds).distinct(),
                        updatedAt = now
                    )
                }
            } else {
                val cleanName = newPlaylistName?.trim()?.takeIf { it.isNotBlank() } ?: albumTitle
                val pl = Playlist(UUID.randomUUID().toString(), cleanName, "", trackIds, now, now)
                data.playlists + pl
            }
            data.copy(
                remoteTracks = data.remoteTracks + newRemotes,
                playlists = updatedPlaylists
            )
        }
        _state.update { it.copy(notice = "Álbum «$albumTitle» guardado en playlist (${hits.size} canciones).") }
    }

    fun updatePlaylist(playlistId: String, name: String? = null, description: String? = null) {
        val now = System.currentTimeMillis()
        mutate { data ->
            val playlists = data.playlists.map { playlist ->
                if (playlist.id != playlistId) playlist else playlist.copy(
                    name = name?.trim()?.takeIf { it.isNotBlank() } ?: playlist.name,
                    description = description?.trim() ?: playlist.description,
                    updatedAt = now
                )
            }
            val next = data.copy(playlists = playlists)
            next
        }
    }

    fun deletePlaylist(id: String) {
        val now = System.currentTimeMillis()
        mutate { data ->
            val next = data.copy(playlists = data.playlists.filterNot { it.id == id })
            next
        }
        _state.update { if (it.selectedPlaylistId == id) it.copy(selectedPlaylistId = null) else it }
    }

    fun addToPlaylist(playlistId: String, trackId: String) {
        val now = System.currentTimeMillis()
        mutate { data ->
            val playlists = data.playlists.map { playlist ->
                if (playlist.id != playlistId || playlist.trackIds.contains(trackId)) playlist
                else playlist.copy(trackIds = playlist.trackIds + trackId, updatedAt = now)
            }
            val next = data.copy(playlists = playlists)
            next
        }
    }

    fun removeFromPlaylist(playlistId: String, trackId: String) {
        val now = System.currentTimeMillis()
        mutate { data ->
            val playlists = data.playlists.map { playlist ->
                if (playlist.id != playlistId) playlist
                else playlist.copy(trackIds = playlist.trackIds - trackId, updatedAt = now)
            }
            val next = data.copy(playlists = playlists)
            next
        }
    }

    /** Moves a track inside a playlist, which is what decides the play order. */
    fun moveInPlaylist(playlistId: String, fromIndex: Int, toIndex: Int) {
        val playlist = snapshot().playlist(playlistId) ?: return
        if (fromIndex !in playlist.trackIds.indices) return
        val target = toIndex.coerceIn(0, playlist.trackIds.lastIndex)
        if (fromIndex == target) return
        val mutable = playlist.trackIds.toMutableList()
        val item = mutable.removeAt(fromIndex)
        mutable.add(target, item)
        val now = System.currentTimeMillis()
        mutate { data ->
            val playlists = data.playlists.map {
                if (it.id == playlistId) it.copy(trackIds = mutable.toList(), updatedAt = now) else it
            }
            val next = data.copy(playlists = playlists)
            next
        }
    }

    // --------------------------------------------------------- profile/theme

    fun renameProfile(name: String) {
        val now = System.currentTimeMillis()
        mutate { data ->
            val next = data.copy(
                profile = data.profile.copy(displayName = name.ifBlank { "Cypher" }),
                profileUpdatedAt = now
            )
            next
        }
    }

    /** Saves one of the interface colours; [CypherApp] repaints as soon as it changes. */
    fun setThemeColors(colors: com.cypher.desktop.core.ThemeColors) {
        val now = System.currentTimeMillis()
        mutate { data ->
            data.copy(preferences = data.preferences.copy(colors = colors), themeUpdatedAt = now)
        }
    }

    fun resetThemeColors() {
        val now = System.currentTimeMillis()
        mutate { data ->
            data.copy(
                preferences = data.preferences.copy(colors = com.cypher.desktop.core.ThemeColors.fromAccent(data.preferences.accent)),
                themeUpdatedAt = now
            )
        }
    }

    fun setLyricsColorCustom(color: Long) {
        mutate { it.copy(preferences = it.preferences.copy(lyricsColorCustom = color, lyricsColor = "CUSTOM")) }
    }

    fun setAccent(color: Long) {
        val now = System.currentTimeMillis()
        val derived = com.cypher.desktop.core.ThemeColors.fromAccent(color)
        mutate { data ->
            data.copy(preferences = data.preferences.copy(accent = color, colors = derived), themeUpdatedAt = now)
        }
    }

    fun setLibraryStart(section: LibrarySection) {
        mutate { it.copy(preferences = it.preferences.copy(libraryStart = section.name)) }
    }

}

/**
 * Pure helpers so the reference rules stay testable without the UI.
 *
 * Favorites received from another device have metadata but no file here, so they are
 * valid references too: dropping them would silently lose what the phone marked.
 */
object DataMutations {
    fun reconcileTracks(data: LibraryData): LibraryData {
        val ids = data.tracks.map { it.id }.toSet() + data.remoteTracks.map { it.id }.toSet()
        return data.copy(
            favorites = data.favorites.filter { it in ids },
            playlists = data.playlists.map { playlist ->
                playlist.copy(trackIds = playlist.trackIds.filter { it in ids })
            },
            recent = data.recent.filter { it in ids }
        )
    }
}
