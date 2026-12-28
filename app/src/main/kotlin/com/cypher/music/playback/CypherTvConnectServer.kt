package com.cypher.music.playback

import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.util.Log
import com.cypher.music.data.room.CypherDatabase
import com.cypher.music.data.room.toDomain
import com.cypher.music.model.AudioSourceType
import com.cypher.music.model.Track
import com.cypher.music.network.YouTubeRepository
import com.cypher.music.ui.utils.isAndroidTv
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/**
 * Lightweight LAN HTTP server (port 8484) that runs ONLY on Android TV devices.
 *
 * Speaks the exact same Cypher Connect protocol as Cypher PC so any phone running
 * Cypher can connect by IP (e.g. 192.168.0.35) or LAN auto-scan and control playback,
 * queue, volume, playlists, and track handoff on the TV.
 */
class CypherTvConnectServer private constructor(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val running = AtomicBoolean(false)
    @Volatile
    private var serverSocket: ServerSocket? = null
    private val youTubeRepository by lazy { YouTubeRepository() }

    fun start(port: Int = DEFAULT_PORT) {
        if (!context.isAndroidTv()) return
        if (!running.compareAndSet(false, true)) return

        scope.launch {
            runCatching {
                val socket = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(port))
                }
                serverSocket = socket
                Log.i(TAG, "Cypher TV Connect server listening on ${localLanIp() ?: "0.0.0.0"}:$port")
                while (running.get() && !socket.isClosed) {
                    val client = runCatching { socket.accept() }.getOrNull() ?: continue
                    scope.launch { handleClient(client) }
                }
            }.onFailure { err ->
                Log.w(TAG, "Cypher TV Connect server stopped: ${err.message}")
                running.set(false)
            }
        }
    }

    fun stop() {
        running.set(false)
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    private suspend fun handleClient(socket: Socket) {
        try {
            socket.soTimeout = 4000
            val input = BufferedInputStream(socket.getInputStream())
            val request = readHttpRequest(input) ?: return
            val path = request.path.substringBefore('?')

            val (statusCode, body) = when {
                request.method == "OPTIONS" -> 200 to "{}"
                request.method == "GET" && path == "/api/status" -> 200 to buildStatusJson()
                request.method == "POST" && path == "/api/action" -> {
                    val ok = handleAction(request.body)
                    if (ok) 200 to """{"ok":true}""" else 400 to """{"ok":false}"""
                }
                request.method == "GET" && path == "/api/playlists" -> 200 to buildPlaylistsJson()
                request.method == "GET" && path == "/api/stats" -> 200 to "[]"
                request.method == "POST" && path == "/api/phone/status" ->
                    200 to """{"ok":true,"pcControllingPhone":false}"""
                request.method == "GET" && path == "/api/phone/commands" ->
                    200 to """{"latestId":0,"commands":[]}"""
                else -> 404 to """{"error":"not_found"}"""
            }

            val bytes = body.toByteArray(Charsets.UTF_8)
            val statusText = when (statusCode) {
                200 -> "OK"
                400 -> "Bad Request"
                else -> "Not Found"
            }
            val header = buildString {
                append("HTTP/1.1 $statusCode $statusText\r\n")
                append("Content-Type: application/json; charset=utf-8\r\n")
                append("Content-Length: ${bytes.size}\r\n")
                append("Access-Control-Allow-Origin: *\r\n")
                append("Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n")
                append("Access-Control-Allow-Headers: Content-Type\r\n")
                append("Connection: close\r\n\r\n")
            }.toByteArray(Charsets.US_ASCII)

            socket.getOutputStream().apply {
                write(header)
                write(bytes)
                flush()
            }
        } catch (_: SocketTimeoutException) {
            // Client closed or timed out quietly
        } catch (err: Exception) {
            Log.d(TAG, "Client request error: ${err.message}")
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun buildStatusJson(): String {
        val manager = MusicPlayerManager.getInstance(context)
        val st = manager.state.value
        val track = st.currentTrack
        val posMs = manager.playbackPositionMs.value
        val durMs = st.durationMs.coerceAtLeast(track?.durationMs ?: 0L)
        val queueJson = JSONArray()
        st.queue.take(200).forEach { item ->
            queueJson.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("title", item.title)
                    put("artist", item.artist)
                    item.displayArtworkUrl?.takeIf { it.isNotBlank() }?.let { put("artwork", it) }
                    put("durationMs", item.durationMs)
                }
            )
        }
        val videoId = track?.let { ConnectPayload.videoIdFor(it) }?.takeIf { it.isNotBlank() }

        return JSONObject().apply {
            put("deviceType", "tv")
            put("deviceName", "Cypher TV (${Build.MODEL ?: "Android TV"})")
            put("title", track?.title ?: "Sin reproducción")
            put("artist", track?.artist ?: "Cypher TV")
            put("album", track?.album ?: "Cypher TV")
            track?.displayArtworkUrl?.takeIf { it.isNotBlank() }?.let { put("artwork", it) }
            if (videoId != null) put("videoId", videoId)
            put("playing", st.isPlaying)
            put("positionMs", posMs)
            put("durationMs", durMs)
            put("volume", currentTvVolume().toDouble())
            put("queue", queueJson)
            put("queueIndex", st.queueIndex)
            put("shuffle", st.isShuffle)
            put(
                "repeat",
                when (st.repeatMode) {
                    RepeatMode.ALL -> "ALL"
                    RepeatMode.ONE -> "ONE"
                    RepeatMode.OFF -> "OFF"
                }
            )
        }.toString()
    }

    private fun buildPlaylistsJson(): String {
        val db = CypherDatabase.getInstance(context)
        val arr = JSONArray()
        runCatching {
            val playlists = db.playlistDao().getAllPlaylists()
            playlists.forEach { pl ->
                val count = db.playlistDao().getOrderedTracks(pl.id).size
                arr.put(
                    JSONObject().apply {
                        put("id", pl.id)
                        put("name", pl.name ?: "Playlist")
                        put("count", count)
                    }
                )
            }
        }
        return arr.toString()
    }

    private suspend fun handleAction(rawBody: String): Boolean {
        val json = runCatching { JSONObject(rawBody) }.getOrNull() ?: return false
        val action = json.optString("action").trim().lowercase()
        val value = json.optString("value").takeIf { it.isNotBlank() && it != "null" }
        val manager = MusicPlayerManager.getInstance(context)

        when (action) {
            "toggle" -> withContext(Dispatchers.Main) { manager.togglePlayPause() }
            "play" -> withContext(Dispatchers.Main) {
                if (!manager.state.value.isPlaying) manager.togglePlayPause()
            }
            "pause" -> withContext(Dispatchers.Main) {
                if (manager.state.value.isPlaying) manager.pause()
            }
            "next" -> withContext(Dispatchers.Main) { manager.playNext() }
            "previous" -> withContext(Dispatchers.Main) { manager.playPrevious() }
            "seek" -> {
                val fraction = value?.toFloatOrNull() ?: return false
                withContext(Dispatchers.Main) { manager.seekToProgress(fraction.coerceIn(0f, 1f)) }
            }
            "volume" -> {
                val fraction = value?.toFloatOrNull() ?: return false
                setTvVolume(fraction)
            }
            "shuffle" -> withContext(Dispatchers.Main) { manager.toggleShuffle() }
            "repeat" -> withContext(Dispatchers.Main) { manager.toggleRepeat() }
            "play_queue" -> {
                val idx = value?.toIntOrNull() ?: return false
                withContext(Dispatchers.Main) { manager.jumpToQueueIndex(idx) }
            }
            "queue_remove" -> {
                val idx = value?.toIntOrNull() ?: return false
                withContext(Dispatchers.Main) { manager.removeFromQueue(idx) }
            }
            "queue_move" -> {
                val from = json.optInt("from", -1)
                val to = json.optInt("to", -1)
                if (from < 0 || to < 0) return false
                withContext(Dispatchers.Main) { manager.moveQueueItem(from, to) }
            }
            "queue_clear" -> withContext(Dispatchers.Main) { manager.clearQueue() }
            "play_track" -> {
                val track = resolveTrackFromJson(json, fallbackVideoId = value) ?: return false
                val posMs = json.optLong("positionMs", 0L).coerceAtLeast(0L)
                withContext(Dispatchers.Main) {
                    manager.playTrack(track, listOf(track), startPositionMs = posMs)
                }
            }
            "play_query" -> {
                val query = value?.trim().orEmpty()
                if (query.isBlank()) return false
                val found = runCatching { youTubeRepository.searchTracks(query).firstOrNull() }.getOrNull()
                    ?: return false
                withContext(Dispatchers.Main) {
                    manager.playTrack(found, listOf(found))
                }
            }
            "play_tracks" -> {
                val tracksArr = json.optJSONArray("tracks") ?: return false
                val resolved = ArrayList<Track>(tracksArr.length())
                for (i in 0 until tracksArr.length()) {
                    val item = tracksArr.optJSONObject(i) ?: continue
                    resolveTrackFromJson(item)?.let { resolved.add(it) }
                }
                if (resolved.isEmpty()) return false
                val startIdx = json.optInt("startIndex", 0).coerceIn(0, resolved.lastIndex)
                withContext(Dispatchers.Main) {
                    manager.playTrack(resolved[startIdx], resolved)
                }
            }
            "queue_add_track" -> {
                val track = resolveTrackFromJson(json) ?: return false
                val playNext = json.optString("next").equals("true", ignoreCase = true) ||
                    json.optBoolean("next", false)
                withContext(Dispatchers.Main) {
                    if (playNext) manager.enqueueNext(track) else manager.addToQueue(track)
                }
            }
            "play_playlist" -> {
                val playlistId = value ?: return false
                val db = CypherDatabase.getInstance(context)
                val tracks = runCatching {
                    db.playlistDao().getOrderedTracks(playlistId).map { it.toDomain() }
                }.getOrDefault(emptyList())
                if (tracks.isEmpty()) return false
                withContext(Dispatchers.Main) {
                    manager.playTrack(tracks.first(), tracks)
                }
            }
            "radio" -> {
                val seed = resolveTrackFromJson(json) ?: return false
                withContext(Dispatchers.Main) { manager.startRadio(seed) }
            }
            "ack_handoff" -> return true
            else -> return false
        }
        return true
    }

    private suspend fun resolveTrackFromJson(json: JSONObject, fallbackVideoId: String? = null): Track? {
        val rawVid = json.optString("videoId")
            .takeIf { it.isNotBlank() && it != "null" }
            ?: fallbackVideoId
        val cleanVid = rawVid?.let { extractVideoId(it) }?.takeIf { it.isNotBlank() }
        val title = json.optString("title").takeIf { it.isNotBlank() && it != "null" } ?: "Cypher"
        val artist = json.optString("artist").takeIf { it.isNotBlank() && it != "null" } ?: ""
        val album = json.optString("album").takeIf { it.isNotBlank() && it != "null" } ?: "Cypher"
        val artwork = json.optString("artwork").takeIf { it.isNotBlank() && it != "null" }
        val durationMs = json.optLong("durationMs", 0L).coerceAtLeast(0L)
        val query = json.optString("query").takeIf { it.isNotBlank() && it != "null" }
            ?: listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")

        if (cleanVid != null) {
            return Track(
                id = "yt_$cleanVid",
                title = title,
                artist = artist.ifBlank { "YouTube Music" },
                album = album,
                durationMs = durationMs,
                artworkUrl = artwork,
                streamUrl = cleanVid,
                sourceType = AudioSourceType.YOUTUBE
            )
        }
        if (query.isBlank()) return null
        return runCatching { youTubeRepository.searchTracks(query).firstOrNull() }.getOrNull()
    }

    private fun extractVideoId(raw: String): String {
        return raw.trim()
            .removePrefix("yt_")
            .removePrefix("yt:")
            .substringAfterLast("v=")
            .substringAfterLast("/")
            .substringBefore("?")
            .substringBefore("&")
            .substringBefore(":")
            .trim()
    }

    private fun currentTvVolume(): Float {
        return runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return 0.8f
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            (cur.toFloat() / max.toFloat()).coerceIn(0f, 1f)
        }.getOrDefault(0.8f)
    }

    private fun setTvVolume(fraction: Float) {
        runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val target = (fraction.coerceIn(0f, 1f) * max).roundToInt().coerceIn(0, max)
            am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
        }
    }

    private data class HttpRequest(
        val method: String,
        val path: String,
        val body: String
    )

    private fun readHttpRequest(input: BufferedInputStream): HttpRequest? {
        val headerBuf = ByteArrayOutputStream()
        var matched = 0
        while (headerBuf.size() < 16384) {
            val b = input.read()
            if (b == -1) break
            headerBuf.write(b)
            matched = when {
                matched == 0 && b == '\r'.code -> 1
                matched == 1 && b == '\n'.code -> 2
                matched == 2 && b == '\r'.code -> 3
                matched == 3 && b == '\n'.code -> 4
                else -> 0
            }
            if (matched == 4) break
        }
        val headerText = headerBuf.toString(Charsets.ISO_8859_1.name())
        val lines = headerText.split("\r\n").filter { it.isNotEmpty() }
        if (lines.isEmpty()) return null
        val requestParts = lines.first().split(' ')
        if (requestParts.size < 2) return null
        val method = requestParts[0].uppercase()
        val path = requestParts[1]

        var contentLength = 0
        for (i in 1 until lines.size) {
            val idx = lines[i].indexOf(':')
            if (idx > 0) {
                val key = lines[i].substring(0, idx).trim()
                if (key.equals("Content-Length", ignoreCase = true)) {
                    contentLength = lines[i].substring(idx + 1).trim().toIntOrNull() ?: 0
                }
            }
        }

        val body = if (contentLength in 1..524288) {
            val buf = ByteArray(contentLength)
            var readTotal = 0
            while (readTotal < contentLength) {
                val r = input.read(buf, readTotal, contentLength - readTotal)
                if (r == -1) break
                readTotal += r
            }
            String(buf, 0, readTotal, Charsets.UTF_8)
        } else {
            ""
        }

        return HttpRequest(method = method, path = path, body = body)
    }

    companion object {
        private const val TAG = "CypherTvConnect"
        const val DEFAULT_PORT = 8484

        @Volatile
        private var instance: CypherTvConnectServer? = null

        fun getInstance(context: Context): CypherTvConnectServer {
            return instance ?: synchronized(this) {
                instance ?: CypherTvConnectServer(context.applicationContext).also { instance = it }
            }
        }

        fun localLanIp(): String? {
            return runCatching {
                NetworkInterface.getNetworkInterfaces()?.toList()
                    ?.asSequence()
                    ?.filter { it.isUp && !it.isLoopback }
                    ?.flatMap { it.inetAddresses.toList().asSequence() }
                    ?.filterIsInstance<Inet4Address>()
                    ?.firstOrNull { !it.isLoopbackAddress && it.isSiteLocalAddress }
                    ?.hostAddress
            }.getOrNull()
        }
    }
}
