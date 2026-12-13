package com.cypher.desktop.importers

import com.cypher.desktop.core.MusicHit
import com.cypher.desktop.core.Storage
import com.cypher.desktop.core.YouTubeApiException
import com.cypher.desktop.core.YouTubePlaylistSummary
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.WebSocket
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.TimeUnit

@Serializable
data class YouTubeMusicSession(
    val cookie: String = "",
    val sapisid: String = "",
    val email: String? = null,
    val authUser: String = "0",
    val savedAt: Long = 0L
) {
    val isLoggedIn: Boolean get() = cookie.isNotBlank() && sapisid.isNotBlank()
}

/**
 * YouTube Music authentication & InnerTube library sync for Desktop.
 *
 * Uses the exact same mechanism as Cypher Android (`YouTubeAccountManager` + `YouTubeRepository`):
 * opens a dedicated Chromium (`msedge.exe` / `chrome.exe`) app-mode window to `music.youtube.com`,
 * captures the authenticated YouTube session cookies (`SAPISID` + `SID`/`LOGIN_INFO`) via
 * localhost CDP, and queries YouTube Music's InnerTube `browse` endpoint with `SAPISIDHASH`.
 *
 * Running the login window in its own browser process avoids AWT/Skiko/JCEF focus freezes on
 * Windows and works for any Google/YouTube account without Google Cloud OAuth whitelisting.
 */
object YouTubeMusicAccount {

    const val YOUTUBE_SIGNIN_BOUNCE_URL =
        "https://www.youtube.com/signin?action_handle_signin=true&app=desktop&hl=es&next=https%3A%2F%2Fmusic.youtube.com%2F"

    const val YOUTUBE_MUSIC_LOGIN_URL =
        "https://accounts.google.com/ServiceLogin?ltmpl=music&service=youtube&uilel=3&passive=true" +
            "&continue=https%3A%2F%2Fwww.youtube.com%2Fsignin%3Faction_handle_signin%3Dtrue%26app%3Ddesktop%26hl%3Des%26next%3Dhttps%253A%252F%252Fmusic.youtube.com%252F&hl=es"

    private const val DESKTOP_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36"

