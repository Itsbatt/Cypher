package com.cypher.music.ui.main

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp

import android.util.Log
import android.widget.Toast
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cypher.music.R
import com.cypher.music.network.YouTubeDns
import com.cypher.music.ui.components.AddToPlaylistSheet
import com.cypher.music.ui.components.BackdropBlurController
import com.cypher.music.ui.components.LocalBackdropBlurController
import com.cypher.music.ui.components.LiquidGlassSettingsSheet
import com.cypher.music.ui.components.CypherEqualizerSheet
import com.cypher.music.ui.components.CypherSleepTimerSheet
import com.cypher.music.ui.components.SharePlaylistDialog
import com.cypher.music.ui.components.QrScannerSheet
import com.cypher.music.ui.components.PlaylistImportPreviewDialog
import com.cypher.music.ui.components.SpotifyImportSheet
import com.cypher.music.ui.components.SpotifySyncSheet
import com.cypher.music.ui.components.UpdateBanner
import com.cypher.music.ui.components.CypherDeviceSheet
import com.cypher.music.ui.components.CypherMiniPlayer
import com.cypher.music.ui.components.CypherNavBar
import com.cypher.music.ui.components.CypherNowPlayingModal
import com.cypher.music.ui.components.CypherTvNavRail
import com.cypher.music.data.LocalThemePreferences
import com.cypher.music.data.Playlist
import com.cypher.music.ui.components.CypherTab
import com.cypher.music.ui.components.CreatePlaylistDialog
import com.cypher.music.ui.components.YouTubeLoginDialog
import com.cypher.music.ui.components.UsernameDialog
import com.cypher.music.ui.screens.DownloadsSectionView
import com.cypher.music.ui.screens.LibraryScreen
import com.cypher.music.ui.screens.ListenNowScreen
import com.cypher.music.ui.screens.PlaylistDetailScreen
import com.cypher.music.ui.screens.SearchScreen
import com.cypher.music.ui.screens.SettingsScreen
import com.cypher.music.ui.theme.AmbientArtworkColors
import com.cypher.music.ui.theme.CypherDeepPlum
import com.cypher.music.ui.theme.CypherLavender
import com.cypher.music.ui.theme.CypherLavenderDark
import com.cypher.music.ui.theme.PaletteExtractor
import com.cypher.music.ui.theme.ThemeResolver
import com.cypher.music.ui.utils.AppHaptics
import com.cypher.music.ui.utils.LocalIsTv
import com.cypher.music.ui.utils.TvFocusIndication
import com.cypher.music.ui.utils.cypherContentMaxWidth
import com.cypher.music.update.UpdateViewModel
import com.cypher.music.ui.wrapped.WrappedScreen
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.PlayerConstants
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.YouTubePlayer
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.listeners.AbstractYouTubePlayerListener
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.options.IFramePlayerOptions
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.views.YouTubePlayerView
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.util.concurrent.TimeUnit

private const val TV_DISABLE_AV1_JS = """
(function() {
  function patchWindow(w) {
    try {
      if (!w || w.__cypherAv1Patched) return;
      w.__cypherAv1Patched = true;
      if (w.MediaSource && w.MediaSource.isTypeSupported) {
        var orig = w.MediaSource.isTypeSupported.bind(w.MediaSource);
        w.MediaSource.isTypeSupported = function(mime) {
          if (mime && /av01|av1/i.test(mime)) return false;
          return orig(mime);
        };
      }
      if (w.HTMLMediaElement && w.HTMLMediaElement.prototype && w.HTMLMediaElement.prototype.canPlayType) {
        var origCan = w.HTMLMediaElement.prototype.canPlayType;
        w.HTMLMediaElement.prototype.canPlayType = function(mime) {
          if (mime && /av01|av1/i.test(mime)) return '';
          return origCan.call(this, mime);
        };
      }
    } catch (e) {}
  }
  patchWindow(window);
  var frames = document.querySelectorAll('iframe');
  for (var i = 0; i < frames.length; i++) {
    try { patchWindow(frames[i].contentWindow); } catch (e) {}
  }
})();
"""

private fun findInternalWebView(view: View): WebView? {
    if (view is WebView) return view
    if (view is ViewGroup) {
        for (i in 0 until view.childCount) {
            val child = findInternalWebView(view.getChildAt(i))
            if (child != null) return child
        }
    }
    return null
}

