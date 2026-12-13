package com.cypher.music.data

import android.content.Context
import com.cypher.music.data.room.CypherDatabase
import com.cypher.music.data.room.toDomain
import com.cypher.music.data.room.toEntity
import com.cypher.music.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class FavoritesManager(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private val roomDb = CypherDatabase.getInstance(context)

    private val writeMutex = Mutex()
    private val _favoriteTrackIds = MutableStateFlow<Set<String>>(emptySet())
    val favoriteTrackIds: StateFlow<Set<String>> = _favoriteTrackIds.asStateFlow()

    private val _favoriteTracks = MutableStateFlow<List<Track>>(emptyList())
    val favoriteTracks: StateFlow<List<Track>> = _favoriteTracks.asStateFlow()

    init {
        loadFavorites()
    }

    fun loadFavorites() {
        scope.launch(Dispatchers.IO) {
            reloadFavoritesSync()
        }
    }

    private suspend fun reloadFavoritesSync() {
        try {
            val list = roomDb.trackDao().getFavoriteTracks().map { it.toDomain() }
            val idSet = roomDb.trackDao().getFavoriteTrackIds().toSet()
            _favoriteTracks.value = list
            _favoriteTrackIds.value = idSet
        } catch (_: Exception) {
        }
    }

    fun isFavorite(trackId: String): Boolean {
        return _favoriteTrackIds.value.contains(trackId)
    }

    fun toggleFavorite(track: Track): Boolean {
        var nowLiked = false
        _favoriteTrackIds.update { current ->
            val exists = current.contains(track.id)
            nowLiked = !exists
            if (exists) current - track.id else current + track.id
        }
        scope.launch(Dispatchers.IO) {
            writeMutex.withLock {
                val now = System.currentTimeMillis()
                val existingTrack = roomDb.trackDao().getTrackById(track.id)
                if (existingTrack == null) {
                    roomDb.trackDao().insertTrack(track.copy(isLiked = nowLiked).toEntity())
                } else {
                    roomDb.trackDao().setFavorite(track.id, nowLiked, now)
                }
                reloadFavoritesSync()
            }
        }
        return nowLiked
    }
}
