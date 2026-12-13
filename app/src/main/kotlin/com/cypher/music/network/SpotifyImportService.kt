package com.cypher.music.network

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class SpotifyTrackRef(
    val title: String,
    val artist: String,
    val durationMs: Long,
    val spotifyUri: String?,
    /** False when Spotify itself says the song cannot be played in this country. */
    val isPlayable: Boolean = true
)

data class SpotifyPlaylistSummary(
    val id: String,
    val name: String,
    val ownerName: String? = null,
    val coverUrl: String? = null,
    val trackCount: Int = 0
)

data class SpotifyPlaylistRef(
    val id: String,
    val name: String,
    val owner: String? = null,
    val coverUrl: String? = null,
    val tracks: List<SpotifyTrackRef> = emptyList(),
    /**
     * True when Spotify published only its first 50 songs. The public page carries no
     * more, so the screen must say so instead of pretending the list is complete.
     */
    val truncated: Boolean = false
)

/**
 * Reads a public Spotify playlist without requiring a Spotify account.
 *
 * It fetches the public embed page and parses the `__NEXT_DATA__` payload that Spotify
 * ships for it, so users coming from Spotify can paste their playlist link and keep
 * listening. Private playlists and Liked Songs are not exposed publicly; for those,
 * use the CSV/JSON/ZIP import instead.
 */
