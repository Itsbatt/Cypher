package com.cypher.music.ui.screens

import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import com.cypher.music.data.ArtistNormalizer
import com.cypher.music.network.YouTubeArtistClient
import com.cypher.music.network.YouTubeArtistProfile
import com.cypher.music.data.sortLibraryTracks
import com.cypher.music.data.TrackSortKey
import com.cypher.music.data.LibrarySortState
import com.cypher.music.data.DownloadedPlaylist
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.ArrowBackIosNew
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.cypher.music.data.LocalThemePreferences
import com.cypher.music.ui.components.ApplySheetWindowBlur
import com.cypher.music.ui.components.cypherGlassSheetSurface
import com.cypher.music.data.Playlist
import com.cypher.music.data.ThemePreferences
import com.cypher.music.data.toTrackCountString
import com.cypher.music.model.Track
import com.cypher.music.playback.MediaCacheManager
import com.cypher.music.ui.components.CypherSectionHeader
import com.cypher.music.ui.components.CypherTrackRow
import com.cypher.music.ui.components.ArtworkPlaceholder
import com.cypher.music.ui.components.PlaylistMosaicCover
import com.cypher.music.ui.theme.ResolvedThemeColors
import kotlinx.coroutines.launch

data class LibraryMenuItem(
    val id: String,
    val title: String,
    val icon: ImageVector,
    val count: Int? = null
)