@Composable
fun MainScreen(
    viewModel: MainViewModel = viewModel(),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    val currentUser by viewModel.currentUser.collectAsStateWithLifecycle()
    val allUsers by viewModel.allUsers.collectAsStateWithLifecycle()

    val currentTab by viewModel.currentTab.collectAsStateWithLifecycle()
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val isRemoteActive by viewModel.isRemoteActive.collectAsStateWithLifecycle()
    var showDeviceSheet by remember { mutableStateOf(false) }
    var showRemoteSheet by remember { mutableStateOf(false) }
    val isNowPlayingExpanded by viewModel.isNowPlayingExpanded.collectAsStateWithLifecycle()
    val isSettingsOpen by viewModel.isSettingsOpen.collectAsStateWithLifecycle()
    val isOffline by viewModel.isOffline.collectAsStateWithLifecycle()
    var selectedOfflinePlaylist by remember { mutableStateOf<Playlist?>(null) }
    val reducedMotion by viewModel.reducedMotion.collectAsStateWithLifecycle()
    val themePrefs by viewModel.themePreferences.collectAsStateWithLifecycle()

    val localTracks by viewModel.localTracks.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val unifiedResults by viewModel.unifiedSearchResults.collectAsStateWithLifecycle()
    val searchResults by viewModel.searchResults.collectAsStateWithLifecycle()
    val isSearching by viewModel.isSearching.collectAsStateWithLifecycle()
    val recentSearches by viewModel.recentSearches.collectAsStateWithLifecycle()

    val favoriteTracks by viewModel.favoriteTracks.collectAsStateWithLifecycle()
    val favoriteTrackIds by viewModel.favoriteTrackIds.collectAsStateWithLifecycle()
    val downloadedTracks by viewModel.downloadedTracks.collectAsStateWithLifecycle()
    val volumeFraction by viewModel.volumeFraction.collectAsStateWithLifecycle()
    val librarySection by viewModel.librarySection.collectAsStateWithLifecycle()
    val selectedArtist by viewModel.selectedArtist.collectAsStateWithLifecycle()
    val selectedAlbum by viewModel.selectedAlbum.collectAsStateWithLifecycle()

    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val recentlyPlayed by viewModel.recentlyPlayed.collectAsStateWithLifecycle()
    val dynamicRecommendations by viewModel.dynamicRecommendations.collectAsStateWithLifecycle()
    val selectedPlaylist by viewModel.selectedPlaylist.collectAsStateWithLifecycle()
    val isCreatePlaylistOpen by viewModel.isCreatePlaylistOpen.collectAsStateWithLifecycle()
    val pendingPlaylistTrack by viewModel.pendingPlaylistTrack.collectAsStateWithLifecycle()
    val trackForPlaylistSheet by viewModel.trackForPlaylistSheet.collectAsStateWithLifecycle()

    val userListeningStats by viewModel.userListeningStats.collectAsStateWithLifecycle()
    val isWrappedOpen by viewModel.isWrappedOpen.collectAsStateWithLifecycle()
    val wrappedStats by viewModel.wrappedStats.collectAsStateWithLifecycle()
    val ytSession by viewModel.youtubeAccountSession.collectAsStateWithLifecycle()
    val isYouTubeLoginOpen by viewModel.isYouTubeLoginOpen.collectAsStateWithLifecycle()
    val isSyncingYouTube by viewModel.isSyncingYouTube.collectAsStateWithLifecycle()
    val syncStatusMsg by viewModel.syncStatusMsg.collectAsStateWithLifecycle()
    val equalizerState by viewModel.equalizerState.collectAsStateWithLifecycle()
    val isEqualizerSheetOpen by viewModel.isEqualizerSheetOpen.collectAsStateWithLifecycle()
    val isLoudnessNormalizationEnabled by viewModel.isLoudnessNormalizationEnabled.collectAsStateWithLifecycle()
    val sleepTimerMode by viewModel.sleepTimerMode.collectAsStateWithLifecycle()
    val sleepTimerRemainingSeconds by viewModel.sleepTimerRemainingSeconds.collectAsStateWithLifecycle()
    val isSleepTimerSheetOpen by viewModel.isSleepTimerSheetOpen.collectAsStateWithLifecycle()
    val playlistToShare by viewModel.playlistToShare.collectAsStateWithLifecycle()
    val isScannerOpen by viewModel.isScannerOpen.collectAsStateWithLifecycle()
    val isLiquidGlassSettingsOpen by viewModel.isLiquidGlassSettingsOpen.collectAsStateWithLifecycle()
    val pendingImportPayload by viewModel.pendingImportPayload.collectAsStateWithLifecycle()
    val spotifyImport by viewModel.spotifyImport.collectAsStateWithLifecycle()
    val spotifyTransfer by viewModel.spotifyTransfer.collectAsStateWithLifecycle()

    val spotifyFilePicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { viewModel.importSpotifyExport(it) }
    }
    val updateViewModel: UpdateViewModel = viewModel()
    val updateState by updateViewModel.state.collectAsStateWithLifecycle()
    val playbackNotice by viewModel.playbackNotice.collectAsStateWithLifecycle()
    val downloadStats by viewModel.downloadStats.collectAsStateWithLifecycle()
    val proxyStreamingEnabled by viewModel.proxyStreamingEnabled.collectAsStateWithLifecycle()
    val proxyInstanceUrl by viewModel.proxyInstanceUrl.collectAsStateWithLifecycle()

    // A track that cannot start is reported once instead of being skipped in silence.
    LaunchedEffect(playbackNotice) {
        playbackNotice?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            viewModel.clearPlaybackNotice()
        }
    }

    // A launcher shortcut with nothing to play opens the app and says why.
    val shortcutNotice by viewModel.shortcutNotice.collectAsStateWithLifecycle()
    LaunchedEffect(shortcutNotice) {
        shortcutNotice?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            viewModel.clearShortcutNotice()
        }
    }

    // Initialize Haptic Engine for micro-ticks & controls
    LaunchedEffect(Unit) {
        AppHaptics.init(context)
    }

    // Dynamic Artwork Palette extraction for ThemeResolver
    var artworkPalette by remember { mutableStateOf<AmbientArtworkColors?>(null) }
    val currentArtworkUrl = playerState.currentTrack?.artworkUrl

    LaunchedEffect(currentArtworkUrl) {
        if (!currentArtworkUrl.isNullOrBlank()) {
            artworkPalette = PaletteExtractor.extractColors(context, currentArtworkUrl)
        } else {
            artworkPalette = null
        }
    }

    // Resolve unified theme colors based on user preferences and current artwork
    val themeColors = remember(themePrefs, artworkPalette) {
        ThemeResolver.resolve(themePrefs, artworkPalette)
    }

    // Reset offline drill-down whenever connectivity changes.
    LaunchedEffect(isOffline) {
        selectedOfflinePlaylist = null
    }

    // Dynamic reactive bottom padding: adapts to navigation bar, dock, and miniplayer
    val isTv = LocalIsTv.current
    val navBarBottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val dockHeight = if (isOffline || isTv) 0.dp else 64.dp
    val miniPlayerHeight = 62.dp
    val isPlayerActive = playerState.currentTrack != null
    val bottomContentPadding = navBarBottomInset + dockHeight + (if (isPlayerActive) miniPlayerHeight + 10.dp else 0.dp) + 24.dp

    // Navigation drill-down helpers
    var returnTabAfterArtist by remember { mutableStateOf<CypherTab?>(null) }

    fun navigateToArtist(artist: String) {
        if (selectedArtist == null) {
            returnTabAfterArtist = currentTab
        }
        viewModel.selectTab(CypherTab.LIBRARY)
        viewModel.selectArtist(artist)
    }

    fun dismissArtist() {
        viewModel.selectArtist(null)
        returnTabAfterArtist?.let { prev ->
            if (prev != CypherTab.LIBRARY) {
                viewModel.selectTab(prev)
            }
            returnTabAfterArtist = null
        }
    }

    fun navigateToAlbum(album: String) {
        viewModel.selectTab(CypherTab.LIBRARY)
        viewModel.setLibrarySection("albumes")
        viewModel.selectAlbum(album)
    }

    // System Back Gesture handling with nested levels
    BackHandler(
        enabled = if (isOffline) {
            isNowPlayingExpanded || selectedOfflinePlaylist != null
        } else {
            isSettingsOpen || isNowPlayingExpanded || selectedPlaylist != null || librarySection != null || selectedArtist != null || selectedAlbum != null
        }
    ) {
        if (isOffline) {
            when {
                isNowPlayingExpanded -> viewModel.setNowPlayingExpanded(false)
                selectedOfflinePlaylist != null -> selectedOfflinePlaylist = null
            }
        } else {
            when {
                isSettingsOpen -> viewModel.setSettingsOpen(false)
                isNowPlayingExpanded -> viewModel.setNowPlayingExpanded(false)
                selectedArtist != null -> dismissArtist()
                selectedPlaylist != null -> viewModel.selectPlaylist(null)
                selectedAlbum != null -> viewModel.selectAlbum(null)
                librarySection != null -> viewModel.setLibrarySection(null)
            }
        }
    }

    val backdropBlurController = remember { BackdropBlurController() }
    val targetBackdropBlur = if (backdropBlurController.activeCount > 0 && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
        backdropBlurController.blurRadiusDp
    } else {
        0.dp
    }
    val animatedBackdropBlur by androidx.compose.animation.core.animateDpAsState(
        targetValue = targetBackdropBlur,
        animationSpec = tween(durationMillis = 220),
        label = "MainBackdropBlur"
    )

    val defaultIndication = LocalIndication.current
    val effectiveIndication = remember(isTv, themeColors.accent, defaultIndication) {
        if (isTv) TvFocusIndication(accentColor = themeColors.accent) else defaultIndication
    }

    CompositionLocalProvider(
        LocalThemePreferences provides themePrefs,
        LocalBackdropBlurController provides backdropBlurController,
        LocalIndication provides effectiveIndication
    ) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(themeColors.background)
            .let { base ->
                if (animatedBackdropBlur > 0.5.dp) {
                    base.blur(
                        radius = animatedBackdropBlur,
                        edgeTreatment = BlurredEdgeTreatment.Rectangle
                    )
                } else {
                    base
                }
            }
    ) {
        // YouTube Audio Engine: Positioned within screen coordinates with minimal alpha.
        // On Android TV, defer WebView inflation briefly so the first UI frames render at 60fps
        // without Chromium competing for main-thread CPU on cold launch.
        var mountYouTubeWebView by remember(isTv) { mutableStateOf(!isTv) }
        LaunchedEffect(isTv) {
            if (isTv && !mountYouTubeWebView) {
                kotlinx.coroutines.delay(1400L)
                mountYouTubeWebView = true
            }
        }
        if (mountYouTubeWebView) {
        AndroidView(
            factory = { ctx ->
                Log.d("AppleMusicPlayer", "AndroidView factory creating YouTubePlayerView from XML...")
                val view = LayoutInflater.from(ctx).inflate(R.layout.youtube_player_layout, null, false) as YouTubePlayerView
                view.apply {
                    enableBackgroundPlayback(true)
                    isClickable = false
                    isFocusable = false
                    isFocusableInTouchMode = false
                    descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS

                    val internalWebView = findInternalWebView(this)
                    internalWebView?.apply {
                        isFocusable = false
                        isFocusableInTouchMode = false
                        isClickable = false
                    }
                    internalWebView?.settings?.let { s ->
                        s.mediaPlaybackRequiresUserGesture = false
                        s.javaScriptEnabled = true
                        s.domStorageEnabled = true
                    }

                    internalWebView?.webChromeClient = object : WebChromeClient() {
                        override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                            Log.d("AppleMusicPlayer_JS", "${consoleMessage?.message()} (${consoleMessage?.sourceId()}:${consoleMessage?.lineNumber()})")
                            return true
                        }
                    }

                    val playerOptions = IFramePlayerOptions.Builder(ctx)
                        .controls(0)
                        .autoplay(1)
                        .rel(0)
                        .build()

                    initialize(object : AbstractYouTubePlayerListener() {
                        override fun onReady(youTubePlayer: YouTubePlayer) {
                            Log.d("AppleMusicPlayer", "MainScreen: YouTubePlayer onReady successfully fired!")
                            if (isTv) {
                                // MediaTek/MStar Android TVs fail with OMX BadParameter/VA->PA
                                // errors when YouTube IFrame picks AV1/4K on a hidden WebView.
                                // Disabling AV1 in MediaSource/canPlayType forces lightweight H.264/VP9.
                                internalWebView?.evaluateJavascript(TV_DISABLE_AV1_JS, null)
                            }
                            viewModel.attachYouTubePlayer(youTubePlayer)
                        }

                        override fun onStateChange(youTubePlayer: YouTubePlayer, state: PlayerConstants.PlayerState) {
                            Log.d("AppleMusicPlayer", "MainScreen: onStateChange -> $state")
                        }

                        override fun onError(youTubePlayer: YouTubePlayer, error: PlayerConstants.PlayerError) {
                            Log.e("AppleMusicPlayer", "MainScreen: YouTubePlayer onError -> $error")
                        }
                    }, false, playerOptions)
                }
            },
            modifier = Modifier
                // 16:9 non-degenerate surface on TV avoids MediaTek OMX BadParameter on 4x4px surfaces.
                .size(if (isTv) 64.dp else 2.dp, if (isTv) 36.dp else 2.dp)
                .alpha(0.01f)
        )
        }

        // Tab Content: 3 Primary Sections (Inicio, Biblioteca, Buscar).
        // On tablets the column is centred and capped so it never stretches the
        // phone layout across the full panel width.
        val contentMaxWidth = cypherContentMaxWidth()
        val homePreferencesState by viewModel.homePreferences.collectAsStateWithLifecycle()
        val favoritePlaylistIdsState by viewModel.favoritePlaylistIds.collectAsStateWithLifecycle()
        val downloadedPlaylistsState by viewModel.downloadedPlaylists.collectAsStateWithLifecycle()
        val failedDownloadsState by viewModel.failedDownloads.collectAsStateWithLifecycle()
        Row(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            if (isTv && !isOffline) {
                CypherTvNavRail(
                    currentTab = currentTab,
                    isSettingsOpen = isSettingsOpen,
                    hasActiveTrack = playerState.currentTrack != null,
                    activeTrackTitle = playerState.currentTrack?.title,
                    accentColor = themeColors.accent,
                    onSelectTab = { tab ->
                        if (isSettingsOpen) viewModel.setSettingsOpen(false)
                        if (currentTab == tab && tab == CypherTab.LIBRARY) {
                            viewModel.setLibrarySection(null)
                            viewModel.selectPlaylist(null)
                        }
                        viewModel.selectTab(tab)
                    },
                    onOpenSettings = { viewModel.setSettingsOpen(true) },
                    onOpenNowPlaying = { viewModel.setNowPlayingExpanded(true) }
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                contentAlignment = Alignment.TopCenter
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = contentMaxWidth)
                        .fillMaxHeight()
                        // Scrolls behind the floating controls so the mini player keeps its
                        // translucent look; each list's contentPadding keeps its last row clear.
                ) {
            val librarySortState by viewModel.librarySort.collectAsStateWithLifecycle()
            val addedDatesState by viewModel.trackAddedDates.collectAsStateWithLifecycle()
            if (isOffline) {
                val downloadedIds = remember(downloadedTracks) {
                    downloadedTracks.map { it.id }.toSet()
                }
                val activeOfflinePlaylist = selectedOfflinePlaylist
                if (activeOfflinePlaylist != null) {
                    val offlinePlaylist = remember(activeOfflinePlaylist, downloadedIds) {
                        activeOfflinePlaylist.copy(
                            tracks = activeOfflinePlaylist.tracks.filter { downloadedIds.contains(it.id) }
                        )
                    }
                    PlaylistDetailScreen(
                        playlist = offlinePlaylist,
                        currentTrackId = playerState.currentTrack?.id,
                        favoriteTrackIds = favoriteTrackIds,
                        themeColors = themeColors,
                        bottomPadding = bottomContentPadding,
                        onBack = { selectedOfflinePlaylist = null },
                        onSharePlaylist = { viewModel.openSharePlaylist(it) },
                        onPlayTrack = { track, queue -> viewModel.playTrack(track, queue) },
                        onPlayAll = { tracks -> if (tracks.isNotEmpty()) viewModel.playTrack(tracks.first(), tracks) },
                        onShuffleAll = { tracks ->
                            val shuffled = tracks.shuffled()
                            if (shuffled.isNotEmpty()) viewModel.playTrack(shuffled.first(), shuffled)
                        },
                        onPlayNext = { viewModel.enqueueNext(it) },
                        onAddToQueue = { viewModel.addToQueue(it) },
                        onAddToPlaylist = { viewModel.openAddToPlaylistSheet(it) },
                        onToggleFavorite = { viewModel.toggleFavorite(it) },
                        onRemoveTrack = { plId, trkId -> viewModel.removeTrackFromPlaylist(plId, trkId) },
                        onReorderTracks = { plId, trks -> viewModel.reorderPlaylistTracks(plId, trks) },
                        onUpdateDetails = { plId, name, desc -> viewModel.updatePlaylistDetails(plId, name, desc) },
                        onChangeCover = { plId, uri -> viewModel.setPlaylistCover(plId, uri) },
                        onDeletePlaylist = { plId ->
                            viewModel.deletePlaylist(plId)
                            selectedOfflinePlaylist = null
                        },
                        onViewArtist = {},
                        onViewAlbum = {},
                        onDownloadPlaylist = {},
                        onDeletePlaylistDownloads = { pl ->
                            viewModel.deletePlaylistDownloads(pl) {
                                Toast.makeText(context, "Descargas eliminadas de «${pl.name}»", Toast.LENGTH_SHORT).show()
                                selectedOfflinePlaylist = null
                            }
                        },
                        onRetrySync = {}
                    )
                } else {
                    DownloadsSectionView(
                        downloadedTracks = downloadedTracks,
                        downloadedPlaylists = downloadedPlaylistsState,
                        failedDownloads = failedDownloadsState,
                        knownTracks = localTracks + favoriteTracks,
                        currentTrackId = playerState.currentTrack?.id,
                        favoriteTrackIds = favoriteTrackIds,
                        themeColors = themeColors,
                        bottomPadding = bottomContentPadding,
                        onBack = {},
                        onTrackClick = { track, queue -> viewModel.playTrack(track, queue) },
                        onPlayNext = { viewModel.enqueueNext(it) },
                        onAddToQueue = { viewModel.addToQueue(it) },
                        onAddToPlaylist = { viewModel.openAddToPlaylistSheet(it) },
                        onToggleFavorite = { viewModel.toggleFavorite(it) },
                        onOpenPlaylist = { pl -> selectedOfflinePlaylist = pl },
                        onRetryDownload = { viewModel.retryDownload(it) },
                        isOfflineMode = true
                    )
                }
            } else if (isTv && isSettingsOpen) {
                SettingsScreen(
                    user = currentUser,
                    listeningStats = userListeningStats,
                    ytSession = ytSession,
                    isSyncingYouTube = isSyncingYouTube,
                    syncStatusMsg = syncStatusMsg,
                    themePrefs = themePrefs,
                    themeColors = themeColors,
                    bottomPadding = bottomContentPadding,
                    homePreferences = homePreferencesState,
                    appPlaylists = playlists,
                    favoritePlaylistIds = favoritePlaylistIdsState,
                    onMoveHomeSection = { from, to -> viewModel.moveHomeSection(from, to) },
                    onToggleHomeSection = { section, enabled -> viewModel.setHomeSectionEnabled(section, enabled) },
                    onResetHomeSections = { viewModel.resetHomeSections() },
                    onToggleFavoritePlaylist = { viewModel.toggleFavoritePlaylist(it) },
                    onUpdatePrefs = { viewModel.updateThemePreferences(it) },
                    onResetDefaults = { viewModel.resetThemePreferences() },
                    onUpdateUsername = { viewModel.updateUsername(it) },
                    onUpdateProfile = { name, avatarUri, clearAvatar ->
                        viewModel.updateProfile(name, avatarUri, clearAvatar)
                    },
                    onUpdateAvatar = { viewModel.updateAvatar(it) },
                    onOpenYouTubeLogin = { viewModel.openYouTubeLoginDialog() },
                    onSyncYouTube = { viewModel.syncYouTubeMusic() },
                    onUnlinkYouTube = { viewModel.unlinkYouTubeAccount() },
                    onOpenSpotifyImport = { viewModel.openSpotifyImport() },
                    onImportSpotifyFile = { spotifyFilePicker.launch(arrayOf("*/*")) },
                    onOpenEqualizer = { viewModel.setEqualizerSheetOpen(true) },
                    isLoudnessNormalizationEnabled = isLoudnessNormalizationEnabled,
                    onToggleLoudnessNormalization = { viewModel.setLoudnessNormalizationEnabled(it) },
                    onOpenSleepTimer = { viewModel.setSleepTimerSheetOpen(true) },
                    onOpenLiquidGlassSettings = { viewModel.openLiquidGlassSettings() },
                    onOpenWrapped = { viewModel.openWrapped() },
                    sleepTimerMode = sleepTimerMode,
                    sleepTimerRemainingSeconds = sleepTimerRemainingSeconds,
                    onExportBackup = { viewModel.exportDatabaseBackup() },
                    onExportZip = { viewModel.exportBackupZip() },
                    onImportBackup = { viewModel.importDatabaseBackup(it) },
                    reducedMotion = reducedMotion,
                    onToggleReducedMotion = { viewModel.setReducedMotion(it) },
                    proxyStreamingEnabled = proxyStreamingEnabled,
                    proxyInstanceUrl = proxyInstanceUrl,
                    onToggleProxyStreaming = { viewModel.setProxyStreamingEnabled(it) },
                    onUpdateProxyInstanceUrl = { viewModel.setProxyInstanceUrl(it) },
                    downloadStats = downloadStats,
                    onRefreshDownloadStats = { viewModel.refreshDownloadStats() },
                    onDeleteAllDownloads = {
                        viewModel.deleteAllDownloads { result ->
                            val message = when {
                                result.deleted == 0 && result.skippedActive == 0 ->
                                    "No había descargas que borrar"
                                result.skippedActive > 0 ->
                                    "Borradas ${result.deleted} descargas · ${result.skippedActive} en curso sin tocar"
                                result.deleted == 1 -> "Descarga borrada"
                                else -> "Borradas ${result.deleted} descargas"
                            }
                            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                        }
                    },
                    onBack = { viewModel.setSettingsOpen(false) }
                )
            } else {
            when (currentTab) {
                CypherTab.LISTEN_NOW -> {
                    ListenNowScreen(
                        user = currentUser,
                        dynamicSections = dynamicRecommendations,
                        localTracks = localTracks,
                        playlists = playlists,
                        recentlyPlayed = recentlyPlayed,
                        currentTrackId = playerState.currentTrack?.id,
                        favoriteTrackIds = favoriteTrackIds,
                        homeSections = homePreferencesState.sections,
                        favoriteTracks = favoriteTracks,
                        favoritePlaylists = playlists.filter { favoritePlaylistIdsState.contains(it.id) },
                        listeningStats = userListeningStats,
                        themePrefs = themePrefs,
                        themeColors = themeColors,
                        bottomPadding = bottomContentPadding,
                        onOpenSettings = { viewModel.setSettingsOpen(true) },
                        onCreatePlaylist = { viewModel.openCreatePlaylistDialog() },
                        onSelectPlaylist = { pl ->
                            viewModel.selectTab(CypherTab.LIBRARY)
                            viewModel.selectPlaylist(pl)
                        },
                        onPlayTrack = { track, queue -> viewModel.playTrack(track, queue) },
                        onPlayRecentlyPlayed = { item -> viewModel.playRecentlyPlayed(item) },
                        onToggleFavorite = { viewModel.toggleFavorite(it) },
                        onPlayNext = { viewModel.enqueueNext(it) },
                        onAddToQueue = { viewModel.addToQueue(it) },
                        onAddToPlaylist = { viewModel.openAddToPlaylistSheet(it) },
                        onViewArtist = { navigateToArtist(it) },
                        onViewAlbum = { navigateToAlbum(it) }
                    )
                }
                CypherTab.LIBRARY -> {
                    LibraryScreen(
                        localTracks = localTracks,
                        favoriteTracks = favoriteTracks,
                        favoriteTrackIds = favoriteTrackIds,
                        downloadedTracks = downloadedTracks,
                        playlists = playlists,
                        currentTrackId = playerState.currentTrack?.id,
                        activeSection = librarySection,
                        selectedArtist = selectedArtist,
                        selectedAlbum = selectedAlbum,
                        selectedPlaylist = selectedPlaylist,
                        librarySort = librarySortState,
                        trackAddedDates = addedDatesState,
                        onSortChange = { key, ascending -> viewModel.setLibrarySort(key, ascending) },
                        downloadedPlaylists = downloadedPlaylistsState,
                        failedDownloads = failedDownloadsState,
                        onRetryDownload = { viewModel.retryDownload(it) },
                        themePrefs = themePrefs,
                        themeColors = themeColors,
                        bottomPadding = bottomContentPadding,
                        onSectionChange = { viewModel.setLibrarySection(it) },
                        onArtistSelect = { next ->
                            if (next == null) dismissArtist() else viewModel.selectArtist(next)
                        },
                        onAlbumSelect = { viewModel.selectAlbum(it) },
                        onPlaylistSelect = { viewModel.selectPlaylist(it) },
                        onCreatePlaylist = { viewModel.openCreatePlaylistDialog() },
                        onTrackClick = { track, queue -> viewModel.playTrack(track, queue) },
                        onPlayNext = { viewModel.enqueueNext(it) },
                        onAddToQueue = { viewModel.addToQueue(it) },
                        onAddToPlaylist = { viewModel.openAddToPlaylistSheet(it) },
                        onSaveAlbumToNewPlaylist = { name, cover, tracks ->
                            viewModel.saveTracksToNewPlaylist(name, cover, tracks)
                        },
                        onAddAlbumToPlaylist = { playlist, tracks ->
                            viewModel.addTracksToPlaylist(playlist, tracks)
                        },
                        onToggleFavorite = { viewModel.toggleFavorite(it) },
                        onRemoveTrackFromPlaylist = { plId, trkId -> viewModel.removeTrackFromPlaylist(plId, trkId) },
                        onReorderPlaylistTracks = { plId, trks -> viewModel.reorderPlaylistTracks(plId, trks) },
                        onUpdatePlaylistDetails = { plId, name, desc -> viewModel.updatePlaylistDetails(plId, name, desc) },
                        onChangePlaylistCover = { plId, uri -> viewModel.setPlaylistCover(plId, uri) },
                        onDeletePlaylist = { plId -> viewModel.deletePlaylist(plId) },
                        onRefreshStorage = { viewModel.refreshLocalStorage() },
                        onOpenImportScanner = { viewModel.openScanner() },
                        onSharePlaylist = { viewModel.openSharePlaylist(it) },
                        onDownloadPlaylist = { pl ->
                            Toast.makeText(context, "Descargando «${pl.name}» (${pl.tracks.size} canciones)...", Toast.LENGTH_SHORT).show()
                            viewModel.downloadPlaylist(pl) { count ->
                                val msg = if (count > 0) {
                                    "Completado: $count canciones descargadas de «${pl.name}»"
                                } else {
                                    "No se pudieron descargar canciones nuevas de «${pl.name}»"
                                }
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }
                        },
                        onDeletePlaylistDownloads = { pl ->
                            viewModel.deletePlaylistDownloads(pl) {
                                Toast.makeText(context, "Descargas eliminadas de «${pl.name}»", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onRetryPlaylistSync = { playlistId -> viewModel.retryPlaylistSync(playlistId) }
                    )
                }
                CypherTab.SEARCH -> {
                    SearchScreen(
                        searchQuery = searchQuery,
                        onQueryChange = { viewModel.onSearchQueryChange(it) },
                        searchResults = searchResults,
                        unifiedResults = unifiedResults,
                        isSearching = isSearching,
                        categories = viewModel.browseCategories,
                        searchCategories = viewModel.searchCategories,
                        recentSearches = recentSearches,
                        onDeleteHistoryItem = { viewModel.removeSearchHistory(it) },
                        onClearHistory = { viewModel.clearSearchHistory() },
                        onExecuteSearch = { query ->
                            viewModel.addSearchHistory(query)
                            viewModel.onSearchQueryChange(query)
                        },
                        currentTrackId = playerState.currentTrack?.id,
                        favoriteTrackIds = favoriteTrackIds,
                        themePrefs = themePrefs,
                        themeColors = themeColors,
                        bottomPadding = bottomContentPadding,
                        onTrackClick = { track, queue -> viewModel.playTrack(track, queue) },
                        onPlaylistClick = { pl ->
                            viewModel.selectPlaylist(pl)
                            viewModel.selectTab(CypherTab.LIBRARY)
                        },
                        onCategoryClick = { viewModel.onCategorySelect(it) },
                        onToggleFavorite = { viewModel.toggleFavorite(it) },
                        onPlayNext = { viewModel.enqueueNext(it) },
                        onAddToQueue = { viewModel.addToQueue(it) },
                        onAddToPlaylist = { viewModel.openAddToPlaylistSheet(it) },
                        onViewArtist = { navigateToArtist(it) },
                        onViewAlbum = { navigateToAlbum(it) }
                    )
                }
            }
            }
            }
        }
        }

        var modalDragProgress by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
        val miniPlayerVisible = !isNowPlayingExpanded && playerState.currentTrack != null
        @OptIn(ExperimentalSharedTransitionApi::class)
        SharedTransitionLayout(modifier = Modifier.fillMaxSize()) {
            val sharedTransitionScope = this
            Box(modifier = Modifier.fillMaxSize()) {
                // Bottom Controls: Floating MiniPlayer + Solid Capsule Dock
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(start = if (isTv && !isOffline) 204.dp else 0.dp)
                        .widthIn(max = contentMaxWidth)
                        .navigationBarsPadding(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Floating Mini Player (shown when collapsed)
                    AnimatedVisibility(
                        visible = miniPlayerVisible,
                        enter = fadeIn(tween(durationMillis = 240, easing = FastOutSlowInEasing)),
                        exit = fadeOut(tween(durationMillis = 200, easing = FastOutSlowInEasing))
                    ) {
                        CypherMiniPlayer(
                            playerState = playerState,
                            onTogglePlayPause = { viewModel.togglePlayPause() },
                            onSkipNext = { viewModel.playNext() },
                            onPrevious = { viewModel.playPrevious() },
                            onExpand = { viewModel.setNowPlayingExpanded(true) },
                            isRemoteActive = isRemoteActive,
                            themePrefs = themePrefs,
                            accentColor = themeColors.accent,
                            currentPositionProvider = { viewModel.playbackProgress.value },
                            sharedTransitionScope = sharedTransitionScope,
                            animatedVisibilityScope = this,
                            modifier = if (isTv) Modifier.padding(bottom = 12.dp) else Modifier
                        )
                    }

                    // Solid Floating Capsule Navigation Dock (Inicio, Biblioteca, Buscar)
                    // On Android TV, navigation lives in CypherTvNavRail on the left.
                    if (!isOffline && !isTv) {
                        CypherNavBar(
                            currentTab = currentTab,
                            onTabSelected = { tab ->
                                if (currentTab == tab && tab == CypherTab.LIBRARY) {
                                    viewModel.setLibrarySection(null)
                                    viewModel.selectPlaylist(null)
                                }
                                viewModel.selectTab(tab)
                            },
                            themePrefs = themePrefs,
                            accentColor = themeColors.accent
                        )
                    } else {
                        androidx.compose.foundation.layout.Spacer(
                            modifier = Modifier.padding(bottom = 12.dp)
                        )
                    }
                }

                // Fullscreen Now Playing Sheet (synchronized shared-element transition from/to MiniPlayer)
                AnimatedVisibility(
                    visible = isNowPlayingExpanded && playerState.currentTrack != null,
                    enter = fadeIn(tween(durationMillis = 280, easing = FastOutSlowInEasing)),
                    exit = fadeOut(tween(durationMillis = 240, easing = FastOutSlowInEasing))
                ) {
                    // Collected inside the sheet so the 250 ms progress ticks recompose the
                    // modal only, not the whole app.
                    val playbackProgress by viewModel.playbackProgress.collectAsStateWithLifecycle()
                    val playbackPositionMs by viewModel.playbackPositionMs.collectAsStateWithLifecycle()
                    CypherNowPlayingModal(
                        playerState = playerState,
                        isFavorite = viewModel.isFavorite(playerState.currentTrack?.id ?: ""),
                        volumeFraction = volumeFraction,
                        playbackProgress = playbackProgress,
                        currentPositionMs = playbackPositionMs,
                        onDismiss = { viewModel.setNowPlayingExpanded(false) },
                        onTogglePlayPause = { viewModel.togglePlayPause() },
                        onPrevious = { viewModel.playPrevious() },
                        onNext = { viewModel.playNext() },
                        onSeek = { viewModel.seekToProgress(it) },
                        onToggleShuffle = { viewModel.toggleShuffle() },
                        onToggleRepeat = { viewModel.toggleRepeat() },
                        onToggleFavorite = { viewModel.toggleFavorite(it) },
                        onSetVolume = { viewModel.setVolume(it) },
                        isRemoteActive = isRemoteActive,
                        onOpenDevicePicker = { showDeviceSheet = true },
                        onSelectQueueIndex = { viewModel.jumpToQueueIndex(it) },
                        onRemoveQueueIndex = { viewModel.removeFromQueue(it) },
                        onClearQueue = { viewModel.clearQueue() },
                        onMoveQueueIndex = { from, to -> viewModel.moveQueueItem(from, to) },
                        onViewArtist = { artist ->
                            viewModel.setNowPlayingExpanded(false)
                            navigateToArtist(artist)
                        },
                        onViewAlbum = { album ->
                            viewModel.setNowPlayingExpanded(false)
                            navigateToAlbum(album)
                        },
                        onAddToPlaylist = { viewModel.openAddToPlaylistSheet(it) },
                        onPlayNext = { viewModel.enqueueNext(it) },
                        onAddToQueue = { viewModel.addToQueue(it) },
                        onOpenSleepTimer = { viewModel.setSleepTimerSheetOpen(true) },
                        onOpenEqualizer = { viewModel.setEqualizerSheetOpen(true) },
                        onDownload = { track ->
                            Toast.makeText(context, "Descargando \"${track.title}\" para escuchar sin conexión...", Toast.LENGTH_SHORT).show()
                            viewModel.downloadTrack(track) { success ->
                                if (success) {
                                    Toast.makeText(context, "Descargado: \"${track.title}\"", Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(context, "Error al descargar \"${track.title}\"", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        onDeleteDownload = { track ->
                            viewModel.deleteDownloadedTrack(track.id) {
                                Toast.makeText(context, "Descarga eliminada: \"${track.title}\"", Toast.LENGTH_SHORT).show()
                            }
                        },
                        themePrefs = themePrefs,
                        accentColor = themeColors.accent,
                        sharedTransitionScope = sharedTransitionScope,
                        animatedVisibilityScope = this,
                        onDismissProgress = { modalDragProgress = it }
                    )
                }
            }
        }

        // Settings Screen (overlay on phones/tablets; on Android TV it lives in the main pane beside CypherTvNavRail)
        AnimatedVisibility(
            visible = isSettingsOpen && !isOffline && !isTv,
            enter = slideInVertically(initialOffsetY = { it }),
            exit = slideOutVertically(targetOffsetY = { it })
        ) {
            SettingsScreen(
                user = currentUser,
                listeningStats = userListeningStats,
                ytSession = ytSession,
                isSyncingYouTube = isSyncingYouTube,
                syncStatusMsg = syncStatusMsg,
                themePrefs = themePrefs,
                themeColors = themeColors,
                bottomPadding = bottomContentPadding,
                homePreferences = homePreferencesState,
                appPlaylists = playlists,
                favoritePlaylistIds = favoritePlaylistIdsState,
                onMoveHomeSection = { from, to -> viewModel.moveHomeSection(from, to) },
                onToggleHomeSection = { section, enabled -> viewModel.setHomeSectionEnabled(section, enabled) },
                onResetHomeSections = { viewModel.resetHomeSections() },
                onToggleFavoritePlaylist = { viewModel.toggleFavoritePlaylist(it) },
                onUpdatePrefs = { viewModel.updateThemePreferences(it) },
                onResetDefaults = { viewModel.resetThemePreferences() },
                onUpdateUsername = { viewModel.updateUsername(it) },
                onUpdateProfile = { name, avatarUri, clearAvatar ->
                    viewModel.updateProfile(name, avatarUri, clearAvatar)
                },
                onUpdateAvatar = { viewModel.updateAvatar(it) },
                onOpenYouTubeLogin = { viewModel.openYouTubeLoginDialog() },
                onSyncYouTube = { viewModel.syncYouTubeMusic() },
                onUnlinkYouTube = { viewModel.unlinkYouTubeAccount() },
                onOpenSpotifyImport = { viewModel.openSpotifyImport() },
                onImportSpotifyFile = { spotifyFilePicker.launch(arrayOf("*/*")) },
                onOpenEqualizer = { viewModel.setEqualizerSheetOpen(true) },
                isLoudnessNormalizationEnabled = isLoudnessNormalizationEnabled,
                onToggleLoudnessNormalization = { viewModel.setLoudnessNormalizationEnabled(it) },
                onOpenSleepTimer = { viewModel.setSleepTimerSheetOpen(true) },
                onOpenLiquidGlassSettings = { viewModel.openLiquidGlassSettings() },
                onOpenWrapped = { viewModel.openWrapped() },
                sleepTimerMode = sleepTimerMode,
                sleepTimerRemainingSeconds = sleepTimerRemainingSeconds,
                onExportBackup = { viewModel.exportDatabaseBackup() },
                onExportZip = { viewModel.exportBackupZip() },
                onImportBackup = { viewModel.importDatabaseBackup(it) },
                reducedMotion = reducedMotion,
                onToggleReducedMotion = { viewModel.setReducedMotion(it) },
                proxyStreamingEnabled = proxyStreamingEnabled,
                proxyInstanceUrl = proxyInstanceUrl,
                onToggleProxyStreaming = { viewModel.setProxyStreamingEnabled(it) },
                onUpdateProxyInstanceUrl = { viewModel.setProxyInstanceUrl(it) },
                downloadStats = downloadStats,
                onRefreshDownloadStats = { viewModel.refreshDownloadStats() },
                onDeleteAllDownloads = {
                    viewModel.deleteAllDownloads { result ->
                        val message = when {
                            result.deleted == 0 && result.skippedActive == 0 ->
                                "No había descargas que borrar"
                            result.skippedActive > 0 ->
                                "Borradas ${result.deleted} descargas · ${result.skippedActive} en curso sin tocar"
                            result.deleted == 1 -> "Descarga borrada"
                            else -> "Borradas ${result.deleted} descargas"
                        }
                        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                    }
                },
                onBack = { viewModel.setSettingsOpen(false) }
            )
        }

        // YouTube Music Login Dialog
        if (isYouTubeLoginOpen) {
            YouTubeLoginDialog(
                accountManager = viewModel.youtubeAccountManager,
                accentColor = themeColors.accent,
                onDismiss = { viewModel.closeYouTubeLoginDialog() },
                onLoginSuccess = {
                    viewModel.closeYouTubeLoginDialog()
                    viewModel.syncYouTubeMusic()
                }
            )
        }

        // Create Playlist Dialog
        if (isCreatePlaylistOpen) {
            CreatePlaylistDialog(
                initialTrack = pendingPlaylistTrack,
                existingPlaylistNames = playlists.map { it.name },
                accentColor = themeColors.accent,
                onDismiss = { viewModel.closeCreatePlaylistDialog() },
                onConfirm = { name, desc, track ->
                    viewModel.createPlaylist(name, desc, null, track)
                }
            )
        }

        // Add to Playlist Sheet
        trackForPlaylistSheet?.let { track ->
            AddToPlaylistSheet(
                track = track,
                playlists = playlists,
                accentColor = themeColors.accent,
                onDismiss = { viewModel.closeAddToPlaylistSheet() },
                onSelectPlaylist = { pl -> viewModel.addTrackToPlaylist(pl, track) },
                onCreateNewPlaylist = {
                    viewModel.closeAddToPlaylistSheet()
                    viewModel.openCreatePlaylistDialog(track)
                }
            )
        }

        // Native DSP Equalizer Sheet
        if (isEqualizerSheetOpen) {
            CypherEqualizerSheet(
                state = equalizerState,
                themeColors = themeColors,
                isLoudnessNormalizationEnabled = isLoudnessNormalizationEnabled,
                onToggleLoudnessNormalization = { viewModel.setLoudnessNormalizationEnabled(it) },
                onToggleEnabled = { viewModel.setEqualizerEnabled(it) },
                onSelectPreset = { viewModel.applyEqualizerPreset(it) },
                onSetBandLevel = { idx, lvl -> viewModel.setEqualizerBandLevel(idx, lvl) },
                onToggleBassBoost = { viewModel.setBassBoostEnabled(it) },
                onSetBassBoostStrength = { viewModel.setBassBoostStrength(it) },
                onDismiss = { viewModel.setEqualizerSheetOpen(false) }
            )
        }

        // Sleep Timer Sheet
        if (isSleepTimerSheetOpen) {
            CypherSleepTimerSheet(
                currentMode = sleepTimerMode,
                remainingSeconds = sleepTimerRemainingSeconds,
                themeColors = themeColors,
                onSelectMode = { viewModel.setSleepTimer(it) },
                onDismiss = { viewModel.setSleepTimerSheetOpen(false) }
            )
        }

        // Share Playlist QR & Code Dialog
        playlistToShare?.let { pl ->
            SharePlaylistDialog(
                playlist = pl,
                themeColors = themeColors,
                onDismiss = { viewModel.closeSharePlaylist() }
            )
        }

        // QR Scanner & Shortcode Entry Sheet
        if (isScannerOpen) {
            QrScannerSheet(
                themeColors = themeColors,
                onPayloadResolved = { viewModel.setPendingImportPayload(it) },
                onDismiss = { viewModel.closeScanner() }
            )
        }

        // Playlist Import Preview Confirmation Dialog
        pendingImportPayload?.let { payload ->
            PlaylistImportPreviewDialog(
                payload = payload,
                themeColors = themeColors,
                onConfirmImport = { viewModel.importSharedPlaylist(it) },
                onDismiss = { viewModel.setPendingImportPayload(null) }
            )
        }

        // Import from Spotify: paste a public playlist link and keep its songs here.
        if (spotifyImport.isOpen) {
            SpotifyImportSheet(
                state = spotifyImport,
                themeColors = themeColors,
                onLinkChange = { viewModel.setSpotifyLink(it) },
                onStart = { viewModel.startSpotifyImport() },
                onConfirm = { viewModel.confirmSpotifyImport() },
                onDismiss = { viewModel.closeSpotifyImport() }
            )
        }

        // Spotify account transfer: connect, choose playlists, see progress and failures.
        if (spotifyTransfer.isOpen) {
            SpotifySyncSheet(
                state = spotifyTransfer,
                themeColors = themeColors,
                onTogglePlaylist = { viewModel.toggleSpotifyPlaylist(it) },
                onSelectAll = { viewModel.selectAllSpotifyPlaylists(it) },
                onStartTransfer = { viewModel.startSpotifyTransfer() },
                onCancelTransfer = { viewModel.cancelSpotifyTransfer() },
                onCopyFailed = {
                    val text = spotifyTransfer.summary?.exportText().orEmpty()
                    val clipboard = context.getSystemService(ClipboardManager::class.java)
                    val clip = ClipData.newPlainText("Canciones no encontradas", text)
                    if (android.os.Build.VERSION.SDK_INT >= 33) {
                        clip.description.extras = android.os.PersistableBundle().apply {
                            putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true)
                        }
                    }
                    clipboard?.setPrimaryClip(clip)
                    Toast.makeText(context, "Lista copiada", Toast.LENGTH_SHORT).show()
                },
                onShareFailed = {
                    val text = spotifyTransfer.summary?.exportText().orEmpty()
                    val share = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, text)
                    }
                    context.startActivity(Intent.createChooser(share, "Compartir canciones no encontradas"))
                },
                onOpenLinkImport = {
                    viewModel.closeSpotifySync()
                    viewModel.openSpotifyImport()
                },
                onDismiss = { viewModel.closeSpotifySync() }
            )
        }

        // Discreet Undo pill when removing a playlist track or clearing the queue.
        val undoAction by viewModel.undoAction.collectAsStateWithLifecycle()
        LaunchedEffect(undoAction) {
            if (undoAction != null) {
                kotlinx.coroutines.delay(5000L)
                viewModel.dismissUndo()
            }
        }
        undoAction?.let { pendingUndo ->
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = 16.dp, end = 16.dp, bottom = bottomContentPadding + 8.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xEE1C1C22))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = pendingUndo.message,
                    color = Color.White,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Text(
                    text = "Deshacer",
                    color = themeColors.accent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable { viewModel.performUndo() }
                )
            }
        }

        // Discreet GitHub release notice, floating above the dock. A same-version
        // rebuild is only surfaced inside Settings so it never interrupts launch.
        val showUpdateNotice = if (updateState.rebuild) isSettingsOpen else !isSettingsOpen
        if (!isOffline && updateState.visible && showUpdateNotice && !isWrappedOpen &&
            !currentUser?.displayName.isNullOrBlank()
        ) {
            UpdateBanner(
                state = updateState,
                accentColor = themeColors.accent,
                onUpdate = { updateViewModel.downloadAndInstall() },
                onDismiss = { updateViewModel.dismiss() },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = 14.dp, end = 14.dp, bottom = bottomContentPadding)
            )
        }

        // Liquid Glass Shader Personalization Sheet
        if (isLiquidGlassSettingsOpen) {
            LiquidGlassSettingsSheet(
                config = themePrefs.liquidGlassConfig,
                themeColors = themeColors,
                onConfigChange = { viewModel.updateLiquidGlassConfig(it) },
                onDismiss = { viewModel.closeLiquidGlassSettings() }
            )
        }

        // First-launch onboarding: asks for the local name (and optional photo) once, then never again.
        if (currentUser?.displayName.isNullOrBlank()) {
            UsernameDialog(
                currentName = "",
                currentAvatarUri = currentUser?.avatarUri,
                themeColors = themeColors,
                isOnboarding = true,
                onConfirm = { name, avatarUri, clearAvatar ->
                    viewModel.updateProfile(name, avatarUri, clearAvatar)
                },
                onDismiss = {}
            )
        }

        // Cypher Wrapped: full-screen stories recap (notification deep link or Settings).
        if (isWrappedOpen) {
            WrappedScreen(
                stats = wrappedStats,
                year = wrappedStats.year,
                themePrefs = themePrefs,
                artworkColors = artworkPalette ?: AmbientArtworkColors(
                    dominant = CypherLavenderDark,
                    secondary = CypherDeepPlum,
                    accent = CypherLavender
                ),
                onClose = { viewModel.closeWrapped() }
            )
        }

        if (showDeviceSheet) {
            CypherDeviceSheet(
                onDismiss = { showDeviceSheet = false },
                onOpenRemoteControls = {
                    showDeviceSheet = false
                    showRemoteSheet = true
                },
                accentColor = themeColors.accent
            )
        }

        // Mando completo del PC: progreso, volumen, cola y listas del PC. Estaba
        // escrito pero no se abría desde ninguna pantalla.
        if (showRemoteSheet) {
            com.cypher.music.ui.components.CypherRemoteSheet(
                accentColor = themeColors.accent,
                onDismiss = { showRemoteSheet = false }
            )
        }
    }
    }
}