object SpotifyImportService {
    private const val TAG = "SpotifyImport"
    const val IMPORT_DESCRIPTION = "Importada desde Spotify"

    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; K) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/128.0.0.0 Mobile Safari/537.36"

    private val client = com.cypher.music.network.streaming.YouTubeHttp.sharedClient.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .build()

    private val PLAYLIST_PATH = Regex("(?:playlist[:/])([A-Za-z0-9]{16,40})")
    private val RAW_ID = Regex("^[A-Za-z0-9]{22}$")

    /** Accepts share links, `spotify:playlist:` URIs and raw playlist ids. */
    fun parsePlaylistId(input: String): String? {
        val value = input.trim()
        if (value.isEmpty()) return null
        val fromPath = PLAYLIST_PATH.find(value)?.groupValues?.getOrNull(1)
            ?.substringBefore("?")
            ?.substringBefore("&")
            ?.trim()
        if (!fromPath.isNullOrBlank()) return fromPath
        return value.takeIf { RAW_ID.matches(it) }
    }

    suspend fun fetchPlaylist(input: String): Result<SpotifyPlaylistRef> = withContext(Dispatchers.IO) {
        val id = parsePlaylistId(input)
            ?: return@withContext Result.failure(
                IllegalArgumentException(
                    "Pega un enlace de playlist de Spotify (open.spotify.com/playlist/…) o su URI."
                )
            )

        try {
            val request = Request.Builder()
                .url("https://open.spotify.com/embed/playlist/$id")
                .header("User-Agent", USER_AGENT)
                .header("Accept-Language", "es-ES,es;q=0.9,en;q=0.8")
                .get()
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@use Result.failure<SpotifyPlaylistRef>(
                        IllegalStateException(
                            "Spotify respondió ${response.code}. Comprueba que la playlist sea pública."
                        )
                    )
                }
                val html = response.body?.string().orEmpty()
                val playlist = parseEmbed(html, id)
                if (playlist == null || playlist.tracks.isEmpty()) {
                    Result.failure(
                        IllegalStateException(
                            "No se pudieron leer las canciones. La playlist debe ser pública y tener al menos una canción."
                        )
                    )
                } else {
                    Result.success(playlist)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "fetchPlaylist failed: ${e.message}")
            Result.failure(IllegalStateException("No se pudo conectar con Spotify: ${e.message}", e))
        }
    }

    /**
     * Songs the public embed page ships at most. A longer playlist is cut here by
     * Spotify, not by Cypher: the CSV/JSON export is the only complete source.
     */
    const val EMBED_TRACK_LIMIT = 50

    /** Pure parser so the embed payload can be unit-tested without network access. */
    internal fun parseEmbed(html: String, fallbackId: String): SpotifyPlaylistRef? {
        val markerIndex = html.indexOf("id=\"__NEXT_DATA__\"")
        if (markerIndex < 0) return null
        val jsonStart = html.indexOf('>', markerIndex).takeIf { it > markerIndex }?.plus(1) ?: return null
        val jsonEnd = html.indexOf("</script>", jsonStart).takeIf { it > jsonStart } ?: return null

        return try {
            val root = JSONObject(html.substring(jsonStart, jsonEnd))
            val entity = root.optJSONObject("props")
                ?.optJSONObject("pageProps")
                ?.optJSONObject("state")
                ?.optJSONObject("data")
                ?.optJSONObject("entity") ?: return null

            // The embed page has shipped `trackList` for years; a newer shape wraps the
            // same songs in `tracks.items`. Both are read so a layout change does not
            // turn into an import that finds zero songs.
            val trackList = entity.optJSONArray("trackList")
                ?: entity.optJSONObject("tracks")?.optJSONArray("items")
                ?: entity.optJSONArray("tracks")
                ?: entity.optJSONArray("items")
                ?: return null
            val tracks = buildList {
                for (i in 0 until trackList.length()) {
                    val item = trackList.optJSONObject(i) ?: continue
                    val title = item.optString("title").trim()
                        .ifBlank { item.optString("name").trim() }
                    if (title.isEmpty()) continue
                    add(
                        SpotifyTrackRef(
                            title = title,
                            artist = artistsOf(item),
                            durationMs = item.optLong("duration", 0L)
                                .takeIf { it > 0 } ?: item.optLong("duration_ms", 0L),
                            spotifyUri = item.optString("uri").takeIf { it.isNotBlank() }
                                ?: item.optString("id").takeIf { it.isNotBlank() }?.let { "spotify:track:$it" },
                            isPlayable = !item.has("isPlayable") || item.optBoolean("isPlayable", true)
                        )
                    )
                }
            }

            val declared = entity.optInt("trackCount", 0).takeIf { it > 0 }
                ?: entity.optInt("totalCount", 0)
            val truncated = declared > tracks.size ||
                (declared == 0 && trackList.length() >= EMBED_TRACK_LIMIT)

            val sources = entity.optJSONObject("coverArt")?.optJSONArray("sources")
            SpotifyPlaylistRef(
                id = fallbackId,
                name = entity.optString("name").ifBlank { entity.optString("title") }
                    .ifBlank { "Playlist de Spotify" },
                owner = entity.optString("subtitle").trim()
                    .takeIf { it.isNotBlank() && !it.equals("Spotify", ignoreCase = true) },
                coverUrl = sources?.optJSONObject(0)?.optString("url")?.takeIf { it.isNotBlank() },
                tracks = tracks,
                truncated = truncated
            )
        } catch (e: Exception) {
            Log.w(TAG, "parseEmbed failed: ${e.message}")
            null
        }
    }

    /** "subtitle", a `subtitle.runs` list or an `artists` array: the same name in three shapes. */
    private fun artistsOf(item: JSONObject): String {
        val subtitle = item.optString("subtitle").trim()
        if (subtitle.isNotEmpty()) return subtitle

        item.optJSONObject("subtitle")?.optJSONArray("runs")?.let { runs ->
            val names = buildList {
                for (i in 0 until runs.length()) {
                    runs.optJSONObject(i)?.optString("text")?.trim()
                        ?.takeIf { it.isNotEmpty() }?.let(::add)
                }
            }
            if (names.isNotEmpty()) return names.joinToString(", ")
        }

        item.optJSONArray("artists")?.let { artists ->
            val names = buildList {
                for (i in 0 until artists.length()) {
                    val entry = artists.optJSONObject(i)
                    (entry?.optString("name") ?: artists.optString(i)).trim()
                        .takeIf { it.isNotEmpty() }?.let(::add)
                }
            }
            if (names.isNotEmpty()) return names.joinToString(", ")
        }

        return "Artista desconocido"
    }
}
