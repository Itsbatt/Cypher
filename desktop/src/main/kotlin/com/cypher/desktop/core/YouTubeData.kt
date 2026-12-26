package com.cypher.desktop.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder

/** A playlist that belongs to the signed-in Google account. */
data class YouTubePlaylistSummary(
    val id: String,
    val title: String,
    val description: String = "",
    val cover: String? = null,
    val itemCount: Int = 0,
    val channel: String = "",
    /** True for the account's "liked music" list, which has no own metadata. */
    val isLiked: Boolean = false
)

data class YouTubePage<T>(val items: List<T> = emptyList(), val nextPageToken: String? = null)

class YouTubeApiException(
    val status: Int,
    val reason: String?,
    message: String
) : Exception(message)

/**
 * Official YouTube Data API v3 client for the user's own playlists.
 *
 * This is the Desktop counterpart of Android's InnerTube call: the same Google account,
 * the same playlists, but through a documented endpoint and an OAuth bearer token. It
 * never reads cookies, never stores the token on disk and never uses an API key.
 *
 * Pagination is walked to the end of every list (bounded only against a broken token)
 * and every page reports progress, so a 200-song playlist shows movement instead of a
 * frozen window. Transient 5xx answers are retried once; a 401 is reported as a dead
 * session so the caller can ask for consent again instead of showing an empty library.
 */
object YouTubeData {

    private const val BASE = "https://www.googleapis.com/youtube/v3"
    private val json = Json { ignoreUnknownKeys = true }

    /** Title used for the account's liked songs, the same one Android shows. */
    const val LIKED_TITLE = "Canciones que te gustan"

    /** Injected in tests so no network is needed. */
    internal var transport: (url: String, token: String) -> String = ::httpGet

    fun playlistsPage(accessToken: String, pageToken: String? = null): YouTubePage<YouTubePlaylistSummary> {
        val url = buildString {
            append("$BASE/playlists?part=snippet,contentDetails&mine=true&maxResults=50")
            if (!pageToken.isNullOrBlank()) append("&pageToken=").append(URLEncoder.encode(pageToken, "UTF-8"))
        }
        return parsePlaylists(fetch(url, accessToken))
    }

    fun itemsPage(accessToken: String, playlistId: String, pageToken: String? = null): YouTubePage<MusicHit> {
        val url = buildString {
            append("$BASE/playlistItems?part=snippet,contentDetails&maxResults=50&playlistId=")
            append(URLEncoder.encode(playlistId, "UTF-8"))
            if (!pageToken.isNullOrBlank()) append("&pageToken=").append(URLEncoder.encode(pageToken, "UTF-8"))
        }
        return parseItems(fetch(url, accessToken))
    }

    /** The id of the account's liked-music playlist, as `channels?part=contentDetails` reports it. */
    fun likedPlaylistId(accessToken: String): String? =
        parseLikedId(fetch("$BASE/channels?part=contentDetails&mine=true", accessToken))

    /**
     * Every playlist of the account, plus the liked songs list when Google exposes it.
     *
     * [onPage] receives the playlists loaded so far, so the screen can count while it
     * waits. The liked list is never allowed to break the sync: if Google refuses it,
     * the rest of the library still loads.
     */
    fun allPlaylists(
        accessToken: String,
        maxPages: Int = 40,
        includeLiked: Boolean = true,
        onPage: (loaded: Int) -> Unit = {}
    ): List<YouTubePlaylistSummary> {
        val result = mutableListOf<YouTubePlaylistSummary>()
        var token: String? = null
        var pages = 0
        val seenTokens = HashSet<String>()
        do {
            val page = playlistsPage(accessToken, token)
            result += page.items
            onPage(result.size)
            token = nextToken(page.nextPageToken, seenTokens)
            pages++
        } while (token != null && pages < maxPages)

        val playlists = result.distinctBy { it.id }.toMutableList()
        if (includeLiked) {
            val liked = runCatching { likedPlaylistId(accessToken) }.getOrNull()
            if (liked != null && playlists.none { it.id == liked }) {
                playlists.add(
                    0,
                    YouTubePlaylistSummary(
                        id = liked,
                        title = LIKED_TITLE,
                        description = "Tus canciones con «Me gusta» en YouTube Music",
                        isLiked = true
                    )
                )
            }
        }
        return playlists
    }

