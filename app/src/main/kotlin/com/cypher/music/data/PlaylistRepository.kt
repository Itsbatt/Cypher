package com.cypher.music.data

import android.content.Context
import androidx.room.withTransaction
import android.util.Log
import com.cypher.music.data.room.CypherDatabase
import com.cypher.music.data.room.PlaylistTrackCrossRef
import com.cypher.music.data.room.toDomain
import com.cypher.music.data.room.toEntity
import com.cypher.music.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID

class PlaylistRepository(
    private val context: Context,
    private val scope: CoroutineScope
) {
    companion object {
        private const val TAG = "PlaylistRepository"
        const val YOUTUBE_SYNC_DESCRIPTION = "Sincronizado desde YouTube Music"
        private const val SYNC_DESCRIPTION_PREFIX = "Sincronizad"
    }

    val roomDb: CypherDatabase = CypherDatabase.getInstance(context)

    private val _playlists = MutableStateFlow<List<Playlist>>(emptyList())
    val playlists: StateFlow<List<Playlist>> = _playlists.asStateFlow()

    private val _recentlyPlayed = MutableStateFlow<List<RecentlyPlayedItem>>(emptyList())
    val recentlyPlayed: StateFlow<List<RecentlyPlayedItem>> = _recentlyPlayed.asStateFlow()

    private val loadMutex = Mutex()

    init {
        loadData()
    }

    private fun upsertTracksPreservingLocalState(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        val now = System.currentTimeMillis()
        roomDb.runInTransaction {
            roomDb.trackDao().insertTracksIgnore(tracks.map { it.toEntity() })
            for (track in tracks) {
                roomDb.trackDao().updateTrackMetadata(
                    id = track.id,
                    title = track.title,
                    artist = track.artist,
                    album = track.album,
                    durationMs = track.durationMs,
                    artworkUrl = track.artworkUrl,
                    streamUrl = track.streamUrl,
                    updatedAt = now
                )
            }
        }
    }

    fun loadData() {
        scope.launch(Dispatchers.IO) {
            reloadDataSync()
        }
    }

    private suspend fun reloadDataSync() = loadMutex.withLock {
        try {
            val (domainPlaylists, recents) = roomDb.runInTransaction<Pair<List<Playlist>, List<RecentlyPlayedItem>>> {
                val entities = roomDb.playlistDao().getAllPlaylists()
                val playlists = entities.map { entity ->
                    val tracks = roomDb.playlistDao().getOrderedTracks(entity.id).map { it.toDomain() }
                    entity.toDomain(tracks)
                }
                val recentItems = roomDb.recentlyPlayedDao().getRecentlyPlayed(24).map { it.toDomain() }
                playlists to recentItems
            }

            _playlists.value = domainPlaylists
            _recentlyPlayed.value = recents
        } catch (e: Exception) {
            Log.e(TAG, "Error loading playlists from Room: ${e.message}", e)
        }
    }

    fun hasPlaylistWithName(name: String): Boolean =
        _playlists.value.any { PlaylistSync.namesMatch(it.name, name) }

    suspend fun createPlaylist(
        name: String,
        description: String = "",
        coverUri: String? = null,
        initialTracks: List<Track> = emptyList()
    ): Playlist? = withContext(Dispatchers.IO) {
        val cleanName = name.trim().ifEmpty { "Nueva playlist" }
        val duplicate = roomDb.playlistDao().getAllPlaylists().any {
            PlaylistSync.namesMatch(it.name.orEmpty(), cleanName)
        }
        if (duplicate) {
            return@withContext null
        }

        val newId = "playlist_${UUID.randomUUID()}"
        val playlist = Playlist(
            id = newId,
            name = cleanName,
            description = description.trim(),
            coverUri = coverUri,
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis(),
            isPrivate = true,
            tracks = initialTracks
        )

        try {
            roomDb.withTransaction {
                roomDb.playlistDao().insertPlaylist(playlist.toEntity())
                if (initialTracks.isNotEmpty()) {
                    upsertTracksPreservingLocalState(initialTracks)
                    val refs = initialTracks.mapIndexed { idx, track ->
                        PlaylistTrackCrossRef(playlist.id, track.id, idx, System.currentTimeMillis())
                    }
                    roomDb.playlistDao().insertCrossRefs(refs)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Room insertPlaylist error: ${e.message}", e)
        }

        reloadDataSync()
        playlist
    }

    /**
     * Creates or updates the playlist produced by the YouTube Music sync.
     *
     * Matching on sourceId (or name + sync description for old imports) keeps the existing
     * playlist id across re-syncs, so syncing twice never duplicates a playlist. The policy
     * is hybrid: remote tracks keep their remote order and tracks the user added by hand are
     * kept after them instead of being deleted. [complete] is stored with the playlist so the
     * UI can show an "incomplete" badge and offer a retry after a failure.
     */
    suspend fun syncPlaylist(
        name: String,
        description: String = YOUTUBE_SYNC_DESCRIPTION,
        coverUri: String? = null,
        tracks: List<Track>,
        sourceId: String? = null,
        complete: Boolean = true,
        /**
         * File/ZIP imports merge into a playlist with the same name even when it was created
         * by hand or by another source, instead of creating a second one with that name.
         */
        matchByName: Boolean = false
    ): Playlist = withContext(Dispatchers.IO) {
        val cleanName = name.trim().ifEmpty { "Nueva playlist" }
        val cleanDescription = description.trim().ifEmpty { YOUTUBE_SYNC_DESCRIPTION }
        val remoteTracks = tracks.distinctBy { it.id }
        val now = System.currentTimeMillis()

        val existing = sourceId?.let { roomDb.playlistDao().getPlaylistBySourceId(it) }
            ?: roomDb.playlistDao().getAllPlaylists().firstOrNull {
                PlaylistSync.namesMatch(it.name.orEmpty(), cleanName)
            }

        // When merging into a playlist the user owns, keep its description and source link.
        val preserveDetails = matchByName && existing != null &&
            !isSameSyncOrigin(existing.description, cleanDescription)

        // Hybrid policy: anything already in the playlist that YouTube Music does not
        // return is a manual addition, so it is preserved after the remote tracks.
        val existingTracks = if (existing != null) {
            roomDb.playlistDao().getOrderedTracks(existing.id).map { it.toDomain() }
        } else {
            emptyList()
        }
        val mergedTracks = PlaylistSync.mergeHybrid(remoteTracks, existingTracks)

        val playlist = Playlist(
            id = existing?.id ?: "playlist_${UUID.randomUUID()}",
            name = cleanName,
            description = if (preserveDetails) {
                existing?.description ?: cleanDescription
            } else {
                cleanDescription
            },
            coverUri = coverUri ?: existing?.coverUri,
            createdAt = existing?.createdAt ?: now,
            updatedAt = now,
            isPrivate = existing?.isPrivate ?: true,
            tracks = mergedTracks,
            lastSyncedAt = now,
            syncState = PlaylistSync.stateFor(complete)
        )

        // Throws on failure so the sync can report the playlist as incomplete instead of
        // marking a half-written import as successful.
        roomDb.withTransaction {
            roomDb.playlistDao().insertPlaylist(playlist.toEntity().apply {
                // A playlist that already belongs to a source (for example YouTube Music) keeps it.
                this.sourceId = existing?.sourceId ?: sourceId
            })
            roomDb.playlistDao().clearPlaylistTracks(playlist.id)
            if (mergedTracks.isNotEmpty()) {
                upsertTracksPreservingLocalState(mergedTracks)
                val refs = mergedTracks.mapIndexed { index, track ->
                    PlaylistTrackCrossRef(playlist.id, track.id, index, now)
                }
                roomDb.playlistDao().insertCrossRefs(refs)
            }
        }

        reloadDataSync()
        playlist
    }

    /** Records the outcome of a sync that failed before any page could be imported. */
    suspend fun markSyncIncomplete(playlistId: String) = withContext(Dispatchers.IO) {
        runCatching {
            roomDb.playlistDao().setSyncState(playlistId, PlaylistSync.INCOMPLETE, System.currentTimeMillis())
        }
        reloadDataSync()
    }

    private fun isSameSyncOrigin(existingDescription: String?, incoming: String): Boolean {
        if (existingDescription == incoming) return true
        return existingDescription != null &&
            existingDescription.startsWith(SYNC_DESCRIPTION_PREFIX) &&
            incoming.startsWith(SYNC_DESCRIPTION_PREFIX)
    }

    suspend fun updatePlaylistDetails(
        playlistId: String,
        name: String,
        description: String,
        coverUri: String?
    ) = withContext(Dispatchers.IO) {
        try {
            val existing = roomDb.playlistDao().getPlaylistById(playlistId)
            if (existing != null) {
                existing.name = name.trim()
                existing.description = description.trim()
                existing.coverUri = coverUri
                existing.updatedAt = System.currentTimeMillis()
                roomDb.playlistDao().updatePlaylist(existing)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Room updatePlaylist error: ${e.message}", e)
        }
        reloadDataSync()
    }

    suspend fun deletePlaylist(playlistId: String) = withContext(Dispatchers.IO) {
        try {
            roomDb.withTransaction {
                roomDb.playlistDao().deletePlaylist(playlistId)
                roomDb.playlistDao().clearPlaylistTracks(playlistId)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Room deletePlaylist error: ${e.message}", e)
        }
        reloadDataSync()
    }

    suspend fun addTracksToPlaylist(playlistId: String, tracks: List<Track>) = withContext(Dispatchers.IO) {
        try {
            roomDb.withTransaction {
                upsertTracksPreservingLocalState(tracks)
                val basePos = roomDb.playlistDao().getMaxPosition(playlistId) + 1
                val refs = tracks.mapIndexed { idx, track ->
                    PlaylistTrackCrossRef(playlistId, track.id, basePos + idx, System.currentTimeMillis())
                }
                roomDb.playlistDao().insertCrossRefs(refs)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Room addTracksToPlaylist error: ${e.message}", e)
        }
        reloadDataSync()
    }

    suspend fun removeTrackFromPlaylist(playlistId: String, trackId: String) = withContext(Dispatchers.IO) {
        try {
            roomDb.playlistDao().removeTrackFromPlaylist(playlistId, trackId)
        } catch (e: Exception) {
            Log.e(TAG, "Room removeTrackFromPlaylist error: ${e.message}", e)
        }
        reloadDataSync()
    }

    suspend fun reorderTracks(playlistId: String, reorderedTracks: List<Track>) = withContext(Dispatchers.IO) {
        try {
            roomDb.withTransaction {
                roomDb.playlistDao().clearPlaylistTracks(playlistId)
                val refs = reorderedTracks.mapIndexed { idx, track ->
                    PlaylistTrackCrossRef(playlistId, track.id, idx, System.currentTimeMillis())
                }
                roomDb.playlistDao().insertCrossRefs(refs)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Room reorderTracks error: ${e.message}", e)
        }
        reloadDataSync()
    }

    suspend fun getPlaylistById(playlistId: String): Playlist? = withContext(Dispatchers.IO) {
        try {
            val entity = roomDb.playlistDao().getPlaylistById(playlistId)
            if (entity != null) {
                val tracks = roomDb.playlistDao().getOrderedTracks(playlistId).map { it.toDomain() }
                return@withContext entity.toDomain(tracks)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Room getPlaylistById error: ${e.message}", e)
        }
        null
    }

    suspend fun searchLocal(query: String): Pair<List<Playlist>, List<Track>> = withContext(Dispatchers.IO) {
        try {
            val playlists = roomDb.playlistDao().searchPlaylists(query).map { entity ->
                val tracks = roomDb.playlistDao().getOrderedTracks(entity.id).map { it.toDomain() }
                entity.toDomain(tracks)
            }
            val tracks = roomDb.trackDao().searchTracks(query).map { it.toDomain() }
            Pair(playlists, tracks)
        } catch (e: Exception) {
            Log.e(TAG, "Room searchLocal error: ${e.message}", e)
            Pair(emptyList(), emptyList())
        }
    }

    fun recordRecentlyPlayed(item: RecentlyPlayedItem) {
        scope.launch(Dispatchers.IO) {
            try {
                roomDb.recentlyPlayedDao().insertRecentlyPlayed(item.toEntity())
                val recents = roomDb.recentlyPlayedDao().getRecentlyPlayed(24).map { it.toDomain() }
                _recentlyPlayed.value = recents
            } catch (e: Exception) {
                Log.e(TAG, "Error recording recently played in Room: ${e.message}", e)
            }
        }
    }
}