@Composable
fun LibraryScreen(
    localTracks: List<Track>,
    favoriteTracks: List<Track>,
    favoriteTrackIds: Set<String>,
    downloadedTracks: List<Track> = emptyList(),
    playlists: List<Playlist>,
    currentTrackId: String?,
    activeSection: String?,
    selectedArtist: String?,
    selectedAlbum: String?,
    selectedPlaylist: Playlist?,
    themePrefs: ThemePreferences = ThemePreferences(),
    themeColors: ResolvedThemeColors,
    bottomPadding: Dp = 150.dp,
    onSectionChange: (String?) -> Unit,
    onArtistSelect: (String?) -> Unit,
    onAlbumSelect: (String?) -> Unit,
    onPlaylistSelect: (Playlist?) -> Unit,
    onCreatePlaylist: () -> Unit,
    onTrackClick: (Track, List<Track>) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onSaveAlbumToNewPlaylist: (String, String?, List<Track>) -> Unit = { _, _, _ -> },
    onAddAlbumToPlaylist: (Playlist, List<Track>) -> Unit = { _, _ -> },
    onSelectRelatedArtist: (String) -> Unit = {},
    onToggleFavorite: (Track) -> Unit,
    onRemoveTrackFromPlaylist: (playlistId: String, trackId: String) -> Unit,
    onReorderPlaylistTracks: (playlistId: String, reorderedTracks: List<Track>) -> Unit,
    onUpdatePlaylistDetails: (playlistId: String, name: String, description: String) -> Unit,
    onChangePlaylistCover: (playlistId: String, uri: android.net.Uri?) -> Unit = { _, _ -> },
    onDeletePlaylist: (playlistId: String) -> Unit,
    onRefreshStorage: () -> Unit,
    onOpenImportScanner: () -> Unit = {},
    onSharePlaylist: (Playlist) -> Unit = {},
    onDownloadPlaylist: (Playlist) -> Unit = {},
    onDeletePlaylistDownloads: (Playlist) -> Unit = {},
    onRetryPlaylistSync: (String) -> Unit = {},
    librarySort: LibrarySortState = LibrarySortState(),
    trackAddedDates: Map<String, Long> = emptyMap(),
    onSortChange: (TrackSortKey, Boolean) -> Unit = { _, _ -> },
    downloadedPlaylists: List<DownloadedPlaylist> = emptyList(),
    failedDownloads: Map<String, String> = emptyMap(),
    onRetryDownload: (Track) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val allLibraryTracks = remember(localTracks, favoriteTracks) {
        (favoriteTracks + localTracks).distinctBy { it.id }
    }

    AnimatedContent(
        targetState = Triple(activeSection, selectedPlaylist != null, selectedArtist to selectedAlbum),
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        label = "LibraryNavigation"
    ) { (section, hasPlaylist, artistAndAlbum) ->
        val (artist, album) = artistAndAlbum

        when {
            // Drill-down into specific Artist (kept before Playlist so Back returns to the playlist/previous tab)
            artist != null -> {
                val artistTracks = allLibraryTracks.filter { ArtistNormalizer.areSameArtist(it.artist, artist) }
                val artistTrackIds = artistTracks.map { it.id }.toSet()
                val playlistAppearances = playlists.count { pl -> pl.tracks.any { it.id in artistTrackIds } }
                ArtistDetailView(
                    artistName = artist,
                    tracks = artistTracks,
                    playlistAppearances = playlistAppearances,
                    currentTrackId = currentTrackId,
                    favoriteTrackIds = favoriteTrackIds,
                    themeColors = themeColors,
                    bottomPadding = bottomPadding,
                    onBack = { onArtistSelect(null) },
                    onTrackClick = onTrackClick,
                    onPlayNext = onPlayNext,
                    onAddToQueue = onAddToQueue,
                    onAddToPlaylist = onAddToPlaylist,
                    playlists = playlists,
                    onSaveAlbumToNewPlaylist = onSaveAlbumToNewPlaylist,
                    onAddAlbumToPlaylist = onAddAlbumToPlaylist,
                    onSelectRelatedArtist = { onArtistSelect(it) },
                    onToggleFavorite = onToggleFavorite
                )
            }

            // Drill-down into Playlist Detail
            selectedPlaylist != null -> {
                PlaylistDetailScreen(
                    playlist = selectedPlaylist,
                    currentTrackId = currentTrackId,
                    favoriteTrackIds = favoriteTrackIds,
                    themeColors = themeColors,
                    bottomPadding = bottomPadding,
                    onBack = { onPlaylistSelect(null) },
                    onSharePlaylist = onSharePlaylist,
                    onPlayTrack = onTrackClick,
                    onPlayAll = { tracks -> if (tracks.isNotEmpty()) onTrackClick(tracks.first(), tracks) },
                    onShuffleAll = { tracks ->
                        val shuffled = tracks.shuffled()
                        if (shuffled.isNotEmpty()) onTrackClick(shuffled.first(), shuffled)
                    },
                    onPlayNext = onPlayNext,
                    onAddToQueue = onAddToQueue,
                    onAddToPlaylist = onAddToPlaylist,
                    onToggleFavorite = onToggleFavorite,
                    onRemoveTrack = onRemoveTrackFromPlaylist,
                    onReorderTracks = onReorderPlaylistTracks,
                    onUpdateDetails = onUpdatePlaylistDetails,
                    onChangeCover = onChangePlaylistCover,
                    onDeletePlaylist = onDeletePlaylist,
                    onViewArtist = { artistName ->
                        onArtistSelect(artistName)
                    },
                    onViewAlbum = { albumName ->
                        onPlaylistSelect(null)
                        onSectionChange("albumes")
                        onAlbumSelect(albumName)
                    },
                    onDownloadPlaylist = onDownloadPlaylist,
                    onDeletePlaylistDownloads = onDeletePlaylistDownloads,
                    onRetrySync = { onRetryPlaylistSync(selectedPlaylist.id) }
                )
            }

            // Drill-down into specific Album
            album != null -> {
                val albumTracks = allLibraryTracks.filter { it.album.equals(album, ignoreCase = true) }
                AlbumDetailView(
                    albumName = album,
                    tracks = albumTracks,
                    currentTrackId = currentTrackId,
                    favoriteTrackIds = favoriteTrackIds,
                    themeColors = themeColors,
                    bottomPadding = bottomPadding,
                    onBack = { onAlbumSelect(null) },
                    onTrackClick = onTrackClick,
                    onPlayNext = onPlayNext,
                    onAddToQueue = onAddToQueue,
                    onAddToPlaylist = onAddToPlaylist,
                    onToggleFavorite = onToggleFavorite
                )
            }

            // Sub-view: Playlists
            section == "playlists" -> {
                PlaylistsFullListView(
                    playlists = playlists,
                    themeColors = themeColors,
                    bottomPadding = bottomPadding,
                    onBack = { onSectionChange(null) },
                    onCreatePlaylist = onCreatePlaylist,
                    onOpenImportScanner = onOpenImportScanner,
                    onSelectPlaylist = onPlaylistSelect
                )
            }

            // Sub-view: Álbumes
            section == "albumes" -> {
                AlbumsGridView(
                    tracks = allLibraryTracks,
                    themeColors = themeColors,
                    bottomPadding = bottomPadding,
                    onBack = { onSectionChange(null) },
                    onSelectAlbum = { onAlbumSelect(it) }
                )
            }

            // Sub-view: Canciones
            section == "canciones" -> {
                TracksFullListView(
                    title = "Canciones",
                    tracks = allLibraryTracks,
                    librarySort = librarySort,
                    trackAddedDates = trackAddedDates,
                    onSortChange = onSortChange,
                    currentTrackId = currentTrackId,
                    favoriteTrackIds = favoriteTrackIds,
                    themeColors = themeColors,
                    bottomPadding = bottomPadding,
                    onBack = { onSectionChange(null) },
                    onTrackClick = onTrackClick,
                    onPlayNext = onPlayNext,
                    onAddToQueue = onAddToQueue,
                    onAddToPlaylist = onAddToPlaylist,
                    onToggleFavorite = onToggleFavorite
                )
            }

            // Sub-view: Favoritos
            section == "favoritos" -> {
                TracksFullListView(
                    title = "Favoritos",
                    tracks = favoriteTracks,
                    librarySort = librarySort,
                    trackAddedDates = trackAddedDates,
                    onSortChange = onSortChange,
                    currentTrackId = currentTrackId,
                    favoriteTrackIds = favoriteTrackIds,
                    themeColors = themeColors,
                    bottomPadding = bottomPadding,
                    emptyMessage = "No tienes canciones marcadas como favoritas todavía. Toca el icono de corazón en cualquier canción para añadirla.",
                    onBack = { onSectionChange(null) },
                    onTrackClick = onTrackClick,
                    onPlayNext = onPlayNext,
                    onAddToQueue = onAddToQueue,
                    onAddToPlaylist = onAddToPlaylist,
                    onToggleFavorite = onToggleFavorite
                )
            }

            // Sub-view: Música descargada (playlists agrupadas + canciones individuales)
            section == "descargas" -> {
                DownloadsSectionView(
                    downloadedTracks = downloadedTracks,
                    downloadedPlaylists = downloadedPlaylists,
                    failedDownloads = failedDownloads,
                    knownTracks = allLibraryTracks,
                    currentTrackId = currentTrackId,
                    favoriteTrackIds = favoriteTrackIds,
                    themeColors = themeColors,
                    bottomPadding = bottomPadding,
                    onBack = { onSectionChange(null) },
                    onTrackClick = onTrackClick,
                    onPlayNext = onPlayNext,
                    onAddToQueue = onAddToQueue,
                    onAddToPlaylist = onAddToPlaylist,
                    onToggleFavorite = onToggleFavorite,
                    onOpenPlaylist = onPlaylistSelect,
                    onRetryDownload = onRetryDownload
                )
            }

            // Sub-view: Archivos locales (Música local)
            section == "archivos_locales" -> {
                TracksFullListView(
                    title = "Música local",
                    tracks = localTracks,
                    librarySort = librarySort,
                    trackAddedDates = trackAddedDates,
                    onSortChange = onSortChange,
                    currentTrackId = currentTrackId,
                    favoriteTrackIds = favoriteTrackIds,
                    themeColors = themeColors,
                    bottomPadding = bottomPadding,
                    emptyMessage = "No se encontraron archivos de audio en el almacenamiento local.",
                    onBack = { onSectionChange(null) },
                    onTrackClick = onTrackClick,
                    onPlayNext = onPlayNext,
                    onAddToQueue = onAddToQueue,
                    onAddToPlaylist = onAddToPlaylist,
                    onToggleFavorite = onToggleFavorite
                )
            }

            // Default Main Library Screen
            else -> {
                MainLibraryView(
                    localTracks = localTracks,
                    favoriteTracks = favoriteTracks,
                    favoriteTrackIds = favoriteTrackIds,
                    downloadedTracks = downloadedTracks,
                    playlists = playlists,
                    currentTrackId = currentTrackId,
                    themeColors = themeColors,
                    bottomPadding = bottomPadding,
                    onSectionClick = { onSectionChange(it) },
                    onPlaylistClick = onPlaylistSelect,
                    onCreatePlaylist = onCreatePlaylist,
                    onTrackClick = onTrackClick,
                    onPlayNext = onPlayNext,
                    onAddToQueue = onAddToQueue,
                    onAddToPlaylist = onAddToPlaylist,
                    onToggleFavorite = onToggleFavorite,
                    onRefreshStorage = onRefreshStorage,
                    onOpenImportScanner = onOpenImportScanner,
                    modifier = modifier
                )
            }
        }
    }
}