    private const val CONSENT_COOKIE = "SOCS=CAESEwgDEgk2OTg1MjY2NzMaAmVzIAEaBgiA_LuuBg; CONSENT=YES+"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true; encodeDefaults = true }

    private val httpClient: HttpClient by lazy {
        HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(12))
            .build()
    }

    private val sessionFile: Path
        get() = Storage.dataDir.resolve("ytm-session.json")

    fun loadSession(): YouTubeMusicSession? {
        val file = sessionFile
        if (!Files.exists(file)) return null
        return runCatching {
            val raw = Files.readString(file)
            json.decodeFromString<YouTubeMusicSession>(raw).takeIf { it.isLoggedIn }
        }.getOrNull()
    }

    fun saveSession(session: YouTubeMusicSession) {
        runCatching {
            Files.createDirectories(sessionFile.parent)
            Files.writeString(sessionFile, json.encodeToString(session))
        }
    }

    fun clearSession() {
        runCatching { Files.deleteIfExists(sessionFile) }
    }

    fun extractHost(url: String?): String? {
        if (url.isNullOrBlank()) return null
        return runCatching {
            val uri = URI(url.trim())
            val scheme = uri.scheme?.lowercase() ?: return null
            if (scheme != "https" && scheme != "http") return null
            uri.host?.lowercase()?.removePrefix(".")
        }.getOrNull()
    }

    fun isYouTubeMusicUrl(url: String?): Boolean =
        extractHost(url) == "music.youtube.com"

    fun isGoogleAccountLandingUrl(url: String?): Boolean =
        extractHost(url) == "myaccount.google.com"

    fun extractCookieValue(cookies: String, key: String): String? {
        for (part in cookies.split(";")) {
            val trimmed = part.trim()
            if (trimmed.startsWith("$key=")) {
                return trimmed.substring(key.length + 1).trim()
            }
        }
        return null
    }

    fun extractSapisid(cookies: String?): String? {
        if (cookies.isNullOrBlank()) return null
        return extractCookieValue(cookies, "SAPISID")
            ?: extractCookieValue(cookies, "__Secure-3PAPISID")
            ?: extractCookieValue(cookies, "__Secure-1PAPISID")
    }

    fun hasValidYouTubeCookies(youtubeCookies: String?): Boolean {
        if (youtubeCookies.isNullOrBlank()) return false
        val sapisid = extractSapisid(youtubeCookies)
        if (sapisid.isNullOrBlank()) return false
        return !extractCookieValue(youtubeCookies, "LOGIN_INFO").isNullOrBlank() ||
            !extractCookieValue(youtubeCookies, "__Secure-3PSID").isNullOrBlank() ||
            !extractCookieValue(youtubeCookies, "__Secure-1PSID").isNullOrBlank() ||
            !extractCookieValue(youtubeCookies, "SID").isNullOrBlank()
    }

    fun mergeCookies(vararg cookieStrings: String?): String {
        val map = linkedMapOf<String, String>()
        for (cs in cookieStrings) {
            if (cs.isNullOrBlank()) continue
            for (part in cs.split(";")) {
                val trimmed = part.trim()
                val eqIdx = trimmed.indexOf('=')
                if (eqIdx > 0) {
                    val k = trimmed.substring(0, eqIdx).trim()
                    val v = trimmed.substring(eqIdx + 1).trim()
                    map[k] = v
                }
            }
        }
        return map.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    fun buildSapIsIdAuthHeader(
        cookie: String?,
        fallbackSapisid: String?,
        origin: String = "https://music.youtube.com",
        timestampSec: Long = System.currentTimeMillis() / 1000
    ): String? {
        val sapisid = cookie?.let { extractCookieValue(it, "SAPISID") } ?: fallbackSapisid
        val sapisid1p = cookie?.let { extractCookieValue(it, "__Secure-1PAPISID") }
        val sapisid3p = cookie?.let { extractCookieValue(it, "__Secure-3PAPISID") }

        val primary = sapisid ?: sapisid3p ?: sapisid1p ?: return null
        fun hashToken(secret: String): String {
            val payload = "$timestampSec $secret $origin"
            val md = MessageDigest.getInstance("SHA-1")
            val digest = md.digest(payload.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
            return "${timestampSec}_$digest"
        }

        val parts = mutableListOf("SAPISIDHASH ${hashToken(primary)}")
        if (!sapisid1p.isNullOrBlank()) {
            parts.add("SAPISID1PHASH ${hashToken(sapisid1p)}")
        }
        if (!sapisid3p.isNullOrBlank()) {
            parts.add("SAPISID3PHASH ${hashToken(sapisid3p)}")
        }
        return parts.joinToString(" ")
    }

    /**
     * Opens a dedicated Edge/Chrome app-mode window to YouTube Music and captures the
     * authenticated YouTube cookies via localhost CDP once login completes.
     */
    fun signIn(timeout: Duration = Duration.ofMinutes(5)): YouTubeMusicSession {
        val browserExe = findChromiumBrowser()
            ?: error("No se encontró Microsoft Edge ni Google Chrome en este equipo.")

        val debugPort = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
        val tempProfile = Files.createTempDirectory("cypher-ytm-login-")
        val process = ProcessBuilder(
            browserExe.absolutePath,
            "--app=$YOUTUBE_MUSIC_LOGIN_URL",
            "--user-data-dir=${tempProfile.toAbsolutePath()}",
            "--remote-debugging-port=$debugPort",
            "--remote-allow-origins=*",
            "--window-size=520,720",
            "--no-first-run",
            "--no-default-browser-check"
        )
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()

        val deadline = System.currentTimeMillis() + timeout.toMillis()
        try {
            var bouncedLanding = false
            while (System.currentTimeMillis() < deadline) {
                if (!process.isAlive) {
                    throw IllegalStateException("Inicio de sesión cancelado por el usuario.")
                }

                val target = fetchCdpPageTarget(debugPort)
                if (target != null) {
                    val pageUrl = target.first
                    val wsUrl = target.second
                    if (!bouncedLanding && isGoogleAccountLandingUrl(pageUrl)) {
                        bouncedLanding = true
                        sendCdpCommand(wsUrl, """{"id":1,"method":"Page.navigate","params":{"url":"$YOUTUBE_SIGNIN_BOUNCE_URL"}}""")
                    } else if (isYouTubeMusicUrl(pageUrl)) {
                        val cookies = fetchCdpYouTubeCookies(wsUrl)
                        if (hasValidYouTubeCookies(cookies)) {
                            val sapisid = extractSapisid(cookies).orEmpty()
                            val cleanCookie = if (cookies.contains("SOCS=")) cookies else "$cookies; $CONSENT_COOKIE"
                            val session = YouTubeMusicSession(
                                cookie = cleanCookie,
                                sapisid = sapisid,
                                email = "Cuenta de YouTube Music",
                                authUser = "0",
                                savedAt = System.currentTimeMillis()
                            )
                            saveSession(session)
                            return session
                        }
                    }
                }
                Thread.sleep(750)
            }
            throw IllegalStateException("Tiempo de espera agotado al iniciar sesión en YouTube Music.")
        } finally {
            runCatching {
                process.destroy()
                if (!process.waitFor(2, TimeUnit.SECONDS)) {
                    process.destroyForcibly()
                }
            }
            runCatching { tempProfile.toFile().deleteRecursively() }
        }
    }

    private fun findChromiumBrowser(): File? {
        val pf86 = System.getenv("ProgramFiles(x86)") ?: "C:\\Program Files (x86)"
        val pf = System.getenv("ProgramFiles") ?: "C:\\Program Files"
        val localAppData = System.getenv("LOCALAPPDATA") ?: ""
        val candidates = listOf(
            File(pf86, "Microsoft\\Edge\\Application\\msedge.exe"),
            File(pf, "Microsoft\\Edge\\Application\\msedge.exe"),
            File(localAppData, "Microsoft\\Edge\\Application\\msedge.exe"),
            File(pf, "Google\\Chrome\\Application\\chrome.exe"),
            File(pf86, "Google\\Chrome\\Application\\chrome.exe"),
            File(localAppData, "Google\\Chrome\\Application\\chrome.exe")
        )
        return candidates.firstOrNull { it.isFile }
    }

    private fun fetchCdpPageTarget(port: Int): Pair<String, String>? {
        val body = runCatching {
            val req = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:$port/json/list"))
                .timeout(Duration.ofSeconds(2))
                .GET()
                .build()
            val res = httpClient.send(req, HttpResponse.BodyHandlers.ofString())
            if (res.statusCode() in 200..299) res.body() else null
        }.getOrNull() ?: return null

        val arr = runCatching { json.parseToJsonElement(body).jsonArray }.getOrNull() ?: return null
        val page = arr.firstOrNull {
            it.jsonObject["type"]?.jsonPrimitive?.contentOrNull == "page"
        }?.jsonObject ?: return null
        val url = page["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val ws = page["webSocketDebuggerUrl"]?.jsonPrimitive?.contentOrNull.orEmpty()
        if (ws.isBlank()) return null
        return url to ws
    }

    private fun fetchCdpYouTubeCookies(wsUrl: String): String {
        val cmd = """{"id":2,"method":"Network.getCookies","params":{"urls":["https://music.youtube.com","https://www.youtube.com","https://youtube.com"]}}"""
        val responseText = sendCdpCommand(wsUrl, cmd, expectedId = 2) ?: return ""
        val root = runCatching { json.parseToJsonElement(responseText).jsonObject }.getOrNull() ?: return ""
        val cookies = root["result"]?.jsonObject?.get("cookies")?.jsonArray ?: return ""
        val pairs = cookies.mapNotNull { el ->
            val obj = el.jsonObject
            val name = obj["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val value = obj["value"]?.jsonPrimitive?.contentOrNull ?: ""
            "$name=$value"
        }
        return mergeCookies(pairs.joinToString("; "))
    }

    private fun sendCdpCommand(wsUrl: String, payload: String, expectedId: Int = 1): String? {
        val reply = CompletableFuture<String?>()
        val buf = StringBuilder()
        val ws = runCatching {
            httpClient.newWebSocketBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .buildAsync(URI.create(wsUrl), object : WebSocket.Listener {
                    override fun onText(webSocket: WebSocket, data: CharSequence, last: Boolean): CompletionStage<*>? {
                        buf.append(data)
                        if (last) {
                            val msg = buf.toString()
                            buf.setLength(0)
                            val msgId = runCatching {
                                json.parseToJsonElement(msg).jsonObject["id"]?.jsonPrimitive?.intOrNull
                            }.getOrNull()
                            if (msgId == expectedId) {
                                reply.complete(msg)
                            }
                        }
                        webSocket.request(1)
                        return null
                    }

                    override fun onError(webSocket: WebSocket, error: Throwable) {
                        reply.complete(null)
                    }
                })
                .get(3, TimeUnit.SECONDS)
        }.getOrNull() ?: return null

        return try {
            ws.sendText(payload, true).get(2, TimeUnit.SECONDS)
            reply.get(3, TimeUnit.SECONDS)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { ws.sendClose(WebSocket.NORMAL_CLOSURE, "") }
        }
    }

    /**
     * Fetches the authenticated user's YouTube Music playlists via InnerTube `browse`.
     */
    fun fetchUserPlaylists(
        session: YouTubeMusicSession,
        onProgress: (loaded: Int) -> Unit = {}
    ): List<YouTubePlaylistSummary> {
        require(session.isLoggedIn) { "No hay sesión de YouTube Music activa." }

        var lastAuthError: YouTubeApiException? = null
        for (browseId in listOf("FEmusic_liked_playlists", "FEmusic_library_playlists")) {
            val result = mutableListOf<YouTubePlaylistSummary>()
            val seenIds = HashSet<String>()
            val seenTokens = HashSet<String>()
            var continuation: String? = null
            var pages = 0

            val firstAttempt = runCatching {
                do {
                    val root = executeInnerTubeBrowse(browseId, continuation, session)
                    val page = parsePlaylistsPage(root)
                    page.items.forEach { item ->
                        if (seenIds.add(item.id)) result += item
                    }
                    onProgress(result.size)
                    val next = page.nextContinuation?.takeIf { seenTokens.add(it) }
                    continuation = next
                    pages++
                } while (continuation != null && pages < 40)
            }
            if (firstAttempt.isFailure) {
                val err = firstAttempt.exceptionOrNull()
                if (err is YouTubeApiException && (err.status == 401 || err.status == 403)) {
                    lastAuthError = err
                }
                continue
            }
            if (result.isNotEmpty()) {
                return result
            }
        }
        if (lastAuthError != null) throw lastAuthError
        return emptyList()
    }

    /**
     * Fetches all tracks of a YouTube Music playlist via InnerTube `browse` (`VL<id>`).
     */
    fun fetchPlaylistTracks(
        session: YouTubeMusicSession,
        playlistId: String,
        onProgress: (loaded: Int) -> Unit = {}
    ): List<MusicHit> {
        require(session.isLoggedIn) { "No hay sesión de YouTube Music activa." }
        val browseId = if (playlistId.startsWith("VL") || playlistId.startsWith("FE")) playlistId else "VL$playlistId"
        val result = mutableListOf<MusicHit>()
        val seenIds = HashSet<String>()
        val seenTokens = HashSet<String>()
        var continuation: String? = null
        var pages = 0

        do {
            val root = executeInnerTubeBrowse(browseId, continuation, session)
            val page = parseTracksPage(root)
            page.items.forEach { hit ->
                if (seenIds.add(hit.videoId)) result += hit
            }
            onProgress(result.size)
            continuation = page.nextContinuation?.takeIf { seenTokens.add(it) }
            pages++
        } while (continuation != null && pages < 120)

        return result
    }

    private fun executeInnerTubeBrowse(
        browseId: String,
        continuation: String?,
        session: YouTubeMusicSession
    ): JsonObject {
        val bodyJson = buildJsonObject {
            put("context", buildJsonObject {
                put("client", buildJsonObject {
                    put("clientName", JsonPrimitive("WEB_REMIX"))
                    put("clientVersion", JsonPrimitive("1.20240901.01.00"))
                    put("hl", JsonPrimitive("es"))
                    put("gl", JsonPrimitive("ES"))
                })
            })
            if (continuation != null) {
                put("continuation", JsonPrimitive(continuation))
            } else {
                put("browseId", JsonPrimitive(browseId))
            }
        }.toString()

        val authHeader = buildSapIsIdAuthHeader(session.cookie, session.sapisid)
        val cookieHeader = if (session.cookie.contains("SOCS=")) session.cookie else "${session.cookie}; $CONSENT_COOKIE"

        val reqBuilder = HttpRequest.newBuilder()
            .uri(URI.create("https://music.youtube.com/youtubei/v1/browse?prettyPrint=false"))
            .timeout(Duration.ofSeconds(20))
            .header("Content-Type", "application/json")
            .header("Origin", "https://music.youtube.com")
            .header("Referer", "https://music.youtube.com/")
            .header("X-Origin", "https://music.youtube.com")
            .header("Cookie", cookieHeader)
            .header("X-YouTube-Client-Name", "67")
            .header("X-YouTube-Client-Version", "1.20240901.01.00")
            .header("X-Goog-AuthUser", session.authUser.ifBlank { "0" })
            .header("User-Agent", DESKTOP_USER_AGENT)
            .POST(HttpRequest.BodyPublishers.ofString(bodyJson))

        if (!authHeader.isNullOrBlank()) {
            reqBuilder.header("Authorization", authHeader)
        }

        val response = httpClient.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofString())
        if (response.statusCode() !in 200..299) {
            throw YouTubeApiException(response.statusCode(), null, "InnerTube HTTP ${response.statusCode()}")
        }
        val body = response.body()
        if (body.isBlank()) {
            throw YouTubeApiException(500, null, "InnerTube devolvió una respuesta vacía")
        }
        return json.parseToJsonElement(body).jsonObject
    }

    internal data class ParsedPage<T>(val items: List<T>, val nextContinuation: String? = null)

    private val DURATION_PATTERN = Regex("^\\d{1,3}:[0-5]\\d(:[0-5]\\d)?$")

    internal fun parsePlaylistsPage(root: JsonObject): ParsedPage<YouTubePlaylistSummary> {
        val playlists = mutableListOf<YouTubePlaylistSummary>()
        val seenIds = HashSet<String>()
        forEachObject(root, "musicTwoRowItemRenderer") { renderer ->
            val browseId = renderer["navigationEndpoint"]?.jsonObject
                ?.get("browseEndpoint")?.jsonObject
                ?.get("browseId")?.jsonPrimitive?.contentOrNull.orEmpty()
            val title = firstText(renderer["title"]?.jsonObject).orEmpty()
            if (browseId.isBlank() || title.isBlank()) return@forEachObject
            if (title.equals("Nueva lista", true) || title.equals("New playlist", true)) return@forEachObject
            if (!seenIds.add(browseId)) return@forEachObject

            val cover = renderer["thumbnailRenderer"]?.jsonObject
                ?.get("musicThumbnailRenderer")?.jsonObject
                ?.get("thumbnail")?.jsonObject
                ?.get("thumbnails")?.jsonArray
                ?.lastOrNull()?.jsonObject
                ?.get("url")?.jsonPrimitive?.contentOrNull

            playlists += YouTubePlaylistSummary(
                id = browseId,
                title = title,
                description = "Sincronizado desde YouTube Music",
                cover = cover,
                isLiked = browseId.equals("VLLM", true) || browseId.equals("LM", true)
            )
        }
        if (playlists.isEmpty()) {
            forEachObject(root, "musicResponsiveListItemRenderer") { renderer ->
                val browseId = renderer["navigationEndpoint"]?.jsonObject
                    ?.get("browseEndpoint")?.jsonObject
                    ?.get("browseId")?.jsonPrimitive?.contentOrNull.orEmpty()
                val cols = renderer["flexColumns"]?.jsonArray
                val title = cols?.firstOrNull()?.jsonObject?.let { columnTexts(it).firstOrNull() }.orEmpty()
                if (browseId.isBlank() || title.isBlank()) return@forEachObject
                if (!browseId.startsWith("VL") && !browseId.startsWith("FEmusic_")) return@forEachObject
                if (!seenIds.add(browseId)) return@forEachObject
                playlists += YouTubePlaylistSummary(
                    id = browseId,
                    title = title,
                    description = "Sincronizado desde YouTube Music",
                    isLiked = browseId.equals("VLLM", true) || browseId.equals("LM", true)
                )
            }
        }
        return ParsedPage(playlists, findContinuationToken(root))
    }

    internal fun parseTracksPage(root: JsonObject): ParsedPage<MusicHit> {
        val tracks = mutableListOf<MusicHit>()
        val seenIds = HashSet<String>()
        forEachObject(root, "musicResponsiveListItemRenderer") { renderer ->
            val videoId = videoIdOf(renderer)
            if (videoId.isBlank() || !seenIds.add(videoId)) return@forEachObject
            val cols = renderer["flexColumns"]?.jsonArray ?: return@forEachObject
            val title = cols.firstOrNull()?.jsonObject?.let { columnTexts(it).firstOrNull() }.orEmpty()
            if (title.isBlank()) return@forEachObject

            val artistRuns = cols.getOrNull(1)?.jsonObject?.let { columnTexts(it) }.orEmpty()
            val artist = artistRuns.firstOrNull { !DURATION_PATTERN.matches(it) && it != "•" }.orEmpty()
                .ifBlank { "YouTube Music" }

            var durationMs = 210_000L
            loop@ for (i in 0 until cols.size) {
                for (run in columnTexts(cols[i].jsonObject)) {
                    if (DURATION_PATTERN.matches(run)) {
                        durationMs = parseDurationMs(run)
                        break@loop
                    }
                }
            }

            val cover = renderer["thumbnail"]?.jsonObject
                ?.get("musicThumbnailRenderer")?.jsonObject
                ?.get("thumbnail")?.jsonObject
                ?.get("thumbnails")?.jsonArray
                ?.lastOrNull()?.jsonObject
                ?.get("url")?.jsonPrimitive?.contentOrNull
                ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

            tracks += MusicHit(
                videoId = videoId,
                title = title,
                artist = artist,
                durationMs = durationMs,
                thumbnail = cover
            )
        }
        return ParsedPage(tracks, findContinuationToken(root))
    }

    internal fun findContinuationToken(root: JsonObject): String? {
        var found: String? = null
        forEachObject(root, "continuationItemRenderer") { renderer ->
            if (found == null) {
                found = renderer["continuationEndpoint"]?.jsonObject
                    ?.get("continuationCommand")?.jsonObject
                    ?.get("token")?.jsonPrimitive?.contentOrNull
                    ?.takeIf { it.isNotBlank() }
            }
        }
        if (found != null) return found
        forEachObject(root, "nextContinuationData") { data ->
            if (found == null) {
                found = data["continuation"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            }
        }
        return found
    }

    private fun videoIdOf(renderer: JsonObject): String =
        renderer["playlistItemData"]?.jsonObject?.get("videoId")?.jsonPrimitive?.contentOrNull.orEmpty()
            .ifBlank {
                renderer["navigationEndpoint"]?.jsonObject
                    ?.get("watchEndpoint")?.jsonObject
                    ?.get("videoId")?.jsonPrimitive?.contentOrNull.orEmpty()
            }
            .ifBlank {
                renderer["overlay"]?.jsonObject
                    ?.get("musicItemThumbnailOverlayRenderer")?.jsonObject
                    ?.get("content")?.jsonObject
                    ?.get("musicPlayButtonRenderer")?.jsonObject
                    ?.get("playNavigationEndpoint")?.jsonObject
                    ?.get("watchEndpoint")?.jsonObject
                    ?.get("videoId")?.jsonPrimitive?.contentOrNull.orEmpty()
            }

    private fun firstText(obj: JsonObject?): String? {
        if (obj == null) return null
        val fromRuns = obj["runs"]?.jsonArray?.firstOrNull()?.jsonObject?.get("text")?.jsonPrimitive?.contentOrNull
        if (!fromRuns.isNullOrBlank()) return fromRuns
        return obj["simpleText"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
    }

    private fun columnTexts(col: JsonObject): List<String> {
        val runs = col["musicResponsiveListItemFlexColumnRenderer"]?.jsonObject
            ?.get("text")?.jsonObject
            ?.get("runs")?.jsonArray ?: return emptyList()
        return runs.mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull?.takeIf { t -> t.isNotBlank() } }
    }

    private fun parseDurationMs(text: String): Long {
        var seconds = 0L
        for (part in text.split(':')) {
            seconds = seconds * 60L + (part.toLongOrNull() ?: 0L)
        }
        return seconds * 1000L
    }

    private fun forEachObject(node: JsonObject, targetKey: String, visitor: (JsonObject) -> Unit) {
        for ((k, v) in node) {
            if (k == targetKey && v is JsonObject) {
                visitor(v)
            }
            when (v) {
                is JsonObject -> forEachObject(v, targetKey, visitor)
                is JsonArray -> forEachArray(v, targetKey, visitor)
                else -> {}
            }
        }
    }

    private fun forEachArray(array: JsonArray, targetKey: String, visitor: (JsonObject) -> Unit) {
        for (item in array) {
            when (item) {
                is JsonObject -> forEachObject(item, targetKey, visitor)
                is JsonArray -> forEachArray(item, targetKey, visitor)
                else -> {}
            }
        }
    }
}
