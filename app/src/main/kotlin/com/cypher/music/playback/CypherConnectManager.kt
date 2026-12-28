package com.cypher.music.playback

import android.content.Context
import android.media.AudioManager
import android.net.ConnectivityManager
import android.os.Build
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
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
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
    private var phonePushJob: Job? = null
    private var phoneCommandJob: Job? = null
    @Volatile
    private var pcControllingPhone: Boolean = false
    private val youTubeRepository by lazy { YouTubeRepository() }
    @Volatile
    private var lastHandledHandoffId: Long = 0L

    /**
     * El usuario quiere seguir conectado. Mientras sea true, el móvil reintenta solo si el
     * PC no responde (wifi que se duerme, PC ocupado) en vez de darse por desconectado.
     */
    @Volatile
    private var wantConnected: Boolean = false

    /**
     * Todas las órdenes pasan por esta cola, una detrás de otra.
     *
     * Antes cada toque abría su propia conexión: dos toques en «siguiente» podían llegar
     * al PC en orden contrario, y arrastrar el volumen abría decenas de peticiones que
     * dejaban al PC sin hilos para contestar al estado. Eso era lo que se veía como
     * «se desconecta solo».
     */
    private val actionQueue = Channel<String>(64)
    private var actionWorker: Job? = null

    /** El volumen se manda cuando el dedo para, no en cada píxel del deslizador. */
    private val volumeLock = Any()
    private var pendingVolume: Float? = null
    private var volumeJob: Job? = null

    /** Solo una pregunta de estado a la vez: dos respuestas cruzadas mostraban datos viejos. */
    private val statusLock = Mutex()

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private val _isRemoteActive = MutableStateFlow(false)
    val isRemoteActive: StateFlow<Boolean> = _isRemoteActive.asStateFlow()

    private val _pcIp = MutableStateFlow<String?>(null)
    val pcIp: StateFlow<String?> = _pcIp.asStateFlow()

    /** Último PC emparejado ("ip:puerto") para reconexión en 1 toque sin re-escanear QR. */
    private val _lastKnownPc = MutableStateFlow(
        prefs.getString("last_pc_ip", null)?.takeIf { it.isNotBlank() }?.let { "$it:$remotePort" }
    )
    val lastKnownPc: StateFlow<String?> = _lastKnownPc.asStateFlow()

    /** Reconecta en 1 toque al último PC guardado; si cambió de IP por DHCP, escanea la LAN. */
    fun reconnectLastPc(onResult: (Boolean) -> Unit = {}) {
        val savedIp = prefs.getString("last_pc_ip", null)?.takeIf { it.count { c -> c == '.' } == 3 }
        if (savedIp.isNullOrBlank()) {
            autoScan(
                onFound = { ip -> connect(ip, silent = false, activateRemote = true, onResult = onResult) },
                onNotFound = { onResult(false) }
            )
            return
        }
        connect(savedIp, silent = false, activateRemote = true) { ok ->
            if (ok) {
                onResult(true)
            } else {
                autoScan(
                    onFound = { ip -> connect(ip, silent = false, activateRemote = true, onResult = onResult) },
                    onNotFound = { onResult(false) }
                )
            }
        }
    }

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
        startActionWorker()
        val lastIp = prefs.getString("last_pc_ip", null)
        if (!lastIp.isNullOrBlank() && lastIp.count { it == '.' } == 3) {
            // Se recupera el mando solo si el usuario lo tenía activado al cerrar. Antes
            // se activaba siempre: al abrir la app, la música empezaba en el PC sin pedirlo.
            connect(lastIp, silent = true, activateRemote = prefs.getBoolean("remote_active", false))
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
                try {
                    conn.connectTimeout = 2000
                    conn.readTimeout = 2000
                    conn.responseCode == 200
                } finally {
                    conn.disconnect()
                }
            }.getOrDefault(false)

            withContext(Dispatchers.Main) {
                if (ok) {
                    _pcIp.value = ip
                    wantConnected = true
                    _isConnected.value = true
                    if (activateRemote) {
                        _isRemoteActive.value = true
                        prefs.edit().putBoolean("remote_active", true).apply()
                        // Si el teléfono estaba sonando, se calla: ahora el mando es el PC.
                        runCatching { MusicPlayerManager.activeInstance?.pause() }
                    }
                    prefs.edit().putString("last_pc_ip", ip).putInt("last_pc_port", remotePort).apply()
                    _lastKnownPc.value = "$ip:$remotePort"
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
        phonePushJob?.cancel()
        phoneCommandJob?.cancel()
        pcControllingPhone = false
        _isRemoteActive.value = false
        prefs.edit().putBoolean("remote_active", false).apply()
        _isConnected.value = false
        // Sin IP no queda un PC «fantasma» al que seguir mandando órdenes.
        _pcIp.value = null
        _remotePlayerState.value = PlayerState()
        _remotePositionMs.value = 0L
        _remoteProgress.value = 0f
        _remoteQueue.value = emptyList()
        _remoteQueueIndex.value = -1
        _remotePlaylists.value = emptyList()
        _remoteShuffle.value = false
        _remoteRepeat.value = "OFF"
        synchronized(volumeLock) {
            pendingVolume = null
            volumeJob?.cancel()
            volumeJob = null
        }
    }

    fun setRemoteActive(active: Boolean) {
        val wasActive = _isRemoteActive.value
        _isRemoteActive.value = active
        prefs.edit().putBoolean("remote_active", active).apply()
        if (active) {
            // El sonido sale por el PC: lo que sonara en el teléfono se calla, si no se
            // oyen dos canciones a la vez.
            runCatching { MusicPlayerManager.activeInstance?.pause() }
        } else if (wasActive && _remotePlayerState.value.isPlaying) {
            // Al volver al teléfono el PC no debe seguir sonando: se oirían las dos.
            sendAction("pause")
        }
        if (pollJob?.isActive != true) {
            // Si ya había un PC, se retoma la conexión sola; si no, no hay nada que hacer.
            _pcIp.value?.let { ip ->
                wantConnected = true
                startPolling(ip)
            }
        }
    }

    /** Las órdenes se encolan: llegan al PC en el orden en que se tocaron. */
    fun sendAction(action: String, value: String? = null, extra: Map<String, Any?> = emptyMap()) {
        if (_pcIp.value == null) return
        val payload = JSONObject().apply {
            put("action", action)
            if (value != null) put("value", value)
            for ((k, v) in extra) {
                if (v != null) put(k, v)
            }
        }.toString()
        actionQueue.trySend(payload)
    }

    private fun startActionWorker() {
        if (actionWorker?.isActive == true) return
        actionWorker = scope.launch {
            for (payload in actionQueue) {
                val ip = _pcIp.value ?: continue
                val name = runCatching { JSONObject(payload).optString("action") }.getOrDefault("")
                runCatching { postAction(ip, payload, name) }
                // Una respiración entre órdenes: el PC reacciona en orden y no se satura.
                delay(120)
                pollStatusOnce(ip)
            }
        }
    }

    private fun postAction(ip: String, payload: String, name: String) {
        val conn = URL("http://$ip:$remotePort/api/action").openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 3000
            conn.readTimeout = 5000
            // Sin reutilizar la conexión: un socket viejo del pool daba fallos sueltos.
            conn.setRequestProperty("Connection", "close")
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            val ok = conn.responseCode == 200
            if (!ok) android.util.Log.w("CypherConnect", "El PC rechazó la acción $name")
        } finally {
            conn.disconnect()
        }
    }

    // ---- cola y listas del PC, controladas desde el teléfono
    fun playQueueIndex(index: Int) = sendAction("play_queue", index.toString())
    fun removeQueueItem(index: Int) = sendAction("queue_remove", index.toString())
    fun clearRemoteQueue() = sendAction("queue_clear")
    fun addToRemoteQueue(trackId: String) = sendAction("queue_add", trackId)

    /** Añade al final de la cola del PC una canción tocada en el teléfono. */
    fun addToPcQueue(track: Track) = queueOnPc(track, next = false)

    /** La pone justo después de la que suena en el PC. */
    fun enqueueNextOnPc(track: Track) = queueOnPc(track, next = true)

    private fun queueOnPc(track: Track, next: Boolean) {
        val videoId = ConnectPayload.videoIdFor(track)
        val query = ConnectPayload.queryFor(track)
        if (videoId.isBlank() && query.isBlank()) return
        sendAction(
            "queue_add_track", null,
            mapOf(
                "videoId" to videoId.takeIf { it.isNotBlank() },
                "query" to query.takeIf { it.isNotBlank() },
                "title" to track.title,
                "artist" to track.artist,
                "durationMs" to track.durationMs,
                "artwork" to track.displayArtworkUrl,
                "next" to next.toString()
            )
        )
    }

    /** La radio de una canción se genera y suena en el PC, nunca en el teléfono. */
    fun startRadioOnPc(track: Track) {
        sendAction(
            "radio", null,
            mapOf(
                "videoId" to ConnectPayload.videoIdFor(track).takeIf { it.isNotBlank() },
                "title" to track.title,
                "artist" to track.artist
            )
        )
    }

    /** Para los botones del sistema: no invierten el estado, piden el que falta. */
    fun playIfPaused() {
        if (!_remotePlayerState.value.isPlaying) sendAction("play")
    }

    fun pauseIfPlaying() {
        if (_remotePlayerState.value.isPlaying) sendAction("pause")
    }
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
                try {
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
                } finally {
                    conn.disconnect()
                }
            }
        }
    }

    fun togglePlayPause() = sendAction("toggle")
    fun playNext() = sendAction("next")
    fun playPrevious() = sendAction("previous")
    fun seek(fraction: Float) = sendAction("seek", fraction.toString())
    fun adjustVolumeBy(delta: Float) {
        setVolume(_remoteVolume.value + delta)
    }

    fun setVolume(volume: Float) {
        val level = volume.coerceIn(0f, 1f)
        _remoteVolume.value = level
        // Se manda una sola orden con el último valor cuando el dedo se detiene.
        synchronized(volumeLock) {
            pendingVolume = level
            volumeJob?.cancel()
            volumeJob = scope.launch {
                delay(140)
                val latest = synchronized(volumeLock) {
                    val value = pendingVolume
                    pendingVolume = null
                    value
                }
                if (latest != null) sendAction("volume", latest.toString())
            }
        }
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
            val resolvedVid = if (ConnectPayload.videoIdFor(track).isNotBlank()) {
                ConnectPayload.videoIdFor(track)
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

            // El PC puede tardar en resolver el audio: un solo intento con 2,5 s se
            // quedaba corto y el botón parecía no hacer nada. Se reintenta y se registra.
            var ok = false
            for (attempt in 1..3) {
                ok = runCatching {
                    val conn = URL("http://$ip:$remotePort/api/action").openConnection() as HttpURLConnection
                    try {
                        conn.requestMethod = "POST"
                        conn.connectTimeout = 3000
                        conn.readTimeout = 4000
                        conn.setRequestProperty("Connection", "close")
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
                    } finally {
                        conn.disconnect()
                    }
                }.getOrDefault(false)
                if (ok) break
                android.util.Log.w("CypherConnect", "El PC no aceptó la transferencia (intento $attempt)")
                delay(500)
            }
            if (ok) android.util.Log.i("CypherConnect", "Transferencia al PC aceptada: ${track.title}")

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

            // Un id de vídeo no es una URL reproducible: el teléfono intentaba abrir el
            // vídeo tal cual y YouTube contestaba 403. Se pide una URL de audio nueva.
            val videoId = if (!directVid.isNullOrBlank()) extractCleanVideoId(directVid) else ""
            val freshStream = if (videoId.isNotBlank()) {
                runCatching { youTubeRepository.getStreamUrl(videoId) }.getOrNull()
            } else null

            val playableTrack = if (videoId.isNotBlank() && !freshStream.isNullOrBlank()) {
                remoteTrack.copy(
                    id = "yt_$videoId",
                    streamUrl = freshStream,
                    durationMs = remoteDur.coerceAtLeast(remoteTrack.durationMs),
                    sourceType = AudioSourceType.YOUTUBE
                )
            } else {
                runCatching {
                    youTubeRepository.searchTracks("${remoteTrack.title} ${remoteTrack.artist}").firstOrNull()
                }.getOrNull()
            }
            if (playableTrack == null) {
                android.util.Log.w("CypherConnect", "No se pudo preparar «${remoteTrack.title}» para el teléfono")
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
                try {
                    conn.requestMethod = "GET"
                    conn.connectTimeout = 4000
                    conn.readTimeout = 6000
                    if (conn.responseCode != 200) return@runCatching
                    val text = conn.inputStream.bufferedReader().use { it.readText() }
                    applyRemoteStats(db, org.json.JSONArray(text), localDeviceId())
                } finally {
                    conn.disconnect()
                }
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
                artworkUrl = obj.optString("artworkUrl").takeIf { it.isNotBlank() && it != "null" },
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
                delay(if (_isConnected.value) 3000L else 5000L)
            }
        }
        startPhoneStatusPushLoop(ip)
        startPhoneCommandLoop(ip)
    }

    // ------------------------------------------------ control del móvil desde el PC

    private fun localDeviceName(): String {
        val model = Build.MODEL?.trim().orEmpty()
        val manufacturer = Build.MANUFACTURER?.trim().orEmpty()
        if (model.isBlank()) return "Cypher Móvil"
        return if (manufacturer.isNotBlank() && !model.startsWith(manufacturer, ignoreCase = true)) {
            "${manufacturer.replaceFirstChar { it.uppercase() }} $model"
        } else {
            model
        }
    }

    private fun currentPhoneVolume(): Float {
        return runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return 0.8f
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            (cur.toFloat() / max.toFloat()).coerceIn(0f, 1f)
        }.getOrDefault(0.8f)
    }

    private fun setLocalPhoneVolume(fraction: Float) {
        runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val target = (fraction.coerceIn(0f, 1f) * max).toInt().coerceIn(0, max)
            am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
        }
    }

    private fun startPhoneStatusPushLoop(ip: String) {
        phonePushJob?.cancel()
        phonePushJob = scope.launch {
            while (isActive && wantConnected) {
                val targetIp = _pcIp.value ?: ip
                if (_isConnected.value) {
                    runCatching { pushPhoneStatusOnce(targetIp) }
                }
                delay(if (pcControllingPhone) 900L else 2800L)
            }
        }
    }

    private fun pushPhoneStatusOnce(ip: String) {
        val manager = MusicPlayerManager.activeInstance
        val st = manager?.state?.value
        val track = st?.currentTrack
        val posMs = manager?.playbackPositionMs?.value ?: st?.currentPositionMs ?: 0L
        val durMs = st?.durationMs?.coerceAtLeast(track?.durationMs ?: 0L) ?: (track?.durationMs ?: 0L)
        val queueArray = org.json.JSONArray()
        st?.queue?.take(200)?.forEach { item ->
            queueArray.put(JSONObject().apply {
                put("id", item.id)
                put("title", item.title)
                put("artist", item.artist)
                item.displayArtworkUrl?.takeIf { it.isNotBlank() }?.let { put("artwork", it) }
                put("durationMs", item.durationMs)
            })
        }
        val payload = JSONObject().apply {
            put("deviceId", localDeviceId())
            put("deviceName", localDeviceName())
            val vid = track?.let { ConnectPayload.videoIdFor(it) }?.takeIf { it.isNotBlank() }
            if (vid != null) put("videoId", vid)
            put("title", track?.title ?: "")
            put("artist", track?.artist ?: "")
            put("album", track?.album ?: "")
            track?.displayArtworkUrl?.takeIf { it.isNotBlank() }?.let { put("artwork", it) }
            put("playing", st?.isPlaying == true)
            put("positionMs", posMs)
            put("durationMs", durMs)
            put("volume", currentPhoneVolume().toDouble())
            put("queue", queueArray)
            put("queueIndex", st?.queueIndex ?: -1)
            put("shuffle", st?.isShuffle == true)
            put("repeat", when (st?.repeatMode) {
                RepeatMode.ALL -> "ALL"
                RepeatMode.ONE -> "ONE"
                else -> "OFF"
            })
            put("isControllingPc", _isRemoteActive.value)
        }
        val conn = URL("http://$ip:$remotePort/api/phone/status").openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 2500
            conn.readTimeout = 3000
            conn.setRequestProperty("Connection", "close")
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode == 200) {
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                val resp = runCatching { JSONObject(text) }.getOrNull()
                if (resp != null) {
                    pcControllingPhone = resp.optBoolean("pcControllingPhone", false)
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun startPhoneCommandLoop(ip: String) {
        phoneCommandJob?.cancel()
        phoneCommandJob = scope.launch {
            var lastCmdId = -1L
            while (isActive && wantConnected) {
                val targetIp = _pcIp.value ?: ip
                if (!_isConnected.value) {
                    delay(2000L)
                    continue
                }
                val ok = runCatching {
                    val conn = URL("http://$targetIp:$remotePort/api/phone/commands?after=$lastCmdId")
                        .openConnection() as HttpURLConnection
                    try {
                        conn.requestMethod = "GET"
                        conn.connectTimeout = 3000
                        conn.readTimeout = 16000
                        conn.setRequestProperty("Connection", "close")
                        if (conn.responseCode != 200) return@runCatching false
                        val text = conn.inputStream.bufferedReader().use { it.readText() }
                        val obj = JSONObject(text)
                        val latestId = obj.optLong("latestId", lastCmdId)
                        if (lastCmdId < 0L) {
                            lastCmdId = latestId
                            return@runCatching true
                        }
                        val cmds = obj.optJSONArray("commands")
                        var executedAny = false
                        if (cmds != null && cmds.length() > 0) {
                            for (i in 0 until cmds.length()) {
                                val cmd = cmds.optJSONObject(i) ?: continue
                                val id = cmd.optLong("id", 0L)
                                if (id > lastCmdId) {
                                    lastCmdId = id
                                    executePhoneCommand(cmd)
                                    executedAny = true
                                }
                            }
                        }
                        if (latestId > lastCmdId) lastCmdId = latestId
                        if (executedAny) {
                            delay(150L)
                            runCatching { pushPhoneStatusOnce(targetIp) }
                        }
                        true
                    } finally {
                        conn.disconnect()
                    }
                }.getOrDefault(false)
                if (!ok) delay(1500L)
            }
        }
    }

    private suspend fun resolveTrackFromPcPayload(obj: JSONObject): Track? {
        val rawVid = obj.optString("videoId").takeIf { it.isNotBlank() && it != "null" }
        val cleanVid = rawVid?.let { extractCleanVideoId(it) }?.takeIf { it.isNotBlank() }
        val title = obj.optString("title", "").ifBlank { "Cypher PC" }
        val artist = obj.optString("artist", "")
        val album = obj.optString("album", "Cypher")
        val artwork = obj.optString("artwork").takeIf { it.isNotBlank() && it != "null" }
        val durationMs = obj.optLong("durationMs", 0L)
        val query = obj.optString("query", "").ifBlank {
            listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")
        }
        return if (cleanVid != null) {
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
        } else if (query.isNotBlank()) {
            runCatching { youTubeRepository.searchTracks(query).firstOrNull() }.getOrNull()
        } else {
            null
        }
    }

    private suspend fun executePhoneCommand(cmd: JSONObject) {
        val action = cmd.optString("action", "")
        val value = cmd.optString("value", "").takeIf { it.isNotBlank() && it != "null" }
        val manager = MusicPlayerManager.activeInstance

        when (action) {
            "set_remote_active" -> {
                if (value == "false" && _isRemoteActive.value) {
                    withContext(Dispatchers.Main) {
                        _isRemoteActive.value = false
                        prefs.edit().putBoolean("remote_active", false).apply()
                    }
                }
            }
            "play" -> withContext(Dispatchers.Main) {
                if (_isRemoteActive.value) {
                    _isRemoteActive.value = false
                    prefs.edit().putBoolean("remote_active", false).apply()
                }
                manager?.resumeLastSession()
            }
            "pause" -> withContext(Dispatchers.Main) {
                manager?.pause()
            }
            "toggle" -> withContext(Dispatchers.Main) {
                if (_isRemoteActive.value) {
                    _isRemoteActive.value = false
                    prefs.edit().putBoolean("remote_active", false).apply()
                }
                manager?.togglePlayPause()
            }
            "next" -> withContext(Dispatchers.Main) {
                manager?.playNext()
            }
            "previous" -> withContext(Dispatchers.Main) {
                manager?.playPrevious()
            }
            "seek" -> {
                val frac = value?.toFloatOrNull()?.coerceIn(0f, 1f) ?: return
                withContext(Dispatchers.Main) {
                    manager?.seekToProgress(frac)
                }
            }
            "volume" -> {
                val vol = value?.toFloatOrNull()?.coerceIn(0f, 1f) ?: return
                setLocalPhoneVolume(vol)
            }
            "shuffle" -> withContext(Dispatchers.Main) {
                manager?.toggleShuffle()
            }
            "repeat" -> withContext(Dispatchers.Main) {
                manager?.toggleRepeat()
            }
            "play_queue" -> {
                val idx = value?.toIntOrNull() ?: return
                withContext(Dispatchers.Main) {
                    manager?.jumpToQueueIndex(idx)
                }
            }
            "queue_remove" -> {
                val idx = value?.toIntOrNull() ?: return
                withContext(Dispatchers.Main) {
                    manager?.removeFromQueue(idx)
                }
            }
            "queue_move" -> {
                if (cmd.has("from") && cmd.has("to") && !cmd.isNull("from") && !cmd.isNull("to")) {
                    val from = cmd.optInt("from", -1)
                    val to = cmd.optInt("to", -1)
                    if (from >= 0 && to >= 0) {
                        withContext(Dispatchers.Main) {
                            manager?.moveQueueItem(from, to)
                        }
                    }
                }
            }
            "queue_clear" -> withContext(Dispatchers.Main) {
                manager?.clearQueue()
            }
            "play_track" -> {
                if (manager == null) return
                val track = resolveTrackFromPcPayload(cmd) ?: return
                val posMs = cmd.optLong("positionMs", 0L).coerceAtLeast(0L)
                withContext(Dispatchers.Main) {
                    if (_isRemoteActive.value) {
                        _isRemoteActive.value = false
                        prefs.edit().putBoolean("remote_active", false).apply()
                    }
                    manager.playTrack(track, listOf(track), startPositionMs = posMs)
                }
            }
            "play_tracks" -> {
                if (manager == null) return
                val arr = cmd.optJSONArray("tracks") ?: return
                if (arr.length() == 0) return
                val startIndex = cmd.optInt("startIndex", 0).coerceIn(0, arr.length() - 1)
                val posMs = cmd.optLong("positionMs", 0L).coerceAtLeast(0L)
                val resolvedQueue = ArrayList<Track>(arr.length())
                var mappedStart = 0
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val rawVid = item.optString("videoId").takeIf { it.isNotBlank() && it != "null" }
                    val track = if (rawVid != null || i == startIndex) {
                        resolveTrackFromPcPayload(item)
                    } else {
                        // Para listas largas con archivos locales sin videoId, evitamos bloquear buscando 50 pistas;
                        // resolvemos las primeras 10 alrededor de startIndex.
                        if (kotlin.math.abs(i - startIndex) <= 6) resolveTrackFromPcPayload(item) else null
                    }
                    if (track != null) {
                        if (i == startIndex) mappedStart = resolvedQueue.size
                        resolvedQueue.add(track)
                    }
                }
                if (resolvedQueue.isEmpty()) return
                val safeStart = mappedStart.coerceIn(0, resolvedQueue.lastIndex)
                withContext(Dispatchers.Main) {
                    if (_isRemoteActive.value) {
                        _isRemoteActive.value = false
                        prefs.edit().putBoolean("remote_active", false).apply()
                    }
                    manager.playTrack(resolvedQueue[safeStart], resolvedQueue, startPositionMs = posMs)
                }
            }
            "queue_add_track" -> {
                if (manager == null) return
                val track = resolveTrackFromPcPayload(cmd) ?: return
                val next = cmd.optBoolean("next", false)
                withContext(Dispatchers.Main) {
                    if (next) manager.enqueueNext(track) else manager.addToQueue(track)
                }
            }
        }
    }

    // ---- mandar al PC lo que el usuario toca en el teléfono

    private fun videoIdFor(track: Track): String = ConnectPayload.videoIdFor(track)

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
        // Todas las canciones ocupan su sitio: las de YouTube con su vídeo y los archivos
        // locales con el texto que el PC buscará. Antes se descartaban las locales y el
        // PC arrancaba otra canción de la pedida.
        tracks.forEach { track ->
            val videoId = videoIdFor(track)
            val query = ConnectPayload.queryFor(track)
            if (videoId.isBlank() && query.isBlank()) return@forEach
            items.put(JSONObject().apply {
                if (videoId.isNotBlank()) put("videoId", videoId) else put("query", query)
                put("title", track.title)
                put("artist", track.artist)
                put("durationMs", track.durationMs)
                track.displayArtworkUrl?.takeIf { it.isNotBlank() }?.let { put("artwork", it) }
            })
        }
        if (items.length() == 0) return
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

        val videoId = handoffJson.optString("videoId").takeIf { it.isNotBlank() && it != "null" }
        val title = handoffJson.optString("title", "Cypher PC")
        val artist = handoffJson.optString("artist", "")
        val album = handoffJson.optString("album", "Cypher")
        val artwork = handoffJson.optString("artwork").takeIf { it.isNotBlank() && it != "null" }
        val durationMs = handoffJson.optLong("durationMs", 0L)
        val positionMs = handoffJson.optLong("positionMs", 0L)

        scope.launch {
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

            // Se confirma al PC solo cuando la canción ya se puede reproducir aquí. Antes
            // se confirmaba primero: si fallaba la búsqueda, el PC daba el envío por hecho
            // y la canción se perdía.
            runCatching {
                val conn = URL("http://$ip:$remotePort/api/action").openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.connectTimeout = 1500
                conn.readTimeout = 2000
                conn.setRequestProperty("Connection", "close")
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                val ack = JSONObject().apply {
                    put("action", "ack_handoff")
                    put("value", handoffId.toString())
                }
                conn.outputStream.use { it.write(ack.toString().toByteArray(Charsets.UTF_8)) }
                conn.responseCode
                conn.disconnect()
            }

            withContext(Dispatchers.Main) {
                setRemoteActive(false)
                // La canción ya se ve en el reproductor; un aviso encima sobraba.
                manager.playTrack(playableTrack, listOf(playableTrack), startPositionMs = positionMs)
            }
        }
    }

    private suspend fun pollStatusOnce(ip: String): Boolean = withContext(Dispatchers.IO) {
        // Si ya hay una pregunta en vuelo se espera a esa: antes el bucle y cada orden
        // abrían su propia conexión y las respuestas se pisaban.
        if (!statusLock.tryLock()) return@withContext true
        try {
            runCatching {
                val conn = URL("http://$ip:$remotePort/api/status").openConnection() as HttpURLConnection
                conn.requestMethod = "GET"
                conn.connectTimeout = 3000
                // Más margen que el sondeo: el PC puede tardar en contestar mientras
                // prepara el audio. Una respuesta lenta no es una desconexión.
                conn.readTimeout = 5000
                conn.setRequestProperty("Connection", "close")
                if (conn.responseCode == 200) {
                    val text = conn.inputStream.bufferedReader().use { it.readText() }
                    val json = JSONObject(text)
                    // El estado remoto lleva la cola y las opciones del PC: sin ellas la
                    // pantalla abría la cola del teléfono y enseñaba su aleatorio.
                    val parsed = RemoteStatusParser.parse(json)
                    val queue = parsed.state.queue.map {
                        RemoteQueueItem(it.id, it.title, it.artist, it.artworkUrl, it.durationMs)
                    }

                    json.optJSONObject("handoff")?.let { handoffObj ->
                        handleIncomingPcHandoff(ip, handoffObj)
                    }

                    val hasPendingVolume = synchronized(volumeLock) { pendingVolume != null }
                    withContext(Dispatchers.Main) {
                        _remotePlayerState.value = parsed.state
                        _remoteProgress.value = parsed.state.progress
                        _remotePositionMs.value = parsed.state.currentPositionMs
                        // Mientras el dedo mueve el volumen no se pisa con el valor
                        // viejo del PC: el deslizador volvía solo a la posición anterior.
                        if (!hasPendingVolume) _remoteVolume.value = parsed.volume
                        _remoteQueue.value = queue
                        _remoteQueueIndex.value = parsed.state.queueIndex
                        _remoteShuffle.value = parsed.state.isShuffle
                        _remoteRepeat.value = parsed.repeat
                    }
                    conn.disconnect()
                    true
                } else {
                    conn.disconnect()
                    false
                }
            }.getOrDefault(false)
        } finally {
            statusLock.unlock()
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
            .substringBefore(":")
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
                    try {
                        conn.connectTimeout = 500
                        conn.readTimeout = 500
                        conn.responseCode == 200
                    } finally {
                        conn.disconnect()
                    }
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
                                        try {
                                            conn.connectTimeout = 350
                                            conn.readTimeout = 350
                                            conn.responseCode == 200
                                        } finally {
                                            conn.disconnect()
                                        }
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
