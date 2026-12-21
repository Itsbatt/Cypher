package com.cypher.desktop.connect

import com.cypher.desktop.app.AppState
import com.cypher.desktop.core.Track
import com.cypher.shared.stats.ListeningRow
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.util.UUID

@Serializable
data class MobileHandoffPayload(
    val handoffId: Long,
    val videoId: String? = null,
    val title: String,
    val artist: String = "",
    val album: String = "Cypher",
    val artwork: String? = null,
    val durationMs: Long = 0,
    val positionMs: Long = 0
)

/** Una fila de la cola, tal como la ve el mando del móvil. */
@Serializable
data class RemoteQueueItem(
    val id: String,
    val title: String = "",
    val artist: String = "",
    val artwork: String? = null,
    val durationMs: Long = 0
)

@Serializable
data class RemotePlaylist(val id: String, val name: String, val count: Int)

/** Estado en tiempo real del móvil conectado, para controlarlo desde el PC (Cypher Connect). */
@Serializable
data class PhoneStatus(
    val deviceId: String = "",
    val deviceName: String = "Cypher Móvil",
    val videoId: String? = null,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val artwork: String? = null,
    val playing: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val volume: Float = 0.8f,
    val queue: List<RemoteQueueItem> = emptyList(),
    val queueIndex: Int = -1,
    val shuffle: Boolean = false,
    val repeat: String = "OFF",
    val isControllingPc: Boolean = false,
    val updatedAt: Long = 0L
)

@Serializable
data class PhoneTrackPayload(
    val videoId: String = "",
    val query: String = "",
    val title: String = "",
    val artist: String = "",
    val album: String = "Cypher",
    val artwork: String? = null,
    val durationMs: Long = 0L
)

/** Orden enviada desde el PC hacia el móvil conectado. */
@Serializable
data class PhoneCommand(
    val id: Long,
    val action: String,
    val value: String? = null,
    val videoId: String? = null,
    val query: String? = null,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val artwork: String? = null,
    val durationMs: Long = 0L,
    val positionMs: Long = 0L,
    val tracks: List<PhoneTrackPayload> = emptyList(),
    val startIndex: Int = 0,
    val from: Int? = null,
    val to: Int? = null,
    val next: Boolean = false
)

@Serializable
data class PhoneCommandBatch(
    val latestId: Long,
    val commands: List<PhoneCommand>
)

/** Lo que el PC debe hacer con una orden de reproducción. */
enum class PlaybackIntent { PLAY, PAUSE, TOGGLE }

/**
 * `play` pide sonar y `pause` pide callar; ninguno de los dos invierte el estado.
 *
 * Antes los dos acababan en `togglePlayback()`, así que pedir «play» mientras sonaba una
 * canción la pausaba. Al leerlo como intención, la prueba puede fijar esa regla.
 */
fun playbackIntent(action: String): PlaybackIntent? = when (action) {
    "play" -> PlaybackIntent.PLAY
    "pause" -> PlaybackIntent.PAUSE
    "toggle" -> PlaybackIntent.TOGGLE
    else -> null
}

/**
 * Una canción que llega del mando del móvil.
 *
 * Puede traer el vídeo de YouTube, o solo texto: un archivo local del teléfono no tiene
 * vídeo, así que el PC tiene que buscar su equivalente en YouTube Music.
 */
data class RemoteTrackRequest(
    val videoId: String = "",
    val query: String = "",
    val title: String = "",
    val artist: String = "",
    val durationMs: Long = 0L,
    val artwork: String? = null
) {
    val isResolved: Boolean get() = videoId.isNotBlank()
}

/**
 * Lee las filas de `play_tracks` conservando el orden y el número de cada canción.
 *
 * Antes se descartaban las filas sin vídeo, y entonces `startIndex` apuntaba a otra
 * canción: el móvil pedía una y el PC reproducía la siguiente. Ahora cada fila ocupa su
 * sitio; las que no traen vídeo se resuelven después por título y artista.
 */