    /**
     * Every song of one playlist, in the order YouTube returns it.
     *
     * A song that YouTube no longer serves is kept with `available = false` instead of
     * being dropped: the playlist then shows its real size and the user sees what is
     * missing instead of a shorter list that looks complete.
     */
    fun allItems(
        accessToken: String,
        playlistId: String,
        maxPages: Int = 80,
        onPage: (loaded: Int) -> Unit = {}
    ): List<MusicHit> {
        val result = mutableListOf<MusicHit>()
        var token: String? = null
        var pages = 0
        val seenTokens = HashSet<String>()
        do {
            val page = itemsPage(accessToken, playlistId, token)
            result += page.items
            onPage(result.size)
            token = nextToken(page.nextPageToken, seenTokens)
            pages++
        } while (token != null && pages < maxPages)
        return result
            .filter { it.videoId.isNotBlank() }
            .distinctBy { it.videoId }
    }

    fun parseLikedId(raw: String): String? {
        val root = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        val first = (root["items"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        val related = (first["contentDetails"] as? JsonObject)
            ?.get("relatedPlaylists") as? JsonObject ?: return null
        return text(related, "likes")?.takeIf { it.isNotBlank() }
    }

    fun parsePlaylists(raw: String): YouTubePage<YouTubePlaylistSummary> {
        val root = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
            ?: return YouTubePage()
        val items = (root["items"] as? JsonArray).orEmpty().mapNotNull { element ->
            val entry = element as? JsonObject ?: return@mapNotNull null
            val id = text(entry, "id") ?: return@mapNotNull null
            val snippet = entry["snippet"] as? JsonObject ?: JsonObject(emptyMap())
            val title = text(snippet, "title")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val count = (entry["contentDetails"] as? JsonObject)
                ?.get("itemCount")?.jsonPrimitive?.longOrNull?.toInt() ?: 0
            YouTubePlaylistSummary(
                id = id,
                title = title,
                description = text(snippet, "description").orEmpty(),
                cover = thumbnail(snippet),
                itemCount = count,
                channel = text(snippet, "channelTitle").orEmpty()
            )
        }
        return YouTubePage(items, text(root, "nextPageToken")?.takeIf { it.isNotBlank() })
    }

    fun parseItems(raw: String): YouTubePage<MusicHit> {
        val root = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
            ?: return YouTubePage()
        val items = (root["items"] as? JsonArray).orEmpty().mapNotNull { element ->
            val entry = element as? JsonObject ?: return@mapNotNull null
            val snippet = entry["snippet"] as? JsonObject ?: return@mapNotNull null
            val videoId = (snippet["resourceId"] as? JsonObject)?.let { text(it, "videoId") }
                ?: (entry["contentDetails"] as? JsonObject)?.let { text(it, "videoId") }
                ?: return@mapNotNull null
            if (videoId.length != 11) return@mapNotNull null
            val rawTitle = text(snippet, "title")?.trim().orEmpty()
            val removed = rawTitle.equals("Deleted video", ignoreCase = true) ||
                rawTitle.equals("Private video", ignoreCase = true) ||
                rawTitle.equals("Video unavailable", ignoreCase = true)
            val title = rawTitle.ifBlank { "Canción no disponible" }
            val artist = listOf("videoOwnerChannelTitle", "channelTitle")
                .mapNotNull { text(snippet, it)?.takeIf { value -> value.isNotBlank() } }
                .firstOrNull().orEmpty()
                .removeSuffix(" - Topic")
                .takeUnless { removed }.orEmpty()
            MusicHit(
                videoId = videoId,
                title = title,
                artist = artist,
                durationMs = 0,
                thumbnail = thumbnail(snippet) ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
                available = !removed
            )
        }
        return YouTubePage(items, text(root, "nextPageToken")?.takeIf { it.isNotBlank() })
    }

    /** Turns an API page into the same list the link reader produces. */
    fun toMusicList(summary: YouTubePlaylistSummary, hits: List<MusicHit>): YouTubeMusic.MusicList =
        YouTubeMusic.MusicList(
            title = summary.title,
            hits = hits,
            description = summary.description,
            cover = summary.cover ?: hits.firstNotNullOfOrNull { it.thumbnail },
            sourceKey = "yt:${summary.id}"
        )

    /** Ends the walk when the API repeats a token; a duplicate would loop forever. */
    private fun nextToken(raw: String?, seen: MutableSet<String>): String? {
        val token = raw?.takeIf { it.isNotBlank() } ?: return null
        return if (seen.add(token)) token else null
    }

    /** One retry on a 5xx; anything else (401, 403, quota) reaches the caller at once. */
    private fun fetch(url: String, token: String): String {
        var lastFailure: YouTubeApiException? = null
        for (attempt in 0 until 2) {
            try {
                return transport(url, token)
            } catch (error: YouTubeApiException) {
                lastFailure = error
                if (error.status !in 500..599) throw error
                Thread.sleep(300L * (attempt + 1))
            }
        }
        throw lastFailure ?: YouTubeApiException(0, null, "YouTube Data no respondió.")
    }

    private fun text(entry: JsonObject, key: String): String? =
        (entry[key] as? JsonPrimitive)?.contentOrNull

    private fun thumbnail(snippet: JsonObject): String? {
        val thumbs = snippet["thumbnails"] as? JsonObject ?: return null
        return listOf("maxres", "standard", "high", "medium", "default")
            .firstNotNullOfOrNull { key ->
                (thumbs[key] as? JsonObject)?.let { text(it, "url") }
            }
    }

    private val httpClient by lazy {
        java.net.http.HttpClient.newBuilder()
            .connectTimeout(java.time.Duration.ofSeconds(15))
            .build()
    }

    private fun httpGet(url: String, token: String): String {
        val req = java.net.http.HttpRequest.newBuilder()
            .uri(URI(url))
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json")
            .timeout(java.time.Duration.ofSeconds(20))
            .GET()
            .build()
        val response = httpClient.send(req, java.net.http.HttpResponse.BodyHandlers.ofString(Charsets.UTF_8))
        val status = response.statusCode()
        val body = response.body().orEmpty()
        if (status !in 200..299) throw apiError(status, body)
        return body
    }

    fun apiError(status: Int, raw: String): YouTubeApiException {
        val error = runCatching { json.parseToJsonElement(raw).jsonObject["error"] as? JsonObject }.getOrNull()
        val reason = error?.let { body ->
            (body["errors"] as? JsonArray)?.firstOrNull()?.let { item ->
                ((item as? JsonObject)?.get("reason") as? JsonPrimitive)?.contentOrNull
            }
        }
        val detail = error?.let { text(it, "message") }.orEmpty()
        val friendly = when {
            status == 401 -> "La sesión de Google caducó. Vuelve a conectar la cuenta."
            reason == "accessNotConfigured" ->
                "La API de YouTube Data no está habilitada en el proyecto OAuth. " +
                    "Actívala en Google Cloud y vuelve a iniciar sesión."
            reason == "insufficientPermissions" || reason == "forbidden" ->
                "La cuenta no concedió el permiso de YouTube. Vuelve a iniciar sesión y acepta el acceso."
            reason == "quotaExceeded" ->
                "Se agotó la cuota diaria de la API de YouTube Data."
            status == 403 -> "Google rechazó la petición (403${reason?.let { ": $it" } ?: ""})."
            else -> "YouTube Data respondió $status${reason?.let { " ($it)" } ?: ""}."
        }
        return YouTubeApiException(status, reason, if (detail.isBlank()) friendly else "$friendly $detail")
    }
}
