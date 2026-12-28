package com.cypher.music.playback

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.cypher.music.R
import com.cypher.music.data.room.CypherDatabase
import com.cypher.music.data.room.dbRead
import com.cypher.music.data.room.toDomain
import com.cypher.music.model.AudioSourceType
import com.cypher.music.model.Track
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.io.File
import java.text.Normalizer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * MediaLibrarySession.Callback implementation for Android Auto and system media browsers.
 */
@OptIn(UnstableApi::class)
internal class CypherMediaLibraryCallback(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onPlayTracks: (Track, List<Track>) -> Unit,
    private val isCurrentTrackFavorite: () -> Boolean = { false },
    private val onToggleFavoriteCurrent: (() -> Boolean)? = null
) : MediaLibrarySession.Callback {

    companion object {
        const val CUSTOM_ACTION_TOGGLE_FAVORITE = "com.cypher.music.ACTION_TOGGLE_FAVORITE"

        private val COMBINING_MARKS = Regex("\\p{Mn}+")

        internal fun normalizeForSearch(text: String): String =
            COMBINING_MARKS.replace(Normalizer.normalize(text, Normalizer.Form.NFD), "").lowercase().trim()
    }

    internal fun buildFavoriteButton(isFavorite: Boolean): CommandButton {
        val icon = if (isFavorite) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED
        val label = if (isFavorite) "Quitar de favoritas" else "Añadir a favoritas"
        return CommandButton.Builder(icon)
            .setDisplayName(label)
            .setSessionCommand(SessionCommand(CUSTOM_ACTION_TOGGLE_FAVORITE, Bundle.EMPTY))
            .setSlots(CommandButton.SLOT_OVERFLOW, CommandButton.SLOT_FORWARD_SECONDARY)
            .build()
    }

    private fun createMediaItemFromTrack(t: Track): MediaItem {
        val uri = if (t.sourceType == AudioSourceType.LOCAL && !t.path.isNullOrEmpty() && File(t.path).exists()) {
            Uri.fromFile(File(t.path))
        } else if (!t.streamUrl.isNullOrEmpty() && (t.streamUrl.startsWith("content://") || t.streamUrl.startsWith("http"))) {
            Uri.parse(t.streamUrl)
        } else {
            // Use the valid silent carrier URI so Media3 never feeds an unplayable custom scheme to ExoPlayer.
            Uri.parse("android.resource://${context.packageName}/${R.raw.silence}")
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

    private fun buildFolderItem(
        mediaId: String,
        title: String,
        subtitle: String? = null,
        artworkUri: Uri? = null,
        folderType: Int = MediaMetadata.FOLDER_TYPE_PLAYLISTS,
        mediaType: Int = MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS
    ): MediaItem {
        val metaBuilder = MediaMetadata.Builder()
            .setTitle(title)
            .setIsBrowsable(true)
            .setIsPlayable(false)
            .setFolderType(folderType)
            .setMediaType(mediaType)
        if (subtitle != null) metaBuilder.setSubtitle(subtitle)
        if (artworkUri != null) metaBuilder.setArtworkUri(artworkUri)
        return MediaItem.Builder()
            .setMediaId(mediaId)
            .setMediaMetadata(metaBuilder.build())
            .build()
    }

    override fun onGetLibraryRoot(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        params: MediaLibraryService.LibraryParams?
    ): ListenableFuture<LibraryResult<MediaItem>> {
        Log.e("CypherAA", ">>> onGetLibraryRoot from ${browser.packageName}")
        val rootExtras = Bundle().apply {
            putBoolean("android.media.browse.CONTENT_STYLE_SUPPORTED", true)
            putInt("android.media.browse.CONTENT_STYLE_BROWSABLE_HINT", 1)
            putInt("android.media.browse.CONTENT_STYLE_PLAYABLE_HINT", 1)
        }
        val libraryParams = MediaLibraryService.LibraryParams.Builder()
            .setExtras(rootExtras)
            .build()
        val rootItem = buildFolderItem(
            mediaId = "root",
            title = "Cypher",
            folderType = MediaMetadata.FOLDER_TYPE_MIXED,
            mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
        )
        return Futures.immediateFuture(LibraryResult.ofItem(rootItem, libraryParams))
    }

    override fun onSubscribe(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        parentId: String,
        params: MediaLibraryService.LibraryParams?
    ): ListenableFuture<LibraryResult<Void>> {
        Log.e("CypherAA", ">>> onSubscribe: parentId='$parentId' from ${browser.packageName}")
        scope.launch(Dispatchers.Main) {
            try {
                session.notifyChildrenChanged(browser, parentId, 100, params)
            } catch (_: Exception) {
            }
        }
        return Futures.immediateFuture(LibraryResult.ofVoid(params))
    }

    override fun onUnsubscribe(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        parentId: String
    ): ListenableFuture<LibraryResult<Void>> {
        Log.e("CypherAA", ">>> onUnsubscribe: parentId='$parentId' from ${browser.packageName}")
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
        Log.e("CypherAA", ">>> onGetChildren: parentId='$parentId' page=$page pageSize=$pageSize")
        val allMatchedItems = mutableListOf<MediaItem>()
        try {
            val roomDb = CypherDatabase.getInstance(context)

            when (parentId) {
                "root" -> {
                    allMatchedItems.add(buildFolderItem("cat_playlists", "Tus Playlists", "Tus listas de reproducción"))
                    allMatchedItems.add(buildFolderItem("cat_favorites", "Canciones Favoritas", "Tus temas guardados"))
                    allMatchedItems.add(buildFolderItem("cat_local", "Música en el Dispositivo", "Canciones locales del almacenamiento"))
                    allMatchedItems.add(buildFolderItem("cat_recents", "Escuchadas Recientemente", "Últimas pistas reproducidas"))
                }
                "cat_playlists" -> {
                    val allPlaylists = dbRead {
                        roomDb.playlistDao().getAllPlaylistsWithTracks().map { it.toDomain() }
                    }
                    val sortedPlaylists = allPlaylists.sortedByDescending { it.tracks.size }
                    for (pl in sortedPlaylists) {
                        allMatchedItems.add(
                            buildFolderItem(
                                mediaId = "pl_${pl.id}",
                                title = pl.name,
                                subtitle = "${pl.tracks.size} canciones",
                                artworkUri = if (!pl.coverUri.isNullOrEmpty()) Uri.parse(pl.coverUri) else null,
                                folderType = MediaMetadata.FOLDER_TYPE_TITLES,
                                mediaType = MediaMetadata.MEDIA_TYPE_PLAYLIST
                            )
                        )
                    }
                }
                "cat_favorites" -> {
                    val favs = dbRead {
                        roomDb.trackDao().getFavoriteTracks().map { it.toDomain() }
                    }
                    for (t in favs) {
                        allMatchedItems.add(createMediaItemFromTrack(t))
                    }
                }
                "cat_local" -> {
                    loadLocalTracksInto(allMatchedItems)
                }
                "cat_recents" -> {
                    val recents = dbRead {
                        roomDb.recentlyPlayedDao().getRecentlyPlayed(30).map { it.toDomain() }
                    }
                    for (r in recents) {
                        val track = dbRead {
                            roomDb.trackDao().getTrackById(r.extraId ?: r.id)?.toDomain()
                        } ?: Track(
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
                    val tracks = dbRead {
                        roomDb.playlistDao().getOrderedTracks(plId).map { it.toDomain() }
                    }
                    for (t in tracks) {
                        allMatchedItems.add(createMediaItemFromTrack(t))
                    }
                }
            }
        } catch (e: Exception) {
            Log.e("CypherAA", "Error onGetChildren for $parentId", e)
        }

        if (parentId != "root" && parentId != "cat_playlists" && allMatchedItems.isEmpty()) {
            allMatchedItems.add(
                MediaItem.Builder()
                    .setMediaId("empty_$parentId")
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

        val pagedItems = paginateItems(allMatchedItems, page, pageSize)

        Log.e("CypherAA", "<<< onGetChildren returning ${pagedItems.size} items (total ${allMatchedItems.size}) for '$parentId'")
        return Futures.immediateFuture(
            LibraryResult.ofItemList(ImmutableList.copyOf(pagedItems), params)
        )
    }

    private fun paginateItems(items: List<MediaItem>, page: Int, pageSize: Int): List<MediaItem> {
        if (page < 0) return emptyList()
        if (pageSize <= 0 || pageSize == Int.MAX_VALUE) return items
        val fromLong = page.toLong() * pageSize.toLong()
        if (fromLong >= items.size.toLong()) return emptyList()
        val from = fromLong.toInt()
        val to = (fromLong + pageSize.toLong()).coerceAtMost(items.size.toLong()).toInt()
        return items.subList(from, to)
    }

    private fun loadLocalTracksInto(target: MutableList<MediaItem>) {
        try {
            val projection = arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.ALBUM_ID,
                MediaStore.Audio.Media.DATA
            )
            val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0"
            val sortOrder = "${MediaStore.Audio.Media.TITLE} ASC"
            val cursor = context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                null,
                sortOrder
            )
            cursor?.use { c ->
                val idCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val durCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val albumIdCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val dataCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)

                while (c.moveToNext()) {
                    val id = c.getLong(idCol)
                    val title = c.getString(titleCol) ?: "Pista local"
                    val artist = c.getString(artistCol) ?: "Artista desconocido"
                    val album = c.getString(albumCol) ?: "Álbum local"
                    val dur = c.getLong(durCol)
                    val albumId = c.getLong(albumIdCol)
                    val filePath = c.getString(dataCol)
                    val contentUri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                    val artUri = ContentUris.withAppendedId(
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
                    target.add(createMediaItemFromTrack(track))
                }
            }
        } catch (e: Exception) {
            Log.e("CypherAA", "Error querying local audio", e)
        }
    }

    override fun onGetItem(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        mediaId: String
    ): ListenableFuture<LibraryResult<MediaItem>> {
        Log.e("CypherAA", ">>> onGetItem: mediaId='$mediaId'")
        return try {
            val roomDb = CypherDatabase.getInstance(context)
            val plId = if (mediaId.startsWith("pl_")) mediaId.removePrefix("pl_") else mediaId
            val matchedPlaylist = if (mediaId != "root" && !mediaId.startsWith("cat_")) {
                dbRead {
                    roomDb.playlistDao().getPlaylistWithTracks(plId)?.toDomain()
                        ?: roomDb.playlistDao().getPlaylistWithTracks(mediaId)?.toDomain()
                }
            } else null

            val item: MediaItem = when {
                mediaId == "root" -> buildFolderItem(
                    "root", "Cypher",
                    folderType = MediaMetadata.FOLDER_TYPE_MIXED,
                    mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
                )
                mediaId == "cat_playlists" -> buildFolderItem("cat_playlists", "Tus Playlists", "Tus listas de reproducción")
                mediaId == "cat_favorites" -> buildFolderItem("cat_favorites", "Canciones Favoritas", "Tus temas guardados")
                mediaId == "cat_local" -> buildFolderItem("cat_local", "Música en el Dispositivo", "Canciones locales del almacenamiento")
                mediaId == "cat_recents" -> buildFolderItem("cat_recents", "Escuchadas Recientemente", "Últimas pistas reproducidas")
                matchedPlaylist != null -> buildFolderItem(
                    mediaId = mediaId,
                    title = matchedPlaylist.name,
                    subtitle = "${matchedPlaylist.tracks.size} canciones",
                    artworkUri = if (!matchedPlaylist.coverUri.isNullOrEmpty()) Uri.parse(matchedPlaylist.coverUri) else null,
                    folderType = MediaMetadata.FOLDER_TYPE_TITLES,
                    mediaType = MediaMetadata.MEDIA_TYPE_PLAYLIST
                )
                mediaId.startsWith("pl_") -> buildFolderItem(
                    mediaId = mediaId,
                    title = "Playlist",
                    folderType = MediaMetadata.FOLDER_TYPE_TITLES,
                    mediaType = MediaMetadata.MEDIA_TYPE_PLAYLIST
                )
                else -> {
                    val entity = dbRead { roomDb.trackDao().getTrackById(mediaId) }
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
            Log.e("CypherAA", "Error onGetItem for $mediaId", e)
            Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_BAD_VALUE))
        }
    }

    override fun onConnect(
        session: MediaSession,
        controller: MediaSession.ControllerInfo
    ): MediaSession.ConnectionResult {
        Log.e("CypherAA", ">>> onConnect from ${controller.packageName}")
        val connectionResult = super.onConnect(session, controller)
        val availableSessionCommands = connectionResult.availableSessionCommands.buildUpon()
            .add(SessionCommand(SessionCommand.COMMAND_CODE_LIBRARY_GET_LIBRARY_ROOT))
            .add(SessionCommand(SessionCommand.COMMAND_CODE_LIBRARY_SUBSCRIBE))
            .add(SessionCommand(SessionCommand.COMMAND_CODE_LIBRARY_UNSUBSCRIBE))
            .add(SessionCommand(SessionCommand.COMMAND_CODE_LIBRARY_GET_CHILDREN))
            .add(SessionCommand(SessionCommand.COMMAND_CODE_LIBRARY_GET_ITEM))
            .add(SessionCommand(SessionCommand.COMMAND_CODE_LIBRARY_SEARCH))
            .add(SessionCommand(SessionCommand.COMMAND_CODE_LIBRARY_GET_SEARCH_RESULT))
            .add(SessionCommand(CUSTOM_ACTION_TOGGLE_FAVORITE, Bundle.EMPTY))
            .build()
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
            .setCustomLayout(ImmutableList.of(buildFavoriteButton(isCurrentTrackFavorite())))
            .build()
    }

    override fun onCustomCommand(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
        customCommand: SessionCommand,
        args: Bundle
    ): ListenableFuture<SessionResult> {
        if (customCommand.customAction == CUSTOM_ACTION_TOGGLE_FAVORITE) {
            val nowLiked = onToggleFavoriteCurrent?.invoke() ?: run {
                val trackId = session.player.currentMediaItem?.mediaId ?: return@run false
                dbRead {
                    val dao = CypherDatabase.getInstance(context).trackDao()
                    val existing = dao.getTrackById(trackId) ?: return@dbRead false
                    val next = !existing.isLiked
                    dao.setFavorite(trackId, next, System.currentTimeMillis())
                    next
                }
            }
            scope.launch(Dispatchers.Main) {
                runCatching {
                    session.setCustomLayout(ImmutableList.of(buildFavoriteButton(nowLiked)))
                }
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
        return super.onCustomCommand(session, controller, customCommand, args)
    }

    override fun onSearch(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        query: String,
        params: MediaLibraryService.LibraryParams?
    ): ListenableFuture<LibraryResult<Void>> {
        Log.e("CypherAA", ">>> onSearch: query='$query' from ${browser.packageName}")
        val matches = searchLibraryItems(query)
        scope.launch(Dispatchers.Main) {
            try {
                session.notifySearchResultChanged(browser, query, matches.size, params)
            } catch (_: Exception) {
            }
        }
        return Futures.immediateFuture(LibraryResult.ofVoid(params))
    }

    override fun onGetSearchResult(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        query: String,
        page: Int,
        pageSize: Int,
        params: MediaLibraryService.LibraryParams?
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
        Log.e("CypherAA", ">>> onGetSearchResult: query='$query' page=$page pageSize=$pageSize")
        val matches = searchLibraryItems(query)
        val paged = paginateItems(matches, page, pageSize)
        return Futures.immediateFuture(LibraryResult.ofItemList(ImmutableList.copyOf(paged), params))
    }

    private fun searchLibraryItems(rawQuery: String): List<MediaItem> {
        val query = rawQuery.trim()
        val normQuery = normalizeForSearch(query)
        if (normQuery.isEmpty()) return emptyList()
        val results = mutableListOf<MediaItem>()
        try {
            val roomDb = CypherDatabase.getInstance(context)
            val seenTrackIds = HashSet<String>()
            val sqlTracks = dbRead { roomDb.trackDao().searchTracks(query).map { it.toDomain() } }
            for (t in sqlTracks) {
                if (seenTrackIds.add(t.id)) results.add(createMediaItemFromTrack(t))
            }
            // Accent-insensitive fallback across library (e.g. "musica" matches "Música")
            val allFavoritesAndLibrary = dbRead {
                roomDb.trackDao().getIdAndNames().filter { tuple ->
                    !seenTrackIds.contains(tuple.id) && (
                        normalizeForSearch(tuple.title).contains(normQuery) ||
                            normalizeForSearch(tuple.artist).contains(normQuery)
                        )
                }.mapNotNull { roomDb.trackDao().getTrackById(it.id)?.toDomain() }
            }
            for (t in allFavoritesAndLibrary) {
                if (seenTrackIds.add(t.id)) results.add(createMediaItemFromTrack(t))
            }
            val playlists = dbRead {
                roomDb.playlistDao().getAllPlaylists().filter { pl ->
                    normalizeForSearch(pl.name ?: "").contains(normQuery)
                }
            }
            for (pl in playlists) {
                val count = dbRead { roomDb.playlistDao().getTrackCount(pl.id) }
                results.add(
                    buildFolderItem(
                        mediaId = "pl_${pl.id}",
                        title = pl.name ?: "Playlist",
                        subtitle = "$count canciones",
                        artworkUri = if (!pl.coverUri.isNullOrEmpty()) Uri.parse(pl.coverUri) else null,
                        folderType = MediaMetadata.FOLDER_TYPE_TITLES,
                        mediaType = MediaMetadata.MEDIA_TYPE_PLAYLIST
                    )
                )
            }
        } catch (e: Exception) {
            Log.e("CypherAA", "Error searching library for '$query'", e)
        }
        return results
    }

    @Deprecated("Deprecated in Media3")
    override fun onPlaybackResumption(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
        return onPlaybackResumption(mediaSession, controller, /* isForPlayback = */ true)
    }

    override fun onPlaybackResumption(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        isForPlayback: Boolean
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
        Log.e("CypherAA", ">>> onPlaybackResumption from ${controller.packageName} (isForPlayback=$isForPlayback)")
        return try {
            val restored = PlaybackSessionStore.load(context)
            if (restored != null) {
                val queue = restored.queue.ifEmpty { listOf(restored.track) }
                val startIdx = restored.queueIndex.coerceIn(0, queue.lastIndex)
                if (isForPlayback) {
                    scope.launch(Dispatchers.Main) {
                        onPlayTracks(queue[startIdx], queue)
                    }
                }
                val items = queue.map { createMediaItemFromTrack(it) }
                return Futures.immediateFuture(
                    MediaSession.MediaItemsWithStartPosition(items, startIdx, restored.positionMs)
                )
            }
            val roomDb = CypherDatabase.getInstance(context)
            val fallbackTracks = dbRead {
                val recents = roomDb.recentlyPlayedDao().getRecentlyPlayed(20).map { r ->
                    roomDb.trackDao().getTrackById(r.extraId ?: r.id)?.toDomain() ?: Track(
                        id = r.extraId ?: r.id,
                        title = r.title ?: "Pista reciente",
                        artist = r.subtitle ?: "Artista desconocido",
                        album = "",
                        durationMs = 0L,
                        artworkUrl = r.artworkUrl,
                        streamUrl = r.streamUrl ?: "",
                        sourceType = runCatching { AudioSourceType.valueOf(r.sourceType ?: "YOUTUBE") }
                            .getOrDefault(AudioSourceType.YOUTUBE)
                    )
                }
                recents.ifEmpty { roomDb.trackDao().getFavoriteTracks().map { it.toDomain() } }
            }
            if (fallbackTracks.isNotEmpty()) {
                if (isForPlayback) {
                    scope.launch(Dispatchers.Main) {
                        onPlayTracks(fallbackTracks.first(), fallbackTracks)
                    }
                }
                val items = fallbackTracks.map { createMediaItemFromTrack(it) }
                Futures.immediateFuture(MediaSession.MediaItemsWithStartPosition(items, 0, 0L))
            } else {
                Futures.immediateFailedFuture(UnsupportedOperationException("No playback history available"))
            }
        } catch (e: Exception) {
            Log.e("CypherAA", "Error in onPlaybackResumption", e)
            Futures.immediateFailedFuture(e)
        }
    }

    private fun resolveLocalTrackById(mediaId: String): Pair<Track, List<Track>>? {
        val numericId = mediaId.removePrefix("local_").toLongOrNull() ?: return null
        val localTracks = mutableListOf<Track>()
        try {
            val projection = arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.ALBUM_ID,
                MediaStore.Audio.Media.DATA
            )
            val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0"
            val sortOrder = "${MediaStore.Audio.Media.TITLE} ASC"
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                null,
                sortOrder
            )?.use { c ->
                val idCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val durCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val albumIdCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val dataCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
                while (c.moveToNext()) {
                    val id = c.getLong(idCol)
                    val contentUri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                    val artUri = ContentUris.withAppendedId(
                        Uri.parse("content://media/external/audio/albumart"),
                        c.getLong(albumIdCol)
                    ).toString()
                    val artist = c.getString(artistCol) ?: "Artista desconocido"
                    localTracks.add(
                        Track(
                            id = "local_$id",
                            title = c.getString(titleCol) ?: "Pista local",
                            artist = if (artist == "<unknown>") "Artista desconocido" else artist,
                            album = c.getString(albumCol) ?: "Álbum local",
                            durationMs = c.getLong(durCol),
                            artworkUrl = artUri,
                            streamUrl = contentUri.toString(),
                            sourceType = AudioSourceType.LOCAL,
                            path = c.getString(dataCol)
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e("CypherAA", "Error querying local track $mediaId", e)
        }
        val matched = localTracks.firstOrNull { it.id == mediaId }
        if (matched != null) {
            return matched to localTracks
        }
        val fallbackUri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, numericId)
        val fallbackTrack = Track(
            id = mediaId,
            title = "Pista local",
            artist = "Artista desconocido",
            album = "Álbum local",
            durationMs = 0L,
            artworkUrl = null,
            streamUrl = fallbackUri.toString(),
            sourceType = AudioSourceType.LOCAL
        )
        return fallbackTrack to listOf(fallbackTrack)
    }

    override fun onAddMediaItems(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        mediaItems: MutableList<MediaItem>
    ): ListenableFuture<MutableList<MediaItem>> {
        Log.e("CypherAA", ">>> onAddMediaItems: ${mediaItems.map { it.mediaId }}")
        val roomDb = CypherDatabase.getInstance(context)
        val updatedList = mediaItems.map { item ->
            try {
                val plId = if (item.mediaId.startsWith("pl_")) item.mediaId.removePrefix("pl_") else item.mediaId
                val orderedPlaylistTracks = dbRead {
                    val existingPl = roomDb.playlistDao().getPlaylistById(plId)
                        ?: roomDb.playlistDao().getPlaylistById(item.mediaId)
                    if (existingPl != null) {
                        roomDb.playlistDao().getOrderedTracks(existingPl.id).map { it.toDomain() }
                    } else {
                        emptyList()
                    }
                }
                if (orderedPlaylistTracks.isNotEmpty()) {
                    scope.launch(Dispatchers.Main) {
                        onPlayTracks(orderedPlaylistTracks.first(), orderedPlaylistTracks)
                    }
                    createMediaItemFromTrack(orderedPlaylistTracks.first())
                } else {
                    val track = dbRead {
                        roomDb.trackDao().getTrackById(item.mediaId)?.toDomain()
                    }
                    if (track != null) {
                        scope.launch(Dispatchers.Main) {
                            val queue = dbRead {
                                val allPlaylists = roomDb.playlistDao().getAllPlaylistsWithTracks()
                                val containing = allPlaylists.firstOrNull { p ->
                                    p.tracks.any { it.id == track.id }
                                }
                                if (containing != null) {
                                    roomDb.playlistDao().getOrderedTracks(containing.playlist.id).map { it.toDomain() }
                                } else {
                                    listOf(track)
                                }
                            }
                            onPlayTracks(track, queue)
                        }
                        createMediaItemFromTrack(track)
                    } else {
                        // Resolve untracked recently-played items (shown in cat_recents)
                        val recentTrack = dbRead {
                            roomDb.recentlyPlayedDao().getRecentlyPlayed(50)
                                .firstOrNull { it.extraId == item.mediaId || it.id == item.mediaId }
                                ?.let { r ->
                                    val domain = r.toDomain()
                                    Track(
                                        id = domain.extraId ?: domain.id,
                                        title = domain.title,
                                        artist = domain.subtitle,
                                        album = "",
                                        durationMs = 0L,
                                        artworkUrl = domain.artworkUrl,
                                        streamUrl = domain.streamUrl ?: "",
                                        sourceType = domain.sourceType
                                    )
                                }
                        }
                        if (recentTrack != null) {
                            scope.launch(Dispatchers.Main) {
                                onPlayTracks(recentTrack, listOf(recentTrack))
                            }
                            createMediaItemFromTrack(recentTrack)
                        } else if (item.mediaId.startsWith("local_")) {
                            // Resolve MediaStore local tracks not persisted in Room
                            val resolvedLocal = resolveLocalTrackById(item.mediaId)
                            if (resolvedLocal != null) {
                                val (localTrack, localQueue) = resolvedLocal
                                scope.launch(Dispatchers.Main) {
                                    onPlayTracks(localTrack, localQueue)
                                }
                                createMediaItemFromTrack(localTrack)
                            } else {
                                item
                            }
                        } else {
                            item
                        }
                    }
                }
            } catch (_: Exception) {
                item
            }
        }.toMutableList()
        return Futures.immediateFuture(updatedList)
    }
}