fun parseRemoteTracks(array: JsonArray?): List<RemoteTrackRequest> {
    if (array == null) return emptyList()
    return array.mapNotNull { row ->
        val obj = row as? JsonObject ?: return@mapNotNull null
        val videoId = obj["videoId"]?.jsonPrimitive?.content?.trim().orEmpty()
        val title = obj["title"]?.jsonPrimitive?.content?.trim().orEmpty()
        val artist = obj["artist"]?.jsonPrimitive?.content?.trim().orEmpty()
        val explicitQuery = obj["query"]?.jsonPrimitive?.content?.trim().orEmpty()
        val query = explicitQuery.ifBlank { listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ") }
        if (videoId.isBlank() && query.isBlank()) return@mapNotNull null
        RemoteTrackRequest(
            videoId = videoId,
            query = query,
            title = title.ifBlank { "Cypher Remote" },
            artist = artist.ifBlank { "YouTube Music" },
            durationMs = obj["durationMs"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L,
            artwork = obj["artwork"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
        )
    }
}

@Serializable
data class ConnectStatus(
    val connected: Boolean = true,
    val videoId: String? = null,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val artwork: String? = null,
    val playing: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val volume: Float = 1.0f,
    /** Cola del PC, para que el móvil pueda verla y cambiarla como si fuera suya. */
    val queue: List<RemoteQueueItem> = emptyList(),
    val queueIndex: Int = -1,
    val shuffle: Boolean = false,
    val repeat: String = "OFF",
    val handoff: MobileHandoffPayload? = null
)

/**
 * Cypher Connect LAN Server.
 * Enables real-time remote control from Cypher Android app and any local web browser.
 */
class ConnectServer(
    private val appState: AppState,
    val port: Int = 8484
) : AutoCloseable {

    private val scope = CoroutineScope(Dispatchers.Default)
    private var server: HttpServer? = null
    private var executor: java.util.concurrent.ExecutorService? = null
    val token: String = UUID.randomUUID().toString().take(8)

    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    private val phoneCommandLock = Object()
    private val phoneCommandSeq = java.util.concurrent.atomic.AtomicLong(0L)
    private val phoneCommands = ArrayDeque<PhoneCommand>()
    @Volatile
    private var serverRunning = false

    var activeIp: String = findLanIp()

    val lanIp: String
        get() = activeIp

    val connectUrl: String
        get() = "http://$activeIp:$port?token=$token"

    fun start() {
        if (server != null) return
        runCatching {
            val s = HttpServer.create(InetSocketAddress(port), 0)
            s.createContext("/api/status") { handleStatus(it) }
            s.createContext("/api/action") { handleAction(it) }
            s.createContext("/api/stats") { handleStats(it) }
            s.createContext("/api/playlists") { handlePlaylists(it) }
            s.createContext("/api/phone/status") { handlePhoneStatus(it) }
            s.createContext("/api/phone/commands") { handlePhoneCommands(it) }
            s.createContext("/") { handleWebRemote(it) }
            // Sin esto el servidor atiende una petición cada vez. El móvil pregunta cada
            // segundo y cualquier petición lenta lo dejaba sin respuesta: se desconectaba.
            // 16 hilos para atender estado, acciones y el canal long-poll hacia el móvil sin bloqueos.
            val pool = java.util.concurrent.Executors.newFixedThreadPool(16) { runnable ->
                Thread(runnable, "cypher-connect").apply { isDaemon = true }
            }
            s.executor = pool
            serverRunning = true
            s.start()
            server = s
            executor = pool
        }.onFailure {
            System.err.println("Cypher ConnectServer failed to bind to port $port: ${it.message}")
        }
    }

    fun stop() {
        serverRunning = false
        synchronized(phoneCommandLock) { phoneCommandLock.notifyAll() }
        server?.stop(0)
        server = null
        // Sin esto cada reinicio dejaba hilos vivos para siempre.
        executor?.shutdownNow()
        executor = null
    }

    /** Encola una orden para el móvil conectado y despierta inmediatamente su canal long-poll. */
    fun enqueuePhoneCommand(
        action: String,
        value: String? = null,
        videoId: String? = null,
        query: String? = null,
        title: String? = null,
        artist: String? = null,
        album: String? = null,
        artwork: String? = null,
        durationMs: Long = 0L,
        positionMs: Long = 0L,
        tracks: List<PhoneTrackPayload> = emptyList(),
        startIndex: Int = 0,
        from: Int? = null,
        to: Int? = null,
        next: Boolean = false
    ): PhoneCommand {
        val cmd = PhoneCommand(
            id = phoneCommandSeq.incrementAndGet(),
            action = action,
            value = value,
            videoId = videoId,
            query = query,
            title = title,
            artist = artist,
            album = album,
            artwork = artwork,
            durationMs = durationMs,
            positionMs = positionMs,
            tracks = tracks,
            startIndex = startIndex,
            from = from,
            to = to,
            next = next
        )
        synchronized(phoneCommandLock) {
            phoneCommands.addLast(cmd)
            while (phoneCommands.size > 48) phoneCommands.removeFirst()
            phoneCommandLock.notifyAll()
        }
        return cmd
    }

    override fun close() = stop()

    private fun isTokenValidIfPresent(exchange: HttpExchange): Boolean {
        val headerToken = exchange.requestHeaders.getFirst("X-Cypher-Token")?.trim()
        val queryToken = exchange.requestURI.rawQuery
            ?.split('&')
            ?.firstOrNull { it.startsWith("token=") }
            ?.substringAfter("token=")
            ?.trim()
        val supplied = headerToken ?: queryToken ?: return true
        return supplied == token
    }

    private fun handleStatus(exchange: HttpExchange) {
        if (exchange.requestMethod != "GET") {
            exchange.sendResponseHeaders(405, -1)
            return
        }
        if (!isTokenValidIfPresent(exchange)) {
            exchange.sendResponseHeaders(401, -1)
            return
        }
        val playback = appState.playback.value
        val track = playback.track
        val extractedVid = track?.id?.let { id ->
            when {
                id.startsWith("yt:") -> id.removePrefix("yt:").substringBefore(":")
                id.startsWith("yt_") -> id.removePrefix("yt_").substringBefore(":")
                else -> null
            }
        }
        val ui = appState.state.value
        val data = ui.data
        // Cuando suena una canción de YouTube, la cola viva es `onlineQueue` y no `queue`.
        // Se entrega la que esté en uso para que el mando del móvil vea lo correcto.
        val playingOnline = ui.queue.isEmpty() && ui.onlineQueue.isNotEmpty()
        val remoteQueue = if (playingOnline) {
            ui.onlineQueue.take(400).map { hit ->
                RemoteQueueItem(
                    id = "yt:${hit.videoId}",
                    title = hit.title,
                    artist = hit.artist,
                    artwork = hit.thumbnail ?: "https://i.ytimg.com/vi/${hit.videoId}/hqdefault.jpg",
                    durationMs = hit.durationMs
                )
            }
        } else {
            ui.queue.take(400).map { id ->
                val local = data.track(id)
                val remote = data.remoteTrack(id)
                RemoteQueueItem(
                    id = id,
                    title = local?.title ?: remote?.title ?: "Pista desconocida",
                    artist = local?.artist ?: remote?.artist.orEmpty(),
                    artwork = local?.artwork ?: remote?.artworkUrl,
                    durationMs = local?.durationMs ?: remote?.durationMs ?: 0L
                )
            }
        }
        val status = ConnectStatus(
            connected = true,
            videoId = extractedVid,
            title = track?.title ?: "Sin reproducción",
            artist = track?.artist ?: "",
            album = track?.album ?: "",
            artwork = track?.artwork,
            playing = playback.playing,
            positionMs = playback.positionMs,
            durationMs = playback.durationMs,
            volume = data.preferences.volume,
            queue = remoteQueue,
            queueIndex = if (playingOnline) ui.onlineIndex else ui.queueIndex,
            shuffle = data.preferences.shuffle,
            repeat = data.preferences.repeat,
            handoff = appState.currentMobileHandoff()
        )
        val jsonBytes = json.encodeToString(status).toByteArray(Charsets.UTF_8)
        exchange.responseHeaders.add("Content-Type", "application/json; charset=utf-8")
        exchange.sendResponseHeaders(200, jsonBytes.size.toLong())
        exchange.responseBody.use { it.write(jsonBytes) }
    }

    /** La cola viva: la de YouTube cuando `queue` está vacía (lo normal al mandar del móvil). */
    private fun usingOnlineQueue(): Boolean {
        val ui = appState.state.value
        return ui.queue.isEmpty() && ui.onlineQueue.isNotEmpty()
    }

    private fun handleAction(exchange: HttpExchange) {
        if (exchange.requestMethod == "OPTIONS") {
            exchange.sendResponseHeaders(204, -1)
            return
        }
        if (exchange.requestMethod != "POST") {
            exchange.sendResponseHeaders(405, -1)
            return
        }
        if (!isTokenValidIfPresent(exchange)) {
            exchange.sendResponseHeaders(401, -1)
            return
        }

        val body = exchange.requestBody.bufferedReader(Charsets.UTF_8).use { it.readText() }
        var accepted = true
        runCatching {
            val element = json.parseToJsonElement(body) as? JsonObject
            val action = element?.get("action")?.jsonPrimitive?.content ?: ""
            val value = element?.get("value")?.jsonPrimitive?.content

            when (action) {
                "play", "pause", "toggle" -> when (playbackIntent(action)) {
                    PlaybackIntent.PLAY -> appState.setPlaying(true)
                    PlaybackIntent.PAUSE -> appState.setPlaying(false)
                    PlaybackIntent.TOGGLE -> appState.togglePlayback()
                    null -> accepted = false
                }
                "next" -> appState.playNext()
                "previous" -> appState.playPrevious()
                "volume" -> {
                    val vol = value?.toFloatOrNull()?.coerceIn(0f, 1f)
                    if (vol != null) appState.setVolume(vol)
                }
                "seek" -> {
                    val frac = value?.toFloatOrNull()?.coerceIn(0f, 1f)
                    if (frac != null) appState.seek(frac)
                }
                "play_track" -> {
                    val vid = (element?.get("videoId")?.jsonPrimitive?.content ?: value)?.trim().orEmpty()
                    if (vid.isNotBlank()) {
                        val title = element?.get("title")?.jsonPrimitive?.content ?: "Cypher Remote"
                        val artist = element?.get("artist")?.jsonPrimitive?.content ?: "YouTube Music"
                        val artwork = element?.get("artwork")?.jsonPrimitive?.content
                        val dur = element?.get("durationMs")?.jsonPrimitive?.content?.toLongOrNull() ?: 0L
                        val posMs = element?.get("positionMs")?.jsonPrimitive?.content?.toLongOrNull() ?: 0L
                        appState.playRemoteHandoff(vid, title, artist, dur, artwork, posMs)
                    } else {
                        // Archivo sin vídeo de YouTube: se busca por título y artista.
                        val query = element?.get("query")?.jsonPrimitive?.content ?: value
                        if (!query.isNullOrBlank()) appState.playRemoteQuery(query)
                        else accepted = false
                    }
                }
                // Una playlist o la cola del móvil, en el mismo orden.
                "play_tracks" -> {
                    val requests = parseRemoteTracks(element?.get("tracks") as? JsonArray)
                    if (requests.isEmpty()) {
                        accepted = false
                    } else {
                        val start = element?.get("startIndex")?.jsonPrimitive?.content?.toIntOrNull() ?: 0
                        val name = element?.get("name")?.jsonPrimitive?.content
                        appState.playRemoteRequests(requests, start, name ?: "Cypher móvil")
                    }
                }
                "play_query" -> {
                    if (value.isNullOrBlank()) accepted = false else appState.playRemoteQuery(value)
                }
                "queue_move" -> {
                    val from = element?.get("from")?.jsonPrimitive?.content?.toIntOrNull()
                    val to = element?.get("to")?.jsonPrimitive?.content?.toIntOrNull()
                    if (from == null || to == null) accepted = false
                    else if (usingOnlineQueue()) appState.moveOnlineQueue(from, to)
                    else appState.moveQueue(from, to)
                }
                "ack_handoff" -> {
                    val id = value?.toLongOrNull()
                    if (id != null) appState.ackMobileHandoff(id)
                }
                // ---- mando de la cola y de las listas, como si el móvil fuera el PC
                "play_queue" -> {
                    val index = value?.toIntOrNull()
                    if (index != null) {
                        if (usingOnlineQueue()) appState.playOnlineIndex(index)
                        else {
                            val queue = appState.state.value.queue
                            if (index in queue.indices) appState.playQueue(queue, index)
                        }
                    } else accepted = false
                }
                "queue_remove" -> {
                    val index = value?.toIntOrNull()
                    if (index == null) accepted = false
                    else if (usingOnlineQueue()) appState.removeOnlineFromQueue(index)
                    else appState.removeFromQueue(index)
                }
                "queue_add" -> {
                    val id = value?.trim().orEmpty()
                    val ui = appState.state.value
                    val known = ui.data.track(id) != null || ui.data.remoteTrack(id) != null
                    if (id.isBlank() || !known) accepted = false else appState.addToQueue(id)
                }
                // Una canción que solo existe en el móvil: el PC la añade por su vídeo.
                "queue_add_track" -> {
                    val videoId = (element?.get("videoId")?.jsonPrimitive?.content ?: value)?.trim().orEmpty()
                    val title = element?.get("title")?.jsonPrimitive?.content ?: "Cypher Remote"
                    val artist = element?.get("artist")?.jsonPrimitive?.content ?: "YouTube Music"
                    val dur = element?.get("durationMs")?.jsonPrimitive?.content?.toLongOrNull() ?: 0L
                    val artwork = element?.get("artwork")?.jsonPrimitive?.content
                    val next = element?.get("next")?.jsonPrimitive?.content == "true"
                    val query = element?.get("query")?.jsonPrimitive?.content?.trim().orEmpty()
                    if (videoId.isBlank() && query.isBlank()) accepted = false
                    else if (!appState.addRemoteToQueue(videoId, title, artist, dur, artwork, next, query)) accepted = false
                }
                // Radio de una canción del móvil: se genera y suena aquí.
                "radio" -> {
                    val videoId = element?.get("videoId")?.jsonPrimitive?.content?.trim().orEmpty()
                    val title = element?.get("title")?.jsonPrimitive?.content ?: ""
                    val artist = element?.get("artist")?.jsonPrimitive?.content ?: ""
                    if (videoId.isBlank() && title.isBlank()) accepted = false
                    else appState.playRemoteRadio(videoId, title, artist)
                }
                "queue_clear" -> if (usingOnlineQueue()) appState.clearOnlineQueue() else appState.clearQueue()
                "play_playlist" -> value?.takeIf { it.isNotBlank() }?.let { id ->
                    val shuffled = element?.get("shuffled")?.jsonPrimitive?.content == "true"
                    appState.playPlaylist(id, shuffled)
                }
                "shuffle" -> appState.toggleShuffle()
                "repeat" -> appState.cycleRepeat()
                else -> accepted = false
            }
        }.onFailure { accepted = false }

        val resp = """{"success":$accepted}""".toByteArray(Charsets.UTF_8)
        exchange.responseHeaders.add("Content-Type", "application/json")
        exchange.sendResponseHeaders(200, resp.size.toLong())
        exchange.responseBody.use { it.write(resp) }
    }

    /**
     * Escuchas de este PC, para que el móvil sume las horas de los dos equipos.
     *
     * Solo se envía: el PC guarda lo que suena aquí y lo entrega al móvil. Los datos del
     * móvil no se mezclan ni se muestran en el PC.
     */
    /** Listas del PC, para arrancarlas desde el móvil. */
    private fun handlePlaylists(exchange: HttpExchange) {
        if (exchange.requestMethod != "GET") {
            exchange.sendResponseHeaders(405, -1)
            return
        }
        if (!isTokenValidIfPresent(exchange)) {
            exchange.sendResponseHeaders(401, -1)
            return
        }
        val rows = appState.state.value.data.playlists.map { RemotePlaylist(it.id, it.name, it.trackIds.size) }
        val bytes = json.encodeToString(rows).toByteArray(Charsets.UTF_8)
        exchange.responseHeaders.add("Content-Type", "application/json; charset=utf-8")
        exchange.sendResponseHeaders(200, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    private fun handleStats(exchange: HttpExchange) {
        if (exchange.requestMethod != "GET") {
            exchange.sendResponseHeaders(405, -1)
            return
        }
        if (!isTokenValidIfPresent(exchange)) {
            exchange.sendResponseHeaders(401, -1)
            return
        }
        val rows: List<ListeningRow> = appState.exportListeningRows()
        val bytes = json.encodeToString(rows).toByteArray(Charsets.UTF_8)
        exchange.responseHeaders.add("Content-Type", "application/json; charset=utf-8")
        exchange.sendResponseHeaders(200, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    /** El móvil publica su estado actual (pista, cola, volumen) para controlarlo desde el PC. */
    private fun handlePhoneStatus(exchange: HttpExchange) {
        if (exchange.requestMethod == "OPTIONS") {
            exchange.sendResponseHeaders(204, -1)
            return
        }
        if (exchange.requestMethod != "POST") {
            exchange.sendResponseHeaders(405, -1)
            return
        }
        if (!isTokenValidIfPresent(exchange)) {
            exchange.sendResponseHeaders(401, -1)
            return
        }
        val body = exchange.requestBody.bufferedReader(Charsets.UTF_8).use { it.readText() }
        val parsed = runCatching { json.decodeFromString<PhoneStatus>(body) }.getOrNull()
        if (parsed == null) {
            exchange.sendResponseHeaders(400, -1)
            return
        }
        appState.onPhoneStatusReceived(parsed.copy(updatedAt = System.currentTimeMillis()))
        val controlling = appState.isControllingPhone()
        val resp = """{"ok":true,"pcControllingPhone":$controlling}""".toByteArray(Charsets.UTF_8)
        exchange.responseHeaders.add("Content-Type", "application/json; charset=utf-8")
        exchange.sendResponseHeaders(200, resp.size.toLong())
        exchange.responseBody.use { it.write(resp) }
    }

    /** Canal long-poll para entregar al móvil las órdenes del PC al instante. */
    private fun handlePhoneCommands(exchange: HttpExchange) {
        if (exchange.requestMethod != "GET") {
            exchange.sendResponseHeaders(405, -1)
            return
        }
        if (!isTokenValidIfPresent(exchange)) {
            exchange.sendResponseHeaders(401, -1)
            return
        }
        val after = exchange.requestURI.rawQuery
            ?.split('&')
            ?.firstOrNull { it.startsWith("after=") }
            ?.substringAfter("after=")
            ?.toLongOrNull() ?: -1L

        val batch = if (after < 0L) {
            PhoneCommandBatch(latestId = phoneCommandSeq.get(), commands = emptyList())
        } else {
            val deadline = System.currentTimeMillis() + 12_000L
            synchronized(phoneCommandLock) {
                while (serverRunning && phoneCommands.none { it.id > after }) {
                    val remaining = deadline - System.currentTimeMillis()
                    if (remaining <= 0L) break
                    runCatching { phoneCommandLock.wait(remaining) }
                }
                val pending = phoneCommands.filter { it.id > after }
                PhoneCommandBatch(
                    latestId = pending.lastOrNull()?.id ?: phoneCommandSeq.get(),
                    commands = pending
                )
            }
        }
        val bytes = json.encodeToString(batch).toByteArray(Charsets.UTF_8)
        exchange.responseHeaders.add("Content-Type", "application/json; charset=utf-8")
        exchange.sendResponseHeaders(200, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    private fun handleWebRemote(exchange: HttpExchange) {
        val path = exchange.requestURI.path
        if (path != "/" && path != "/index.html") {
            exchange.sendResponseHeaders(404, -1)
            return
        }

        val html = """
<!DOCTYPE html>
<html lang="es">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0, user-scalable=no">
    <title>Cypher Remote</title>
    <style>
        * { box-sizing: border-box; margin: 0; padding: 0; font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif; }
        body { background: #0E0A14; color: #FFF; min-height: 100vh; display: flex; flex-direction: column; align-items: center; justify-content: center; padding: 20px; }
        .card { width: 100%; max-width: 380px; background: rgba(30, 22, 42, 0.85); backdrop-filter: blur(20px); border: 1px solid rgba(255,255,255,0.1); border-radius: 28px; padding: 24px; box-shadow: 0 16px 40px rgba(0,0,0,0.6); text-align: center; }
        .artwork { width: 220px; height: 220px; border-radius: 20px; object-fit: cover; margin: 0 auto 20px; box-shadow: 0 12px 28px rgba(0,0,0,0.5); border: 1px solid rgba(255,255,255,0.12); }
        .title { font-size: 20px; font-weight: 700; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; margin-bottom: 6px; }
        .artist { font-size: 14px; color: #B3A5C7; margin-bottom: 24px; }
        .controls { display: flex; align-items: center; justify-content: center; gap: 20px; margin-bottom: 24px; }
        .btn { background: rgba(255,255,255,0.08); border: 1px solid rgba(255,255,255,0.15); color: #FFF; width: 56px; height: 56px; border-radius: 50%; display: flex; align-items: center; justify-content: center; font-size: 22px; cursor: pointer; transition: 0.15s; }
        .btn:active { transform: scale(0.92); background: rgba(255,255,255,0.2); }
        .btn-main { width: 72px; height: 72px; background: #C084FC; color: #0E0A14; border: none; font-size: 28px; }
        .slider-box { display: flex; align-items: center; gap: 12px; width: 100%; }
        .slider { flex: 1; accent-color: #C084FC; height: 6px; border-radius: 3px; cursor: pointer; }
        .badge { display: inline-block; font-size: 11px; font-weight: 700; letter-spacing: 1px; color: #C084FC; background: rgba(192, 132, 252, 0.15); padding: 4px 12px; border-radius: 12px; margin-bottom: 18px; }
    </style>
</head>
<body>
    <div class="card">
        <span class="badge">CYPHER CONNECT</span>
        <img id="art" class="artwork" src="" alt="Album Art" style="display:none;">
        <div id="title" class="title">Conectando...</div>
        <div id="artist" class="artist">Cypher PC</div>
        <div class="controls">
            <button class="btn" onclick="sendAction('previous')">⏮</button>
            <button id="playBtn" class="btn btn-main" onclick="sendAction('toggle')">▶</button>
            <button class="btn" onclick="sendAction('next')">⏭</button>
        </div>
        <div class="slider-box">
            <span>🔈</span>
            <input type="range" id="vol" class="slider" min="0" max="100" value="80" oninput="setVol(this.value)">
            <span>🔊</span>
        </div>
    </div>
    <script>
        const AUTH_TOKEN = "$token";
        async function fetchStatus() {
            try {
                const res = await fetch('/api/status', { headers: { 'X-Cypher-Token': AUTH_TOKEN } });
                const data = await res.json();
                document.getElementById('title').textContent = data.title || "Sin reproducción";
                document.getElementById('artist').textContent = data.artist || "Cypher PC";
                document.getElementById('playBtn').textContent = data.playing ? "⏸" : "▶";
                const art = document.getElementById('art');
                if (data.artwork) {
                    art.src = data.artwork;
                    art.style.display = 'block';
                } else {
                    art.style.display = 'none';
                }
                document.getElementById('vol').value = Math.round(data.volume * 100);
            } catch (e) {}
        }
        async function sendAction(act, val) {
            await fetch('/api/action', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json', 'X-Cypher-Token': AUTH_TOKEN },
                body: JSON.stringify({ action: act, value: val })
            });
            fetchStatus();
        }
        function setVol(val) {
            sendAction('volume', (val / 100).toString());
        }
        setInterval(fetchStatus, 1500);
        fetchStatus();
    </script>
</body>
</html>
        """.trimIndent()

        val bytes = html.toByteArray(Charsets.UTF_8)
        exchange.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
        exchange.sendResponseHeaders(200, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    fun findLanIp(): String {
        // 1. Direct OS routing table query for the outbound interface
        runCatching {
            java.net.DatagramSocket().use { socket ->
                socket.connect(java.net.InetSocketAddress("1.1.1.1", 80))
                val addr = socket.localAddress.hostAddress
                if (!addr.isNullOrBlank() && addr != "0.0.0.0" && !addr.startsWith("127.")) {
                    return addr
                }
            }
        }
        // 2. Iterate network interfaces, filtering out virtual / vmware / vbox / wsl / docker
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            var fallback = "127.0.0.1"
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                val name = (iface.name + " " + iface.displayName).lowercase()
                if (iface.isLoopback || !iface.isUp) continue
                if (name.contains("vbox") || name.contains("virtual") || name.contains("vmware") ||
                    name.contains("wsl") || name.contains("docker") || name.contains("pseudo") ||
                    name.contains("bluetooth") || name.contains("loopback")) continue
                val addresses = iface.inetAddresses
                while (addresses.hasMoreElements()) {
                    val addr = addresses.nextElement()
                    if (addr is InetAddress && !addr.isLoopbackAddress && addr.hostAddress.contains(".")) {
                        val ip = addr.hostAddress
                        if (ip.startsWith("192.168.56.")) continue // Ignore default VirtualBox subnet
                        if (ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172.")) {
                            return ip
                        }
                        fallback = ip
                    }
                }
            }
            fallback
        }.getOrDefault("127.0.0.1")
    }

    fun findAllLanIps(): List<String> {
        val list = mutableListOf<String>()
        val primary = findLanIp()
        if (primary != "127.0.0.1") list.add(primary)
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                val name = (iface.name + " " + iface.displayName).lowercase()
                if (iface.isLoopback || !iface.isUp) continue
                if (name.contains("vbox") || name.contains("virtual") || name.contains("vmware") ||
                    name.contains("wsl") || name.contains("docker") || name.contains("pseudo") ||
                    name.contains("bluetooth")) continue
                val addresses = iface.inetAddresses
                while (addresses.hasMoreElements()) {
                    val addr = addresses.nextElement()
                    if (addr is InetAddress && !addr.isLoopbackAddress && addr.hostAddress.contains(".")) {
                        val ip = addr.hostAddress
                        if (ip.startsWith("192.168.56.")) continue
                        if (!list.contains(ip)) list.add(ip)
                    }
                }
            }
        }
        if (list.isEmpty()) list.add("127.0.0.1")
        return list
    }
}
