package com.cypher.music.playback

import android.content.Context
import android.net.ConnectivityManager
import com.cypher.music.model.AudioSourceType
import com.cypher.music.model.Track
import com.cypher.music.data.room.CypherDatabase
import com.cypher.music.data.room.PlaybackDailyDao
import com.cypher.music.data.room.PlaybackDailyEntity
import com.cypher.music.network.YouTubeRepository
import com.cypher.shared.stats.KnownTotals
import com.cypher.shared.stats.ListeningRow
import com.cypher.shared.stats.StatsSync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URL

class CypherConnectManager private constructor(private val context: Context) {

    private val prefs = context.getSharedPreferences("cypher_remote", Context.MODE_PRIVATE)

    /** Puerto del PC; se aprende del QR para respetar un puerto distinto del 8484. */
    @Volatile
    private var remotePort: Int = prefs.getInt("last_pc_port", 8484)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollJob: Job? = null
    private val youTubeRepository by lazy { YouTubeRepository() }
    @Volatile
    private var lastHandledHandoffId: Long = 0L

    /**
     * El usuario quiere seguir conectado. Mientras sea true, el móvil reintenta solo si el
     * PC no responde (wifi que se duerme, PC ocupado) en vez de darse por desconectado.
     */
    @Volatile
    private var wantConnected: Boolean = false

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private val _isRemoteActive = MutableStateFlow(false)
    val isRemoteActive: StateFlow<Boolean> = _isRemoteActive.asStateFlow()

    private val _pcIp = MutableStateFlow<String?>(null)
    val pcIp: StateFlow<String?> = _pcIp.asStateFlow()

    private val _remotePlayerState = MutableStateFlow(PlayerState())
    val remotePlayerState: StateFlow<PlayerState> = _remotePlayerState.asStateFlow()

    private val _remoteProgress = MutableStateFlow(0f)
    val remoteProgress: StateFlow<Float> = _remoteProgress.asStateFlow()

    private val _remotePositionMs = MutableStateFlow(0L)
    val remotePositionMs: StateFlow<Long> = _remotePositionMs.asStateFlow()

    private val _remoteVolume = MutableStateFlow(0.8f)
    val remoteVolume: StateFlow<Float> = _remoteVolume.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    /** Una canción de la cola del PC. */
    data class RemoteQueueItem(
        val id: String,
        val title: String,
        val artist: String,
        val artwork: String? = null,
        val durationMs: Long = 0
    )

    data class RemotePlaylist(val id: String, val name: String, val count: Int)

    private val _remoteQueue = MutableStateFlow<List<RemoteQueueItem>>(emptyList())
    val remoteQueue: StateFlow<List<RemoteQueueItem>> = _remoteQueue.asStateFlow()

    private val _remoteQueueIndex = MutableStateFlow(-1)
    val remoteQueueIndex: StateFlow<Int> = _remoteQueueIndex.asStateFlow()

    private val _remoteShuffle = MutableStateFlow(false)
    val remoteShuffle: StateFlow<Boolean> = _remoteShuffle.asStateFlow()

    private val _remoteRepeat = MutableStateFlow("OFF")
    val remoteRepeat: StateFlow<String> = _remoteRepeat.asStateFlow()

    private val _remotePlaylists = MutableStateFlow<List<RemotePlaylist>>(emptyList())
    val remotePlaylists: StateFlow<List<RemotePlaylist>> = _remotePlaylists.asStateFlow()

    init {
        val lastIp = prefs.getString("last_pc_ip", null)
        if (!lastIp.isNullOrBlank() && lastIp.count { it == '.' } == 3) {
            connect(lastIp, silent = true)
        }
    }

    fun cleanIp(raw: String): String {
        return raw.trim()
            .removePrefix("http://")
            .removePrefix("https://")
            .substringBefore(":")
            .substringBefore("?")
            .substringBefore("/")
    }