@Composable
private fun MainLibraryView(
    localTracks: List<Track>,
    favoriteTracks: List<Track>,
    favoriteTrackIds: Set<String>,
    downloadedTracks: List<Track>,
    playlists: List<Playlist>,
    currentTrackId: String?,
    themeColors: ResolvedThemeColors,
    bottomPadding: Dp,
    onSectionClick: (String) -> Unit,
    onPlaylistClick: (Playlist) -> Unit,
    onCreatePlaylist: () -> Unit,
    onTrackClick: (Track, List<Track>) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onRefreshStorage: () -> Unit,
    onOpenImportScanner: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val allTracks = remember(localTracks, favoriteTracks) { (favoriteTracks + localTracks).distinctBy { it.id } }

    val menuItems = listOf(
        LibraryMenuItem("playlists", "Playlists", Icons.AutoMirrored.Filled.QueueMusic, playlists.size),
        LibraryMenuItem("albumes", "Álbumes", Icons.Filled.Album, allTracks.map { it.album }.filter { it.isNotBlank() }.distinct().size),
        LibraryMenuItem("canciones", "Canciones", Icons.Filled.MusicNote, allTracks.size),
        LibraryMenuItem("favoritos", "Favoritos", Icons.Filled.Favorite, favoriteTracks.size),
        LibraryMenuItem("descargas", "Música descargada", Icons.Filled.DownloadDone, downloadedTracks.size),
        LibraryMenuItem("archivos_locales", "Música local", Icons.Filled.Folder, localTracks.size)
    )

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(themeColors.background),
        contentPadding = PaddingValues(bottom = bottomPadding)
    ) {
        // iOS Large Title Header
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Biblioteca",
                    color = themeColors.textPrimary,
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.5).sp
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onOpenImportScanner) {
                        Icon(
                            imageVector = Icons.Filled.QrCodeScanner,
                            contentDescription = "Escanear QR de playlist",
                            tint = themeColors.accent,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    IconButton(onClick = onRefreshStorage) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = "Actualizar almacenamiento",
                            tint = themeColors.textPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }

        // Library Navigation List
        items(menuItems) { item ->
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSectionClick(item.id) }
                        .padding(horizontal = 20.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = item.icon,
                        contentDescription = item.title,
                        tint = themeColors.accent,
                        modifier = Modifier.size(24.dp)
                    )

                    Spacer(modifier = Modifier.width(16.dp))

                    Text(
                        text = item.title,
                        color = themeColors.textPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Normal,
                        modifier = Modifier.weight(1f)
                    )

                    if (item.count != null && item.count > 0) {
                        Text(
                            text = item.count.toString(),
                            color = themeColors.textSecondary,
                            fontSize = 15.sp,
                            modifier = Modifier.padding(end = 8.dp)
                        )
                    }

                    Icon(
                        imageVector = Icons.Filled.ChevronRight,
                        contentDescription = null,
                        tint = themeColors.textSecondary.copy(alpha = 0.5f),
                        modifier = Modifier.size(20.dp)
                    )
                }

                HorizontalDivider(
                    color = themeColors.separator,
                    thickness = 0.5.dp,
                    modifier = Modifier.padding(start = 60.dp)
                )
            }
        }

        // Section: Tus Playlists (Quick access carousel)
        if (playlists.isNotEmpty()) {
            item {
                Spacer(modifier = Modifier.height(24.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Tus playlists",
                        color = themeColors.textPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.3).sp
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Escanear QR",
                            color = themeColors.accent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable { onOpenImportScanner() }
                        )
                        Text(
                            text = "+ Nueva",
                            color = themeColors.accent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable { onCreatePlaylist() }
                        )
                    }
                }

                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(playlists) { playlist ->
                        Column(
                            modifier = Modifier
                                .width(115.dp)
                                .clickable { onPlaylistClick(playlist) }
                        ) {
                            PlaylistMosaicCover(
                                artworks = playlist.mosaicArtworks,
                                customCoverUri = playlist.coverUri,
                                size = 115.dp,
                                cornerRadius = 12.dp
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = playlist.name,
                                color = themeColors.textPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = playlist.formattedTrackCount,
                                color = themeColors.textSecondary,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }
        }

        // Section: Añadido recientemente
        item {
            Spacer(modifier = Modifier.height(20.dp))
            CypherSectionHeader(
                title = "Añadido recientemente",
                subtitle = "Tu música",
                showDivider = false
            )
        }

        val recentTracks = allTracks.take(15)
        items(recentTracks) { track ->
            CypherTrackRow(
                track = track,
                isPlaying = track.id == currentTrackId,
                isFavorite = favoriteTrackIds.contains(track.id),
                accentColor = themeColors.accent,
                onClick = { onTrackClick(track, recentTracks) },
                onPlayNext = { onPlayNext(track) },
                onAddToQueue = { onAddToQueue(track) },
                onAddToPlaylist = { onAddToPlaylist(track) },
                onToggleFavorite = { onToggleFavorite(track) }
            )
        }
    }
}

