package com.cypher.music.data.room

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update

@Dao
interface TrackDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertTrack(track: TrackEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertTracks(tracks: List<TrackEntity>)

    @Update
    fun updateTrack(track: TrackEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertTracksIgnore(tracks: List<TrackEntity>)

    @Query(
        "UPDATE tracks SET title = :title, artist = :artist, album = :album, durationMs = :durationMs, " +
            "artworkUrl = COALESCE(:artworkUrl, artworkUrl), streamUrl = CASE WHEN :streamUrl != '' THEN :streamUrl ELSE streamUrl END, " +
            "updatedAt = :updatedAt WHERE id = :id"
    )
    fun updateTrackMetadata(
        id: String,
        title: String,
        artist: String,
        album: String,
        durationMs: Long,
        artworkUrl: String?,
        streamUrl: String,
        updatedAt: Long
    )

    @Query("SELECT * FROM tracks WHERE id = :id LIMIT 1")
    fun getTrackById(id: String): TrackEntity?

    @Query("SELECT * FROM tracks WHERE isLiked = 1 ORDER BY updatedAt DESC")
    fun getFavoriteTracks(): List<TrackEntity>

    @Query("SELECT id FROM tracks WHERE isLiked = 1")
    fun getFavoriteTrackIds(): List<String>

    @Query("UPDATE tracks SET isLiked = :isLiked, updatedAt = :updatedAt WHERE id = :id")
    fun setFavorite(id: String, isLiked: Boolean, updatedAt: Long)

    @Query("SELECT * FROM tracks WHERE isDownloaded = 1 ORDER BY updatedAt DESC")
    fun getDownloadedTracks(): List<TrackEntity>

    @Query("UPDATE tracks SET isDownloaded = :isDownloaded, downloadedUri = :downloadedUri, updatedAt = :updatedAt WHERE id = :id")
    fun setDownloaded(id: String, isDownloaded: Boolean, downloadedUri: String?, updatedAt: Long)

    @Query("DELETE FROM tracks WHERE id = :id")
    fun deleteTrack(id: String)

    @Query("DELETE FROM tracks WHERE id LIKE 'local_demo_%'")
    fun deleteDemoTracks()

    @Query("SELECT * FROM tracks WHERE title LIKE '%' || :query || '%' OR artist LIKE '%' || :query || '%' OR album LIKE '%' || :query || '%'")
    fun searchTracks(query: String): List<TrackEntity>

    /** Solo el id y los nombres: sirve para emparejar las escuchas de otro equipo. */
    @Query("SELECT id, title, artist FROM tracks")
    fun getIdAndNames(): List<TrackNameTuple>
}

data class TrackNameTuple(
    val id: String,
    val title: String,
    val artist: String
)
