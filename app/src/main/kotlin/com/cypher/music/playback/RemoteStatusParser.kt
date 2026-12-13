package com.cypher.music.playback

import com.cypher.music.model.AudioSourceType
import com.cypher.music.model.Track
import org.json.JSONObject

/** Lo que el PC cuenta en `/api/status`, ya convertido al estado que usa la app. */
data class RemoteStatus(
    val state: PlayerState,
    val volume: Float,
    val repeat: String
)

/**
 * Lee la respuesta de `/api/status` del PC.
 *
 * El error que cubre: el estado remoto se construía sin cola, sin índice, sin aleatorio
 * ni repetición. La pantalla del mando enseñaba la canción del PC, pero la cola que se
 * abría era la del teléfono (una canción suelta) y los botones de aleatorio y repetir
 * mostraban el estado del móvil, no el del PC.
 */
object RemoteStatusParser {

    fun repeatMode(raw: String): RepeatMode = when (raw.trim().uppercase()) {
        "ALL" -> RepeatMode.ALL
        "ONE" -> RepeatMode.ONE
        else -> RepeatMode.OFF
    }

    fun parse(json: JSONObject): RemoteStatus {
        val title = json.optString("title", "Sin reproducción")
        val artist = json.optString("artist", "Cypher PC").ifBlank { "Cypher PC" }
        val album = json.optString("album", "Cypher").ifBlank { "Cypher" }
        val artwork = json.optString("artwork").takeIf { it.isNotBlank() && it != "null" }
        val videoId = json.optString("videoId").takeIf { it.isNotBlank() && it != "null" }
        val playing = json.optBoolean("playing", false)
        val positionMs = json.optLong("positionMs", 0L)
        val durationMs = json.optLong("durationMs", 0L)

        val current = if (title.isNotBlank() && title != "Sin reproducción") {
            Track(
                id = if (videoId != null) "yt_$videoId" else "remote:$title:$artist",
                title = title,
                artist = artist,
                album = album,
                durationMs = durationMs,
                artworkUrl = artwork,
                streamUrl = videoId ?: "",
                sourceType = AudioSourceType.YOUTUBE
            )
        } else null

        val queue = ArrayList<Track>()
        json.optJSONArray("queue")?.let { array ->
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                queue.add(
                    Track(
                        id = item.optString("id", "remote:$index"),
                        title = item.optString("title", "Pista desconocida"),
                        artist = item.optString("artist"),
                        album = "",
                        durationMs = item.optLong("durationMs", 0L),
                        artworkUrl = item.optString("artwork").takeIf { it.isNotBlank() && it != "null" },
                        streamUrl = "",
                        sourceType = AudioSourceType.YOUTUBE
                    )
                )
            }
        }

        val repeat = json.optString("repeat", "OFF")
        // Un índice fuera de la cola deja el mando sin canción marcada y el salto falla.
        val rawIndex = json.optInt("queueIndex", -1)
        val queueIndex = if (queue.isEmpty()) -1 else rawIndex.coerceIn(0, queue.lastIndex)

        return RemoteStatus(
            state = PlayerState(
                currentTrack = current,
                isPlaying = playing,
                currentPositionMs = positionMs,
                durationMs = durationMs,
                queue = queue,
                queueIndex = queueIndex,
                isShuffle = json.optBoolean("shuffle", false),
                repeatMode = repeatMode(repeat)
            ),
            volume = json.optDouble("volume", 0.8).toFloat().coerceIn(0f, 1f),
            repeat = repeat.trim().uppercase().ifBlank { "OFF" }
        )
    }
}
