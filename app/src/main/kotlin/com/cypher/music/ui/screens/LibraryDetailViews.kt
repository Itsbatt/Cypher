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


@Composable
internal fun ArtistDetailView(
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
internal fun AlbumDetailView(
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

        items(tracks, key = { "alb_trk_${it.id}" }, contentType = { "track_row" }) { track ->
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
internal fun YouTubeAlbumDetailView(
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

