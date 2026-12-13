package com.cypher.music.network

import com.cypher.music.model.AudioSourceType
import com.cypher.music.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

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
    val tracks: List<Track> = emptyList()
)

data class YouTubeArtistProfile(
    val browseId: String,
    val name: String,
    val subscribers: String? = null,
    val monthlyListeners: String? = null,
    val description: String? = null,
    val thumbnailUrl: String? = null,
    val topSongs: List<Track> = emptyList(),
    val albums: List<YouTubeArtistRelease> = emptyList(),
    val singles: List<YouTubeArtistRelease> = emptyList(),
    val relatedArtists: List<YouTubeArtistHit> = emptyList()
)

/**
 * Fetches real YouTube Music artist profiles via InnerTube (`search` + `browse`),
 * returning monthly listeners, subscribers, bio, top songs and discography.
 */
object YouTubeArtistClient {

    private const val SEARCH_URL = "https://music.youtube.com/youtubei/v1/search?prettyPrint=false"
    private const val BROWSE_URL = "https://music.youtube.com/youtubei/v1/browse?prettyPrint=false"
    private const val PLAYER_URL = "https://music.youtube.com/youtubei/v1/player?prettyPrint=false"
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val client = com.cypher.music.network.streaming.YouTubeHttp.sharedClient.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    private fun <K, V> lruMap(maxEntries: Int): MutableMap<K, V> =
        java.util.Collections.synchronizedMap(
            object : java.util.LinkedHashMap<K, V>(32, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean =
                    size > maxEntries
            }
        )

    private val searchCache = lruMap<String, List<YouTubeArtistHit>>(100)
    private val profileCache = lruMap<String, YouTubeArtistProfile>(60)
    private val albumCache = lruMap<String, YouTubeAlbumDetail>(80)
    private val durationCache = lruMap<String, Long>(400)