    /**
     * True cuando el texto es de Cypher PC y no un enlace de playlist: `http://<ip>:<puerto>`
     * o `cypher://connect`. Sin esto, el QR del PC se intentaba abrir como playlist.
     */
    fun isConnectCode(raw: String): Boolean {
        val value = raw.trim()
        if (value.startsWith("cypher://connect", ignoreCase = true)) return true
        if (!value.startsWith("http://", ignoreCase = true)) return false
        val host = value.removePrefix("http://").removePrefix("HTTP://")
            .substringBefore('/').substringBefore('?')
            .substringBefore(':')
        val parts = host.split('.')
        return parts.size == 4 && parts.all { part -> part.toIntOrNull()?.let { it in 0..255 } == true }
    }

    /** Conecta a partir del QR del PC: lee la IP y el puerto y deja el móvil como mando. */
    fun connectFromQr(raw: String, onResult: (Boolean, String) -> Unit = { _, _ -> }) {
        val ip = cleanIp(raw)
        if (ip.isBlank()) {
            onResult(false, "Ese código no tiene una dirección de PC")
            return
        }
        val port = Regex(":(\\d{2,5})").find(raw)?.groupValues?.get(1)?.toIntOrNull()
        connect(ip, port = port, activateRemote = true) { ok ->
            onResult(ok, if (ok) "Conectado a Cypher PC ($ip)" else "No se encontró Cypher PC en $ip")
        }
    }

    fun connect(
        targetIp: String,
        silent: Boolean = false,
        activateRemote: Boolean = true,
        port: Int? = null,
        onResult: (Boolean) -> Unit = {}
    ) {
        val ip = cleanIp(targetIp)
        if (ip.isBlank()) {
            onResult(false)
            return
        }
        if (port != null && port in 1..65535) {
            remotePort = port
            prefs.edit().putInt("last_pc_port", port).apply()
        }

        scope.launch {
            val ok = runCatching {
                val conn = URL("http://$ip:$remotePort/api/status").openConnection() as HttpURLConnection
                conn.connectTimeout = 2000
                conn.readTimeout = 2000
                conn.responseCode == 200
            }.getOrDefault(false)

            withContext(Dispatchers.Main) {
                if (ok) {
                    _pcIp.value = ip
                    wantConnected = true
                    _isConnected.value = true
                    if (activateRemote) {
                        _isRemoteActive.value = true
                    }
                    prefs.edit().putString("last_pc_ip", ip).putInt("last_pc_port", remotePort).apply()
                    startPolling(ip)
                    // Suma las escuchas de los dos equipos para que el Wrapped sea el total.
                    syncListeningStats(ip)
                    onResult(true)
                } else {
                    if (!silent) {
                        _isConnected.value = false
                        _isRemoteActive.value = false
                    }
                    onResult(false)
                }
            }
        }
    }

    fun disconnect() {
        wantConnected = false
        pollJob?.cancel()
        _isRemoteActive.value = false
        _isConnected.value = false
        _remotePlayerState.value = PlayerState()
        _remoteQueue.value = emptyList()
        _remoteQueueIndex.value = -1
        _remotePlaylists.value = emptyList()
    }

    fun setRemoteActive(active: Boolean) {
        _isRemoteActive.value = active
        // El sonido sale por el PC: lo que sonara en el teléfono se calla, si no se oyen
        // dos canciones a la vez.
        if (active) runCatching { MusicPlayerManager.activeInstance?.pause() }
        if (pollJob?.isActive != true) {
            // Si ya había un PC, se retoma la conexión sola; si no, no hay nada que hacer.
            _pcIp.value?.let { ip ->
                wantConnected = true
                startPolling(ip)
            }
        }
    }

    fun sendAction(action: String, value: String? = null, extra: Map<String, Any?> = emptyMap()) {
        val ip = _pcIp.value ?: return
        scope.launch {
            runCatching {
                val conn = URL("http://$ip:$remotePort/api/action").openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.connectTimeout = 3000
                conn.readTimeout = 4000
                // Sin reutilizar la conexión: un socket viejo del pool daba fallos sueltos.
                conn.setRequestProperty("Connection", "close")
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                val json = JSONObject().apply {
                    put("action", action)
                    if (value != null) put("value", value)
                    for ((k, v) in extra) {
                        if (v != null) put(k, v)
                    }
                }
                conn.outputStream.use { it.write(json.toString().toByteArray(Charsets.UTF_8)) }
                val ok = conn.responseCode == 200
                conn.disconnect()
                if (!ok) android.util.Log.w("CypherConnect", "El PC rechazó la acción $action")
            }
            delay(200)
            pollStatusOnce(ip)
        }
    }

