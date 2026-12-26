package com.cypher.desktop.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

data class YouTubeArtistHit(
    val browseId: String,
    val name: String,
    val subtitle: String = "",
    val thumbnailUrl: String? = null
)

data class YouTubeArtistRelease(
    val browseId: String,
    val title: String,
    val subtitle: String = "",
    val thumbnailUrl: String? = null
)

data class YouTubeAlbumDetail(
    val browseId: String,
    val title: String,
    val artist: String,
    val subtitle: String = "",
    val thumbnailUrl: String? = null,
    val tracks: List<MusicHit> = emptyList()
)

data class YouTubeArtistProfile(
    val browseId: String,
    val name: String,
    val subscribers: String? = null,
    val monthlyListeners: String? = null,
    val description: String? = null,
    val thumbnailUrl: String? = null,
    val topSongs: List<MusicHit> = emptyList(),
    val albums: List<YouTubeArtistRelease> = emptyList(),
    val singles: List<YouTubeArtistRelease> = emptyList(),
    val relatedArtists: List<YouTubeArtistHit> = emptyList()
)

/**
 * Queries YouTube Music's InnerTube endpoints (`search` + `browse`) to resolve
 * real artist profiles (monthly listeners, subscribers, bio, top songs and releases).
 */
object YouTubeArtistClient {

    private const val SEARCH_URL = "https://music.youtube.com/youtubei/v1/search?prettyPrint=false"
    private const val BROWSE_URL = "https://music.youtube.com/youtubei/v1/browse?prettyPrint=false"
    private const val PLAYER_URL = "https://music.youtube.com/youtubei/v1/player?prettyPrint=false"
    private const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val http = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .build()

    private class LruMap<K, V>(private val maxEntries: Int) {
        private val map = object : LinkedHashMap<K, V>(32, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean = size > maxEntries
        }
        @Synchronized operator fun get(key: K): V? = map[key]
        @Synchronized operator fun set(key: K, value: V) { map[key] = value }
    }

    private val searchCache = LruMap<String, List<YouTubeArtistHit>>(64)
    private val profileCache = LruMap<String, YouTubeArtistProfile>(64)
    private val albumCache = LruMap<String, YouTubeAlbumDetail>(64)
    private val durationCache = LruMap<String, Long>(256)