@Composable
private fun PlaylistsFullListView(
    playlists: List<Playlist>,
    themeColors: ResolvedThemeColors,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onCreatePlaylist: () -> Unit,
    onOpenImportScanner: () -> Unit = {},
    onSelectPlaylist: (Playlist) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var sortBy by remember { mutableStateOf("updated") } // "updated", "name", "count"
    var showSortMenu by remember { mutableStateOf(false) }

    val filtered = remember(playlists, searchQuery, sortBy) {
        var list = playlists.filter { it.name.contains(searchQuery, ignoreCase = true) }
        list = when (sortBy) {
            "name" -> list.sortedBy { it.name.lowercase() }
            "count" -> list.sortedByDescending { it.trackCount }
            else -> list.sortedByDescending { it.updatedAt }
        }
        list
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(themeColors.background),
        contentPadding = PaddingValues(bottom = bottomPadding)
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.Filled.ArrowBackIosNew,
                            contentDescription = "Atrás",
                            tint = themeColors.accent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Text(
                        text = "Playlists",
                        color = themeColors.textPrimary,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { showSortMenu = true }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Sort,
                            contentDescription = "Ordenar",
                            tint = themeColors.textPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    val sortMenuPrefs = LocalThemePreferences.current
                    DropdownMenu(
                        expanded = showSortMenu,
                        onDismissRequest = { showSortMenu = false },
                        shape = RoundedCornerShape(16.dp),
                        containerColor = Color.Transparent,
                        shadowElevation = 12.dp,
                        modifier = Modifier.cypherGlassSheetSurface(
                            sortMenuPrefs,
                            shape = RoundedCornerShape(16.dp)
                        )
                    ) {
                        ApplySheetWindowBlur(enabled = sortMenuPrefs.liquidGlassConfig.isEnabled, blurRadiusDp = 22.dp)
                        DropdownMenuItem(
                            text = { Text("Recientes", color = Color.White) },
                            onClick = { sortBy = "updated"; showSortMenu = false }
                        )
                        DropdownMenuItem(
                            text = { Text("Título (A-Z)", color = Color.White) },
                            onClick = { sortBy = "name"; showSortMenu = false }
                        )
                        DropdownMenuItem(
                            text = { Text("Número de canciones", color = Color.White) },
                            onClick = { sortBy = "count"; showSortMenu = false }
                        )
                    }

                    IconButton(onClick = onOpenImportScanner) {
                        Icon(
                            imageVector = Icons.Filled.QrCodeScanner,
                            contentDescription = "Escanear QR",
                            tint = themeColors.accent,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    IconButton(onClick = onCreatePlaylist) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = "Nueva playlist",
                            tint = themeColors.accent,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
            }
        }

        // Search bar
        item {
            Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Filtrar playlists...", color = Color.White.copy(alpha = 0.4f), fontSize = 14.sp) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Filled.Search,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.5f),
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = themeColors.accent,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.12f),
                        cursorColor = themeColors.accent
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(50.dp)
                )
            }
        }

        if (filtered.isEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 32.dp, vertical = 48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (searchQuery.isNotBlank()) "No se encontraron playlists para «$searchQuery»." else "No tienes playlists todavía.\nPulsa el icono «+» para crear una.",
                        color = themeColors.textSecondary,
                        fontSize = 14.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
            }
        } else {
            items(filtered) { playlist ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectPlaylist(playlist) }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PlaylistMosaicCover(
                        artworks = playlist.mosaicArtworks,
                        customCoverUri = playlist.coverUri,
                        size = 56.dp,
                        cornerRadius = 10.dp
                    )

                    Spacer(modifier = Modifier.width(14.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = playlist.name,
                            color = themeColors.textPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${playlist.formattedTrackCount} • ${playlist.formattedDuration}",
                            color = themeColors.textSecondary,
                            fontSize = 13.sp
                        )
                    }

                    Icon(
                        imageVector = Icons.Filled.ChevronRight,
                        contentDescription = null,
                        tint = themeColors.textSecondary.copy(alpha = 0.5f),
                        modifier = Modifier.size(20.dp)
                    )
                }
                HorizontalDivider(
                    color = themeColors.separator,
                    thickness = 0.5.dp,
                    modifier = Modifier.padding(start = 86.dp)
                )
            }
        }
    }
}