    // ---- cola y listas del PC, controladas desde el teléfono
    fun playQueueIndex(index: Int) = sendAction("play_queue", index.toString())
    fun removeQueueItem(index: Int) = sendAction("queue_remove", index.toString())
    fun clearRemoteQueue() = sendAction("queue_clear")
    fun addToRemoteQueue(trackId: String) = sendAction("queue_add", trackId)
    fun playPlaylistOnPc(playlistId: String) = sendAction("play_playlist", playlistId)
    fun toggleRemoteShuffle() = sendAction("shuffle")
    fun cycleRemoteRepeat() = sendAction("repeat")

    /** Listas del PC, para arrancarlas desde el mando. */
    fun refreshPlaylists() {
        val ip = _pcIp.value
        if (ip.isNullOrBlank() || !_isConnected.value) return
        scope.launch {
            runCatching {
                val conn = URL("http://$ip:$remotePort/api/playlists").openConnection() as HttpURLConnection
                conn.requestMethod = "GET"
                conn.connectTimeout = 2000
                conn.readTimeout = 3000
                if (conn.responseCode != 200) return@runCatching
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                val array = org.json.JSONArray(text)
                val rows = ArrayList<RemotePlaylist>(array.length())
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    rows.add(RemotePlaylist(item.optString("id"), item.optString("name"), item.optInt("count")))
                }
                withContext(Dispatchers.Main) { _remotePlaylists.value = rows }
            }
        }
    }

    fun togglePlayPause() = sendAction("toggle")
    fun playNext() = sendAction("next")
    fun playPrevious() = sendAction("previous")
    fun seek(fraction: Float) = sendAction("seek", fraction.toString())
    fun setVolume(volume: Float) {
        _remoteVolume.value = volume
        sendAction("volume", volume.toString())
    }

    /**
     * Transfers the song currently loaded on this phone to Cypher PC (`play_track` action)
     * and switches the active output to the PC.
     */
    fun handoffPhoneToPc(onResult: (Boolean, String) -> Unit = { _, _ -> }) {
        val ip = _pcIp.value
        val manager = MusicPlayerManager.activeInstance
        val localState = manager?.state?.value
        val track = localState?.currentTrack
        if (ip.isNullOrBlank() || !_isConnected.value) {
            onResult(false, "No estás conectado a Cypher PC")
            return
        }
        if (track == null) {
            onResult(false, "No hay ninguna canción activa en el teléfono")
            return
        }

        val posMs = localState.currentPositionMs
        val durMs = localState.durationMs.coerceAtLeast(track.durationMs)
        scope.launch {
            val resolvedVid = if (track.sourceType == AudioSourceType.YOUTUBE) {
                extractCleanVideoId(track.streamUrl.ifBlank { track.id })
            } else {
                runCatching {
                    youTubeRepository.searchTracks("${track.artist} ${track.title}")
                        .firstOrNull()
                        ?.let { extractCleanVideoId(it.streamUrl.ifBlank { it.id }) }
                }.getOrNull().orEmpty()
            }

            if (resolvedVid.isBlank()) {
                withContext(Dispatchers.Main) {
                    onResult(false, "No se pudo encontrar el equivalente online de «${track.title}»")
                }
                return@launch
            }

            val ok = runCatching {
                val conn = URL("http://$ip:$remotePort/api/action").openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.connectTimeout = 2500
                conn.readTimeout = 2500
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                val payload = JSONObject().apply {
                    put("action", "play_track")
                    put("value", resolvedVid)
                    put("videoId", resolvedVid)
                    put("title", track.title)
                    put("artist", track.artist)
                    put("album", track.album)
                    put("durationMs", durMs)
                    if (!track.displayArtworkUrl.isNullOrBlank()) put("artwork", track.displayArtworkUrl)
                    put("positionMs", posMs)
                }
                conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                conn.responseCode == 200
            }.getOrDefault(false)

            withContext(Dispatchers.Main) {
                if (ok) {
                    manager.pause()
                    setRemoteActive(true)
                    onResult(true, "Enviada «${track.title}» a Cypher PC")
                } else {
                    onResult(false, "Cypher PC no aceptó la transferencia")
                }
            }
            delay(300)
            pollStatusOnce(ip)
        }
    }

    /**
     * Pulls the song currently playing on Cypher PC onto this phone, pauses the PC,
     * and resumes at the same playback position locally.
     */
    fun handoffPcToPhone(onResult: (Boolean, String) -> Unit = { _, _ -> }) {
        val remoteTrack = _remotePlayerState.value.currentTrack
        val remotePos = _remotePositionMs.value
        val remoteDur = _remotePlayerState.value.durationMs
        val manager = MusicPlayerManager.activeInstance
        if (remoteTrack == null || manager == null) {
            onResult(false, "No hay ninguna canción activa en Cypher PC")
            return
        }

        scope.launch {
            val directVid = remoteTrack.streamUrl.takeIf { it.isNotBlank() && !it.startsWith("remote:") }
                ?.removePrefix("yt_")?.removePrefix("yt:")?.trim()

            val playableTrack = if (!directVid.isNullOrBlank()) {
                remoteTrack.copy(
                    id = "yt_$directVid",
                    streamUrl = directVid,
                    sourceType = AudioSourceType.YOUTUBE
                )
            } else {
                runCatching {
                    youTubeRepository.searchTracks("${remoteTrack.title} ${remoteTrack.artist}").firstOrNull()
                }.getOrNull()
            }

            if (playableTrack == null) {
                withContext(Dispatchers.Main) {
                    onResult(false, "No se encontró «${remoteTrack.title}» para reproducir en el móvil")
                }
                return@launch
            }

            if (_remotePlayerState.value.isPlaying) {
                sendAction("pause")
            }

            withContext(Dispatchers.Main) {
                setRemoteActive(false)
                manager.playTrack(playableTrack, listOf(playableTrack), startPositionMs = remotePos)
                onResult(true, "Reproduciendo «${playableTrack.title}» en este teléfono")
            }
        }
    }

    // ------------------------------------------------ escuchas compartidas

    /** Identificador de este teléfono, para no sumar dos veces sus propias horas. */
    private fun localDeviceId(): String {
        prefs.getString("device_id", null)?.let { if (it.isNotBlank()) return it }
        val created = "movil-" + java.util.UUID.randomUUID().toString().take(8)
        prefs.edit().putString("device_id", created).apply()
        return created
    }

    private fun readKnown(): MutableMap<String, KnownTotals> {
        val raw = prefs.getString("stats_sync", null) ?: return mutableMapOf()
        val result = mutableMapOf<String, KnownTotals>()
        runCatching {
            val json = JSONObject(raw)
            json.keys().forEach { key ->
                val parts = json.optString(key).split('|')
                if (parts.size == 2) {
                    result[key] = KnownTotals(
                        listenDurationMs = parts[0].toLongOrNull() ?: 0L,
                        playCount = parts[1].toIntOrNull() ?: 0
                    )
                }
            }
        }
        return result
    }

    private fun writeKnown(known: Map<String, KnownTotals>) {
        val json = JSONObject()
        known.forEach { (key, value) -> json.put(key, "${value.listenDurationMs}|${value.playCount}") }
        prefs.edit().putString("stats_sync", json.toString()).apply()
    }

    /**
     * Pide al PC lo que escuchó y lo suma aquí. Solo se recibe: el PC guarda sus horas y las
     * envía, pero no ve las del teléfono. Todo el resumen se consulta en el móvil.
     * La primera vez se suma todo lo del PC, porque este teléfono nunca lo tuvo.
     */
    private fun syncListeningStats(ip: String) {
        scope.launch {
            runCatching {
                val db = CypherDatabase.getInstance(context)
                val conn = URL("http://$ip:$remotePort/api/stats").openConnection() as HttpURLConnection
                conn.requestMethod = "GET"
                conn.connectTimeout = 4000
                conn.readTimeout = 6000
                if (conn.responseCode != 200) return@runCatching
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                applyRemoteStats(db, org.json.JSONArray(text), localDeviceId())
            }
        }
    }

    private suspend fun applyRemoteStats(
        db: CypherDatabase,
        remote: org.json.JSONArray,
        device: String
    ) = withContext(Dispatchers.IO) {
        val dao = db.playbackDailyDao()
        val known = readKnown()
        var applied = 0
        val existing = dao.getAllRows().associateBy { it.day + "|" + it.trackId }.toMutableMap()
        // Canciones del teléfono por título y artista. Una escucha del PC entra en la fila
        // de la canción que ya existe aquí, así el Wrapped no la muestra dos veces.
        val localIds = HashMap<String, String>()
        runCatching { db.trackDao().getIdAndNames() }.getOrDefault(emptyList()).forEach { track ->
            localIds.putIfAbsent(StatsSync.trackKey(track.id, track.title, track.artist), track.id)
        }
        existing.values.filterNot { it.trackId.startsWith("sync:") }.forEach { row ->
            localIds.putIfAbsent(StatsSync.trackKey(row.trackId, row.title, row.artist), row.trackId)
        }
        for (index in 0 until remote.length()) {
            val obj = remote.optJSONObject(index) ?: continue
            val fromDevice = obj.optString("device", "pc")
            if (fromDevice == device) continue
            val day = obj.optString("day")
            val trackKey = obj.optString("trackKey")
            if (day.isBlank() || trackKey.isBlank()) continue
            val row = ListeningRow(
                device = fromDevice,
                day = day,
                trackKey = trackKey,
                title = obj.optString("title"),
                artist = obj.optString("artist"),
                album = obj.optString("album"),
                artworkUrl = obj.optString("artworkUrl").takeIf { it.isNotBlank() },
                listenDurationMs = obj.optLong("listenDurationMs"),
                playCount = obj.optInt("playCount"),
                lastListenedAt = obj.optLong("lastListenedAt")
            )
            val key = StatsSync.key(fromDevice, day, trackKey)
            val delta = StatsSync.deltaFor(row, known[key])
            known[key] = KnownTotals(row.listenDurationMs, row.playCount)
            if (delta.isEmpty) continue
            val fallbackId = "sync:$fromDevice:$trackKey"
            val targetId = localIds[trackKey] ?: fallbackId
            // Filas viejas de una sincronización anterior: se pasan a la canción real y se
            // borran, sin perder ni sumar dos veces las horas.
            val legacyKey = day + "|" + fallbackId
            val legacy = if (targetId != fallbackId) existing[legacyKey] else null
            val previous = existing[day + "|" + targetId]
            val merged = PlaybackDailyEntity(
                day = day,
                trackId = targetId,
                title = previous?.title ?: row.title,
                artist = previous?.artist ?: row.artist,
                artworkUrl = previous?.artworkUrl ?: row.artworkUrl,
                album = previous?.album ?: row.album,
                listenDurationMs = (previous?.listenDurationMs ?: 0L) +
                    (legacy?.listenDurationMs ?: 0L) + delta.listenDurationMs,
                playCount = (previous?.playCount ?: 0) + (legacy?.playCount ?: 0) + delta.playCount,
                lastListenedAt = maxOf(
                    previous?.lastListenedAt ?: 0L,
                    legacy?.lastListenedAt ?: 0L,
                    row.lastListenedAt
                )
            )
            dao.upsertRow(merged)
            existing[day + "|" + targetId] = merged
            if (legacy != null) {
                dao.deleteRow(day, legacy.trackId)
                existing.remove(legacyKey)
            }
            applied++
        }
        writeKnown(known)
        // Sin aviso en pantalla: la sincronización ocurre sola al conectar y no debe
        // interrumpir. Solo queda en el registro, para poder revisarla.
        if (applied > 0) {
            android.util.Log.i("CypherConnect", "Escuchas del PC sumadas: $applied")
        }
    }

    private fun startPolling(ip: String) {
        pollJob?.cancel()
        wantConnected = true
        pollJob = scope.launch {
            var consecutiveFails = 0
            while (isActive && wantConnected) {
                val success = pollStatusOnce(_pcIp.value ?: ip)
                if (success) {
                    if (consecutiveFails > 0) android.util.Log.i("CypherConnect", "Conexión con el PC recuperada")
                    consecutiveFails = 0
                    if (!_isConnected.value) _isConnected.value = true
                } else {
                    consecutiveFails++
                    // Antes bastaban 5 fallos (5 s) para perder la conexión. Ahora se marca
                    // desconectado tras ~15 s, pero se sigue intentando y vuelve sola. El modo
                    // remoto no se apaga: el usuario lo eligió.
                    if (consecutiveFails == 15 && _isConnected.value) {
                        _isConnected.value = false
                        android.util.Log.w("CypherConnect", "El PC no responde; reintentando")
                    }
                }
                delay(if (_isConnected.value) 1000L else 2000L)
            }
        }
    }

    // ---- mandar al PC lo que el usuario toca en el teléfono

    private fun videoIdFor(track: Track): String =
        if (track.sourceType == AudioSourceType.YOUTUBE) {
            extractCleanVideoId(track.streamUrl.ifBlank { track.id })
        } else ""

    /** Pone en el PC la canción tocada en el móvil, en lugar de sonar aquí. */
    fun playOnPc(track: Track) {
        val videoId = videoIdFor(track)
        if (videoId.isNotBlank()) {
            sendAction(
                "play_track", videoId,
                mapOf(
                    "videoId" to videoId,
                    "title" to track.title,
                    "artist" to track.artist,
                    "album" to track.album,
                    "durationMs" to track.durationMs,
                    "artwork" to track.displayArtworkUrl
                )
            )
        } else {
            // Archivo local: el PC busca la misma canción en YouTube Music.
            sendAction("play_query", listOf(track.artist, track.title).filter { it.isNotBlank() }.joinToString(" "))
        }
    }

    /** Pone en el PC una lista del móvil (playlist o cola), en el mismo orden. */
    fun playListOnPc(tracks: List<Track>, startIndex: Int = 0, name: String? = null) {
        if (tracks.isEmpty()) return
        val items = org.json.JSONArray()
        tracks.forEach { track ->
            val videoId = videoIdFor(track)
            if (videoId.isBlank()) return@forEach
            items.put(JSONObject().apply {
                put("videoId", videoId)
                put("title", track.title)
                put("artist", track.artist)
                put("durationMs", track.durationMs)
                track.displayArtworkUrl?.takeIf { it.isNotBlank() }?.let { put("artwork", it) }
            })
        }
        if (items.length() == 0) {
            playOnPc(tracks[startIndex.coerceIn(0, tracks.lastIndex)])
            return
        }
        sendAction(
            "play_tracks", null,
            mapOf(
                "tracks" to items,
                "startIndex" to startIndex.coerceIn(0, items.length() - 1),
                "name" to (name ?: "Cypher móvil")
            )
        )
    }

    fun moveRemoteQueueItem(from: Int, to: Int) =
        sendAction("queue_move", null, mapOf("from" to from, "to" to to))

    private fun handleIncomingPcHandoff(ip: String, handoffJson: JSONObject) {
        val handoffId = handoffJson.optLong("handoffId", 0L)
        if (handoffId <= 0L || handoffId <= lastHandledHandoffId) return
        lastHandledHandoffId = handoffId

        val videoId = handoffJson.optString("videoId").takeIf { it.isNotBlank() }
        val title = handoffJson.optString("title", "Cypher PC")
        val artist = handoffJson.optString("artist", "")
        val album = handoffJson.optString("album", "Cypher")
        val artwork = handoffJson.optString("artwork").takeIf { it.isNotBlank() }
        val durationMs = handoffJson.optLong("durationMs", 0L)
        val positionMs = handoffJson.optLong("positionMs", 0L)

        scope.launch {
            runCatching {
                val conn = URL("http://$ip:$remotePort/api/action").openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.connectTimeout = 1500
                conn.readTimeout = 1500
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                val ack = JSONObject().apply {
                    put("action", "ack_handoff")
                    put("value", handoffId.toString())
                }
                conn.outputStream.use { it.write(ack.toString().toByteArray(Charsets.UTF_8)) }
                conn.responseCode
            }

            val manager = MusicPlayerManager.activeInstance ?: return@launch
            val cleanVid = videoId?.let { extractCleanVideoId(it) }?.takeIf { it.isNotBlank() }
            val playableTrack = if (cleanVid != null) {
                Track(
                    id = "yt_$cleanVid",
                    title = title,
                    artist = artist.ifBlank { "Cypher PC" },
                    album = album,
                    durationMs = durationMs,
                    artworkUrl = artwork,
                    streamUrl = cleanVid,
                    sourceType = AudioSourceType.YOUTUBE
                )
            } else {
                runCatching {
                    youTubeRepository.searchTracks("$title $artist").firstOrNull()
                }.getOrNull()
            } ?: return@launch

            withContext(Dispatchers.Main) {
                setRemoteActive(false)
                // La canción ya se ve en el reproductor; un aviso encima sobraba.
                manager.playTrack(playableTrack, listOf(playableTrack), startPositionMs = positionMs)
            }
        }
    }

    private suspend fun pollStatusOnce(ip: String): Boolean {
        return withContext(Dispatchers.IO) {
            runCatching {
                val conn = URL("http://$ip:$remotePort/api/status").openConnection() as HttpURLConnection
                conn.requestMethod = "GET"
                conn.connectTimeout = 3000
                conn.readTimeout = 3000
                conn.setRequestProperty("Connection", "close")
                if (conn.responseCode == 200) {
                    val text = conn.inputStream.bufferedReader().use { it.readText() }
                    val json = JSONObject(text)
                    val title = json.optString("title", "Sin reproducción")
                    val artist = json.optString("artist", "Cypher PC")
                    val album = json.optString("album", "Cypher")
                    val artwork = json.optString("artwork").takeIf { it.isNotBlank() }
                    val videoId = json.optString("videoId").takeIf { it.isNotBlank() }
                    val playing = json.optBoolean("playing", false)
                    val pos = json.optLong("positionMs", 0L)
                    val dur = json.optLong("durationMs", 0L)
                    val vol = json.optDouble("volume", 0.8).toFloat()

                    val track = if (title.isNotBlank() && title != "Sin reproducción") {
                        Track(
                            id = if (videoId != null) "yt_$videoId" else "remote:$title:$artist",
                            title = title,
                            artist = artist,
                            album = album,
                            durationMs = dur,
                            artworkUrl = artwork,
                            streamUrl = videoId ?: "",
                            sourceType = AudioSourceType.YOUTUBE
                        )
                    } else null

                    val newState = PlayerState(
                        currentTrack = track,
                        isPlaying = playing,
                        currentPositionMs = pos,
                        durationMs = dur
                    )
                    val prog = if (dur > 0) (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f) else 0f

                    val queueArray = json.optJSONArray("queue")
                    val queue = ArrayList<RemoteQueueItem>(queueArray?.length() ?: 0)
                    if (queueArray != null) {
                        for (index in 0 until queueArray.length()) {
                            val item = queueArray.optJSONObject(index) ?: continue
                            queue.add(
                                RemoteQueueItem(
                                    id = item.optString("id"),
                                    title = item.optString("title", "Pista desconocida"),
                                    artist = item.optString("artist"),
                                    artwork = item.optString("artwork").takeIf { it.isNotBlank() },
                                    durationMs = item.optLong("durationMs", 0L)
                                )
                            )
                        }
                    }
                    val queueIndex = json.optInt("queueIndex", -1)
                    val shuffle = json.optBoolean("shuffle", false)
                    val repeat = json.optString("repeat", "OFF")

                    json.optJSONObject("handoff")?.let { handoffObj ->
                        handleIncomingPcHandoff(ip, handoffObj)
                    }

                    withContext(Dispatchers.Main) {
                        _remotePlayerState.value = newState
                        _remoteProgress.value = prog
                        _remotePositionMs.value = pos
                        _remoteVolume.value = vol
                        _remoteQueue.value = queue
                        _remoteQueueIndex.value = queueIndex
                        _remoteShuffle.value = shuffle
                        _remoteRepeat.value = repeat
                    }
                    conn.disconnect()
                    true
                } else {
                    conn.disconnect()
                    false
                }
            }.getOrDefault(false)
        }
    }

    private fun extractCleanVideoId(raw: String): String {
        return raw.trim()
            .removePrefix("yt_")
            .removePrefix("yt:")
            .substringAfterLast("v=")
            .substringAfterLast("/")
            .substringBefore("?")
            .substringBefore("&")
            .trim()
    }

    fun autoScan(onFound: (String) -> Unit, onNotFound: () -> Unit) {
        if (_isScanning.value) return
        _isScanning.value = true

        scope.launch {
            val savedIp = prefs.getString("last_pc_ip", null)?.takeIf { it.count { c -> c == '.' } == 3 }
            var found: String? = savedIp?.takeIf { candidate ->
                runCatching {
                    val conn = URL("http://$candidate:$remotePort/api/status").openConnection() as HttpURLConnection
                    conn.connectTimeout = 500
                    conn.readTimeout = 500
                    conn.responseCode == 200
                }.getOrDefault(false)
            }

            if (found == null) {
                val subnets = detectLanSubnets(context, savedIp)
                for (subnet in subnets) {
                    if (found != null) break
                    for (batch in (1..254).chunked(32)) {
                        if (found != null) break
                        coroutineScope {
                            val deferreds = batch.map { i ->
                                async {
                                    val candidate = "$subnet$i"
                                    val ok = runCatching {
                                        val conn = URL("http://$candidate:$remotePort/api/status").openConnection() as HttpURLConnection
                                        conn.connectTimeout = 350
                                        conn.readTimeout = 350
                                        conn.responseCode == 200
                                    }.getOrDefault(false)
                                    if (ok) candidate else null
                                }
                            }
                            for (d in deferreds) {
                                val candidate = d.await()
                                if (candidate != null && found == null) {
                                    found = candidate
                                    deferreds.forEach { it.cancel() }
                                    break
                                }
                            }
                        }
                    }
                }
            }

            withContext(Dispatchers.Main) {
                _isScanning.value = false
                val detected = found
                if (detected != null) {
                    connect(detected, activateRemote = false)
                    onFound(detected)
                } else {
                    onNotFound()
                }
            }
        }
    }

    companion object {
        @Volatile
        private var instance: CypherConnectManager? = null

        fun getInstance(context: Context): CypherConnectManager {
            return instance ?: synchronized(this) {
                instance ?: CypherConnectManager(context.applicationContext).also { instance = it }
            }
        }

        /**
         * Discovers active IPv4 `/24` LAN prefixes via `ConnectivityManager` and `NetworkInterface`
         * (works reliably on Android 13–16 without location permissions, unlike deprecated `WifiInfo`).
         */
        fun detectLanSubnets(context: Context, savedIpHint: String? = null): List<String> {
            val prefixes = LinkedHashSet<String>()

            fun addIpPrefix(ip: String?) {
                if (ip.isNullOrBlank()) return
                val parts = ip.trim().split('.')
                if (parts.size == 4 && parts[0] != "127" && parts[0] != "169") {
                    val first = parts[0].toIntOrNull() ?: return
                    val second = parts[1].toIntOrNull() ?: return
                    val isPrivate = first == 192 || first == 10 || (first == 172 && second in 16..31)
                    if (isPrivate) {
                        prefixes.add("${parts[0]}.${parts[1]}.${parts[2]}.")
                    }
                }
            }

            runCatching {
                val cm = context.applicationContext.getSystemService(ConnectivityManager::class.java)
                val linkProps = cm?.getLinkProperties(cm.activeNetwork)
                linkProps?.linkAddresses?.forEach { la ->
                    val addr = la.address
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        addIpPrefix(addr.hostAddress)
                    }
                }
            }

            runCatching {
                val interfaces = NetworkInterface.getNetworkInterfaces()
                while (interfaces != null && interfaces.hasMoreElements()) {
                    val nif = interfaces.nextElement()
                    if (!nif.isUp || nif.isLoopback) continue
                    val addrs = nif.inetAddresses
                    while (addrs.hasMoreElements()) {
                        val addr = addrs.nextElement()
                        if (addr is Inet4Address && !addr.isLoopbackAddress) {
                            addIpPrefix(addr.hostAddress)
                        }
                    }
                }
            }

            addIpPrefix(savedIpHint)
            if (prefixes.isEmpty()) {
                prefixes.add("192.168.1.")
                prefixes.add("192.168.0.")
            }
            return prefixes.toList()
        }
    }
}
