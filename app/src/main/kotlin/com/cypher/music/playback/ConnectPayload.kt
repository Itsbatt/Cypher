package com.cypher.music.playback

import com.cypher.music.model.AudioSourceType
import com.cypher.music.model.Track

/**
 * Qué manda el móvil al PC cuando una canción tiene que sonar allí.
 *
 * Vive aparte de [CypherConnectManager] para poder probarlo sin Android. Arregla un error
 * real: una canción descargada guarda en `streamUrl` la ruta del archivo, así que el mando
 * enviaba al PC el último tramo de esa ruta en vez del vídeo, y el PC no reproducía nada.
 */
internal object ConnectPayload {

    /** Un id de YouTube tiene 11 caracteres válidos. */
    fun isVideoId(value: String): Boolean =
        value.length == 11 && value.all { it.isLetterOrDigit() || it == '-' || it == '_' }

    /** Texto para buscar la canción en YouTube Music cuando no hay vídeo. */
    fun queryFor(track: Track): String =
        listOf(track.artist, track.title)
            .filter { it.isNotBlank() }
            .joinToString(" ")
            .trim()

    /** Vídeo real de una canción de YouTube, o "" cuando hay que buscar por texto. */
    fun videoIdFor(track: Track): String {
        if (track.sourceType != AudioSourceType.YOUTUBE) return ""
        // El id manda: es estable aunque la canción esté descargada.
        val fromId = cleanVideoId(track.id)
        if (isVideoId(fromId)) return fromId
        val fromStream = cleanVideoId(track.streamUrl)
        if (isVideoId(fromStream)) return fromStream
        return ""
    }

    fun cleanVideoId(raw: String): String = raw.trim()
        .removePrefix("yt_")
        .removePrefix("yt:")
        .substringAfterLast("v=")
        .substringAfterLast("/")
        .substringBefore("?")
        .substringBefore("&")
        .trim()
}
