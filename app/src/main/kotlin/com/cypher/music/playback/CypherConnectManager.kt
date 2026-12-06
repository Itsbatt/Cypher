package com.cypher.music.playback

import android.content.Context
import android.net.ConnectivityManager
import com.cypher.music.model.AudioSourceType
import com.cypher.music.model.Track
import com.cypher.music.network.YouTubeRepository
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
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollJob: Job? = null
    private val youTubeRepository by lazy { YouTubeRepository() }
    @Volatile
    private var lastHandledHandoffId: Long = 0L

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

    fun connect(
        targetIp: String,
        silent: Boolean = false,
        activateRemote: Boolean = true,
        onResult: (Boolean) -> Unit = {}
    ) {
        val ip = cleanIp(targetIp)
        if (ip.isBlank()) {
            onResult(false)
            return
        }

        scope.launch {
            val ok = runCatching {
                val conn = URL("http://$ip:8484/api/status").openConnection() as HttpURLConnection
                conn.connectTimeout = 2000
                conn.readTimeout = 2000
                conn.responseCode == 200
            }.getOrDefault(false)

            withContext(Dispatchers.Main) {
                if (ok) {
                    _pcIp.value = ip
                    _isConnected.value = true
                    if (activateRemote) {
                        _isRemoteActive.value = true
                    }
                    prefs.edit().putString("last_pc_ip", ip).apply()
                    startPolling(ip)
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
        pollJob?.cancel()
        _isRemoteActive.value = false
        _isConnected.value = false
        _remotePlayerState.value = PlayerState()
    }

    fun setRemoteActive(active: Boolean) {
        _isRemoteActive.value = active
        if (_isConnected.value && pollJob?.isActive != true) {
            _pcIp.value?.let { startPolling(it) }
        }
    }

    fun sendAction(action: String, value: String? = null, extra: Map<String, Any?> = emptyMap()) {
        val ip = _pcIp.value ?: return
        scope.launch {
            runCatching {
                val conn = URL("http://$ip:8484/api/action").openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.connectTimeout = 2000
                conn.readTimeout = 2000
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
                conn.responseCode
            }
            delay(150)
            pollStatusOnce(ip)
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
                val conn = URL("http://$ip:8484/api/action").openConnection() as HttpURLConnection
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

    private fun startPolling(ip: String) {
        pollJob?.cancel()
        pollJob = scope.launch {
            var consecutiveFails = 0
            while (isActive && _isConnected.value) {
                val success = pollStatusOnce(ip)
                if (success) {
                    consecutiveFails = 0
                } else {
                    consecutiveFails++
                    if (consecutiveFails >= 5) {
                        _isConnected.value = false
                        _isRemoteActive.value = false
                        break
                    }
                }
                delay(if (_isRemoteActive.value) 1000L else 1500L)
            }
        }
    }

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
                val conn = URL("http://$ip:8484/api/action").openConnection() as HttpURLConnection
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
                manager.playTrack(playableTrack, listOf(playableTrack), startPositionMs = positionMs)
                android.widget.Toast.makeText(
                    context,
                    "Reproduciendo «${playableTrack.title}» desde Cypher PC",
                    android.widget.Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private suspend fun pollStatusOnce(ip: String): Boolean {
        return withContext(Dispatchers.IO) {
            runCatching {
                val conn = URL("http://$ip:8484/api/status").openConnection() as HttpURLConnection
                conn.requestMethod = "GET"
                conn.connectTimeout = 1500
                conn.readTimeout = 1500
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

                    json.optJSONObject("handoff")?.let { handoffObj ->
                        handleIncomingPcHandoff(ip, handoffObj)
                    }

                    withContext(Dispatchers.Main) {
                        _remotePlayerState.value = newState
                        _remoteProgress.value = prog
                        _remotePositionMs.value = pos
                        _remoteVolume.value = vol
                    }
                    true
                } else false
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
                    val conn = URL("http://$candidate:8484/api/status").openConnection() as HttpURLConnection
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
                                        val conn = URL("http://$candidate:8484/api/status").openConnection() as HttpURLConnection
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
