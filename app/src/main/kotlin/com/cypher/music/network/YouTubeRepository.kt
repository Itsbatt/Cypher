package com.cypher.music.network

import android.util.Log
import com.cypher.music.data.ArtistNormalizer
import com.cypher.music.model.AudioSourceType
import com.cypher.music.model.Track
import com.cypher.music.network.innertube.InnerTubePageParser
import com.cypher.music.network.innertube.InnerTubePager
import com.cypher.music.network.innertube.PagedResult
import com.cypher.music.network.innertube.RemotePlaylist
import com.cypher.music.network.streaming.StreamResolvers
import com.cypher.music.network.streaming.YouTubeHttp
import com.cypher.shared.recommendations.RecommendationDiversifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetAddress
import java.util.concurrent.TimeUnit

class YouTubeDns : Dns {
    private data class CachedAddresses(val addresses: List<InetAddress>, val expiresAt: Long)

    private val cache = object : LinkedHashMap<String, CachedAddresses>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedAddresses>?): Boolean = size > 64
    }

    private val fallbackIps by lazy {
        FallbackEndpoints.YOUTUBE_FALLBACK_IPS.map { InetAddress.getByName(it) }
    }

    private val dohClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(3, TimeUnit.SECONDS)
            .build()
    }

    override fun lookup(hostname: String): List<InetAddress> {
        val now = System.currentTimeMillis()
        synchronized(cache) {
            cache[hostname]?.takeIf { it.expiresAt > now }?.let { return it.addresses }
        }

        if (hostname.contains("youtube.com") || hostname.contains("googlevideo.com")) {
            try {
                val encodedHost = java.net.URLEncoder.encode(hostname, "UTF-8")
                val req = Request.Builder()
                    .url("${FallbackEndpoints.CLOUDFLARE_DOH_URL}?name=$encodedHost&type=A")
                    .header("Accept", "application/dns-json")
                    .build()
                dohClient.newCall(req).execute().use { res ->
                    if (res.isSuccessful) {
                        val body = res.body?.string() ?: ""
                        val root = JSONObject(body)
                        val answers = root.optJSONArray("Answer")
                        if (answers != null && answers.length() > 0) {
                            val list = mutableListOf<InetAddress>()
                            for (i in 0 until answers.length()) {
                                val ans = answers.getJSONObject(i)
                                if (ans.optInt("type") == 1) {
                                    val ip = ans.optString("data")
                                    if (ip.isNotBlank() && ip != "127.0.0.1" && ip != "0.0.0.0") {
                                        list.add(InetAddress.getByName(ip))
                                    }
                                }
                            }
                            if (list.isNotEmpty()) {
                                synchronized(cache) {
                                    cache[hostname] = CachedAddresses(list, now + DNS_CACHE_TTL_MS)
                                }
                                return list
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w("AppleMusicPlayer", "DoH lookup failed for $hostname, using fallback IPs", e)
            }
            return fallbackIps
        }

        return try {
            val systemResolved = Dns.SYSTEM.lookup(hostname)
            if (systemResolved.isNotEmpty() && systemResolved.none { it.hostAddress == "127.0.0.1" || it.hostAddress == "0.0.0.0" }) {
                synchronized(cache) {
                    cache[hostname] = CachedAddresses(systemResolved, now + DNS_CACHE_TTL_MS)
                }
                systemResolved
            } else {
                fallbackIps
            }
        } catch (e: Exception) {
            fallbackIps
        }
    }

    private companion object {
        const val DNS_CACHE_TTL_MS = 5 * 60_000L
    }
}

class YouTubeRepository {
    companion object {
        const val ANDROID_USER_AGENT = YouTubeHttp.ANDROID_USER_AGENT
        const val CONSENT_COOKIE = YouTubeHttp.CONSENT_COOKIE
    }

    // Shared with the streaming layer: one DNS, one timeout and one redirect policy.
    private val client = YouTubeHttp.client

    suspend fun searchTracks(query: String): List<Track> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()

        // 1. Primary: Direct YouTube HTML Results with embedded ytInitialData (0 rate limits, instant)
        try {
            val encodedQuery = java.net.URLEncoder.encode(query, "UTF-8")
            val request = Request.Builder()
                .url("https://www.youtube.com/results?search_query=$encodedQuery")
                .header("User-Agent", ANDROID_USER_AGENT)
                .header("Accept-Language", "es-ES,es;q=0.9,en;q=0.8")
                .header("Cookie", CONSENT_COOKIE)
                .build()

            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val html = response.body?.string() ?: ""
                    val marker = "ytInitialData = "
                    val startIdx = html.indexOf(marker).let { if (it != -1) it + marker.length else -1 }
                    if (startIdx != -1) {
                        val endIdx = html.indexOf(";</script>", startIdx).let { if (it != -1) it else html.indexOf(";\n", startIdx) }
                        val jsonStr = if (endIdx != -1) html.substring(startIdx, endIdx) else html.substring(startIdx)
                        val root = JSONObject(jsonStr)
                        val sections = root.optJSONObject("contents")
                            ?.optJSONObject("twoColumnSearchResultsRenderer")
                            ?.optJSONObject("primaryContents")
                            ?.optJSONObject("sectionListRenderer")
                            ?.optJSONArray("contents") ?: JSONArray()

                        val results = mutableListOf<Track>()

                        for (s in 0 until sections.length()) {
                            val section = sections.getJSONObject(s)
                            val items = section.optJSONObject("itemSectionRenderer")?.optJSONArray("contents") ?: continue
                            for (i in 0 until items.length()) {
                                val item = items.getJSONObject(i)
                                val video = item.optJSONObject("videoRenderer") ?: continue
                                val videoId = video.optString("videoId")
                                if (videoId.isNotBlank()) {
                                    val title = video.optJSONObject("title")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text") ?: "Pista YouTube"
                                    val artist = video.optJSONObject("ownerText")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text") ?: "Artista de YouTube"

                                    val thumbs = video.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                                    val thumbUrl = if (thumbs != null && thumbs.length() > 0) {
                                        val rawThumb = thumbs.getJSONObject(thumbs.length() - 1).optString("url")
                                        YouTubeArtwork.upgrade(rawThumb) ?: rawThumb
                                    } else {
                                        YouTubeArtwork.url(videoId)
                                    }

                                    val durationText = video.optJSONObject("lengthText")?.optString("simpleText") ?: "3:30"
                                    val durationMs = parseDuration(durationText)

                                    results.add(
                                        Track(
                                            id = "yt_$videoId",
                                            title = TitleCleaner.clean(title),
                                            artist = ArtistNormalizer.normalize(artist),
                                            album = "YouTube Music",
                                            durationMs = durationMs,
                                            artworkUrl = thumbUrl,
                                            streamUrl = videoId,
                                            sourceType = AudioSourceType.YOUTUBE
                                        )
                                    )
                                }
                            }
                        }

                        if (results.isNotEmpty()) {
                            Log.d("AppleMusicPlayer", "YouTube HTML search returned ${results.size} tracks for '$query'")
                            return@withContext results
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e("AppleMusicPlayer", "YouTube HTML search failed", e)
        }

        // 2. Secondary backup: Piped API
        try {
            val encodedQuery = java.net.URLEncoder.encode(query, "UTF-8")
            val request = Request.Builder()
                .url("https://api.piped.private.coffee/search?q=$encodedQuery&filter=music_songs")
                .header("User-Agent", "Mozilla/5.0")
                .build()
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val body = response.body?.string() ?: ""
                    val root = JSONObject(body)
                    val items = root.optJSONArray("items") ?: JSONArray()
                    val results = mutableListOf<Track>()
                    for (i in 0 until items.length()) {
                        val item = items.getJSONObject(i)
                        val url = item.optString("url", "")
                        val vid = url.removePrefix("/watch?v=").ifEmpty { item.optString("id") }
                        if (vid.isNotBlank()) {
                            results.add(
                                Track(
                                    id = "yt_$vid",
                                    title = TitleCleaner.clean(item.optString("title", "Canción")),
                                    artist = ArtistNormalizer.normalize(item.optString("uploaderName", "Artista")),
                                    album = "YouTube Music",
                                    durationMs = item.optLong("duration", 210L) * 1000L,
                                    artworkUrl = YouTubeArtwork.upgrade(item.optString("thumbnail")).takeUnless { it.isNullOrBlank() }
                                        ?: YouTubeArtwork.url(vid),
                                    streamUrl = vid,
                                    sourceType = AudioSourceType.YOUTUBE
                                )
                            )
                        }
                    }
                    if (results.isNotEmpty()) return@withContext results
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        getDefaultFeaturedTracks().filter {
            it.title.contains(query, ignoreCase = true) || it.artist.contains(query, ignoreCase = true)
        }
    }

    suspend fun getTrending(): List<Track> = withContext(Dispatchers.IO) {
        // Fetch real trending hits
        val tracks = searchTracks("Top Éxitos España 2026")
        if (tracks.isNotEmpty()) {
            return@withContext tracks
        }
        getDefaultFeaturedTracks()
    }

    /**
     * Resolves a playable audio URL through [StreamResolvers], which owns the provider
     * list and the yt-dlp/InnerTube tiers. Kept for callers that already hold a
     * repository; new code can use the resolver facade directly.
     */
    suspend fun getStreamUrl(videoId: String): String? = StreamResolvers.resolve(videoId)?.url

    private fun parseDuration(text: String): Long {
        val parts = text.split(":")
        var seconds = 0L
        for (part in parts) {
            seconds = seconds * 60 + (part.toLongOrNull() ?: 0L)
        }
        return (if (seconds > 0) seconds else 210L) * 1000L
    }

    fun getDefaultFeaturedTracks(): List<Track> {
        return listOf(
            Track(
                id = "yt_juRFjpB5Ppg",
                title = "Tití Me Preguntó",
                artist = "Bad Bunny",
                album = "Un Verano Sin Ti",
                durationMs = 243000L,
                artworkUrl = YouTubeArtwork.url("juRFjpB5Ppg"),
                streamUrl = "juRFjpB5Ppg",
                sourceType = AudioSourceType.YOUTUBE
            ),
            Track(
                id = "yt_QlZNGcVfeF0",
                title = "Columbia",
                artist = "Quevedo",
                album = "Buenas Noches",
                durationMs = 186000L,
                artworkUrl = YouTubeArtwork.url("QlZNGcVfeF0"),
                streamUrl = "QlZNGcVfeF0",
                sourceType = AudioSourceType.YOUTUBE
            ),
            Track(
                id = "yt_d_HlPboLRL8",
                title = "Starboy",
                artist = "The Weeknd ft. Daft Punk",
                album = "Starboy",
                durationMs = 230000L,
                artworkUrl = YouTubeArtwork.url("d_HlPboLRL8"),
                streamUrl = "d_HlPboLRL8",
                sourceType = AudioSourceType.YOUTUBE
            ),
            Track(
                id = "yt_4NRXx6U8ABQ",
                title = "Blinding Lights",
                artist = "The Weeknd",
                album = "After Hours",
                durationMs = 200000L,
                artworkUrl = YouTubeArtwork.url("4NRXx6U8ABQ"),
                streamUrl = "4NRXx6U8ABQ",
                sourceType = AudioSourceType.YOUTUBE
            ),
            Track(
                id = "yt_50VNCymT-Cs",
                title = "Midnight City",
                artist = "M83",
                album = "Hurry Up, We're Dreaming",
                durationMs = 244000L,
                artworkUrl = YouTubeArtwork.url("50VNCymT-Cs"),
                streamUrl = "50VNCymT-Cs",
                sourceType = AudioSourceType.YOUTUBE
            ),
            Track(
                id = "yt_TUVcZfQe-Kw",
                title = "Levitating",
                artist = "Dua Lipa",
                album = "Future Nostalgia",
                durationMs = 203000L,
                artworkUrl = YouTubeArtwork.url("TUVcZfQe-Kw"),
                streamUrl = "TUVcZfQe-Kw",
                sourceType = AudioSourceType.YOUTUBE
            )
        )
    }

    // -----------------------------------------------------------------------------------
    // InnerTube Authenticated Sync (Google / YouTube Music)
    // -----------------------------------------------------------------------------------

    private class InnerTubeAuth(
        val cookie: String,
        val authorization: String?,
        val authUser: String = "0",
        val pageId: String? = null
    )

    suspend fun fetchLikedMusic(
        accountManager: YouTubeAccountManager,
        onProgress: (processed: Int, totalCount: Int?) -> Unit = { _, _ -> }
    ): List<Track> = withContext(Dispatchers.IO) {
        val session = accountManager.session.value
        if (!session.isLoggedIn || session.cookie.isNullOrBlank()) return@withContext emptyList()
        val auth = innerTubeAuth(accountManager)

        for (browseId in listOf("VLLM", "FEmusic_liked_videos", "VLSE")) {
            val result = pagedTracks(browseId, auth, onProgress)
            if (result.items.isNotEmpty()) {
                Log.d(
                    "AppleMusicPlayer",
                    "fetchLikedMusic '$browseId': ${result.items.size} tracks in ${result.pagesFetched} pages (complete=${result.complete})"
                )
                return@withContext result.items
            }
        }
        emptyList()
    }

    /**
     * Library playlist metadata only. Tracks are fetched later, page by page, so a large
     * playlist never blocks the listing and every page can report its own progress.
     */
    suspend fun fetchUserPlaylists(accountManager: YouTubeAccountManager): List<RemotePlaylist> =
        withContext(Dispatchers.IO) {
            val session = accountManager.session.value
            if (!session.isLoggedIn || session.cookie.isNullOrBlank()) return@withContext emptyList()
            val auth = innerTubeAuth(accountManager)

            var lastAuthError: String? = null
            for (browseId in listOf("FEmusic_liked_playlists", "FEmusic_library_playlists")) {
                val result = pagedPlaylists(browseId, auth)
                if (result.items.isNotEmpty()) {
                    Log.d(
                        "AppleMusicPlayer",
                        "fetchUserPlaylists '$browseId': ${result.items.size} playlists in ${result.pagesFetched} pages (complete=${result.complete})"
                    )
                    return@withContext result.items
                }
                if (!result.complete && (result.error?.contains("HTTP 401") == true || result.error?.contains("HTTP 403") == true)) {
                    lastAuthError = result.error
                }
            }
            if (lastAuthError != null) {
                throw java.io.IOException("Sesión de YouTube Music no autorizada ($lastAuthError). Desvincula y vuelve a iniciar sesión.")
            }
            Log.d("AppleMusicPlayer", "fetchUserPlaylists found 0 playlists")
            emptyList()
        }

    /**
     * Walks every continuation page of a playlist. The returned [PagedResult] says whether
     * the sync completed; a partial result still carries the pages that were fetched.
     */
    suspend fun fetchPlaylistTracksPaged(
        browseId: String,
        accountManager: YouTubeAccountManager?,
        onProgress: (processed: Int, totalCount: Int?) -> Unit = { _, _ -> }
    ): PagedResult<Track> = withContext(Dispatchers.IO) {
        val formattedBrowseId = if (browseId.startsWith("VL") || browseId.startsWith("FEmusic_")) browseId else "VL$browseId"
        val result = pagedTracks(formattedBrowseId, innerTubeAuth(accountManager), onProgress)
        Log.d(
            "AppleMusicPlayer",
            "fetchPlaylistTracks $formattedBrowseId: ${result.items.size} tracks in ${result.pagesFetched} pages" +
                " (complete=${result.complete}${result.error?.let { ", error=$it" } ?: ""})"
        )
        result
    }

    private suspend fun pagedTracks(
        browseId: String,
        auth: InnerTubeAuth,
        onProgress: (Int, Int?) -> Unit
    ): PagedResult<Track> = InnerTubePager().paginate(
        fetchPage = { continuation ->
            InnerTubePageParser.parseTracksPage(executeInnerTubeBrowse(browseId, continuation, auth))
        },
        idOf = { it.id },
        onProgress = onProgress
    )

    private suspend fun pagedPlaylists(browseId: String, auth: InnerTubeAuth): PagedResult<RemotePlaylist> =
        InnerTubePager().paginate(
            fetchPage = { continuation ->
                InnerTubePageParser.parsePlaylistPage(executeInnerTubeBrowse(browseId, continuation, auth))
            },
            idOf = { it.id }
        )

    private fun innerTubeAuth(accountManager: YouTubeAccountManager?): InnerTubeAuth {
        val session = accountManager?.session?.value
        if (session != null && session.isLoggedIn && !session.cookie.isNullOrBlank()) {
            var cookie = session.cookie
            if (!cookie.contains("SOCS=")) cookie = "$cookie; $CONSENT_COOKIE"
            return InnerTubeAuth(
                cookie = cookie,
                authorization = accountManager.getInnerTubeAuthHeader(),
                authUser = session.authUser.ifBlank { "0" },
                pageId = session.pageId?.takeIf { it.isNotBlank() }
            )
        }
        return InnerTubeAuth(CONSENT_COOKIE, null)
    }

    private fun executeInnerTubeBrowse(browseId: String, continuation: String?, auth: InnerTubeAuth): JSONObject {
        val bodyJson = JSONObject().apply {
            put("context", innerTubeContext())
            if (continuation != null) {
                put("continuation", continuation)
            } else {
                put("browseId", browseId)
            }
        }

        val builder = Request.Builder()
            .url("https://music.youtube.com/youtubei/v1/browse?prettyPrint=false")
            .header("Content-Type", "application/json")
            .header("Origin", "https://music.youtube.com")
            .header("Referer", "https://music.youtube.com/")
            .header("X-Origin", "https://music.youtube.com")
            .header("Cookie", auth.cookie)
            .header("X-YouTube-Client-Name", "67")
            .header("X-YouTube-Client-Version", "1.20240901.01.00")
            .header("X-Goog-AuthUser", auth.authUser)
            .header("User-Agent", ANDROID_USER_AGENT)
            .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
        auth.pageId?.let { builder.header("X-Goog-PageId", it) }
        auth.authorization?.let { builder.header("Authorization", it) }

        val response = client.newCall(builder.build()).execute()
        response.use { res ->
            if (!res.isSuccessful) {
                throw java.io.IOException("InnerTube browse HTTP ${res.code}")
            }
            val body = res.body?.string().orEmpty()
            if (body.isBlank()) {
                throw java.io.IOException("InnerTube browse devolvió una respuesta vacía")
            }
            return JSONObject(body)
        }
    }

    private fun innerTubeContext(): JSONObject = JSONObject().apply {
        put("client", JSONObject().apply {
            put("clientName", "WEB_REMIX")
            put("clientVersion", "1.20240901.01.00")
            put("hl", "es")
            put("gl", "ES")
        })
    }

    /**
     * Generates a dynamic YouTube Music radio mix (`RDAMVM<videoId>`) seeded from [seedTrack].
     * Works for both YouTube tracks and local MP3 files (matched by artist + title).
     */
    suspend fun fetchRadioTracks(
        seedTrack: Track,
        excludeIds: Set<String> = emptySet(),
        limit: Int = 25
    ): List<Track> = withContext(Dispatchers.IO) {
        val rawCandidate = if (seedTrack.sourceType == com.cypher.music.model.AudioSourceType.YOUTUBE) {
            seedTrack.streamUrl.ifBlank { seedTrack.id }.removePrefix("yt_").trim()
        } else ""

        val seedVideoId = if (rawCandidate.length in 8..16 && !rawCandidate.contains("/")) {
            rawCandidate
        } else {
            runCatching {
                searchTracks("${seedTrack.artist} ${seedTrack.title}")
                    .firstOrNull()
                    ?.let { it.streamUrl.ifBlank { it.id }.removePrefix("yt_").trim() }
            }.getOrNull().orEmpty()
        }

        val blockedIds = excludeIds + setOf(seedTrack.id, "yt_$seedVideoId")

        if (seedVideoId.isNotBlank()) {
            val nextTracks = runCatching {
                val bodyJson = JSONObject().apply {
                    put("context", innerTubeContext())
                    put("videoId", seedVideoId)
                    put("playlistId", "RDAMVM$seedVideoId")
                    put("isAudioOnly", true)
                    put("enablePersistentPlaylistPanel", true)
                }
                val req = Request.Builder()
                    .url("https://music.youtube.com/youtubei/v1/next?prettyPrint=false")
                    .header("Content-Type", "application/json")
                    .header("Origin", "https://music.youtube.com")
                    .header("Referer", "https://music.youtube.com/")
                    .header("X-Origin", "https://music.youtube.com")
                    .header("Cookie", CONSENT_COOKIE)
                    .header("X-YouTube-Client-Name", "67")
                    .header("X-YouTube-Client-Version", "1.20240901.01.00")
                    .header("User-Agent", ANDROID_USER_AGENT)
                    .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
                    .build()

                client.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) emptyList()
                    else {
                        val text = res.body?.string().orEmpty()
                        if (text.isBlank()) emptyList()
                        else InnerTubePageParser.parseRadioNextTracks(JSONObject(text))
                    }
                }
            }.getOrDefault(emptyList())
                .filter { it.id !in blockedIds }
                .take(limit)

            if (nextTracks.isNotEmpty()) {
                val distinctArtists = nextTracks
                    .map { RecommendationDiversifier.normalizeArtist(it.artist) }
                    .filter { it.isNotBlank() }
                    .distinct()
                val expandedPool = if (distinctArtists.size < 4 || nextTracks.size < limit) {
                    val extra = expandRelatedAndGenreTracks(seedTrack, blockedIds)
                    nextTracks + extra
                } else {
                    nextTracks
                }
                return@withContext withContext(Dispatchers.Default) {
                    RecommendationDiversifier.diversifyRecommendations(
                        candidates = expandedPool.filter { it.id !in blockedIds },
                        idOf = { it.id },
                        artistOf = { it.artist },
                        seedArtist = seedTrack.artist,
                        seedId = seedTrack.id,
                        maxPerArtist = 2,
                        limit = limit
                    )
                }
            }
        }

        // Fallback when YouTube omits RDAMVM panel for a track: combine related artists + genre + mix search
        val expandedFallback = expandRelatedAndGenreTracks(seedTrack, blockedIds)
        val mixSearch = runCatching {
            searchTracks("${seedTrack.artist} ${seedTrack.title} mix")
                .filter { it.id !in blockedIds }
        }.getOrDefault(emptyList())

        return@withContext withContext(Dispatchers.Default) {
            RecommendationDiversifier.diversifyRecommendations(
                candidates = expandedFallback + mixSearch,
                idOf = { it.id },
                artistOf = { it.artist },
                seedArtist = seedTrack.artist,
                seedId = seedTrack.id,
                maxPerArtist = 2,
                limit = limit
            )
        }
    }

    private suspend fun expandRelatedAndGenreTracks(
        seedTrack: Track,
        blockedIds: Set<String>
    ): List<Track> = coroutineScope {
        val seedNorm = ArtistNormalizer.normalize(seedTrack.artist)
        val relatedDeferred = async {
            if (seedNorm.isBlank()) return@async emptyList<Track>()
            val profile = runCatching { YouTubeArtistClient.fetchProfile(seedNorm) }.getOrNull()
            val relatedNames = profile?.relatedArtists
                ?.map { it.name.trim() }
                ?.filter { name ->
                    name.isNotBlank() && !ArtistNormalizer.areSameArtist(seedNorm, name)
                }
                ?.distinct()
                ?.take(4)
                .orEmpty()

            relatedNames.map { relatedName ->
                async {
                    runCatching { searchTracks("$relatedName canciones").take(4) }
                        .getOrDefault(emptyList())
                }
            }.awaitAll().flatten()
        }

        val genreDeferred = async {
            val genre = seedTrack.genre?.trim().orEmpty()
            if (genre.isBlank()) return@async emptyList<Track>()
            runCatching { searchTracks("$genre mejores exitos").take(8) }
                .getOrDefault(emptyList())
        }

        (relatedDeferred.await() + genreDeferred.await())
            .filter { it.id !in blockedIds }
    }

    suspend fun getSmartRecommendations(
        favoriteArtists: List<String>,
        favoriteGenres: List<String>
    ): List<Track> = withContext(Dispatchers.IO) {
        val normalizedArtists = favoriteArtists
            .map { ArtistNormalizer.normalize(it) }
            .filter { it.isNotBlank() }
            .distinct()

        val artistTracks = mutableListOf<Track>()
        val relatedArtistTracks = mutableListOf<Track>()
        val genreTracks = mutableListOf<Track>()

        coroutineScope {
            // 1. Tracks from current/favorite artists
            val artistJobs = normalizedArtists.take(3).map { artist ->
                async {
                    runCatching { searchTracks("$artist mix canciones").take(5) }
                        .getOrDefault(emptyList())
                }
            }

            // 2. Related/similar artists discovered from the top artist's YouTube profile
            val relatedJob = async {
                val seedArtist = normalizedArtists.firstOrNull() ?: return@async emptyList<Track>()
                val profile = runCatching { YouTubeArtistClient.fetchProfile(seedArtist) }.getOrNull()
                val relatedNames = profile?.relatedArtists
                    ?.map { it.name.trim() }
                    ?.filter { name ->
                        name.isNotBlank() &&
                            normalizedArtists.none { ArtistNormalizer.areSameArtist(it, name) }
                    }
                    ?.distinct()
                    ?.take(3)
                    .orEmpty()

                relatedNames.map { relatedName ->
                    async {
                        runCatching { searchTracks("$relatedName canciones").take(4) }
                            .getOrDefault(emptyList())
                    }
                }.awaitAll().flatten()
            }

            // 3. Variety of tracks matching the user's genres
            val genreJobs = favoriteGenres.take(3).map { genre ->
                async {
                    runCatching { searchTracks("$genre mejores exitos").take(5) }
                        .getOrDefault(emptyList())
                }
            }

            artistTracks.addAll(artistJobs.awaitAll().flatten())
            relatedArtistTracks.addAll(relatedJob.await())
            genreTracks.addAll(genreJobs.awaitAll().flatten())
        }

        val combined = withContext(Dispatchers.Default) {
            RecommendationDiversifier.interleaveAndDiversify(
                artistTracks = artistTracks,
                relatedArtistTracks = relatedArtistTracks,
                genreTracks = genreTracks,
                idOf = { it.id },
                artistOf = { it.artist },
                limit = 24,
                maxPerArtist = 2
            )
        }

        if (combined.isEmpty()) {
            return@withContext getDefaultFeaturedTracks()
        }

        return@withContext combined
    }
}
