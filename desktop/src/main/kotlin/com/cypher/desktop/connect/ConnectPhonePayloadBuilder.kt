package com.cypher.desktop.connect

import com.cypher.desktop.core.LibraryData
import com.cypher.desktop.core.MusicHit

/**
 * Pure helper functions for building PC-to-Mobile Cypher Connect payloads and
 * extracting clean YouTube video IDs from desktop track IDs.
 */
object ConnectPhonePayloadBuilder {

    fun extractVideoId(id: String): String = when {
        id.startsWith("yt:") -> id.removePrefix("yt:").substringBefore(":")
        id.startsWith("yt_") -> id.removePrefix("yt_").substringBefore(":")
        else -> ""
    }

    fun payloadForTrackId(data: LibraryData, trackId: String): PhoneTrackPayload? {
        val local = data.track(trackId)
        if (local != null) {
            val vid = extractVideoId(local.id)
            return PhoneTrackPayload(
                videoId = vid,
                query = listOf(local.artist, local.title).filter { it.isNotBlank() }.joinToString(" "),
                title = local.title,
                artist = local.artist,
                album = local.album,
                artwork = local.artwork?.takeIf { it.startsWith("http") },
                durationMs = local.durationMs
            )
        }
        val remote = data.remoteTrack(trackId)
        if (remote != null) {
            val vid = remote.videoId.ifBlank { extractVideoId(remote.id) }
            return PhoneTrackPayload(
                videoId = vid,
                query = listOf(remote.artist, remote.title).filter { it.isNotBlank() }.joinToString(" "),
                title = remote.title,
                artist = remote.artist,
                album = remote.album,
                artwork = remote.artworkUrl,
                durationMs = remote.durationMs
            )
        }
        return null
    }

    fun payloadsForHits(hits: List<MusicHit>): List<PhoneTrackPayload> =
        hits.take(100).map { hit ->
            PhoneTrackPayload(
                videoId = hit.videoId,
                query = listOf(hit.artist, hit.title).filter { it.isNotBlank() }.joinToString(" "),
                title = hit.title,
                artist = hit.artist,
                album = "YouTube Music",
                artwork = hit.thumbnail ?: "https://i.ytimg.com/vi/${hit.videoId}/hqdefault.jpg",
                durationMs = hit.durationMs
            )
        }
}