    suspend fun searchArtists(query: String, limit: Int = 5): List<YouTubeArtistHit> = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.length < 2) return@withContext emptyList()
        searchCache[clean.lowercase()]?.let { return@withContext it.take(limit) }

        val body = buildString {
            append("""{"context":{"client":{"clientName":"WEB_REMIX","clientVersion":"1.20240401.01.00","hl":"es","gl":"ES"}},"params":"EgWKAQIgAWoSEAUQChAEEAMQCRAQEBUQDhAR","query":""")
            append(JsonPrimitive(clean).toString())
            append("}")
        }
        val root = postJson(SEARCH_URL, body) ?: return@withContext emptyList()
        val results = mutableListOf<YouTubeArtistHit>()
        collectArtistHits(root, results)
        val deduped = results.distinctBy { it.browseId }.take(limit)
        if (deduped.isNotEmpty()) searchCache[clean.lowercase()] = deduped
        deduped
    }

    suspend fun fetchProfile(artistName: String, browseIdHint: String? = null): YouTubeArtistProfile? =
        withContext(Dispatchers.IO) {
            val resolvedId = browseIdHint?.takeIf { it.startsWith("UC") }
                ?: searchArtists(artistName, limit = 3).firstOrNull()?.browseId
                ?: return@withContext null

            profileCache[resolvedId]?.let { return@withContext it }

            val body = """{"context":{"client":{"clientName":"WEB_REMIX","clientVersion":"1.20240401.01.00","hl":"es","gl":"ES"}},"browseId":"$resolvedId"}"""
            val root = postJson(BROWSE_URL, body) ?: return@withContext null
            val rawProfile = parseArtistProfile(resolvedId, artistName, root) ?: return@withContext null
            val enrichedSongs = if (rawProfile.topSongs.any { it.durationMs <= 0L }) {
                coroutineScope {
                    rawProfile.topSongs.map { hit ->
                        async {
                            if (hit.durationMs > 0L) hit
                            else {
                                val dur = fetchDurationMs(hit.videoId)
                                if (dur > 0L) hit.copy(durationMs = dur) else hit
                            }
                        }
                    }.awaitAll()
                }
            } else {
                rawProfile.topSongs
            }
            val profile = rawProfile.copy(topSongs = enrichedSongs)
            profileCache[resolvedId] = profile
            profile
        }

    private fun fetchDurationMs(videoId: String): Long {
        if (videoId.isBlank()) return 0L
        durationCache[videoId]?.let { return it }
        val body = """{"context":{"client":{"clientName":"WEB_REMIX","clientVersion":"1.20240401.01.00","hl":"es","gl":"ES"}},"videoId":${JsonPrimitive(videoId)}}"""
        val root = postJson(PLAYER_URL, body) ?: return 0L
        val seconds = root["videoDetails"]?.objOrNull()?.str("lengthSeconds")?.toLongOrNull() ?: 0L
        val ms = if (seconds > 0L) seconds * 1000L else 0L
        if (ms > 0L) durationCache[videoId] = ms
        return ms
    }

    suspend fun fetchAlbum(
        browseId: String,
        fallbackTitle: String = "",
        fallbackArtist: String = "",
        fallbackThumb: String? = null
    ): YouTubeAlbumDetail? = withContext(Dispatchers.IO) {
        if (browseId.isBlank()) return@withContext null
        albumCache[browseId]?.let { return@withContext it }

        val body = """{"context":{"client":{"clientName":"WEB_REMIX","clientVersion":"1.20240401.01.00","hl":"es","gl":"ES"}},"browseId":${JsonPrimitive(browseId)}}"""
        val root = postJson(BROWSE_URL, body) ?: return@withContext null
        val detail = parseAlbumDetail(browseId, fallbackTitle, fallbackArtist, fallbackThumb, root)
            ?: return@withContext null
        if (detail.tracks.isNotEmpty()) {
            albumCache[browseId] = detail
        }
        detail
    }

    private fun parseAlbumDetail(
        browseId: String,
        fallbackTitle: String,
        fallbackArtist: String,
        fallbackThumb: String?,
        root: JsonObject
    ): YouTubeAlbumDetail? {
        var headerTitle = fallbackTitle
        var headerArtist = fallbackArtist
        var headerSubtitle = ""
        var headerThumb = fallbackThumb?.let { upgradeThumbUrl(it) }

        val twoCol = root["contents"]?.objOrNull()?.get("twoColumnBrowseResultsRenderer")?.objOrNull()
        val primarySection = twoCol?.get("tabs")?.arrOrNull()?.firstOrNull()?.objOrNull()
            ?.get("tabRenderer")?.objOrNull()
            ?.get("content")?.objOrNull()
            ?.get("sectionListRenderer")?.objOrNull()
            ?.get("contents")?.arrOrNull()

        val header = primarySection?.firstOrNull()?.objOrNull()?.get("musicResponsiveHeaderRenderer")?.objOrNull()
            ?: root["header"]?.objOrNull()?.get("musicDetailHeaderRenderer")?.objOrNull()
        if (header != null) {
            header["title"]?.runsText()?.takeIf { it.isNotBlank() }?.let { headerTitle = it }
            header["straplineTextOne"]?.runsText()?.takeIf { it.isNotBlank() }?.let { headerArtist = it }
            header["subtitle"]?.runsText()?.takeIf { it.isNotBlank() }?.let { headerSubtitle = it }
            header["thumbnail"]?.lastThumbUrl()?.let { headerThumb = it }
        }

        val tracks = mutableListOf<MusicHit>()
        val secondarySections = twoCol?.get("secondaryContents")?.objOrNull()
            ?.get("sectionListRenderer")?.objOrNull()
            ?.get("contents")?.arrOrNull()
            ?: root["contents"]?.objOrNull()
                ?.get("singleColumnBrowseResultsRenderer")?.objOrNull()
                ?.get("tabs")?.arrOrNull()?.firstOrNull()?.objOrNull()
                ?.get("tabRenderer")?.objOrNull()
                ?.get("content")?.objOrNull()
                ?.get("sectionListRenderer")?.objOrNull()
                ?.get("contents")?.arrOrNull()

        secondarySections.orEmpty().forEach { sec ->
            val shelf = sec.objOrNull()?.get("musicShelfRenderer")?.objOrNull() ?: return@forEach
            shelf["contents"]?.arrOrNull().orEmpty().forEach { item ->
                val r = item.objOrNull()?.get("musicResponsiveListItemRenderer")?.objOrNull() ?: return@forEach
                val videoId = r["playlistItemData"]?.objOrNull()?.str("videoId").orEmpty()
                    .ifBlank {
                        r["overlay"]?.objOrNull()
                            ?.get("musicItemThumbnailOverlayRenderer")?.objOrNull()
                            ?.get("content")?.objOrNull()
                            ?.get("musicPlayButtonRenderer")?.objOrNull()
                            ?.get("playNavigationEndpoint")?.objOrNull()
                            ?.get("watchEndpoint")?.objOrNull()
                            ?.str("videoId").orEmpty()
                    }
                if (videoId.isBlank()) return@forEach
                val cols = r["flexColumns"]?.arrOrNull().orEmpty()
                val title = cols.getOrNull(0)?.objOrNull()
                    ?.get("musicResponsiveListItemFlexColumnRenderer")?.objOrNull()
                    ?.get("text")?.runsText().orEmpty()
                if (title.isBlank()) return@forEach
                val trackArtist = cols.getOrNull(1)?.objOrNull()
                    ?.get("musicResponsiveListItemFlexColumnRenderer")?.objOrNull()
                    ?.get("text")?.runsText()
                    ?.takeIf { it.isNotBlank() && !it.all { ch -> ch.isDigit() || ch == ' ' || ch == '·' || ch == ':' || ch == 'K' || ch == 'M' } }
                    ?: headerArtist.ifBlank { "YouTube Music" }
                val durText = r["fixedColumns"]?.arrOrNull()?.firstOrNull()?.objOrNull()
                    ?.get("musicResponsiveListItemFixedColumnRenderer")?.objOrNull()
                    ?.get("text")?.runsText().orEmpty()
                val durationMs = parseDurationMs(durText)
                val thumb = r["thumbnail"]?.lastThumbUrl() ?: headerThumb
                tracks += MusicHit(
                    videoId = videoId,
                    title = title,
                    artist = trackArtist,
                    durationMs = durationMs,
                    thumbnail = thumb
                )
            }
        }

        return YouTubeAlbumDetail(
            browseId = browseId,
            title = headerTitle.ifBlank { "Álbum" },
            artist = headerArtist,
            subtitle = headerSubtitle,
            thumbnailUrl = headerThumb,
            tracks = tracks
        )
    }

    private fun parseDurationMs(text: String): Long {
        val parts = text.trim().split(':').mapNotNull { it.toLongOrNull() }
        return when (parts.size) {
            2 -> (parts[0] * 60 + parts[1]) * 1000L
            3 -> (parts[0] * 3600 + parts[1] * 60 + parts[2]) * 1000L
            else -> 0L
        }
    }

    private fun postJson(url: String, body: String): JsonObject? = runCatching {
        val req = HttpRequest.newBuilder(URI.create(url))
            .header("Content-Type", "application/json; charset=utf-8")
            .header("User-Agent", USER_AGENT)
            .header("Origin", "https://music.youtube.com")
            .timeout(Duration.ofSeconds(12))
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build()
        val resp = http.send(req, HttpResponse.BodyHandlers.ofString(Charsets.UTF_8))
        if (resp.statusCode() !in 200..299) return@runCatching null
        json.parseToJsonElement(resp.body()) as? JsonObject
    }.getOrNull()

    private fun collectArtistHits(el: JsonElement, out: MutableList<YouTubeArtistHit>) {
        when (el) {
            is JsonObject -> {
                val renderer = el["musicResponsiveListItemRenderer"] as? JsonObject
                if (renderer != null) {
                    val browseEndpoint = renderer["navigationEndpoint"]?.objOrNull()
                        ?.get("browseEndpoint")?.objOrNull()
                    val browseId = browseEndpoint?.str("browseId")
                    val pageType = browseEndpoint?.get("browseEndpointContextSupportedConfigs")?.objOrNull()
                        ?.get("browseEndpointContextMusicConfig")?.objOrNull()
                        ?.str("pageType")
                    if (browseId != null && browseId.startsWith("UC") && pageType == "MUSIC_PAGE_TYPE_ARTIST") {
                        val cols = renderer["flexColumns"]?.arrOrNull().orEmpty()
                        val name = cols.getOrNull(0)?.objOrNull()
                            ?.get("musicResponsiveListItemFlexColumnRenderer")?.objOrNull()
                            ?.get("text")?.runsText().orEmpty()
                        val subtitle = cols.getOrNull(1)?.objOrNull()
                            ?.get("musicResponsiveListItemFlexColumnRenderer")?.objOrNull()
                            ?.get("text")?.runsText().orEmpty()
                        val thumb = renderer["thumbnail"]?.lastThumbUrl()
                        if (name.isNotBlank()) {
                            out += YouTubeArtistHit(browseId, name, subtitle, thumb)
                        }
                    }
                }
                el.values.forEach { collectArtistHits(it, out) }
            }
            is JsonArray -> el.forEach { collectArtistHits(it, out) }
            else -> Unit
        }
    }

    private fun parseArtistProfile(browseId: String, fallbackName: String, root: JsonObject): YouTubeArtistProfile? {
        val headerObj = root["header"]?.objOrNull()
        val immersive = headerObj?.get("musicImmersiveHeaderRenderer")?.objOrNull()
        val visual = headerObj?.get("musicVisualHeaderRenderer")?.objOrNull()
        val detail = immersive ?: visual

        val name = detail?.get("title")?.runsText()?.takeIf { it.isNotBlank() } ?: fallbackName
        val subscribers = detail?.get("subscriptionButton")?.objOrNull()
            ?.get("subscribeButtonRenderer")?.objOrNull()
            ?.get("subscriberCountText")?.runsText()?.takeIf { it.isNotBlank() }
        val monthly = detail?.get("monthlyListenerCount")?.runsText()?.takeIf { it.isNotBlank() }
        val desc = detail?.get("description")?.runsText()?.takeIf { it.isNotBlank() }
        val thumb = detail?.get("thumbnail")?.lastThumbUrl()
            ?: detail?.get("foregroundThumbnail")?.lastThumbUrl()

        val sections = root["contents"]?.objOrNull()
            ?.get("singleColumnBrowseResultsRenderer")?.objOrNull()
            ?.get("tabs")?.arrOrNull()?.firstOrNull()?.objOrNull()
            ?.get("tabRenderer")?.objOrNull()
            ?.get("content")?.objOrNull()
            ?.get("sectionListRenderer")?.objOrNull()
            ?.get("contents")?.arrOrNull().orEmpty()

        val topSongs = mutableListOf<MusicHit>()
        val albums = mutableListOf<YouTubeArtistRelease>()
        val singles = mutableListOf<YouTubeArtistRelease>()
        val relatedArtists = mutableListOf<YouTubeArtistHit>()

        for (sec in sections) {
            val secObj = sec.objOrNull() ?: continue
            val shelf = secObj["musicShelfRenderer"]?.objOrNull()
            if (shelf != null) {
                val items = shelf["contents"]?.arrOrNull().orEmpty()
                items.forEach { item ->
                    val r = item.objOrNull()?.get("musicResponsiveListItemRenderer")?.objOrNull() ?: return@forEach
                    val videoId = r["playlistItemData"]?.objOrNull()?.str("videoId") ?: return@forEach
                    val cols = r["flexColumns"]?.arrOrNull().orEmpty()
                    val title = cols.getOrNull(0)?.objOrNull()
                        ?.get("musicResponsiveListItemFlexColumnRenderer")?.objOrNull()
                        ?.get("text")?.runsText().orEmpty()
                    val artistLine = cols.getOrNull(1)?.objOrNull()
                        ?.get("musicResponsiveListItemFlexColumnRenderer")?.objOrNull()
                        ?.get("text")?.runsText()?.takeIf { it.isNotBlank() } ?: name
                    val songThumb = r["thumbnail"]?.lastThumbUrl()
                    val durText = r["fixedColumns"]?.arrOrNull()?.firstOrNull()?.objOrNull()
                        ?.get("musicResponsiveListItemFixedColumnRenderer")?.objOrNull()
                        ?.get("text")?.runsText().orEmpty()
                    val parsedDurMs = parseDurationMs(durText)
                    if (videoId.isNotBlank() && title.isNotBlank()) {
                        topSongs += MusicHit(videoId, title, artistLine, parsedDurMs, songThumb)
                    }
                }
            }

            val carousel = secObj["musicCarouselShelfRenderer"]?.objOrNull()
            if (carousel != null) {
                val cTitle = carousel["header"]?.objOrNull()
                    ?.get("musicCarouselShelfBasicHeaderRenderer")?.objOrNull()
                    ?.get("title")?.runsText().orEmpty().lowercase()
                val isAlbum = cTitle.contains("álbum") || cTitle.contains("album")
                val isSingle = cTitle.contains("single") || cTitle.contains("ep")
                val isRelated = cTitle.contains("también te guste") || cTitle.contains("might also like") || cTitle.contains("similar") || cTitle.contains("fans")
                if (isAlbum || isSingle || isRelated) {
                    val items = carousel["contents"]?.arrOrNull().orEmpty()
                    items.forEach { item ->
                        val twoRow = item.objOrNull()?.get("musicTwoRowItemRenderer")?.objOrNull() ?: return@forEach
                        val relTitle = twoRow["title"]?.runsText().orEmpty()
                        val relSub = twoRow["subtitle"]?.runsText().orEmpty()
                        val browseEp = twoRow["navigationEndpoint"]?.objOrNull()?.get("browseEndpoint")?.objOrNull()
                        val relId = browseEp?.str("browseId").orEmpty()
                        val relThumb = twoRow["thumbnailRenderer"]?.lastThumbUrl()
                        if (relTitle.isNotBlank()) {
                            if (isRelated) {
                                val pageType = browseEp?.get("browseEndpointContextSupportedConfigs")?.objOrNull()
                                    ?.get("browseEndpointContextMusicConfig")?.objOrNull()
                                    ?.str("pageType")
                                if (relId.startsWith("UC") && pageType == "MUSIC_PAGE_TYPE_ARTIST") {
                                    relatedArtists += YouTubeArtistHit(relId, relTitle, relSub, relThumb)
                                }
                            } else {
                                val rel = YouTubeArtistRelease(relId, relTitle, relSub, relThumb)
                                if (isAlbum) albums += rel else singles += rel
                            }
                        }
                    }
                }
            }
        }

        return YouTubeArtistProfile(
            browseId = browseId,
            name = name,
            subscribers = subscribers,
            monthlyListeners = monthly,
            description = desc,
            thumbnailUrl = thumb,
            topSongs = topSongs,
            albums = albums,
            singles = singles,
            relatedArtists = relatedArtists.distinctBy { it.browseId }
        )
    }

    private fun JsonElement.objOrNull(): JsonObject? = this as? JsonObject
    private fun JsonElement.arrOrNull(): JsonArray? = this as? JsonArray
    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonElement.runsText(): String {
        val obj = this as? JsonObject ?: return ""
        val runs = obj["runs"] as? JsonArray ?: return obj.str("simpleText").orEmpty()
        return runs.mapNotNull { (it as? JsonObject)?.str("text") }.joinToString("")
    }

    private fun JsonElement.lastThumbUrl(): String? {
        val obj = this as? JsonObject ?: return null
        val thumbs = obj["musicThumbnailRenderer"]?.objOrNull()
            ?.get("thumbnail")?.objOrNull()
            ?.get("thumbnails")?.arrOrNull()
            ?: obj["thumbnail"]?.objOrNull()?.get("thumbnails")?.arrOrNull()
            ?: return null
        val raw = thumbs.lastOrNull()?.objOrNull()?.str("url")?.takeIf { it.isNotBlank() } ?: return null
        return upgradeThumbUrl(raw)
    }

    private fun upgradeThumbUrl(url: String): String {
        val ytMatch = Regex("""https?://i\.ytimg\.com/vi/([A-Za-z0-9_-]{6,})/""").find(url)
        if (ytMatch != null) {
            return "https://i.ytimg.com/vi/${ytMatch.groupValues[1]}/maxresdefault.jpg"
        }
        if (url.contains("googleusercontent.com") || url.contains("ggpht.com")) {
            val base = url.substringBefore("=").trimEnd()
            if (base.isNotEmpty()) return "$base=w1080-h1080-l90-rj"
        }
        return url
    }
}
