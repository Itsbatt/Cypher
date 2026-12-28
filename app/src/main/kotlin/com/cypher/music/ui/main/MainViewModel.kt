package com.cypher.music.ui.main

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.update
import com.cypher.music.data.ArtistNormalizer
import com.cypher.music.data.FavoritesManager
import com.cypher.music.data.MediaCollection
import com.cypher.music.data.MusicRepository
import com.cypher.music.data.Playlist
import com.cypher.music.data.PlaylistRepository
import com.cypher.music.data.RecentlyPlayedItem
import com.cypher.music.data.RecentlyPlayedType
import com.cypher.music.data.RecommendationSection
import com.cypher.music.data.ThemePreferences
import com.cypher.music.data.StreamingPreferences
import com.cypher.music.data.ThemePreferencesManager
import com.cypher.music.data.UnifiedSearchResults
import com.cypher.music.data.User
import com.cypher.music.data.UserListeningStats
import com.cypher.music.data.UserProfileStore
import com.cypher.music.data.WrappedArtistStat
import com.cypher.music.data.WrappedPeakDay
import com.cypher.music.data.WrappedPreferences
import com.cypher.music.data.WrappedStats
import com.cypher.music.data.WrappedTrackStat
import com.cypher.music.data.room.toStat
import com.cypher.music.model.Track
import com.cypher.music.network.NetworkConnectivityMonitor
import com.cypher.music.network.YouTubeAccountManager
import com.cypher.music.network.YouTubeAccountSession
import com.cypher.music.network.YouTubeRepository
import com.cypher.music.playback.AudioVolumeManager
import com.cypher.music.playback.MusicPlayerManager
import com.cypher.music.playback.EqualizerState
import com.cypher.music.playback.SleepTimerMode
import com.cypher.music.data.BackupImportSummary
import com.cypher.music.data.SharedPlaylistPayload
import com.cypher.music.data.SpotifyImporter
import com.cypher.music.data.SpotifyImportUiState
import com.cypher.music.network.SpotifyImportService
import com.cypher.music.network.SpotifyPlaylistRef
import com.cypher.music.network.SpotifyPlaylistSummary
import com.cypher.music.data.SpotifyFailedTrack
import com.cypher.music.data.SpotifyTransferSummary
import com.cypher.music.data.SpotifyTransferUiState
import com.cypher.music.playback.PlayerState
import com.cypher.music.ui.components.CypherTab
import com.cypher.music.ui.main.viewmodels.PlayerViewModel
import com.cypher.music.ui.main.viewmodels.LibraryViewModel
import com.cypher.music.ui.main.viewmodels.YouTubeViewModel
import com.cypher.music.ui.main.viewmodels.ShareViewModel
import com.cypher.music.wrapped.WrappedAvailability
import com.cypher.music.wrapped.WrappedScheduler
import com.cypher.music.data.LiquidGlassConfig
import com.cypher.music.data.LyricsSettingsManager
import com.cypher.music.data.MotionPreferences
import com.cypher.music.data.SearchCategory
import com.cypher.music.data.SearchHistoryManager
import com.cypher.music.data.UserViewPreferencesManager
import com.cypher.music.data.LibrarySortState
import com.cypher.music.data.HomePreferences
import com.cypher.music.data.HomeSection
import com.cypher.music.data.TrackSortKey
import com.cypher.music.data.DownloadedPlaylist
import com.cypher.music.data.DownloadDeletionResult
import com.cypher.music.data.DownloadStats
import com.cypher.music.data.ShortcutAction
import com.cypher.music.data.ShortcutOutcome
import com.cypher.music.data.resolveShortcut
import com.cypher.music.data.shortcutOutcomeMessage
import com.cypher.music.playback.MediaCacheManager
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private companion object {
        /** Rango abierto: Ajustes enseña el total histórico, igual que el resumen anual. */
        const val ALL_TIME_START = "0000-01-01"
        const val ALL_TIME_END = "9999-12-31"
    }

    private val youTubeRepository = YouTubeRepository()
    private val spotifyImporter = SpotifyImporter(youTubeRepository)

    private val _spotifyTransfer = MutableStateFlow(SpotifyTransferUiState())
    val spotifyTransfer: StateFlow<SpotifyTransferUiState> = _spotifyTransfer.asStateFlow()

    private var spotifyTransferJob: Job? = null
    private val spotifyExportTracks = mutableMapOf<String, List<com.cypher.music.network.SpotifyTrackRef>>()
    private val musicRepository = MusicRepository(application, youTubeRepository)
    private val playerManager = MusicPlayerManager.getInstance(application)
    private val playlistRepository = PlaylistRepository(application, viewModelScope)
    private val favoritesManager = FavoritesManager(application, viewModelScope)
    private val volumeManager = AudioVolumeManager(application)
    private val themePreferencesManager = ThemePreferencesManager(application)
    private val motionPreferences = MotionPreferences(application)
    val reducedMotion: StateFlow<Boolean> = motionPreferences.reducedMotion
    private val networkMonitor = NetworkConnectivityMonitor(application)
    val isOffline: StateFlow<Boolean> = networkMonitor.isOffline
    private val streamingPreferences = StreamingPreferences(application)
    val proxyStreamingEnabled: StateFlow<Boolean> = streamingPreferences.proxyEnabled
    val proxyInstanceUrl: StateFlow<String> = streamingPreferences.instanceUrl

    fun setProxyStreamingEnabled(enabled: Boolean) {
        streamingPreferences.setProxyEnabled(enabled)
    }

    fun setProxyInstanceUrl(url: String) {
        streamingPreferences.setInstanceUrl(url)
    }

    val youtubeAccountManager = YouTubeAccountManager(application)

    // Decoupled Domain-Specific ViewModels (SOLID architecture)
    val playerViewModel: PlayerViewModel by lazy { PlayerViewModel(application, playerManager, volumeManager) }
    val libraryViewModel: LibraryViewModel by lazy { LibraryViewModel(application, playlistRepository, favoritesManager, musicRepository) }
    val youtubeViewModel: YouTubeViewModel by lazy { YouTubeViewModel(application, youtubeAccountManager, youTubeRepository) }
    val shareViewModel: ShareViewModel by lazy { ShareViewModel(application, playlistRepository) }
    val lyricsSettingsManager: LyricsSettingsManager by lazy { LyricsSettingsManager(application) }

    // Library ordering, customizable home, favourite playlists and failed downloads.
    private val viewPreferences = UserViewPreferencesManager(application)
    val librarySort: StateFlow<LibrarySortState> = viewPreferences.sort
    val homePreferences: StateFlow<HomePreferences> = viewPreferences.home
    val favoritePlaylistIds: StateFlow<Set<String>> = viewPreferences.favoritePlaylists
    val trackAddedDates: StateFlow<Map<String, Long>> = viewPreferences.addedDates
    val failedDownloads: StateFlow<Map<String, String>> = MediaCacheManager.failedDownloads

    /** Playlists that own at least one downloaded song, so downloads stay organised. */
    val downloadedPlaylists: StateFlow<List<DownloadedPlaylist>> = combine(
        playlistRepository.playlists,
        MediaCacheManager.downloadedTrackIds
    ) { lists, ids ->
        lists.mapNotNull { playlist ->
            val downloaded = playlist.tracks.count { ids.contains(it.id) }
            if (downloaded == 0) null else DownloadedPlaylist(playlist, downloaded, playlist.tracks.size)
        }.sortedByDescending { it.downloadedCount }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Single Personal User Profile (persisted locally, reactive across the app)
    private val userProfileStore = UserProfileStore(application)
    val currentUser: StateFlow<User?> = userProfileStore.user
    val allUsers: StateFlow<List<User>> = userProfileStore.user
        .map { listOf(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, listOf(userProfileStore.user.value))
    val youtubeAccountSession: StateFlow<YouTubeAccountSession> = youtubeAccountManager.session

    // Cypher Connect Remote Manager
    val connectManager = com.cypher.music.playback.CypherConnectManager.getInstance(application)
    val isRemoteActive: StateFlow<Boolean> = connectManager.isRemoteActive

    // Con el mando activo se muestra siempre lo del PC, aunque no suene nada. Antes se
    // seguía enseñando la última canción del teléfono mientras la barra de progreso ya
    // venía del PC: la pantalla mezclaba dos reproductores.
    val playerState: StateFlow<PlayerState> = combine(
        playerManager.state,
        connectManager.isRemoteActive,
        connectManager.remotePlayerState
    ) { localState, isRemote, remoteState ->
        if (isRemote) remoteState else localState
    }.stateIn(viewModelScope, SharingStarted.Eagerly, playerManager.state.value)

    val playbackProgress: StateFlow<Float> = combine(
        playerManager.playbackProgress,
        connectManager.isRemoteActive,
        connectManager.remoteProgress
    ) { localProg, isRemote, remoteProg ->
        if (isRemote) remoteProg else localProg
    }.stateIn(viewModelScope, SharingStarted.Eagerly, 0f)

    val playbackPositionMs: StateFlow<Long> = combine(
        playerManager.playbackPositionMs,
        connectManager.isRemoteActive,
        connectManager.remotePositionMs
    ) { localPos, isRemote, remotePos ->
        if (isRemote) remotePos else localPos
    }.stateIn(viewModelScope, SharingStarted.Eagerly, 0L)

    val favoriteTracks: StateFlow<List<Track>> = favoritesManager.favoriteTracks
    val favoriteTrackIds: StateFlow<Set<String>> = favoritesManager.favoriteTrackIds
    val downloadedTracks: StateFlow<List<Track>> = libraryViewModel.downloadedTracks

    val volumeFraction: StateFlow<Float> = combine(
        volumeManager.volumeFraction,
        connectManager.isRemoteActive,
        connectManager.remoteVolume
    ) { localVol, isRemote, remoteVol ->
        if (isRemote) remoteVol else localVol
    }.stateIn(viewModelScope, SharingStarted.Eagerly, 0.8f)
    val themePreferences: StateFlow<ThemePreferences> = themePreferencesManager.preferences
    val liquidGlassConfig: StateFlow<LiquidGlassConfig> = themePreferences
        .map { it.liquidGlassConfig }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LiquidGlassConfig())

    private val _isLiquidGlassSettingsOpen = MutableStateFlow(false)
    val isLiquidGlassSettingsOpen: StateFlow<Boolean> = _isLiquidGlassSettingsOpen.asStateFlow()
    val playlists: StateFlow<List<Playlist>> = playlistRepository.playlists
    val recentlyPlayed: StateFlow<List<RecentlyPlayedItem>> = playlistRepository.recentlyPlayed

    // Playback Analytics & User Listening Stats
    private val _userListeningStats = MutableStateFlow(UserListeningStats())
    val userListeningStats: StateFlow<UserListeningStats> = _userListeningStats.asStateFlow()

    // Cypher Wrapped: annual recap data and full-screen stories state
    private val _wrappedStats = MutableStateFlow(WrappedStats())
    val wrappedStats: StateFlow<WrappedStats> = _wrappedStats.asStateFlow()

    private val _isWrappedOpen = MutableStateFlow(false)
    val isWrappedOpen: StateFlow<Boolean> = _isWrappedOpen.asStateFlow()

    private val wrappedPreferences = WrappedPreferences(application)
    private var wrappedStatsJob: Job? = null

    // Real Dynamic Recommendations
    private val _dynamicRecommendations = MutableStateFlow<List<RecommendationSection>>(emptyList())
    val dynamicRecommendations: StateFlow<List<RecommendationSection>> = _dynamicRecommendations.asStateFlow()

    private val _isSettingsOpen = MutableStateFlow(false)
    val isSettingsOpen: StateFlow<Boolean> = _isSettingsOpen.asStateFlow()

    // YouTube Music Login & Sync State
    private val _isYouTubeLoginOpen = MutableStateFlow(false)
    val isYouTubeLoginOpen: StateFlow<Boolean> = _isYouTubeLoginOpen.asStateFlow()

    private val _isSyncingYouTube = MutableStateFlow(false)
    val isSyncingYouTube: StateFlow<Boolean> = _isSyncingYouTube.asStateFlow()

    private val _syncStatusMsg = MutableStateFlow<String?>(null)
    val syncStatusMsg: StateFlow<String?> = _syncStatusMsg.asStateFlow()

    // Playlist Dialog State for creating a playlist
    private val _pendingPlaylistTrack = MutableStateFlow<Track?>(null)
    val pendingPlaylistTrack: StateFlow<Track?> = _pendingPlaylistTrack.asStateFlow()

    private val _isCreatePlaylistOpen = MutableStateFlow(false)
    val isCreatePlaylistOpen: StateFlow<Boolean> = _isCreatePlaylistOpen.asStateFlow()

    // Add to Playlist Sheet State
    private val _trackForPlaylistSheet = MutableStateFlow<Track?>(null)
    val trackForPlaylistSheet: StateFlow<Track?> = _trackForPlaylistSheet.asStateFlow()

    // Selected Playlist for Drill-Down
    private val _selectedPlaylist = MutableStateFlow<Playlist?>(null)
    val selectedPlaylist: StateFlow<Playlist?> = _selectedPlaylist.asStateFlow()

    private val _currentTab = MutableStateFlow(CypherTab.LISTEN_NOW)
    val currentTab: StateFlow<CypherTab> = _currentTab.asStateFlow()

    private val _isNowPlayingExpanded = MutableStateFlow(false)
    val isNowPlayingExpanded: StateFlow<Boolean> = _isNowPlayingExpanded.asStateFlow()

    // QR Code and Short Code Sharing & Import State
    private val _spotifyImport = MutableStateFlow(SpotifyImportUiState())
    val spotifyImport: StateFlow<SpotifyImportUiState> = _spotifyImport.asStateFlow()

    private val _playlistToShare = MutableStateFlow<Playlist?>(null)
    val playlistToShare: StateFlow<Playlist?> = _playlistToShare.asStateFlow()

    private val _isScannerOpen = MutableStateFlow(false)
    val isScannerOpen: StateFlow<Boolean> = _isScannerOpen.asStateFlow()

    private val _pendingImportPayload = MutableStateFlow<SharedPlaylistPayload?>(null)
    val pendingImportPayload: StateFlow<SharedPlaylistPayload?> = _pendingImportPayload.asStateFlow()

    // Active Library Sub-navigation
    private val _librarySection = MutableStateFlow<String?>(null)
    val librarySection: StateFlow<String?> = _librarySection.asStateFlow()

    private val _selectedArtist = MutableStateFlow<String?>(null)
    val selectedArtist: StateFlow<String?> = _selectedArtist.asStateFlow()

    private val _selectedAlbum = MutableStateFlow<String?>(null)
    val selectedAlbum: StateFlow<String?> = _selectedAlbum.asStateFlow()

    val localTracks: StateFlow<List<Track>> = musicRepository.localTracks
    val featuredTracks: StateFlow<List<Track>> = musicRepository.featuredTracks

    val editorialCollections: List<MediaCollection>
        get() = musicRepository.getEditorialPlaylists()

    val browseCategories: List<SearchCategory>
        get() = musicRepository.getBrowseCategories()

    val searchCategories: List<SearchCategory>
        get() = browseCategories

    val searchHistoryManager = SearchHistoryManager(application)
    val recentSearches: StateFlow<List<String>> = searchHistoryManager.recentSearches

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _unifiedSearchResults = MutableStateFlow(UnifiedSearchResults())
    val unifiedSearchResults: StateFlow<UnifiedSearchResults> = _unifiedSearchResults.asStateFlow()

    private val _searchResults = MutableStateFlow<List<Track>>(emptyList())
    val searchResults: StateFlow<List<Track>> = _searchResults.asStateFlow()

    private val _isSearching = MutableStateFlow(false)
    val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()

    private var searchJob: Job? = null
    private var recommendationJob: Job? = null

    init {
        // Clean any legacy demo tracks from Room database
        viewModelScope.launch(Dispatchers.IO) {
            try {
                playlistRepository.roomDb.trackDao().deleteDemoTracks()
                playlistRepository.roomDb.recentlyPlayedDao().deleteDemoRecentlyPlayed()
                playlistRepository.roomDb.playbackAnalyticsDao().deleteDemoAnalytics()
                playlistRepository.roomDb.playlistDao().deleteDemoPlaylistCrossRefs()
                playlistRepository.loadData()
            } catch (e: Exception) {
                android.util.Log.w("MainViewModel", "Error cleaning demo tracks", e)
            }
        }

        viewModelScope.launch {
            musicRepository.refreshData()
        }

        // Wire effective listening time analytics (strictly ms when player is PLAYING).
        // Elapsed time accumulates every tick, but a play is only counted when the track changes.
        playerManager.onListeningTimeAccumulated = { track, elapsedMs, isNewPlay ->
            viewModelScope.launch(Dispatchers.IO) {
                val now = System.currentTimeMillis()
                playlistRepository.roomDb.playbackAnalyticsDao().recordPlayback(
                    track.id,
                    track.title,
                    track.artist,
                    track.artworkUrl,
                    elapsedMs,
                    now,
                    isNewPlay
                )
                // Same tick folded into the daily rollup that powers Wrapped.
                val day = Instant.ofEpochMilli(now)
                    .atZone(ZoneId.systemDefault())
                    .toLocalDate()
                    .toString()
                // YouTube Music publishes the album in the video description; read it
                // once per play so Wrapped ranks real albums instead of the generic
                // "YouTube Music" placeholder. Missing data stays null (never invented).
                // Tracks restored from Room may not carry the resolved stream URL, so
                // the video id is recovered from the stable "yt_" prefix as well.
                val videoId = track.streamUrl.takeIf { it.isNotBlank() }
                    ?: track.id.removePrefix("yt_").takeIf { track.id.startsWith("yt_") }
                // resolve() memoises per video id, including misses, so calling it on
                // every tick costs nothing after the first request.
                val youtubeMeta = if (
                    track.sourceType == com.cypher.music.model.AudioSourceType.YOUTUBE &&
                    videoId != null
                ) {
                    com.cypher.music.network.YouTubeMetadata.resolve(videoId)
                } else {
                    null
                }
                playlistRepository.roomDb.playbackDailyDao().recordDailyPlayback(
                    day,
                    track.id,
                    track.title,
                    track.artist,
                    track.artworkUrl,
                    youtubeMeta?.album ?: track.album.trim().takeIf {
                        it.isNotBlank() &&
                            !it.equals("Sencillo", true) &&
                            !it.equals("YouTube Music", true) &&
                            !it.equals("Álbum local", true)
                    },
                    youtubeMeta?.genre ?: track.genre?.trim()?.takeIf { it.isNotBlank() },
                    elapsedMs,
                    now,
                    isNewPlay
                )
                refreshListeningStats()
            }
        }

        refreshListeningStats()

        // Trigger dynamic recommendations when recently played changes
        viewModelScope.launch {
            playlistRepository.recentlyPlayed.collect {
                refreshDynamicRecommendations()
            }
        }

        // React to crossfade & autoplay setting updates
        viewModelScope.launch {
            themePreferencesManager.preferences.collect { prefs ->
                playerManager.setCrossfadeDuration(prefs.crossfadeSeconds)
                playerManager.setAutoplayEnabled(prefs.autoplayEnabled)
            }
        }

        // End-of-year recap: offer it automatically once per season.
        maybeOfferWrappedOnLaunch()
    }

    fun refreshListeningStats() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                // Ajustes y Wrapped deben enseñar las mismas horas y reproducciones. Antes
                // Ajustes leía la tabla de analíticas (solo lo escuchado en el teléfono) y
                // Wrapped el resumen diario (que ya incluye lo sincronizado del PC): los dos
                // números no coincidían. Ahora los dos leen el mismo resumen diario.
                val dao = playlistRepository.roomDb.playbackDailyDao()
                val totalMs = dao.getTotalListeningMs(ALL_TIME_START, ALL_TIME_END)
                val totalPlays = dao.getTotalPlays(ALL_TIME_START, ALL_TIME_END)
                val topArtists = dao.getTopArtists(ALL_TIME_START, ALL_TIME_END, 10).map {
                    com.cypher.music.data.TopArtistStat(
                        artist = it.artist ?: "Desconocido",
                        totalTimeMs = it.totalTimeMs,
                        playCount = it.playCount
                    )
                }
                val topTracks = dao.getTopTracks(ALL_TIME_START, ALL_TIME_END, 10).map {
                    com.cypher.music.data.TopTrackStat(
                        trackId = it.trackId ?: "",
                        title = it.title ?: "",
                        artist = it.artist ?: "",
                        artworkUrl = it.artworkUrl,
                        totalTimeMs = it.totalTimeMs,
                        playCount = it.playCount
                    )
                }
                _userListeningStats.value = UserListeningStats(totalMs, totalPlays, topArtists, topTracks)
            } catch (e: Exception) {
                // Ignore
            }
        }
    }

    fun openWrapped(year: Int? = WrappedAvailability.activeYear()) {
        // Outside the end-of-year window the recap is not reachable at all: not from
        // Settings, not from the notification deep link, not from an internal caller.
        val recapYear = year ?: return
        if (WrappedAvailability.activeYear() != recapYear) return
        _isWrappedOpen.value = true
        wrappedPreferences.markShown(recapYear)
        loadWrappedStats(recapYear)
    }

    fun closeWrapped() {
        _isWrappedOpen.value = false
    }

    /**
     * Shows the full-screen recap the first time the app opens during the
     * end-of-year window. It waits for the home screen to settle, skips first
     * onboarding and never interrupts a recap opened from a deep link.
     */
    private fun maybeOfferWrappedOnLaunch() {
        viewModelScope.launch {
            delay(1200)
            if (_isWrappedOpen.value || userProfileStore.needsOnboarding) return@launch
            val year = WrappedAvailability.activeYear() ?: return@launch
            if (wrappedPreferences.hasShown(year)) return@launch

            val stats = withContext(Dispatchers.IO) { queryWrappedStats(year) }
            if (!stats.hasData) return@launch

            wrappedPreferences.markShown(year)
            _wrappedStats.value = stats
            _isWrappedOpen.value = true
        }
    }

    /** Loads the annual recap from the daily rollup (top 5, top 3 and peak day). */
    fun loadWrappedStats(year: Int = localStorageYear()) {
        wrappedStatsJob?.cancel()
        wrappedStatsJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                _wrappedStats.value = queryWrappedStats(year)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("MainViewModel", "Unable to load Wrapped $year", e)
            }
        }
    }

    /** Blocking Room query: always call it from an IO dispatcher. */
    private fun queryWrappedStats(year: Int): WrappedStats {
        val startDay = LocalDate.of(year, 1, 1).toString()
        val endDay = LocalDate.of(year, 12, 31).toString()
        val dao = playlistRepository.roomDb.playbackDailyDao()

        val topTracks = dao.getTopTracks(startDay, endDay, 5).mapIndexed { index, row ->
            WrappedTrackStat(
                rank = index + 1,
                title = row.title ?: "Desconocido",
                artist = row.artist ?: "Desconocido",
                artworkUrl = row.artworkUrl,
                playCount = row.playCount,
                totalTimeMs = row.totalTimeMs
            )
        }
        val totalMs = dao.getTotalListeningMs(startDay, endDay)
        fun shareOf(ms: Long): Float =
            if (totalMs <= 0L) 0f else (ms.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)

        val topArtists = dao.getTopArtists(startDay, endDay, 5).mapIndexed { index, row ->
            WrappedArtistStat(
                rank = index + 1,
                name = row.artist ?: "Desconocido",
                playCount = row.playCount,
                totalTimeMs = row.totalTimeMs,
                share = shareOf(row.totalTimeMs)
            )
        }
        val mostRepeated = dao.getMostRepeatedTrack(startDay, endDay)?.let { row ->
            WrappedTrackStat(
                rank = 1,
                title = row.title ?: "Desconocido",
                artist = row.artist ?: "Desconocido",
                artworkUrl = row.artworkUrl,
                playCount = row.playCount,
                totalTimeMs = row.totalTimeMs
            )
        }
        val peakDay = dao.getPeakDay(startDay, endDay)?.let { row ->
            WrappedPeakDay(
                day = runCatching { LocalDate.parse(row.day) }.getOrNull(),
                totalTimeMs = row.totalTimeMs
            )
        }

        return WrappedStats(
            year = year,
            totalListeningMs = totalMs,
            totalPlays = dao.getTotalPlays(startDay, endDay),
            topTracks = topTracks,
            topArtists = topArtists,
            mostRepeatedTrack = mostRepeated,
            peakDay = peakDay
        )
    }

    fun loginUser(username: String): Boolean = true

    fun registerUser(username: String, displayName: String, avatarColor: Long): User? {
        userProfileStore.updateDisplayName(displayName.ifBlank { username })
        return currentUser.value
    }

    /** Persists the local name; all collectors update immediately. */
    fun updateUsername(name: String) {
        userProfileStore.updateDisplayName(name)
    }

    fun updateProfile(name: String, avatarUri: android.net.Uri?, clearAvatar: Boolean) {
        userProfileStore.updateDisplayName(name)
        when {
            clearAvatar -> viewModelScope.launch(Dispatchers.IO) { userProfileStore.clearAvatar() }
            avatarUri != null -> viewModelScope.launch(Dispatchers.IO) { userProfileStore.saveAvatarFromUri(avatarUri) }
        }
    }

    fun updateAvatar(avatarUri: android.net.Uri?) {
        viewModelScope.launch(Dispatchers.IO) {
            userProfileStore.saveAvatarFromUri(avatarUri)
        }
    }

    fun setSettingsOpen(open: Boolean) {
        _isSettingsOpen.value = open
    }

    fun openCreatePlaylistDialog(initialTrack: Track? = null) {
        _pendingPlaylistTrack.value = initialTrack
        _isCreatePlaylistOpen.value = true
    }

    fun closeCreatePlaylistDialog() {
        _isCreatePlaylistOpen.value = false
        _pendingPlaylistTrack.value = null
    }

    fun openAddToPlaylistSheet(track: Track) {
        _trackForPlaylistSheet.value = track
    }

    fun closeAddToPlaylistSheet() {
        _trackForPlaylistSheet.value = null
    }

    fun selectPlaylist(playlist: Playlist?) {
        _selectedPlaylist.value = playlist
    }

    fun createPlaylist(name: String, description: String = "", coverUri: String? = null, initialTrack: Track? = null) {
        viewModelScope.launch {
            val initialList = if (initialTrack != null) listOf(initialTrack) else emptyList()
            val newPlaylist = playlistRepository.createPlaylist(name, description, coverUri, initialList)
            if (newPlaylist == null) {
                _syncStatusMsg.value = "Ya existe una playlist con ese nombre."
                return@launch
            }
            closeCreatePlaylistDialog()
            _selectedPlaylist.value = newPlaylist
        }
    }

    fun addTrackToPlaylist(playlist: Playlist, track: Track) {
        viewModelScope.launch {
            playlistRepository.addTracksToPlaylist(playlist.id, listOf(track))
            closeAddToPlaylistSheet()
            if (_selectedPlaylist.value?.id == playlist.id) {
                _selectedPlaylist.value = playlistRepository.getPlaylistById(playlist.id)
            }
        }
    }

    fun saveTracksToNewPlaylist(name: String, coverUrl: String?, tracks: List<Track>) {
        if (tracks.isEmpty()) return
        viewModelScope.launch {
            val created = playlistRepository.createPlaylist(name, "", coverUrl, tracks)
            if (created == null) {
                playlistRepository.syncPlaylist(
                    name = name,
                    coverUri = coverUrl,
                    tracks = tracks,
                    matchByName = true
                )
            }
        }
    }

    fun addTracksToPlaylist(playlist: Playlist, tracks: List<Track>) {
        if (tracks.isEmpty()) return
        viewModelScope.launch {
            playlistRepository.addTracksToPlaylist(playlist.id, tracks)
        }
    }

    data class UndoAction(val message: String, val onUndo: () -> Unit)

    private val _undoAction = MutableStateFlow<UndoAction?>(null)
    val undoAction: StateFlow<UndoAction?> = _undoAction.asStateFlow()

    fun performUndo() {
        val action = _undoAction.value ?: return
        _undoAction.value = null
        action.onUndo()
    }

    fun dismissUndo() {
        _undoAction.value = null
    }

    fun removeTrackFromPlaylist(playlistId: String, trackId: String) {
        viewModelScope.launch {
            val previousPlaylist = playlistRepository.getPlaylistById(playlistId)
            val previousTracks = previousPlaylist?.tracks.orEmpty()
            val removedTrack = previousTracks.firstOrNull { it.id == trackId }
            playlistRepository.removeTrackFromPlaylist(playlistId, trackId)
            if (_selectedPlaylist.value?.id == playlistId) {
                _selectedPlaylist.value = playlistRepository.getPlaylistById(playlistId)
            }
            if (removedTrack != null) {
                _undoAction.value = UndoAction("Quitada «${removedTrack.title}»") {
                    viewModelScope.launch {
                        playlistRepository.addTracksToPlaylist(playlistId, listOf(removedTrack))
                        if (previousTracks.isNotEmpty()) {
                            playlistRepository.reorderTracks(playlistId, previousTracks)
                        }
                        if (_selectedPlaylist.value?.id == playlistId) {
                            _selectedPlaylist.value = playlistRepository.getPlaylistById(playlistId)
                        }
                    }
                }
            }
        }
    }

    fun reorderPlaylistTracks(playlistId: String, reorderedTracks: List<Track>) {
        viewModelScope.launch {
            playlistRepository.reorderTracks(playlistId, reorderedTracks)
            if (_selectedPlaylist.value?.id == playlistId) {
                _selectedPlaylist.value = playlistRepository.getPlaylistById(playlistId)
            }
        }
    }

    fun updatePlaylistDetails(playlistId: String, name: String, description: String, coverUri: String? = null) {
        viewModelScope.launch {
            playlistRepository.updatePlaylistDetails(playlistId, name, description, coverUri)
            if (_selectedPlaylist.value?.id == playlistId) {
                _selectedPlaylist.value = playlistRepository.getPlaylistById(playlistId)
            }
        }
    }

    /**
     * Stores a custom cover for a playlist. [picked] is what the photo picker returned, or
     * null to fall back to the mosaic of the playlist tracks. The image is copied into app
     * storage first, because the picker permission does not outlive the process.
     */
    fun setPlaylistCover(playlistId: String, picked: android.net.Uri?) {
        viewModelScope.launch(Dispatchers.IO) {
            val existing = playlistRepository.getPlaylistById(playlistId) ?: return@launch
            val stored = if (picked == null) {
                null
            } else {
                com.cypher.music.data.PlaylistCoverStore.save(getApplication(), playlistId, picked)
            }
            // Nothing was stored (unreadable or empty image): keep the current cover.
            if (picked != null && stored == null) return@launch
            com.cypher.music.data.PlaylistCoverStore.deleteUnused(getApplication(), playlistId, stored)
            playlistRepository.updatePlaylistDetails(playlistId, existing.name, existing.description, stored)
            withContext(Dispatchers.Main) {
                if (_selectedPlaylist.value?.id == playlistId) {
                    _selectedPlaylist.value = playlistRepository.getPlaylistById(playlistId)
                }
            }
        }
    }

    fun deletePlaylist(playlistId: String) {
        viewModelScope.launch {
            playlistRepository.deletePlaylist(playlistId)
            if (_selectedPlaylist.value?.id == playlistId) {
                _selectedPlaylist.value = null
            }
        }
    }

    fun updateThemePreferences(transform: (ThemePreferences) -> ThemePreferences) {
        themePreferencesManager.updatePreferences(transform)
    }

    fun resetThemePreferences() {
        themePreferencesManager.resetToDefaults()
    }

    fun updateLiquidGlassConfig(newConfig: LiquidGlassConfig) {
        updateThemePreferences { it.copy(liquidGlassConfig = newConfig) }
    }

    fun openLiquidGlassSettings() {
        _isLiquidGlassSettingsOpen.value = true
    }

    fun closeLiquidGlassSettings() {
        _isLiquidGlassSettingsOpen.value = false
    }

    fun attachYouTubePlayer(ytPlayer: com.pierfrancescosoffritti.androidyoutubeplayer.core.player.YouTubePlayer) {
        playerManager.attachYouTubePlayer(ytPlayer)
    }

    val playbackNotice: StateFlow<String?> = playerManager.playbackNotice

    fun clearPlaybackNotice() = playerManager.clearPlaybackNotice()

    fun selectTab(tab: CypherTab) {
        _currentTab.value = tab
    }

    fun setNowPlayingExpanded(expanded: Boolean) {
        _isNowPlayingExpanded.value = expanded
    }

    fun setLibrarySection(section: String?) {
        _librarySection.value = section
        if (section == null) {
            _selectedArtist.value = null
            _selectedAlbum.value = null
            _selectedPlaylist.value = null
        }
    }

    fun selectArtist(artist: String?) {
        _selectedArtist.value = artist
    }

    fun selectAlbum(album: String?) {
        _selectedAlbum.value = album
    }

    fun playFromUri(uri: android.net.Uri, title: String) {
        val track = Track(
            id = "intent_${System.currentTimeMillis()}",
            title = title,
            artist = "Archivo local",
            album = "Almacenamiento",
            durationMs = 0L,
            streamUrl = uri.toString(),
            sourceType = com.cypher.music.model.AudioSourceType.LOCAL
        )
        playTrack(track, listOf(track))
    }

    fun playTrack(track: Track, queue: List<Track> = listOf(track)) {
        if (connectManager.isRemoteActive.value) {
            // El mando está en el PC: la canción sale por el PC, no por el teléfono, y el
            // modo remoto sigue activo. Antes esto se apagaba y sonaba aquí.
            if (connectManager.isConnected.value) {
                val start = queue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                connectManager.playListOnPc(queue.ifEmpty { listOf(track) }, start)
            }
            playlistRepository.recordRecentlyPlayed(
                RecentlyPlayedItem(
                    id = "track_${track.id}",
                    type = RecentlyPlayedType.TRACK,
                    title = track.title,
                    subtitle = track.artist,
                    artworkUrl = track.artworkUrl,
                    streamUrl = track.streamUrl,
                    sourceType = track.sourceType
                )
            )
            return
        }
        playerManager.playTrack(track, queue)
        playlistRepository.recordRecentlyPlayed(
            RecentlyPlayedItem(
                id = "track_${track.id}",
                type = RecentlyPlayedType.TRACK,
                title = track.title,
                subtitle = track.artist,
                artworkUrl = track.artworkUrl,
                streamUrl = track.streamUrl,
                sourceType = track.sourceType
            )
        )
    }

    fun playPlaylist(playlist: Playlist, shuffle: Boolean = false) {
        if (playlist.tracks.isEmpty()) return
        val list = if (shuffle) playlist.tracks.shuffled() else playlist.tracks
        playTrack(list.first(), list)
        playlistRepository.recordRecentlyPlayed(
            RecentlyPlayedItem(
                id = "pl_${playlist.id}",
                type = RecentlyPlayedType.PLAYLIST,
                title = playlist.name,
                subtitle = "${playlist.trackCount} canciones",
                artworkUrl = playlist.coverUri ?: playlist.mosaicArtworks.firstOrNull(),
                extraId = playlist.id
            )
        )
    }

    fun playRecentlyPlayed(item: RecentlyPlayedItem) {
        when (item.type) {
            RecentlyPlayedType.PLAYLIST -> {
                val pl = playlists.value.find { it.id == item.extraId }
                if (pl != null && pl.tracks.isNotEmpty()) {
                    playPlaylist(pl)
                }
            }
            RecentlyPlayedType.TRACK -> {
                val track = localTracks.value.find { it.id == item.id.removePrefix("track_") }
                    ?: featuredTracks.value.find { it.id == item.id.removePrefix("track_") }
                    ?: Track(
                        id = item.id.removePrefix("track_"),
                        title = item.title,
                        artist = item.subtitle,
                        artworkUrl = item.artworkUrl,
                        streamUrl = item.streamUrl,
                        sourceType = item.sourceType
                    )
                playTrack(track, listOf(track))
            }
            RecentlyPlayedType.ALBUM -> {
                val albumTracks = localTracks.value.filter { it.album.equals(item.title, ignoreCase = true) }
                if (albumTracks.isNotEmpty()) {
                    playTrack(albumTracks.first(), albumTracks)
                }
            }
        }
    }

    fun togglePlayPause() {
        if (connectManager.isRemoteActive.value) {
            // Se pide el estado que falta, no un «alterna»: si la pantalla se quedó con
            // un dato viejo, el botón de play podía pausar la música del PC.
            if (connectManager.remotePlayerState.value.isPlaying) connectManager.pauseIfPlaying()
            else connectManager.playIfPaused()
        } else {
            playerManager.togglePlayPause()
        }
    }

    fun playNext() {
        if (connectManager.isRemoteActive.value) {
            connectManager.playNext()
        } else {
            playerManager.playNext()
        }
    }

    fun playPrevious() {
        if (connectManager.isRemoteActive.value) {
            connectManager.playPrevious()
        } else {
            playerManager.playPrevious()
        }
    }

    fun seekToProgress(fraction: Float) {
        if (connectManager.isRemoteActive.value) {
            connectManager.seek(fraction)
        } else {
            playerManager.seekToProgress(fraction)
        }
    }

    fun toggleShuffle() {
        if (connectManager.isRemoteActive.value) connectManager.toggleRemoteShuffle()
        else playerManager.toggleShuffle()
    }

    fun toggleRepeat() {
        if (connectManager.isRemoteActive.value) connectManager.cycleRemoteRepeat()
        else playerManager.toggleRepeat()
    }

    fun enqueueNext(track: Track): Boolean {
        if (connectManager.isRemoteActive.value) {
            // El mando está en el PC: la canción se encola allí, no en el teléfono.
            if (connectManager.isConnected.value) connectManager.enqueueNextOnPc(track)
            return true
        }
        return playerManager.enqueueNext(track)
    }

    fun addToQueue(track: Track): Boolean {
        if (connectManager.isRemoteActive.value) {
            if (connectManager.isConnected.value) connectManager.addToPcQueue(track)
            return true
        }
        return playerManager.addToQueue(track)
    }

    fun removeFromQueue(index: Int) {
        if (connectManager.isRemoteActive.value && connectManager.isConnected.value) {
            connectManager.removeQueueItem(index)
        } else {
            playerManager.removeFromQueue(index)
        }
    }

    fun jumpToQueueIndex(index: Int) {
        if (connectManager.isRemoteActive.value && connectManager.isConnected.value) {
            connectManager.playQueueIndex(index)
        } else {
            playerManager.jumpToQueueIndex(index)
        }
    }

    fun moveQueueItem(from: Int, to: Int) {
        if (connectManager.isRemoteActive.value && connectManager.isConnected.value) {
            connectManager.moveRemoteQueueItem(from, to)
        } else {
            playerManager.moveQueueItem(from, to)
        }
    }

    fun clearQueue() {
        if (connectManager.isRemoteActive.value && connectManager.isConnected.value) {
            connectManager.clearRemoteQueue()
        } else {
            val previousState = playerManager.state.value
            val previousQueue = previousState.queue
            val previousTrack = previousState.currentTrack
            playerManager.clearQueue()
            if (previousQueue.size > 1 && previousTrack != null) {
                _undoAction.value = UndoAction("Cola vaciada (${previousQueue.size} canciones)") {
                    playerManager.playTrack(previousTrack, previousQueue, previousState.currentPositionMs)
                }
            }
        }
    }

    fun retryDownload(track: Track) = MediaCacheManager.retryDownload(getApplication(), track)

    fun setLibrarySort(key: TrackSortKey, ascending: Boolean) =
        viewPreferences.setSort(LibrarySortState(key, ascending))

    fun setHomeSectionEnabled(section: HomeSection, enabled: Boolean) =
        viewPreferences.setHomeSectionEnabled(section, enabled)

    fun moveHomeSection(from: Int, to: Int) = viewPreferences.moveHomeSection(from, to)

    fun resetHomeSections() = viewPreferences.updateHome { HomePreferences() }

    fun toggleFavoritePlaylist(playlistId: String) = viewPreferences.toggleFavoritePlaylist(playlistId)

    fun noteKnownTracks(ids: Collection<String>) = viewPreferences.noteKnownTracks(ids)

    fun toggleFavorite(track: Track): Boolean {
        val result = favoritesManager.toggleFavorite(track)
        refreshDynamicRecommendations()
        return result
    }

    fun isFavorite(trackId: String): Boolean {
        return favoritesManager.isFavorite(trackId)
    }

    fun setVolume(fraction: Float) {
        if (connectManager.isRemoteActive.value) {
            connectManager.setVolume(fraction)
        } else {
            volumeManager.setVolumeFraction(fraction)
        }
    }

    fun downloadTrack(track: Track, onComplete: ((Boolean) -> Unit)? = null) {
        libraryViewModel.downloadTrack(track, onComplete)
    }

    fun deleteDownloadedTrack(trackId: String, onComplete: ((Boolean) -> Unit)? = null) {
        libraryViewModel.deleteDownloadedTrack(trackId, onComplete)
    }

    fun downloadPlaylist(
        playlist: com.cypher.music.data.Playlist,
        onProgress: ((current: Int, total: Int, trackTitle: String) -> Unit)? = null,
        onComplete: ((Int) -> Unit)? = null
    ) {
        libraryViewModel.downloadPlaylist(playlist, onProgress, onComplete)
    }

    fun deletePlaylistDownloads(playlist: com.cypher.music.data.Playlist, onComplete: (() -> Unit)? = null) {
        libraryViewModel.deletePlaylistDownloads(playlist, onComplete)
    }

    // Space used by the offline downloads. Scanned from disk on IO because the
    // figure must match what is really stored, not what Room believes.
    private val _downloadStats = MutableStateFlow(DownloadStats())
    val downloadStats: StateFlow<DownloadStats> = _downloadStats.asStateFlow()

    fun refreshDownloadStats() {
        viewModelScope.launch {
            _downloadStats.value = withContext(Dispatchers.IO) {
                MediaCacheManager.downloadStats(getApplication())
            }
        }
    }

    /**
     * Deletes every finished download. Files that are still being written are left
     * alone and reported back so the UI can say so instead of failing silently.
     */
    // Launcher shortcuts. The decision table is in ShortcutPlan so the "nothing to
    // play" paths are unit tested.
    private val _shortcutNotice = MutableStateFlow<String?>(null)
    val shortcutNotice: StateFlow<String?> = _shortcutNotice.asStateFlow()

    fun clearShortcutNotice() {
        _shortcutNotice.value = null
    }

    // ------------------------------------------------------------------ cloud account

    fun handleShortcut(action: ShortcutAction) {
        val favorites = favoritesManager.favoriteTracks.value
        val hasSession = playerManager.state.value.currentTrack != null
        when (resolveShortcut(action, favorites.isNotEmpty(), hasSession)) {
            ShortcutOutcome.STARTED_FAVORITES -> {
                // Same queue mechanism the library uses: first favourite plus the whole
                // list, so the shortcut inherits shuffle, repeat and the mini player.
                favorites.firstOrNull()?.let { first -> playTrack(first, favorites) }
            }
            ShortcutOutcome.STARTED_SESSION -> playerManager.resumeLastSession()
            ShortcutOutcome.NO_FAVORITES ->
                _shortcutNotice.value = shortcutOutcomeMessage(ShortcutOutcome.NO_FAVORITES)
            ShortcutOutcome.NO_SESSION ->
                _shortcutNotice.value = shortcutOutcomeMessage(ShortcutOutcome.NO_SESSION)
        }
    }

    fun deleteAllDownloads(onComplete: (DownloadDeletionResult) -> Unit = {}) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                MediaCacheManager.deleteAllDownloads(getApplication())
            }
            libraryViewModel.refreshDownloadedTracks()
            refreshDownloadStats()
            onComplete(result)
        }
    }

    fun onSearchQueryChange(query: String) {
        _searchQuery.value = query

        searchJob?.cancel()
        if (query.isBlank()) {
            _unifiedSearchResults.value = UnifiedSearchResults()
            _searchResults.value = emptyList()
            _isSearching.value = false
            return
        }

        searchJob = viewModelScope.launch {
            _isSearching.value = true
            delay(300)

            val localQuery = async(Dispatchers.IO) {
                val (matchedPlaylists, dbTracks) = playlistRepository.searchLocal(query)
                val mediaStoreTracks = musicRepository.localTracks.value.filter {
                    it.title.contains(query, ignoreCase = true) ||
                    it.artist.contains(query, ignoreCase = true) ||
                    it.album.contains(query, ignoreCase = true)
                }
                val combinedLocal = (dbTracks + mediaStoreTracks).distinctBy { it.id }
                Pair(matchedPlaylists, combinedLocal)
            }

            val remoteQuery = async(Dispatchers.IO) {
                try {
                    youTubeRepository.searchTracks(query)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    emptyList<Track>()
                }
            }

            val (localPlaylists, localTracks) = localQuery.await()
            val globalTracks = remoteQuery.await()

            val unified = UnifiedSearchResults(
                localTracks = localTracks,
                localPlaylists = localPlaylists,
                globalTracks = globalTracks
            )
            _unifiedSearchResults.value = unified
            _searchResults.value = localTracks + globalTracks
            _isSearching.value = false
        }
    }

    fun addSearchHistory(query: String) {
        searchHistoryManager.addQuery(query)
    }

    fun removeSearchHistory(query: String) {
        searchHistoryManager.removeQuery(query)
    }

    fun clearSearchHistory() {
        searchHistoryManager.clearAll()
    }

    fun onCategorySelect(category: SearchCategory) {
        _searchQuery.value = category.title
        _currentTab.value = CypherTab.SEARCH
        addSearchHistory(category.title)
        onSearchQueryChange(category.title)
    }

    fun refreshLocalStorage() {
        viewModelScope.launch {
            musicRepository.refreshData()
            playlistRepository.loadData()
            favoritesManager.loadFavorites()
            refreshDynamicRecommendations()
        }
    }

    // YouTube Music Account & Synchronization
    fun openYouTubeLoginDialog() {
        _isYouTubeLoginOpen.value = true
    }

    fun closeYouTubeLoginDialog() {
        _isYouTubeLoginOpen.value = false
    }

    fun unlinkYouTubeAccount() {
        youtubeAccountManager.logout()
        _syncStatusMsg.value = "Cuenta de YouTube Music desvinculada."
    }

    fun clearSyncStatusMsg() {
        _syncStatusMsg.value = null
    }

    fun syncYouTubeMusic() {
        if (_isSyncingYouTube.value) return
        viewModelScope.launch(Dispatchers.IO) {
            _isSyncingYouTube.value = true
            _syncStatusMsg.value = "Conectando y sincronizando con YouTube Music..."
            var incompletePlaylists = 0
            var importedTracks = 0
            try {
                Log.d("AppleMusicPlayer", "syncYouTubeMusic: Starting sync")

                // 1. Liked Music, page by page: it can hold far more than one InnerTube page.
                val likedTracks = youTubeRepository.fetchLikedMusic(youtubeAccountManager) { processed, total ->
                    _syncStatusMsg.value = if (total != null && total > 0) {
                        "Tus Me Gusta: $processed / $total canciones..."
                    } else {
                        "Tus Me Gusta: $processed canciones..."
                    }
                }
                Log.d("AppleMusicPlayer", "syncYouTubeMusic: Liked tracks retrieved: ${likedTracks.size}")
                var favCount = 0
                for (track in likedTracks) {
                    if (!favoritesManager.isFavorite(track.id)) {
                        favoritesManager.toggleFavorite(track)
                        favCount++
                    }
                }

                // 2. Library playlists: metadata first, then every page of each playlist.
                val remotePlaylists = youTubeRepository.fetchUserPlaylists(youtubeAccountManager)
                Log.d("AppleMusicPlayer", "syncYouTubeMusic: Remote playlists retrieved: ${remotePlaylists.size}")
                for ((index, remotePlaylist) in remotePlaylists.withIndex()) {
                    _syncStatusMsg.value =
                        "Importando playlist ${index + 1} de ${remotePlaylists.size}: «${remotePlaylist.title}»..."

                    val result = youTubeRepository.fetchPlaylistTracksPaged(
                        remotePlaylist.id,
                        youtubeAccountManager
                    ) { processed, total ->
                        _syncStatusMsg.value = if (total != null && total > 0) {
                            "«${remotePlaylist.title}»: $processed / $total canciones..."
                        } else {
                            "«${remotePlaylist.title}»: $processed canciones..."
                        }
                    }

                    playlistRepository.syncPlaylist(
                        name = remotePlaylist.title,
                        description = remotePlaylist.description.ifEmpty { "Sincronizado desde YouTube Music" },
                        coverUri = remotePlaylist.coverUrl,
                        tracks = result.items,
                        sourceId = remotePlaylist.id,
                        complete = result.complete
                    )
                    importedTracks += result.items.size

                    if (result.items.isEmpty()) {
                        incompletePlaylists++
                        Log.w(
                            "AppleMusicPlayer",
                            "syncYouTubeMusic: '${remotePlaylist.title}' returned no tracks (${result.error})"
                        )
                    }

                    if (!result.complete) {
                        incompletePlaylists++
                        val expected = result.totalCount?.let { " de $it" } ?: ""
                        Log.w(
                            "AppleMusicPlayer",
                            "syncYouTubeMusic: '${remotePlaylist.title}' incomplete after ${result.pagesFetched} pages: ${result.error}"
                        )
                        _syncStatusMsg.value =
                            "«${remotePlaylist.title}»: importadas ${result.items.size}$expected canciones (interrumpido)"
                    }
                }

                youtubeAccountManager.updateSyncTimestamp()
                playlistRepository.loadData()
                favoritesManager.loadFavorites()
                refreshDynamicRecommendations()

                val outcome = if (incompletePlaylists == 0) "completada" else "incompleta"
                _syncStatusMsg.value = buildString {
                    append("Sincronización $outcome: $importedTracks canciones y ${remotePlaylists.size} playlists.")
                    if (favCount > 0) append(" $favCount favoritos nuevos.")
                    if (incompletePlaylists > 0) {
                        append(" $incompletePlaylists playlist(s) no se completaron; vuelve a sincronizar.")
                    }
                }
            } catch (e: Exception) {
                _syncStatusMsg.value = "Error al sincronizar: ${e.message}"
            } finally {
                _isSyncingYouTube.value = false
            }
        }
    }

    /**
     * Retries a single synced playlist without touching the rest of the library.
     * Manual tracks the user added to it are preserved by [PlaylistRepository.syncPlaylist].
     */
    fun retryPlaylistSync(playlistId: String) {
        if (_isSyncingYouTube.value) return
        viewModelScope.launch(Dispatchers.IO) {
            _isSyncingYouTube.value = true
            try {
                val entity = playlistRepository.roomDb.playlistDao().getPlaylistById(playlistId)
                val sourceId = entity?.sourceId
                if (entity == null || sourceId.isNullOrBlank()) {
                    _syncStatusMsg.value = "Esta playlist no está vinculada a una cuenta de música."
                    return@launch
                }
                if (sourceId.startsWith("spotify-file:")) {
                    _syncStatusMsg.value =
                        "Vuelve a importar el archivo de Spotify para actualizar «${entity.name}»."
                    return@launch
                }
                if (!youtubeAccountManager.session.value.isLoggedIn) {
                    _syncStatusMsg.value = "Vincula tu cuenta de Google para reintentar la sincronización."
                    return@launch
                }

                _syncStatusMsg.value = "Reintentando «${entity.name}»..."
                val result = youTubeRepository.fetchPlaylistTracksPaged(sourceId, youtubeAccountManager) {
                        processed, total ->
                    _syncStatusMsg.value = if (total != null && total > 0) {
                        "«${entity.name}»: $processed / $total canciones..."
                    } else {
                        "«${entity.name}»: $processed canciones..."
                    }
                }

                playlistRepository.syncPlaylist(
                    name = entity.name.orEmpty(),
                    description = entity.description.orEmpty().ifBlank { "Sincronizado desde YouTube Music" },
                    coverUri = entity.coverUri,
                    tracks = result.items,
                    sourceId = sourceId,
                    complete = result.complete
                )
                _syncStatusMsg.value = if (result.complete) {
                    "«${entity.name}» sincronizada: ${result.items.size} canciones."
                } else {
                    "«${entity.name}» sigue incompleta: ${result.items.size} canciones."
                }
            } catch (e: Exception) {
                _syncStatusMsg.value = "No se pudo reintentar la sincronización: ${e.message}"
            } finally {
                _isSyncingYouTube.value = false
            }
        }
    }

    // Spotify import: public playlists, resolved to YouTube so they are playable here.
    fun openSpotifyImport() {
        _spotifyImport.value = SpotifyImportUiState(isOpen = true)
    }

    fun closeSpotifyImport() {
        _spotifyImport.value = SpotifyImportUiState()
    }

    fun setSpotifyLink(link: String) {
        _spotifyImport.value = _spotifyImport.value.copy(link = link, error = null)
    }

    fun startSpotifyImport() {
        val state = _spotifyImport.value
        if (state.isBusy) return
        val link = state.link.trim()
        if (link.isEmpty()) {
            _spotifyImport.value = state.copy(error = "Pega el enlace de una playlist de Spotify.")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            _spotifyImport.value = _spotifyImport.value.copy(
                isBusy = true,
                error = null,
                status = "Leyendo la playlist de Spotify…",
                playlist = null,
                tracks = emptyList(),
                missed = 0
            )
            try {
                val fetched = SpotifyImportService.fetchPlaylist(link).getOrElse { failure ->
                    _spotifyImport.value = _spotifyImport.value.copy(
                        isBusy = false,
                        error = failure.message ?: "No se pudo leer la playlist."
                    )
                    return@launch
                }
                _spotifyImport.value = _spotifyImport.value.copy(
                    playlist = fetched,
                    status = "Buscando ${fetched.tracks.size} canciones en YouTube…"
                )
                val resolution = spotifyImporter.resolve(fetched) { done, total ->
                    _spotifyImport.update {
                        it.copy(status = "Buscando en YouTube: $done / $total…")
                    }
                }
                if (resolution.tracks.isEmpty()) {
                    _spotifyImport.value = _spotifyImport.value.copy(
                        isBusy = false,
                        error = if (fetched.truncated) {
                            "Spotify solo publicó ${fetched.tracks.size} canciones de esta lista y ninguna se encontró en YouTube. " +
                                "Para importar la lista completa, exporta su CSV o JSON y usa la importación por archivo."
                        } else {
                            "No se encontró ninguna canción de esta playlist en YouTube."
                        }
                    )
                } else {
                    _spotifyImport.value = _spotifyImport.value.copy(
                        isBusy = false,
                        tracks = resolution.tracks,
                        missed = resolution.missed,
                        status = buildString {
                            append("${resolution.tracks.size} de ${resolution.total} canciones encontradas")
                            if (resolution.missed > 0) {
                                append("; ${resolution.missed} no están en YouTube")
                            }
                            append(".")
                            if (fetched.truncated) {
                                append(" Spotify solo muestra las primeras ${fetched.tracks.size} canciones: ")
                                append("para la lista completa usa el archivo CSV o JSON.")
                            }
                        }
                    )
                }
            } catch (e: Exception) {
                _spotifyImport.value = _spotifyImport.value.copy(
                    isBusy = false,
                    error = "No se pudo importar: ${e.message}"
                )
            }
        }
    }

    fun confirmSpotifyImport() {
        val state = _spotifyImport.value
        val playlist = state.playlist ?: return
        if (state.tracks.isEmpty() || state.isBusy) return
        viewModelScope.launch(Dispatchers.IO) {
            _spotifyImport.value = state.copy(isBusy = true, status = "Creando la playlist…")
            try {
                val description = buildString {
                    append(SpotifyImportService.IMPORT_DESCRIPTION)
                    playlist.owner?.let { append(" · $it") }
                }
                playlistRepository.syncPlaylist(
                    name = playlist.name,
                    description = description,
                    coverUri = playlist.coverUrl,
                    tracks = state.tracks,
                    sourceId = "spotify:${playlist.id}",
                    complete = state.missed == 0
                )
                _syncStatusMsg.value =
                    "«${playlist.name}» importada desde Spotify: ${state.tracks.size} canciones."
                _spotifyImport.value = SpotifyImportUiState()
                selectTab(CypherTab.LIBRARY)
            } catch (e: Exception) {
                _spotifyImport.value = _spotifyImport.value.copy(
                    isBusy = false,
                    status = "",
                    error = "No se pudo guardar la playlist: ${e.message}"
                )
            }
        }
    }

    // Imported Spotify files (CSV/JSON/ZIP): choose playlists and transfer them.
    fun closeSpotifySync() {
        spotifyExportTracks.clear()
        _spotifyTransfer.value = SpotifyTransferUiState()
    }

    /**
     * Free path for users without a Spotify account app: import a CSV (Exportify) or the
     * JSON from "Download your data". No Client ID, Premium or Web API involved.
     */
    fun importSpotifyExport(uri: android.net.Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val resolver = getApplication<Application>().contentResolver
            val fileName = runCatching {
                resolver.query(uri, null, null, null, null)?.use { cursor ->
                    val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
                }
            }.getOrNull() ?: "Spotify"

            val stream = runCatching { resolver.openInputStream(uri) }.getOrNull()
            if (stream == null) {
                _spotifyTransfer.value = SpotifyTransferUiState(
                    isOpen = true,
                    error = "No se pudo leer el archivo. Prueba a exportarlo de nuevo."
                )
                return@launch
            }

            _spotifyTransfer.value = SpotifyTransferUiState(
                isOpen = true,
                isLoadingPlaylists = true,
                status = "Leyendo $fileName…"
            )

            stream.use { raw ->
                val buffered = java.io.BufferedInputStream(raw)
                buffered.mark(4)
                val signature = ByteArray(4)
                val signatureRead = buffered.read(signature)
                buffered.reset()
                val isZip = signatureRead == 4 &&
                    signature[0] == 'P'.code.toByte() &&
                    signature[1] == 'K'.code.toByte() &&
                    signature[2] == 3.toByte() &&
                    signature[3] == 4.toByte()

                if (isZip) {
                    val zip = com.cypher.music.network.SpotifyExportParser.parseZip(buffered, fileName)
                    if (zip.playlists.isEmpty()) {
                        _spotifyTransfer.value = SpotifyTransferUiState(
                            isOpen = true,
                            error = "El ZIP no contiene playlists de Spotify reconocibles.",
                            importIssues = zip.issues
                        )
                        return@use
                    }
                    applySpotifyExport(
                        parsed = zip.playlists,
                        issues = zip.issues,
                        duplicateCount = zip.duplicates.size,
                        isZip = true
                    )
                    return@use
                }

                val content = runCatching {
                    buffered.reader().use { it.readText() }
                }.getOrNull()

                if (content.isNullOrBlank()) {
                    _spotifyTransfer.value = SpotifyTransferUiState(
                        isOpen = true,
                        error = "No se pudo leer el archivo. Prueba a exportarlo de nuevo."
                    )
                    return@use
                }

                val fallbackName = fileName.substringBeforeLast('.').ifBlank { "Playlist de Spotify" }
                val parsed = com.cypher.music.network.SpotifyExportParser.parse(content, fallbackName)
                if (parsed.isEmpty()) {
                    _spotifyTransfer.value = SpotifyTransferUiState(
                        isOpen = true,
                        error = "El archivo no contiene canciones de Spotify reconocibles. " +
                            "Usa el CSV de Exportify, el JSON de «Descargar tus datos» o un ZIP con varios CSV."
                    )
                    return@use
                }
                applySpotifyExport(parsed, emptyList(), duplicateCount = 0, isZip = false)
            }
        }
    }

    private fun applySpotifyExport(
        parsed: List<com.cypher.music.network.SpotifyExportPlaylist>,
        issues: List<String>,
        duplicateCount: Int,
        isZip: Boolean
    ) {
        spotifyExportTracks.clear()
        val summaries = parsed.map { playlist ->
            val key = "file-" + playlist.name.trim().lowercase().hashCode().toUInt().toString(16)
            spotifyExportTracks[key] = playlist.tracks
            SpotifyPlaylistSummary(
                id = key,
                name = playlist.name,
                ownerName = "Archivo de Spotify",
                trackCount = playlist.tracks.size
            )
        }

        _spotifyTransfer.value = SpotifyTransferUiState(
            isOpen = true,
            playlists = summaries,
            selectedIds = summaries.map { it.id }.toSet(),
            status = buildString {
                append("${summaries.size} playlists y ")
                append("${summaries.sumOf { it.trackCount }} canciones leídas del ")
                append(if (isZip) "ZIP" else "archivo")
                append('.')
                if (duplicateCount > 0) append(" $duplicateCount repetidas omitidas.")
            },
            importIssues = issues
        )
    }

    fun toggleSpotifyPlaylist(id: String) {
        val state = _spotifyTransfer.value
        val selected = if (id in state.selectedIds) {
            state.selectedIds - id
        } else {
            state.selectedIds + id
        }
        _spotifyTransfer.value = state.copy(selectedIds = selected)
    }

    fun selectAllSpotifyPlaylists(selected: Boolean) {
        val state = _spotifyTransfer.value
        _spotifyTransfer.value = state.copy(
            selectedIds = if (selected) state.playlists.map { it.id }.toSet() else emptySet()
        )
    }

    fun startSpotifyTransfer() {
        val state = _spotifyTransfer.value
        if (state.isImporting) return
        val selected = state.playlists.filter { it.id in state.selectedIds }
        if (selected.isEmpty()) {
            _spotifyTransfer.value = state.copy(error = "Elige al menos una playlist para transferir.")
            return
        }

        spotifyTransferJob = viewModelScope.launch(Dispatchers.IO) {
            var imported = 0
            val failures = mutableListOf<SpotifyFailedTrack>()
            _spotifyTransfer.value = state.copy(
                isImporting = true,
                error = null,
                summary = null,
                playlistsTotal = selected.size,
                playlistsDone = 0,
                tracksDone = 0,
                tracksTotal = 0,
                status = "Preparando la transferencia…"
            )

            for ((index, playlist) in selected.withIndex()) {
                if (!isActive) return@launch
                _spotifyTransfer.value = _spotifyTransfer.value.copy(
                    currentPlaylist = playlist.name,
                    playlistsDone = index,
                    tracksDone = 0,
                    tracksTotal = 0,
                    status = "Leyendo «${playlist.name}»…"
                )

                val exported = spotifyExportTracks[playlist.id]
                if (exported.isNullOrEmpty()) {
                    failures += SpotifyFailedTrack(
                        playlist.name,
                        "(playlist completa)",
                        "vuelve a importar el archivo de Spotify"
                    )
                    _spotifyTransfer.value = _spotifyTransfer.value.copy(
                        playlistsDone = index + 1,
                        status = "«${playlist.name}» no tiene canciones cargadas."
                    )
                    continue
                }

                val tracks = exported.distinctBy {
                    it.spotifyUri ?: (it.title.lowercase() + "|" + it.artist.lowercase())
                }
                val resolution = spotifyImporter.resolve(
                    SpotifyPlaylistRef(
                        id = playlist.id,
                        name = playlist.name,
                        owner = playlist.ownerName,
                        coverUrl = playlist.coverUrl,
                        tracks = tracks
                    )
                ) { done, total ->
                    _spotifyTransfer.update {
                        it.copy(
                            tracksDone = done,
                            tracksTotal = total,
                            status = "«${playlist.name}»: buscando $done / $total en YouTube…"
                        )
                    }
                }

                val description = buildString {
                    append(SpotifyImportService.IMPORT_DESCRIPTION)
                    playlist.ownerName?.let { append(" · $it") }
                }
                val sourceId = "spotify-file:${playlist.id}"
                playlistRepository.syncPlaylist(
                    name = playlist.name,
                    description = description,
                    coverUri = playlist.coverUrl,
                    tracks = resolution.tracks,
                    sourceId = sourceId,
                    complete = resolution.failed.isEmpty(),
                    matchByName = true
                )
                imported += resolution.tracks.size
                failures += resolution.failed.map {
                    SpotifyFailedTrack(playlist.name, it.title, it.artist)
                }
                _spotifyTransfer.value = _spotifyTransfer.value.copy(playlistsDone = index + 1)
            }

            val summary = SpotifyTransferSummary(selected.size, imported, failures)
            _spotifyTransfer.value = _spotifyTransfer.value.copy(
                isImporting = false,
                currentPlaylist = null,
                summary = summary,
                status = "Transferencia completada."
            )
            _syncStatusMsg.value =
                "Spotify: $imported canciones transferidas; ${failures.size} no encontradas."
            playlistRepository.loadData()
            refreshDynamicRecommendations()
            selectTab(CypherTab.LIBRARY)
        }
    }

    fun cancelSpotifyTransfer() {
        spotifyTransferJob?.cancel()
        _spotifyTransfer.value = _spotifyTransfer.value.copy(
            isImporting = false,
            status = "Transferencia cancelada."
        )
    }

    /** Year the Settings recap entry should open when the season window is closed. */
    fun localStorageYear(): Int = WrappedAvailability.activeYear() ?: LocalDate.now().year

    // Dynamic Real Recommendation Engine with Artist Normalization & Smart YouTube Search
    fun refreshDynamicRecommendations() {
        recommendationJob?.cancel()
        recommendationJob = viewModelScope.launch(Dispatchers.IO) {
            val sections = mutableListOf<RecommendationSection>()

            // 1. Extract normalized top artists from listening analytics
            val topAnalyticsArtists = _userListeningStats.value.topArtists
                .map { ArtistNormalizer.normalize(it.artist) }
                .filter { it.isNotBlank() }

            // 2. Extract normalized artists from recently played
            val recents = playlistRepository.recentlyPlayed.value
            val recentArtists = recents
                .map { ArtistNormalizer.normalize(it.subtitle) }
                .filter { it.isNotBlank() && !it.contains("cancion", ignoreCase = true) }
                .distinct()

            // 3. Extract normalized artists from favorite tracks
            val favorites = favoritesManager.favoriteTracks.value
            val favoriteArtists = favorites
                .map { ArtistNormalizer.normalize(it.artist) }
                .filter { it.isNotBlank() }
                .distinct()

            val targetArtists = (recentArtists + topAnalyticsArtists + favoriteArtists)
                .distinct()
                .take(4)

            // Real genres come from MediaStore tags on local tracks; nothing is invented.
            val favoriteGenres = localTracks.value
                .mapNotNull { it.genre?.trim()?.takeIf { genre -> genre.isNotBlank() } }
                .groupingBy { it }
                .eachCount()
                .entries
                .sortedByDescending { it.value }
                .take(3)
                .map { it.key }

            // Avoid suggesting exactly what was just played, and never repeat a track
            // across two sections: that is what made the home feel static.
            val recentTitles = recents.map { it.title.lowercase() }.toSet()
            val usedTrackIds = HashSet<String>()

            for (artist in targetArtists) {
                val localArtistTracks = localTracks.value.filter { ArtistNormalizer.areSameArtist(it.artist, artist) }
                val onlineArtistTracks = try {
                    youTubeRepository.searchTracks(artist)
                        .filter { ArtistNormalizer.areSameArtist(it.artist, artist) || it.title.contains(artist, ignoreCase = true) }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    emptyList()
                }

                val combined = (localArtistTracks + onlineArtistTracks)
                    .filter { track ->
                        track.id !in usedTrackIds && track.title.lowercase() !in recentTitles
                    }
                    .distinctBy { it.id }
                    .take(8)
                if (combined.isNotEmpty()) {
                    usedTrackIds += combined.map { it.id }
                    sections.add(
                        RecommendationSection(
                            id = "rec_artist_$artist",
                            title = "Porque escuchaste a $artist",
                            subtitle = "Artistas que ya forman parte de tu historial",
                            tracks = combined
                        )
                    )
                }
            }

            // 4. Library picks that match the genres actually present on the device, diversified by artist.
            val rawLibraryPicks = withContext(Dispatchers.Default) {
                val filtered = localTracks.value
                    .filter { track ->
                        track.id !in usedTrackIds &&
                            track.title.lowercase() !in recentTitles &&
                            (favoriteGenres.isEmpty() || track.genre in favoriteGenres)
                    }
                    .shuffled(kotlin.random.Random(recentTitles.size))
                com.cypher.shared.recommendations.RecommendationDiversifier.diversifyRecommendations(
                    candidates = filtered,
                    idOf = { it.id },
                    artistOf = { it.artist },
                    maxPerArtist = 2,
                    limit = 10
                )
            }
            if (rawLibraryPicks.isNotEmpty()) {
                usedTrackIds += rawLibraryPicks.map { it.id }
                val genreLabel = favoriteGenres.firstOrNull()
                sections.add(
                    RecommendationSection(
                        id = "rec_genre",
                        title = if (genreLabel != null) "Más de $genreLabel" else "De tu biblioteca",
                        subtitle = "Canciones que ya tienes y encajan con lo que escuchas",
                        tracks = rawLibraryPicks
                    )
                )
            }

            // 5. Favorites, without repeating anything already suggested.
            if (favorites.isNotEmpty()) {
                val favoritePicks = favorites.filter { it.id !in usedTrackIds }.take(10)
                if (favoritePicks.isNotEmpty()) {
                    usedTrackIds += favoritePicks.map { it.id }
                    sections.add(
                        RecommendationSection(
                            id = "rec_favorites",
                            title = "Tus canciones favoritas",
                            subtitle = "Música destacada de tu colección",
                            tracks = favoritePicks
                        )
                    )
                }
            }

            // 6. Smart Recommendations based on the user's real artists, related artists, and genres.
            if (targetArtists.isNotEmpty() || favoriteGenres.isNotEmpty()) {
                val smartTracks = try {
                    youTubeRepository.getSmartRecommendations(targetArtists, favoriteGenres)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    emptyList()
                }
                val smartPicks = smartTracks.filter { it.id !in usedTrackIds }.take(14)
                if (smartPicks.isNotEmpty()) {
                    sections.add(
                        0,
                        RecommendationSection(
                            id = "rec_smart_mix",
                            title = "Mix personalizado para ti",
                            subtitle = "Artistas afines, similares y géneros variados",
                            tracks = smartPicks
                        )
                    )
                }
            }

            // 6. Fallback for brand new accounts
            if (sections.isEmpty()) {
                val locals = localTracks.value
                if (locals.isNotEmpty()) {
                    sections.add(
                        RecommendationSection(
                            id = "rec_library",
                            title = "De tu biblioteca",
                            subtitle = "Tus archivos locales",
                            tracks = locals.take(10)
                        )
                    )
                } else {
                    val trending = try {
                        youTubeRepository.searchTracks("éxitos de hoy")
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        emptyList()
                    }
                    if (trending.isNotEmpty()) {
                        sections.add(
                            RecommendationSection(
                                id = "rec_trending",
                                title = "Tendencias recomendadas",
                                subtitle = "Lo más escuchado ahora",
                                tracks = trending.take(10)
                            )
                        )
                    }
                }
            }

            _dynamicRecommendations.value = sections
        }
    }

    // Equalizer & AudioFX
    val equalizerState: StateFlow<EqualizerState> = playerManager.equalizerManager.state

    private val _isEqualizerSheetOpen = MutableStateFlow(false)
    val isEqualizerSheetOpen: StateFlow<Boolean> = _isEqualizerSheetOpen.asStateFlow()

    fun setEqualizerSheetOpen(open: Boolean) {
        _isEqualizerSheetOpen.value = open
    }

    fun setEqualizerEnabled(enabled: Boolean) {
        playerManager.equalizerManager.setEnabled(enabled)
    }

    fun applyEqualizerPreset(presetIndex: Short) {
        playerManager.equalizerManager.applyPreset(presetIndex)
    }

    fun setEqualizerBandLevel(bandIndex: Short, levelMb: Short) {
        playerManager.equalizerManager.setBandLevel(bandIndex, levelMb)
    }

    fun setBassBoostEnabled(enabled: Boolean) {
        playerManager.equalizerManager.setBassBoostEnabled(enabled)
    }

    fun setBassBoostStrength(strength: Short) {
        playerManager.equalizerManager.setBassBoostStrength(strength)
    }

    // Loudness Normalization (-14 LUFS / ReplayGain)
    val isLoudnessNormalizationEnabled: StateFlow<Boolean> = playerManager.isLoudnessNormalizationEnabled

    fun setLoudnessNormalizationEnabled(enabled: Boolean) {
        playerManager.setLoudnessEnhancerEnabled(enabled)
    }

    // Sleep Timer
    val sleepTimerMode: StateFlow<SleepTimerMode> = playerManager.sleepTimerMode
    val sleepTimerRemainingSeconds: StateFlow<Long?> = playerManager.sleepTimerRemainingSeconds

    private val _isSleepTimerSheetOpen = MutableStateFlow(false)
    val isSleepTimerSheetOpen: StateFlow<Boolean> = _isSleepTimerSheetOpen.asStateFlow()

    fun setSleepTimerSheetOpen(open: Boolean) {
        _isSleepTimerSheetOpen.value = open
    }

    fun setSleepTimer(mode: SleepTimerMode) {
        playerManager.setSleepTimer(mode)
    }

    // Backup & Restore Database
    // Room forbids queries on the main thread, so the whole snapshot (database +
    // settings) is built on IO and returned to the caller that writes the file.
    suspend fun exportDatabaseBackup(): String = withContext(Dispatchers.IO) {
        try {
            val playlistDao = playlistRepository.roomDb.playlistDao()
            val playlists = playlistDao.getAllPlaylists().map { entity ->
                val tracks = playlistDao.getOrderedTracks(entity.id)
                com.cypher.music.data.room.PlaylistWithTracks().apply {
                    this.playlist = entity
                    this.tracks = tracks
                }
            }
            val favs = playlistRepository.roomDb.trackDao().getFavoriteTracks()

            val root = org.json.JSONObject()
            root.put("version", 4)
            root.put("appName", "Cypher")
            root.put("timestamp", System.currentTimeMillis())

            val plArray = org.json.JSONArray()
            for (p in playlists) {
                val pObj = org.json.JSONObject()
                pObj.put("id", p.playlist.id)
                pObj.put("name", p.playlist.name)
                pObj.put("description", p.playlist.description)
                pObj.put("coverUri", p.playlist.coverUri ?: "")
                pObj.put("createdAt", p.playlist.createdAt)
                pObj.put("updatedAt", p.playlist.updatedAt)
                pObj.put("isPrivate", p.playlist.isPrivate)
                val tArray = org.json.JSONArray()
                // Las referencias en el mismo orden que las canciones: el PC las usa para
                // reconstruir la lista aunque no lea los objetos completos.
                val idArray = org.json.JSONArray()
                for (t in p.tracks) {
                    val tObj = org.json.JSONObject()
                    tObj.put("id", t.id)
                    tObj.put("title", t.title)
                    tObj.put("artist", t.artist)
                    tObj.put("album", t.album)
                    tObj.put("durationMs", t.durationMs)
                    tObj.put("artworkUrl", t.artworkUrl ?: "")
                    tObj.put("streamUrl", t.streamUrl)
                    tObj.put("sourceType", t.sourceType)
                    tArray.put(tObj)
                    idArray.put(t.id)
                }
                pObj.put("tracks", tArray)
                pObj.put("trackIds", idArray)
                plArray.put(pObj)
            }
            root.put("playlists", plArray)

            val favArray = org.json.JSONArray()
            for (f in favs) {
                val fObj = org.json.JSONObject()
                fObj.put("id", f.id)
                fObj.put("title", f.title)
                fObj.put("artist", f.artist)
                fObj.put("album", f.album)
                fObj.put("durationMs", f.durationMs)
                fObj.put("artworkUrl", f.artworkUrl ?: "")
                fObj.put("streamUrl", f.streamUrl)
                fObj.put("sourceType", f.sourceType)
                favArray.put(fObj)
            }
            root.put("favorites", favArray)

            // Settings only: audio files, covers and downloads are never part of the file.
            root.put("settings", org.json.JSONObject().apply {
                put("theme", themePreferencesManager.exportJson())
                put("lyrics", lyricsSettingsManager.exportJson())
                put("home", viewPreferences.exportJson())
                put("motion", motionPreferences.exportJson())
                put("streaming", streamingPreferences.exportJson())
            })

            root.toString(2)
        } catch (e: Exception) {
            Log.e("MainViewModel", "No se pudo generar la copia de seguridad", e)
            com.cypher.music.utils.DiagnosticsLog.error("Copia de seguridad", "Falló la exportación", e)
            ""
        }
    }

    // CypherPack backup: universal manifest + library + lyrics interoperable with PC.
    // It lands in Descargas/Cypher so it can be pulled to a PC without a share sheet.
    suspend fun exportBackupZip(): String? = withContext(Dispatchers.IO) {
        try {
            val library = exportDatabaseBackup()
            if (library.isBlank()) return@withContext null
            val lyrics = com.cypher.music.data.LyricsStore.exportJson(getApplication())

            val manifest = """
                {
                    "format": "cypherpack",
                    "version": 1,
                    "app": "Cypher",
                    "appVersion": "${com.cypher.music.BuildConfig.VERSION_NAME}",
                    "createdAt": ${System.currentTimeMillis()},
                    "device": "Android",
                    "description": "Copia de seguridad y sincronización de Cypher"
                }
            """.trimIndent()

            val buffer = java.io.ByteArrayOutputStream()
            java.util.zip.ZipOutputStream(buffer).use { zip ->
                zip.putNextEntry(java.util.zip.ZipEntry("manifest.json"))
                zip.write(manifest.toByteArray(Charsets.UTF_8))
                zip.closeEntry()

                zip.putNextEntry(java.util.zip.ZipEntry("library.json"))
                zip.write(library.toByteArray(Charsets.UTF_8))
                zip.closeEntry()

                zip.putNextEntry(java.util.zip.ZipEntry("cypher-library.json"))
                zip.write(library.toByteArray(Charsets.UTF_8))
                zip.closeEntry()

                zip.putNextEntry(java.util.zip.ZipEntry("cypher-lyrics.json"))
                zip.write(lyrics.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }

            val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.US)
                .format(java.util.Date())
            val name = "cypher-backup-$stamp.cypherpack"
            val resolver = getApplication<Application>().contentResolver
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.Downloads.DISPLAY_NAME, name)
                put(android.provider.MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
                put(
                    android.provider.MediaStore.Downloads.RELATIVE_PATH,
                    android.os.Environment.DIRECTORY_DOWNLOADS + "/Cypher"
                )
                put(android.provider.MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return@withContext null
            resolver.openOutputStream(uri)?.use { it.write(buffer.toByteArray()) }
            values.clear()
            values.put(android.provider.MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            com.cypher.music.utils.DiagnosticsLog.info("Copia de seguridad", "Paquete .cypherpack exportado: $name")
            "Descargas/Cypher/$name"
        } catch (e: Exception) {
            Log.e("MainViewModel", "No se pudo exportar el paquete .cypherpack", e)
            com.cypher.music.utils.DiagnosticsLog.error("Copia de seguridad", "Falló el paquete .cypherpack", e)
            null
        }
    }

    fun importCypherPackUri(uri: android.net.Uri, onDone: (BackupImportSummary) -> Unit = {}) {
        viewModelScope.launch(Dispatchers.IO) {
            val summary = try {
                val app = getApplication<Application>()
                val bytes = app.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: return@launch kotlinx.coroutines.withContext(Dispatchers.Main) {
                        onDone(BackupImportSummary(success = false, errorMessage = "No se pudo leer el archivo"))
                    }
                importBackupBytes(bytes)
            } catch (e: Exception) {
                BackupImportSummary(success = false, errorMessage = e.message)
            }
            kotlinx.coroutines.withContext(Dispatchers.Main) {
                onDone(summary)
            }
        }
    }

    private fun readZipEntryBounded(zis: java.util.zip.ZipInputStream, maxBytes: Int = 16 * 1024 * 1024): String {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val read = zis.read(buf)
            if (read <= 0) break
            total += read
            if (total > maxBytes) {
                throw IllegalArgumentException("El archivo de respaldo supera el límite permitido (${maxBytes / (1024 * 1024)} MB)")
            }
            out.write(buf, 0, read)
        }
        return out.toString(Charsets.UTF_8.name())
    }

    fun importBackupBytes(bytes: ByteArray): BackupImportSummary {
        return try {
            val app = getApplication<Application>()
            if (bytes.size > 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()) {
                var libraryJson = ""
                var lyricsJson = ""
                java.util.zip.ZipInputStream(java.io.ByteArrayInputStream(bytes)).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        when (entry.name) {
                            "library.json", "cypher-library.json" -> {
                                if (libraryJson.isBlank()) {
                                    libraryJson = readZipEntryBounded(zis)
                                }
                            }
                            "cypher-lyrics.json" -> {
                                lyricsJson = readZipEntryBounded(zis)
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
                if (lyricsJson.isNotBlank()) {
                    com.cypher.music.data.LyricsStore.importJson(app, lyricsJson)
                }
                if (libraryJson.isBlank()) {
                    BackupImportSummary(success = false, errorMessage = "El paquete no contiene library.json")
                } else {
                    importDatabaseBackup(libraryJson)
                }
            } else {
                importDatabaseBackup(String(bytes, Charsets.UTF_8))
            }
        } catch (e: Exception) {
            BackupImportSummary(success = false, errorMessage = e.message)
        }
    }

    private fun parseCrossPlatformTrack(tObj: org.json.JSONObject): Track {
        val rawId = tObj.optString("id", java.util.UUID.randomUUID().toString())
        val isDesktopYt = rawId.startsWith("yt:") || tObj.has("videoId")
        val videoId = when {
            tObj.optString("videoId").isNotBlank() -> tObj.optString("videoId").trim()
            rawId.startsWith("yt:") -> rawId.removePrefix("yt:").trim()
            rawId.startsWith("yt_") -> rawId.removePrefix("yt_").trim()
            else -> ""
        }
        val normalizedId = if (videoId.isNotBlank()) "yt_$videoId" else rawId
        val art = tObj.optString("artworkUrl").ifBlank { tObj.optString("artwork") }.takeIf { it.isNotBlank() }
        val stream = when {
            tObj.optString("streamUrl").isNotBlank() -> tObj.optString("streamUrl")
            videoId.isNotBlank() -> videoId
            else -> tObj.optString("path", "")
        }
        val source = when {
            isDesktopYt || normalizedId.startsWith("yt_") -> com.cypher.music.model.AudioSourceType.YOUTUBE
            else -> runCatching {
                com.cypher.music.model.AudioSourceType.valueOf(tObj.optString("sourceType", "LOCAL"))
            }.getOrDefault(com.cypher.music.model.AudioSourceType.LOCAL)
        }
        return Track(
            id = normalizedId,
            title = tObj.optString("title", "Pista"),
            artist = tObj.optString("artist", "Artista"),
            album = tObj.optString("album", "Álbum"),
            durationMs = tObj.optLong("durationMs", 0L),
            artworkUrl = art,
            streamUrl = stream,
            sourceType = source
        )
    }

    fun importDatabaseBackup(jsonStr: String): BackupImportSummary =
        kotlinx.coroutines.runBlocking(Dispatchers.IO) {
            importDatabaseBackupSuspend(jsonStr)
        }

    private suspend fun importDatabaseBackupSuspend(jsonStr: String): BackupImportSummary =
        withContext(Dispatchers.IO) {
        try {
            val root = org.json.JSONObject(jsonStr)
            val plArray = root.optJSONArray("playlists") ?: org.json.JSONArray()
            val favArray = root.optJSONArray("favorites") ?: org.json.JSONArray()

            // Build lookup catalog for Desktop .cypherpack archives (`tracks` + `remoteTracks`)
            val catalogById = LinkedHashMap<String, Track>()
            root.optJSONArray("tracks")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val rawKey = obj.optString("id")
                    val parsed = parseCrossPlatformTrack(obj)
                    catalogById[parsed.id] = parsed
                    if (rawKey.isNotBlank()) catalogById[rawKey] = parsed
                }
            }
            root.optJSONArray("remoteTracks")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val rawKey = obj.optString("id")
                    val parsed = parseCrossPlatformTrack(obj)
                    catalogById[parsed.id] = parsed
                    if (rawKey.isNotBlank()) catalogById[rawKey] = parsed
                }
            }
            root.optJSONArray("lyrics")?.let { lyrArr ->
                com.cypher.music.data.LyricsStore.importJson(getApplication(), lyrArr.toString())
            }

            val existingNames = playlistRepository.roomDb.playlistDao().getAllPlaylists()
                .mapNotNull { it.name?.trim()?.lowercase() }
                .toMutableSet()
            val pendingPlaylists = mutableListOf<Triple<String, String, Pair<String?, List<Track>>>>()
            var totalTracksImported = 0
            for (i in 0 until plArray.length()) {
                val pObj = plArray.optJSONObject(i) ?: continue
                val name = pObj.optString("name", "Playlist Importada")
                val desc = pObj.optString("description", "")
                val cover = pObj.optString("coverUri").ifBlank { pObj.optString("artwork") }.takeIf { it.isNotBlank() }
                val tracks = mutableListOf<Track>()

                val tArray = pObj.optJSONArray("tracks")
                val idArray = pObj.optJSONArray("trackIds")
                if (tArray != null) {
                    for (j in 0 until tArray.length()) {
                        val tObj = tArray.optJSONObject(j) ?: continue
                        tracks.add(parseCrossPlatformTrack(tObj))
                    }
                } else if (idArray != null) {
                    for (j in 0 until idArray.length()) {
                        val refId = idArray.optString(j)
                        val normalizedRef = if (refId.startsWith("yt:")) "yt_${refId.removePrefix("yt:")}" else refId
                        val resolved = catalogById[refId] ?: catalogById[normalizedRef]
                        if (resolved != null) tracks.add(resolved)
                    }
                }
                val key = name.trim().lowercase()
                if (key !in existingNames) {
                    existingNames.add(key)
                    totalTracksImported += tracks.size
                    pendingPlaylists.add(Triple(name, desc, cover to tracks))
                }
            }

            var importedFavs = 0
            for (i in 0 until favArray.length()) {
                val item = favArray.opt(i)
                val track = when (item) {
                    is org.json.JSONObject -> parseCrossPlatformTrack(item)
                    is String -> {
                        val normalizedRef = if (item.startsWith("yt:")) "yt_${item.removePrefix("yt:")}" else item
                        catalogById[item] ?: catalogById[normalizedRef]
                    }
                    else -> null
                } ?: continue

                if (!favoritesManager.isFavorite(track.id)) {
                    favoritesManager.toggleFavorite(track)
                }
                importedFavs++
            }

            val settingsRestored = applyBackupSettings(root.optJSONObject("settings"))

            var createdCount = 0
            var createdTracks = 0
            for ((plName, plDesc, plMeta) in pendingPlaylists) {
                val created = playlistRepository.createPlaylist(plName, plDesc, plMeta.first, plMeta.second)
                if (created != null) {
                    createdCount++
                    createdTracks += created.tracks.size
                }
            }
            refreshListeningStats()
            refreshDynamicRecommendations()

            BackupImportSummary(
                playlistsCount = createdCount,
                tracksCount = createdTracks,
                favoritesCount = importedFavs,
                analyticsCount = 0,
                success = true,
                settingsRestored = settingsRestored
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            BackupImportSummary(success = false, errorMessage = e.message)
        }
    }

    /** Restores the optional "settings" block; older backups simply do not have it. */
    private fun applyBackupSettings(settings: org.json.JSONObject?): Boolean {
        if (settings == null) return false
        var restored = false
        settings.optString("theme", "").takeIf { it.isNotBlank() }
            ?.let { restored = themePreferencesManager.importJson(it) || restored }
        settings.optString("lyrics", "").takeIf { it.isNotBlank() }
            ?.let { restored = lyricsSettingsManager.importJson(it) || restored }
        settings.optString("home", "").takeIf { it.isNotBlank() }
            ?.let { restored = viewPreferences.importJson(it) || restored }
        settings.optString("motion", "").takeIf { it.isNotBlank() }
            ?.let { motionPreferences.importJson(it); restored = true }
        settings.optString("streaming", "").takeIf { it.isNotBlank() }
            ?.let { streamingPreferences.importJson(it); restored = true }
        return restored
    }

    fun setReducedMotion(enabled: Boolean) {
        motionPreferences.setReducedMotion(enabled)
    }

    // QR Code and Short Code Sharing & Import
    fun openSharePlaylist(playlist: Playlist) {
        _playlistToShare.value = playlist
    }

    fun closeSharePlaylist() {
        _playlistToShare.value = null
    }

    fun openScanner() {
        _isScannerOpen.value = true
    }

    fun closeScanner() {
        _isScannerOpen.value = false
    }

    fun setPendingImportPayload(payload: SharedPlaylistPayload?) {
        _pendingImportPayload.value = payload
    }

    fun importSharedPlaylist(playlist: Playlist) {
        viewModelScope.launch {
            val created = playlistRepository.createPlaylist(
                name = playlist.name,
                description = playlist.description,
                coverUri = playlist.coverUri,
                initialTracks = playlist.tracks
            )
            if (created != null) {
                _selectedPlaylist.value = created
                selectTab(CypherTab.LIBRARY)
            }
            _pendingImportPayload.value = null
        }
    }

    override fun onCleared() {
        super.onCleared()
        networkMonitor.stop()
        playerManager.onListeningTimeAccumulated = null
        volumeManager.release()
        // Do not release singleton playerManager here to preserve background and Android Auto playback
    }
}