@Composable
private fun AlbumsGridView(
    tracks: List<Track>,
    themeColors: ResolvedThemeColors,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onSelectAlbum: (String) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }

    val albums = remember(tracks, searchQuery) {
        val grouped = tracks.filter { it.album.isNotBlank() }
            .groupBy { it.album }
            .toList()
        if (searchQuery.isBlank()) grouped else grouped.filter { it.first.contains(searchQuery, ignoreCase = true) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(themeColors.background)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.Filled.ArrowBackIosNew,
                    contentDescription = "Atrás",
                    tint = themeColors.accent,
                    modifier = Modifier.size(20.dp)
                )
            }
            Text(
                text = "Álbumes",
                color = themeColors.textPrimary,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold
            )
        }

        Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Filtrar álbumes...", color = Color.White.copy(alpha = 0.4f), fontSize = 14.sp) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.5f),
                        modifier = Modifier.size(18.dp)
                    )
                },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = themeColors.accent,
                    unfocusedBorderColor = Color.White.copy(alpha = 0.12f),
                    cursorColor = themeColors.accent
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().height(50.dp)
            )
        }

        LazyVerticalGrid(
            // Two columns on a phone, four or more on a tablet.
            columns = GridCells.Adaptive(minSize = 168.dp),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = bottomPadding),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(albums) { (album, albumTracks) ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectAlbum(album) }
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        ArtworkPlaceholder(modifier = Modifier.fillMaxSize())
                        if (!albumTracks.firstOrNull()?.displayArtworkUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = albumTracks.firstOrNull()?.displayArtworkUrl,
                                contentDescription = album,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = album,
                        color = themeColors.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = albumTracks.firstOrNull()?.artist ?: "",
                        color = themeColors.textSecondary,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun TracksFullListView(
    title: String,
    tracks: List<Track>,
    currentTrackId: String?,
    favoriteTrackIds: Set<String>,
    themeColors: ResolvedThemeColors,
    bottomPadding: Dp,
    emptyMessage: String = "No hay canciones disponibles.",
    onBack: () -> Unit,
    onTrackClick: (Track, List<Track>) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onExport: (() -> Unit)? = null,
    librarySort: LibrarySortState = LibrarySortState(),
    trackAddedDates: Map<String, Long> = emptyMap(),
    onSortChange: (TrackSortKey, Boolean) -> Unit = { _, _ -> }
) {
    var searchQuery by remember { mutableStateOf("") }
    var showSortMenu by remember { mutableStateOf(false) }

    // The chosen order is shared with the rest of the library and survives navigation.
    val filteredTracks = remember(tracks, searchQuery, librarySort, trackAddedDates) {
        val ordered = sortLibraryTracks(tracks, librarySort, trackAddedDates)
        if (searchQuery.isBlank()) ordered else ordered.filter {
            it.title.contains(searchQuery, ignoreCase = true) || it.artist.contains(searchQuery, ignoreCase = true)
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(themeColors.background),
        contentPadding = PaddingValues(bottom = bottomPadding)
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.Filled.ArrowBackIosNew,
                            contentDescription = "Atrás",
                            tint = themeColors.accent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Text(
                        text = title,
                        color = themeColors.textPrimary,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (onExport != null) {
                    IconButton(onClick = onExport) {
                        Icon(
                            imageVector = Icons.Filled.IosShare,
                            contentDescription = "Exportar a Música",
                            tint = themeColors.textPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                IconButton(onClick = { showSortMenu = true }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Sort,
                        contentDescription = "Ordenar",
                        tint = themeColors.textPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                }

                val sortMenuPrefs = LocalThemePreferences.current
                DropdownMenu(
                    expanded = showSortMenu,
                    onDismissRequest = { showSortMenu = false },
                    shape = RoundedCornerShape(16.dp),
                    containerColor = Color.Transparent,
                    shadowElevation = 12.dp,
                    modifier = Modifier.cypherGlassSheetSurface(
                        sortMenuPrefs,
                        shape = RoundedCornerShape(16.dp)
                    )
                ) {
                    ApplySheetWindowBlur(enabled = sortMenuPrefs.liquidGlassConfig.isEnabled, blurRadiusDp = 22.dp)
                    TrackSortKey.values().forEach { key ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = if (librarySort.key == key) "Seleccionado: " + key.title else key.title,
                                    color = if (librarySort.key == key) themeColors.accent else Color.White
                                )
                            },
                            onClick = { onSortChange(key, librarySort.ascending); showSortMenu = false }
                        )
                    }
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = if (librarySort.ascending) "Orden ascendente (A-Z)" else "Orden descendente (Z-A)",
                                color = Color.White.copy(alpha = 0.85f)
                            )
                        },
                        onClick = { onSortChange(librarySort.key, !librarySort.ascending); showSortMenu = false }
                    )
                }
            }
        }

        item {
            Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Filtrar canciones...", color = Color.White.copy(alpha = 0.4f), fontSize = 14.sp) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Filled.Search,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.5f),
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = themeColors.accent,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.12f),
                        cursorColor = themeColors.accent
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(50.dp)
                )
            }
        }

        if (filteredTracks.isNotEmpty()) {
            item {
                PlayShuffleHeroButtons(
                    themeColors = themeColors,
                    onPlayAll = { onTrackClick(filteredTracks.first(), filteredTracks) },
                    onShuffle = {
                        if (filteredTracks.isNotEmpty()) {
                            val shuffled = filteredTracks.shuffled()
                            onTrackClick(shuffled.first(), shuffled)
                        }
                    }
                )
            }

            items(filteredTracks) { track ->
                CypherTrackRow(
                    track = track,
                    isPlaying = track.id == currentTrackId,
                    isFavorite = favoriteTrackIds.contains(track.id),
                    accentColor = themeColors.accent,
                    onClick = { onTrackClick(track, filteredTracks) },
                    onPlayNext = { onPlayNext(track) },
                    onAddToQueue = { onAddToQueue(track) },
                    onAddToPlaylist = { onAddToPlaylist(track) },
                    onToggleFavorite = { onToggleFavorite(track) }
                )
            }
        } else {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 32.dp, vertical = 60.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (searchQuery.isNotBlank()) "No se encontraron canciones para «$searchQuery»." else emptyMessage,
                        color = themeColors.textSecondary,
                        fontSize = 15.sp,
                        lineHeight = 22.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun ArtistDetailView(
    artistName: String,
    tracks: List<Track>,
    playlistAppearances: Int = 0,
    currentTrackId: String?,
    favoriteTrackIds: Set<String>,
    themeColors: ResolvedThemeColors,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onTrackClick: (Track, List<Track>) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    playlists: List<Playlist> = emptyList(),
    onSaveAlbumToNewPlaylist: (String, String?, List<Track>) -> Unit = { _, _, _ -> },
    onAddAlbumToPlaylist: (Playlist, List<Track>) -> Unit = { _, _ -> },
    onSelectRelatedArtist: (String) -> Unit = {},
    onToggleFavorite: (Track) -> Unit
) {
    var ytProfile by remember(artistName) { mutableStateOf<YouTubeArtistProfile?>(null) }
    var loadingYt by remember(artistName) { mutableStateOf(true) }
    var expandBio by remember(artistName) { mutableStateOf(false) }
    var selectedRelease by remember(artistName) {
        mutableStateOf<com.cypher.music.network.YouTubeArtistRelease?>(null)
    }

    androidx.activity.compose.BackHandler(enabled = selectedRelease != null) {
        selectedRelease = null
    }

    val activeRelease = selectedRelease
    if (activeRelease != null) {
        YouTubeAlbumDetailView(
            release = activeRelease,
            fallbackArtist = ytProfile?.name ?: artistName,
            currentTrackId = currentTrackId,
            favoriteTrackIds = favoriteTrackIds,
            themeColors = themeColors,
            bottomPadding = bottomPadding,
            onBack = { selectedRelease = null },
            onTrackClick = onTrackClick,
            onPlayNext = onPlayNext,
            onAddToQueue = onAddToQueue,
            onAddToPlaylist = onAddToPlaylist,
            playlists = playlists,
            onSaveAlbumToNewPlaylist = onSaveAlbumToNewPlaylist,
            onAddAlbumToPlaylist = onAddAlbumToPlaylist,
            onToggleFavorite = onToggleFavorite
        )
        return
    }

    androidx.compose.runtime.LaunchedEffect(artistName) {
        loadingYt = true
        ytProfile = YouTubeArtistClient.fetchProfile(artistName)
        loadingYt = false
    }

    val displayName = ytProfile?.name ?: artistName
    val ytTopSongs = ytProfile?.topSongs.orEmpty()
    val ytReleases = (ytProfile?.albums.orEmpty() + ytProfile?.singles.orEmpty()).take(12)
    val ytRelatedArtists = ytProfile?.relatedArtists.orEmpty().take(12)
    val heroArt = ytProfile?.thumbnailUrl ?: tracks.firstNotNullOfOrNull { it.displayArtworkUrl }
    val favCount = remember(tracks, favoriteTrackIds) { tracks.count { favoriteTrackIds.contains(it.id) } }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(themeColors.background),
        contentPadding = PaddingValues(bottom = bottomPadding)
    ) {
        item {
            SubHeader(title = displayName, themeColors = themeColors, onBack = onBack)
        }

        // Hero Artist Avatar & YouTube Music Stats
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 14.dp, horizontal = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(132.dp)
                        .clip(CircleShape)
                        .background(themeColors.card),
                    contentAlignment = Alignment.Center
                ) {
                    if (!heroArt.isNullOrBlank()) {
                        AsyncImage(
                            model = heroArt,
                            contentDescription = displayName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Text(
                            text = displayName.trim().take(2).uppercase(),
                            color = themeColors.accent,
                            fontSize = 36.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                ) {
                    ytProfile?.monthlyListeners?.let {
                        ArtistProfileStatPill(it.replace(" usuarios mensuales", ""), "Oyentes/mes", themeColors)
                    }
                    ytProfile?.subscribers?.let {
                        ArtistProfileStatPill(it, "Suscriptores", themeColors)
                    }
                    if (ytReleases.isNotEmpty()) {
                        ArtistProfileStatPill("${ytReleases.size}", "Lanzamientos", themeColors)
                    }
                    if (tracks.isNotEmpty()) {
                        ArtistProfileStatPill("${tracks.size}", "En biblioteca", themeColors)
                    }
                    if (favCount > 0) {
                        ArtistProfileStatPill("$favCount", "Favoritas", themeColors)
                    }
                    if (loadingYt && ytProfile == null) {
                        ArtistProfileStatPill("…", "YouTube Music", themeColors)
                    }
                }

                ytProfile?.description?.let { bio ->
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = bio,
                        color = themeColors.textSecondary,
                        fontSize = 12.sp,
                        maxLines = if (expandBio) 8 else 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier
                            .padding(horizontal = 8.dp)
                            .clickable { expandBio = !expandBio }
                    )
                }
            }

            val playableQueue = if (ytTopSongs.isNotEmpty()) ytTopSongs else tracks
            PlayShuffleHeroButtons(
                themeColors = themeColors,
                onPlayAll = { if (playableQueue.isNotEmpty()) onTrackClick(playableQueue.first(), playableQueue) },
                onShuffle = {
                    if (playableQueue.isNotEmpty()) {
                        val shuffled = playableQueue.shuffled()
                        onTrackClick(shuffled.first(), shuffled)
                    }
                }
            )
        }

        if (ytTopSongs.isNotEmpty()) {
            item {
                Text(
                    text = "Canciones más escuchadas · YouTube Music",
                    color = themeColors.textSecondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
            items(ytTopSongs, key = { "yt-top-${it.id}" }) { track ->
                CypherTrackRow(
                    track = track,
                    isPlaying = track.id == currentTrackId,
                    isFavorite = favoriteTrackIds.contains(track.id),
                    accentColor = themeColors.accent,
                    onClick = { onTrackClick(track, ytTopSongs) },
                    onPlayNext = { onPlayNext(track) },
                    onAddToQueue = { onAddToQueue(track) },
                    onAddToPlaylist = { onAddToPlaylist(track) },
                    onToggleFavorite = { onToggleFavorite(track) }
                )
            }
        }

        if (ytReleases.isNotEmpty()) {
            item {
                Text(
                    text = "Discografía",
                    color = themeColors.textSecondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 8.dp)
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(ytReleases, key = { "${it.browseId}-${it.title}" }) { rel ->
                        Column(
                            modifier = Modifier
                                .width(120.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { selectedRelease = rel }
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(120.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(themeColors.card),
                                contentAlignment = Alignment.Center
                            ) {
                                if (!rel.thumbnailUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = rel.thumbnailUrl,
                                        contentDescription = rel.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = rel.title,
                                color = themeColors.textPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (rel.subtitle.isNotBlank()) {
                                Text(
                                    text = rel.subtitle,
                                    color = themeColors.textSecondary,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        if (tracks.isNotEmpty()) {
            item {
                Text(
                    text = "En tu biblioteca",
                    color = themeColors.textSecondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp)
                )
            }
            items(tracks, key = { "lib-${it.id}" }) { track ->
                CypherTrackRow(
                    track = track,
                    isPlaying = track.id == currentTrackId,
                    isFavorite = favoriteTrackIds.contains(track.id),
                    accentColor = themeColors.accent,
                    onClick = { onTrackClick(track, tracks) },
                    onPlayNext = { onPlayNext(track) },
                    onAddToQueue = { onAddToQueue(track) },
                    onAddToPlaylist = { onAddToPlaylist(track) },
                    onToggleFavorite = { onToggleFavorite(track) }
                )
            }
        }

        if (ytRelatedArtists.isNotEmpty()) {
            item {
                Text(
                    text = "A los fans también les gusta",
                    color = themeColors.textSecondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 10.dp)
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(ytRelatedArtists, key = { "rel-${it.browseId}" }) { relArtist ->
                        Column(
                            modifier = Modifier
                                .width(98.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { onSelectRelatedArtist(relArtist.name) }
                                .padding(vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(84.dp)
                                    .clip(CircleShape)
                                    .background(themeColors.card),
                                contentAlignment = Alignment.Center
                            ) {
                                if (!relArtist.thumbnailUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = relArtist.thumbnailUrl,
                                        contentDescription = relArtist.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Text(
                                        text = relArtist.name.trim().take(2).uppercase(),
                                        color = themeColors.accent,
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = relArtist.name,
                                color = themeColors.textPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                            if (relArtist.subtitle.isNotBlank()) {
                                Text(
                                    text = relArtist.subtitle.replace(" usuarios mensuales", ""),
                                    color = themeColors.textSecondary,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ArtistProfileStatPill(
    value: String,
    label: String,
    themeColors: ResolvedThemeColors
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(themeColors.card)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = value,
            color = themeColors.accent,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = label,
            color = themeColors.textSecondary,
            fontSize = 11.sp
        )
    }
}

@Composable
private fun AlbumDetailView(
    albumName: String,
    tracks: List<Track>,
    currentTrackId: String?,
    favoriteTrackIds: Set<String>,
    themeColors: ResolvedThemeColors,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onTrackClick: (Track, List<Track>) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onToggleFavorite: (Track) -> Unit
) {
    val artist = tracks.firstOrNull()?.artist ?: ""

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(themeColors.background),
        contentPadding = PaddingValues(bottom = bottomPadding)
    ) {
        item {
            SubHeader(title = albumName, themeColors = themeColors, onBack = onBack)
        }

        // Hero Album Artwork
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(180.dp)
                        .clip(RoundedCornerShape(16.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    ArtworkPlaceholder(modifier = Modifier.fillMaxSize())
                    if (!tracks.firstOrNull()?.displayArtworkUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = tracks.firstOrNull()?.displayArtworkUrl,
                            contentDescription = albumName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = artist,
                    color = themeColors.accent,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )

                Text(
                    text = tracks.size.toTrackCountString(),
                    color = themeColors.textSecondary,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }

            PlayShuffleHeroButtons(
                themeColors = themeColors,
                onPlayAll = { if (tracks.isNotEmpty()) onTrackClick(tracks.first(), tracks) },
                onShuffle = {
                    if (tracks.isNotEmpty()) {
                        val shuffled = tracks.shuffled()
                        onTrackClick(shuffled.first(), shuffled)
                    }
                }
            )
        }

        items(tracks) { track ->
            CypherTrackRow(
                track = track,
                isPlaying = track.id == currentTrackId,
                isFavorite = favoriteTrackIds.contains(track.id),
                accentColor = themeColors.accent,
                onClick = { onTrackClick(track, tracks) },
                onPlayNext = { onPlayNext(track) },
                onAddToQueue = { onAddToQueue(track) },
                onAddToPlaylist = { onAddToPlaylist(track) },
                onToggleFavorite = { onToggleFavorite(track) }
            )
        }
    }
}

@Composable
private fun YouTubeAlbumDetailView(
    release: com.cypher.music.network.YouTubeArtistRelease,
    fallbackArtist: String,
    currentTrackId: String?,
    favoriteTrackIds: Set<String>,
    themeColors: ResolvedThemeColors,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onTrackClick: (Track, List<Track>) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    playlists: List<Playlist> = emptyList(),
    onSaveAlbumToNewPlaylist: (String, String?, List<Track>) -> Unit = { _, _, _ -> },
    onAddAlbumToPlaylist: (Playlist, List<Track>) -> Unit = { _, _ -> },
    onSelectRelatedArtist: (String) -> Unit = {},
    onToggleFavorite: (Track) -> Unit
) {
    var albumDetail by remember(release.browseId) {
        mutableStateOf<com.cypher.music.network.YouTubeAlbumDetail?>(null)
    }
    var loading by remember(release.browseId) { mutableStateOf(true) }
    var showSaveDialog by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current

    androidx.compose.runtime.LaunchedEffect(release.browseId) {
        loading = true
        albumDetail = YouTubeArtistClient.fetchAlbum(
            browseId = release.browseId,
            fallbackTitle = release.title,
            fallbackArtist = fallbackArtist,
            fallbackThumb = release.thumbnailUrl
        )
        loading = false
    }

    val title = albumDetail?.title ?: release.title
    val artist = albumDetail?.artist?.ifBlank { fallbackArtist } ?: fallbackArtist
    val coverUrl = albumDetail?.thumbnailUrl ?: release.thumbnailUrl
    val tracks = albumDetail?.tracks.orEmpty()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(themeColors.background),
        contentPadding = PaddingValues(bottom = bottomPadding)
    ) {
        item {
            SubHeader(title = title, themeColors = themeColors, onBack = onBack)
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 16.dp, horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(200.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(themeColors.card),
                    contentAlignment = Alignment.Center
                ) {
                    if (!coverUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = coverUrl,
                            contentDescription = title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = artist,
                    color = themeColors.accent,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )

                val metaText = when {
                    loading -> "Cargando canciones…"
                    tracks.isNotEmpty() -> tracks.size.toTrackCountString()
                    else -> release.subtitle.ifBlank { "YouTube Music" }
                }
                Text(
                    text = metaText,
                    color = themeColors.textSecondary,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }

            PlayShuffleHeroButtons(
                themeColors = themeColors,
                onPlayAll = { if (tracks.isNotEmpty()) onTrackClick(tracks.first(), tracks) },
                onShuffle = {
                    if (tracks.isNotEmpty()) {
                        val shuffled = tracks.shuffled()
                        onTrackClick(shuffled.first(), shuffled)
                    }
                }
            )

        }

        if (!loading && tracks.isEmpty()) {
            item {
                Text(
                    text = "No se pudieron cargar las canciones de este lanzamiento.",
                    color = themeColors.textSecondary,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp)
                )
            }
        } else {
            items(tracks, key = { "yt-alb-${it.id}" }) { track ->
                CypherTrackRow(
                    track = track,
                    isPlaying = track.id == currentTrackId,
                    isFavorite = favoriteTrackIds.contains(track.id),
                    accentColor = themeColors.accent,
                    onClick = { onTrackClick(track, tracks) },
                    onPlayNext = { onPlayNext(track) },
                    onAddToQueue = { onAddToQueue(track) },
                    onAddToPlaylist = { onAddToPlaylist(track) },
                    onToggleFavorite = { onToggleFavorite(track) }
                )
            }
        }
    }
}

@Composable
private fun SubHeader(
    title: String,
    themeColors: ResolvedThemeColors,
    onBack: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) {
            Icon(
                imageVector = Icons.Filled.ArrowBackIosNew,
                contentDescription = "Atrás",
                tint = themeColors.accent,
                modifier = Modifier.size(20.dp)
            )
        }

        Text(
            text = title,
            color = themeColors.textPrimary,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 4.dp)
        )
    }
}

@Composable
private fun PlayShuffleHeroButtons(
    themeColors: ResolvedThemeColors,
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Button(
            onClick = onPlayAll,
            modifier = Modifier
                .weight(1f)
                .height(46.dp),
            colors = ButtonDefaults.buttonColors(containerColor = themeColors.card),
            shape = RoundedCornerShape(12.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.PlayArrow,
                contentDescription = null,
                tint = themeColors.accent,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "Reproducir",
                color = themeColors.accent,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false
            )
        }

        Button(
            onClick = onShuffle,
            modifier = Modifier
                .weight(1f)
                .height(46.dp),
            colors = ButtonDefaults.buttonColors(containerColor = themeColors.card),
            shape = RoundedCornerShape(12.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Shuffle,
                contentDescription = null,
                tint = themeColors.accent,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "Aleatorio",
                color = themeColors.accent,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