    suspend fun searchArtists(query: String, limit: Int = 5): List<YouTubeArtistHit> = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.length < 2) return@withContext emptyList()
        searchCache[clean.lowercase()]?.let { return@withContext it.take(limit) }

        val body = JSONObject().apply {
            put("context", innerTubeContext())
            put("query", clean)
            put("params", "EgWKAQIgAWoSEAUQChAEEAMQCRAQEBUQDhAR")
        }.toString()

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

            val body = JSONObject().apply {
                put("context", innerTubeContext())
                put("browseId", resolvedId)
            }.toString()

            val root = postJson(BROWSE_URL, body) ?: return@withContext null
            val rawProfile = parseArtistProfile(resolvedId, artistName, root) ?: return@withContext null
            val enrichedSongs = if (rawProfile.topSongs.any { it.durationMs <= 0L }) {
                coroutineScope {
                    rawProfile.topSongs.map { track ->
                        async {
                            if (track.durationMs > 0L) track
                            else {
                                val dur = fetchDurationMs(track.streamUrl)
                                if (dur > 0L) track.copy(durationMs = dur) else track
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
        val body = JSONObject().apply {
            put("context", innerTubeContext())
            put("videoId", videoId)
        }.toString()
        val root = postJson(PLAYER_URL, body) ?: return 0L
        val seconds = root.optJSONObject("videoDetails")?.optString("lengthSeconds")?.toLongOrNull() ?: 0L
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

        val body = JSONObject().apply {
            put("context", innerTubeContext())
            put("browseId", browseId)
        }.toString()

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
        root: JSONObject
    ): YouTubeAlbumDetail? {
        var headerTitle = fallbackTitle
        var headerArtist = fallbackArtist
        var headerSubtitle = ""
        var headerThumb = fallbackThumb?.let { YouTubeArtwork.upgrade(it) ?: it }

        val tabs = root.optJSONObject("contents")
            ?.optJSONObject("twoColumnBrowseResultsRenderer")
            ?.optJSONArray("tabs")
        val primarySection = tabs?.optJSONObject(0)
            ?.optJSONObject("tabRenderer")
            ?.optJSONObject("content")
            ?.optJSONObject("sectionListRenderer")
            ?.optJSONArray("contents")

        val header = primarySection?.optJSONObject(0)?.optJSONObject("musicResponsiveHeaderRenderer")
            ?: root.optJSONObject("header")?.optJSONObject("musicDetailHeaderRenderer")
        if (header != null) {
            header.optJSONObject("title")?.runsText()?.takeIf { it.isNotBlank() }?.let { headerTitle = it }
            header.optJSONObject("straplineTextOne")?.runsText()?.takeIf { it.isNotBlank() }?.let { headerArtist = it }
            header.optJSONObject("subtitle")?.runsText()?.takeIf { it.isNotBlank() }?.let { headerSubtitle = it }
            header.optJSONObject("thumbnail")?.lastThumbUrl()?.let { headerThumb = it }
        }

        val tracks = mutableListOf<Track>()
        val secondarySections = root.optJSONObject("contents")
            ?.optJSONObject("twoColumnBrowseResultsRenderer")
            ?.optJSONObject("secondaryContents")
            ?.optJSONObject("sectionListRenderer")
            ?.optJSONArray("contents")
            ?: root.optJSONObject("contents")
                ?.optJSONObject("singleColumnBrowseResultsRenderer")
                ?.optJSONArray("tabs")?.optJSONObject(0)
                ?.optJSONObject("tabRenderer")
                ?.optJSONObject("content")
                ?.optJSONObject("sectionListRenderer")
                ?.optJSONArray("contents")

        if (secondarySections != null) {
            for (i in 0 until secondarySections.length()) {
                val shelf = secondarySections.optJSONObject(i)?.optJSONObject("musicShelfRenderer") ?: continue
                val items = shelf.optJSONArray("contents") ?: continue
                for (j in 0 until items.length()) {
                    val r = items.optJSONObject(j)?.optJSONObject("musicResponsiveListItemRenderer") ?: continue
                    val videoId = r.optJSONObject("playlistItemData")?.optString("videoId").orEmpty()
                        .ifBlank {
                            r.optJSONObject("overlay")
                                ?.optJSONObject("musicItemThumbnailOverlayRenderer")
                                ?.optJSONObject("content")
                                ?.optJSONObject("musicPlayButtonRenderer")
                                ?.optJSONObject("playNavigationEndpoint")
                                ?.optJSONObject("watchEndpoint")
                                ?.optString("videoId").orEmpty()
                        }
                    if (videoId.isBlank()) continue
                    val cols = r.optJSONArray("flexColumns")
                    val title = cols?.optJSONObject(0)
                        ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                        ?.optJSONObject("text")?.runsText().orEmpty()
                    if (title.isBlank()) continue
                    val trackArtist = cols?.optJSONObject(1)
                        ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                        ?.optJSONObject("text")?.runsText()
                        ?.takeIf { it.isNotBlank() && !it.all { ch -> ch.isDigit() || ch == ' ' || ch == '·' || ch == ':' || ch == 'K' || ch == 'M' } }
                        ?: headerArtist.ifBlank { "YouTube Music" }
                    val durText = r.optJSONArray("fixedColumns")?.optJSONObject(0)
                        ?.optJSONObject("musicResponsiveListItemFixedColumnRenderer")
                        ?.optJSONObject("text")?.runsText().orEmpty()
                    val durationMs = parseDurationMs(durText)
                    val thumb = r.optJSONObject("thumbnail")?.lastThumbUrl() ?: headerThumb
                    tracks += Track(
                        id = "yt_$videoId",
                        title = title,
                        artist = trackArtist,
                        album = headerTitle.ifBlank { "YouTube Music" },
                        durationMs = durationMs,
                        artworkUrl = thumb,
                        streamUrl = videoId,
                        sourceType = AudioSourceType.YOUTUBE
                    )
                }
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

    private fun innerTubeContext(): JSONObject = JSONObject().apply {
        put("client", JSONObject().apply {
            put("clientName", "WEB_REMIX")
            put("clientVersion", "1.20240401.01.00")
            put("hl", "es")
            put("gl", "ES")
        })
    }

    private fun postJson(url: String, body: String): JSONObject? = runCatching {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Origin", "https://music.youtube.com")
            .post(body.toRequestBody(jsonMedia))
            .build()
        client.newCall(req).execute().use { res ->
            if (!res.isSuccessful) return@runCatching null
            val text = res.body?.string().orEmpty()
            if (text.isBlank()) null else JSONObject(text)
        }
    }.getOrNull()

    private fun collectArtistHits(node: Any?, out: MutableList<YouTubeArtistHit>) {
        when (node) {
            is JSONObject -> {
                val renderer = node.optJSONObject("musicResponsiveListItemRenderer")
                if (renderer != null) {
                    val browseEndpoint = renderer.optJSONObject("navigationEndpoint")
                        ?.optJSONObject("browseEndpoint")
                    val browseId = browseEndpoint
                        ?.optString("browseId")
                        ?.takeIf { it.startsWith("UC") }
                    val pageType = browseEndpoint
                        ?.optJSONObject("browseEndpointContextSupportedConfigs")
                        ?.optJSONObject("browseEndpointContextMusicConfig")
                        ?.optString("pageType")
                    if (browseId != null && pageType == "MUSIC_PAGE_TYPE_ARTIST") {
                        val cols = renderer.optJSONArray("flexColumns")
                        val name = cols?.optJSONObject(0)
                            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                            ?.optJSONObject("text")
                            ?.runsText().orEmpty()
                        val subtitle = cols?.optJSONObject(1)
                            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                            ?.optJSONObject("text")
                            ?.runsText().orEmpty()
                        val thumb = renderer.optJSONObject("thumbnail")?.lastThumbUrl()
                        if (name.isNotBlank()) {
                            out += YouTubeArtistHit(browseId, name, subtitle, thumb)
                        }
                    }
                }
                val keys = node.keys()
                while (keys.hasNext()) {
                    collectArtistHits(node.opt(keys.next()), out)
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    collectArtistHits(node.opt(i), out)
                }
            }
        }
    }

    private fun parseArtistProfile(browseId: String, fallbackName: String, root: JSONObject): YouTubeArtistProfile? {
        val headerObj = root.optJSONObject("header")
        val detail = headerObj?.optJSONObject("musicImmersiveHeaderRenderer")
            ?: headerObj?.optJSONObject("musicVisualHeaderRenderer")

        val name = detail?.optJSONObject("title")?.runsText()?.takeIf { it.isNotBlank() } ?: fallbackName
        val subscribers = detail?.optJSONObject("subscriptionButton")
            ?.optJSONObject("subscribeButtonRenderer")
            ?.optJSONObject("subscriberCountText")
            ?.runsText()?.takeIf { it.isNotBlank() }
        val monthly = detail?.optJSONObject("monthlyListenerCount")?.runsText()?.takeIf { it.isNotBlank() }
        val desc = detail?.optJSONObject("description")?.runsText()?.takeIf { it.isNotBlank() }
        val thumb = detail?.optJSONObject("thumbnail")?.lastThumbUrl()
            ?: detail?.optJSONObject("foregroundThumbnail")?.lastThumbUrl()

        val sections = root.optJSONObject("contents")
            ?.optJSONObject("singleColumnBrowseResultsRenderer")
            ?.optJSONArray("tabs")?.optJSONObject(0)
            ?.optJSONObject("tabRenderer")
            ?.optJSONObject("content")
            ?.optJSONObject("sectionListRenderer")
            ?.optJSONArray("contents")

        val topSongs = mutableListOf<Track>()
        val albums = mutableListOf<YouTubeArtistRelease>()
        val singles = mutableListOf<YouTubeArtistRelease>()
        val relatedArtists = mutableListOf<YouTubeArtistHit>()

        if (sections != null) {
            for (i in 0 until sections.length()) {
                val secObj = sections.optJSONObject(i) ?: continue
                val shelf = secObj.optJSONObject("musicShelfRenderer")
                if (shelf != null) {
                    val items = shelf.optJSONArray("contents")
                    if (items != null) {
                        for (j in 0 until items.length()) {
                            val r = items.optJSONObject(j)?.optJSONObject("musicResponsiveListItemRenderer") ?: continue
                            val videoId = r.optJSONObject("playlistItemData")?.optString("videoId").orEmpty()
                            if (videoId.isBlank()) continue
                            val cols = r.optJSONArray("flexColumns")
                            val title = cols?.optJSONObject(0)
                                ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                                ?.optJSONObject("text")?.runsText().orEmpty()
                            val artistLine = cols?.optJSONObject(1)
                                ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                                ?.optJSONObject("text")?.runsText()?.takeIf { it.isNotBlank() } ?: name
                            val songThumb = r.optJSONObject("thumbnail")?.lastThumbUrl()
                            val durText = r.optJSONArray("fixedColumns")?.optJSONObject(0)
                                ?.optJSONObject("musicResponsiveListItemFixedColumnRenderer")
                                ?.optJSONObject("text")?.runsText().orEmpty()
                            val parsedDurMs = parseDurationMs(durText)
                            if (title.isNotBlank()) {
                                topSongs += Track(
                                    id = "yt_$videoId",
                                    title = title,
                                    artist = artistLine,
                                    album = "YouTube Music",
                                    durationMs = parsedDurMs,
                                    streamUrl = videoId,
                                    artworkUrl = songThumb,
                                    sourceType = AudioSourceType.YOUTUBE
                                )
                            }
                        }
                    }
                }

                val carousel = secObj.optJSONObject("musicCarouselShelfRenderer")
                if (carousel != null) {
                    val cTitle = carousel.optJSONObject("header")
                        ?.optJSONObject("musicCarouselShelfBasicHeaderRenderer")
                        ?.optJSONObject("title")?.runsText().orEmpty().lowercase()
                    val isAlbum = cTitle.contains("álbum") || cTitle.contains("album")
                    val isSingle = cTitle.contains("single") || cTitle.contains("ep")
                    val isRelated = cTitle.contains("también te guste") || cTitle.contains("might also like") || cTitle.contains("similar") || cTitle.contains("fans")
                    if (isAlbum || isSingle || isRelated) {
                        val items = carousel.optJSONArray("contents")
                        if (items != null) {
                            for (j in 0 until items.length()) {
                                val twoRow = items.optJSONObject(j)?.optJSONObject("musicTwoRowItemRenderer") ?: continue
                                val relTitle = twoRow.optJSONObject("title")?.runsText().orEmpty()
                                val relSub = twoRow.optJSONObject("subtitle")?.runsText().orEmpty()
                                val browseEp = twoRow.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
                                val relId = browseEp?.optString("browseId").orEmpty()
                                val relThumb = twoRow.optJSONObject("thumbnailRenderer")?.lastThumbUrl()
                                if (relTitle.isNotBlank()) {
                                    if (isRelated) {
                                        val pageType = browseEp
                                            ?.optJSONObject("browseEndpointContextSupportedConfigs")
                                            ?.optJSONObject("browseEndpointContextMusicConfig")
                                            ?.optString("pageType")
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

    private fun JSONObject.runsText(): String {
        val runs = optJSONArray("runs") ?: return optString("simpleText", "")
        val sb = StringBuilder()
        for (i in 0 until runs.length()) {
            sb.append(runs.optJSONObject(i)?.optString("text").orEmpty())
        }
        return sb.toString()
    }

    private fun JSONObject.lastThumbUrl(): String? {
        val thumbs = optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")
            ?.optJSONArray("thumbnails")
            ?: optJSONObject("thumbnail")?.optJSONArray("thumbnails")
            ?: return null
        if (thumbs.length() == 0) return null
        return thumbs.optJSONObject(thumbs.length() - 1)?.optString("url")?.takeIf { it.isNotBlank() }
            ?.let { YouTubeArtwork.upgrade(it) ?: it }
    }
}
