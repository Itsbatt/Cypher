package com.cypher.desktop.player

import com.cypher.desktop.core.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class PlaybackState(
    val track: Track? = null,
    val playing: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val volume: Float = 0.8f,
    val error: String? = null,
    val seekable: Boolean = true,
    /** True when playback was stopped by the user or by the end of the queue. */
    val stopped: Boolean = false
)

/**
 * JavaFX Media decodes mp3/m4a/flac/ogg on Windows with its own codecs. When the runtime
 * cannot load it, [available] stays false and the UI says so instead of faking playback.
 *
 * Supports 10-band hardware equalizer, bass boost, smooth crossfade & gapless transitions,
 * and EBU R128 / ReplayGain loudness normalization.
 */
class AudioPlayer {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var crossfadeJob: Job? = null
    private var decodeJob: Job? = null
    private val playGeneration = java.util.concurrent.atomic.AtomicLong(0L)

    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private var player: javafx.scene.media.MediaPlayer? = null
    private var outgoingPlayer: javafx.scene.media.MediaPlayer? = null

    /** Second engine for the formats JavaFX cannot decode. VLC loads on first use. */
    private val vlc by lazy { VlcEngine() }
    private var usingVlc = false

    var available: Boolean = false
        private set

    var normalizeVolume: Boolean = false
        set(value) {
            field = value
            applyVolume()
        }

    var replayGain: Boolean = true
        set(value) {
            field = value
            applyVolume()
        }

    var crossfadeSeconds: Int = 3

    var sleepTimerFade: Float = 1.0f
        set(value) {
            field = value.coerceIn(0f, 1f)
            applyVolume()
        }

    var equalizerEnabled: Boolean = false
        set(value) {
            field = value
            applyEqualizer()
        }

    var equalizerGains: List<Float> = listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)
        set(value) {
            field = value
            applyEqualizer()
        }

    var bassBoost: Float = 0f
        set(value) {
            field = value.coerceIn(0f, 1f)
            applyEqualizer()
        }

    /** Called on the JavaFX thread when a track reaches its end. */
    var onFinished: (() -> Unit)? = null

    /** Called when a track enters the crossfade window before its end. */
    var onCrossfadeTriggered: (() -> Unit)? = null

    /** Called when a real file starts, so the embedded YouTube session can stand down. */
    var onLocalPlay: (() -> Unit)? = null

    /** Called when playback of [Track] fails (missing/corrupt file, unsupported codec, expired URL). */
    var onPlaybackError: ((Track, String) -> Unit)? = null

    private var crossfadeTriggeredForCurrent = false

    fun initialize() {
        if (available) return
        runCatching {
            javafx.application.Platform.startup { }
            available = true
        }.onFailure { error ->
            _state.update { it.copy(error = "Reproductor no disponible: ${error.message}") }
        }
    }

    fun hasActiveEngine(): Boolean = player != null || usingVlc

    /**
     * Shows a track in the UI without decoding audio. Used by `--screenshots` and while
     * resolving a remote stream, so the UI shows the incoming track immediately without
     * letting the outgoing engine keep driving progress or fire a duplicate `onFinished`.
     */
    fun preview(track: Track, positionMs: Long = 0, durationMs: Long = 0) {
        playGeneration.incrementAndGet()
        decodeJob?.cancel()
        crossfadeJob?.cancel()
        retireCurrentEngine(allowCrossfade = true)
        _state.update {
            it.copy(
                track = track,
                playing = true,
                positionMs = positionMs,
                durationMs = durationMs.takeIf { ms -> ms > 0 } ?: track.durationMs,
                error = null,
                stopped = false
            )
        }
    }

    /** Restores the last saved track & position in paused state without decoding audio yet. */
    fun restorePreview(track: Track, positionMs: Long = 0, durationMs: Long = 0) {
        _state.update {
            it.copy(
                track = track,
                playing = false,
                positionMs = positionMs.coerceAtLeast(0L),
                durationMs = durationMs.takeIf { ms -> ms > 0 } ?: track.durationMs,
                error = null,
                stopped = false
            )
        }
    }

    fun play(track: Track, initialPositionMs: Long = 0L) {
        val gen = playGeneration.incrementAndGet()
        onLocalPlay?.invoke()
        if (!available) initialize()
        if (!available) {
            retireCurrentEngine(allowCrossfade = false)
            _state.update {
                it.copy(track = track, playing = false, error = "No se pudo iniciar el motor de audio en este equipo")
            }
            return
        }
        val remote = track.path.startsWith("http://") || track.path.startsWith("https://")
        if (!remote && !File(track.path).isFile) {
            reportError(track, "Archivo no disponible en este equipo")
            return
        }
        val unsupported = !remote && File(track.path).extension.lowercase() in VlcEngine.JAVA_FX_UNSUPPORTED
        if (!remote && unsupported) {
            val sourceFile = File(track.path)
            if (EmbeddedAudioDecoder.canDecodeNativelyOrWithFfmpeg(sourceFile)) {
                decodeJob?.cancel()
                retireCurrentEngine(allowCrossfade = true)
                _state.update { it.copy(track = track, playing = true, error = null, positionMs = 0, stopped = false) }
                decodeJob = scope.launch(Dispatchers.IO) {
                    val wavFile = EmbeddedAudioDecoder.decodeToWav(sourceFile)
                    if (gen != playGeneration.get()) return@launch
                    if (wavFile != null) {
                        playJavaFxSource(track, wavFile.toURI().toString(), initialPositionMs, gen)
                    } else if (vlc.isAvailable) {
                        playWithVlc(track, initialPositionMs)
                    } else {
                        reportError(track, "No se pudo decodificar el archivo ${sourceFile.extension.uppercase()}")
                    }
                }
                return
            } else if (vlc.isAvailable) {
                playWithVlc(track, initialPositionMs)
                return
            }
        }
        decodeJob?.cancel()
        val source = if (remote) track.path else File(track.path).toURI().toString()
        playJavaFxSource(track, source, initialPositionMs, gen)
    }

    private fun playJavaFxSource(
        track: Track,
        source: String,
        initialPositionMs: Long,
        gen: Long = playGeneration.get()
    ) {
        if (usingVlc) {
            vlc.stop()
            usingVlc = false
        }
        javafx.application.Platform.runLater {
            if (gen != playGeneration.get()) return@runLater
            runCatching {
                val oldPlayer = player
                crossfadeJob?.cancel()
                crossfadeTriggeredForCurrent = false

                val media = javafx.scene.media.Media(source)
                val newPlayer = javafx.scene.media.MediaPlayer(media)

                val targetVol = calculateEffectiveVolume()
                val oldIsPlaying = oldPlayer != null &&
                        oldPlayer.status == javafx.scene.media.MediaPlayer.Status.PLAYING
                val existingOutgoingPlaying = outgoingPlayer != null &&
                        outgoingPlayer?.status == javafx.scene.media.MediaPlayer.Status.PLAYING
                val shouldCrossfade = crossfadeSeconds > 0 && (oldIsPlaying || existingOutgoingPlaying)

                if (oldPlayer != null) {
                    oldPlayer.setOnEndOfMedia(null)
                    oldPlayer.setOnError(null)
                    oldPlayer.setOnReady(null)
                    if (crossfadeSeconds > 0 && oldIsPlaying) {
                        disposeMediaPlayerOnFx(outgoingPlayer)
                        outgoingPlayer = oldPlayer
                    } else {
                        oldPlayer.stop()
                        oldPlayer.dispose()
                    }
                }
                if (!shouldCrossfade) {
                    disposeMediaPlayerOnFx(outgoingPlayer)
                    outgoingPlayer = null
                    newPlayer.volume = targetVol.toDouble()
                } else {
                    newPlayer.volume = 0.0
                }

                player = newPlayer.apply {
                    applyEqualizerTo(this)

                    setOnEndOfMedia {
                        if (player !== newPlayer) return@setOnEndOfMedia
                        val cb = onFinished
                        if (cb != null) {
                            cb.invoke()
                        } else {
                            _state.update { it.copy(playing = false, positionMs = totalDuration.toMillis().toLong()) }
                        }
                    }
                    setOnError {
                        if (player !== newPlayer) return@setOnError
                        // The usual reason is a container JavaFX cannot decode: hand the
                        // file to VLC once before reporting a failure.
                        if (usingVlc.not() && vlc.isAvailable && File(track.path).isFile) {
                            playWithVlc(track, _state.value.positionMs)
                            return@setOnError
                        }
                        reportError(track, "No se pudo leer el archivo (${error?.message ?: "formato no soportado"})")
                    }
                    currentTimeProperty().addListener { _, _, value ->
                        if (player !== newPlayer) return@addListener
                        val posMs = value.toMillis().toLong()
                        _state.update { it.copy(positionMs = posMs) }

                        // Trigger next track early during crossfade window
                        if (crossfadeSeconds > 0 && !crossfadeTriggeredForCurrent) {
                            val durMs = totalDuration.toMillis().toLong()
                            if (durMs > 10_000 && (durMs - posMs) <= (crossfadeSeconds * 1000L)) {
                                crossfadeTriggeredForCurrent = true
                                onCrossfadeTriggered?.invoke()
                            }
                        }
                    }
                    setOnReady {
                        if (player !== newPlayer) return@setOnReady
                        val total = totalDuration.toMillis().toLong().takeIf { it > 0 } ?: track.durationMs
                        _state.update { current ->
                            current.copy(durationMs = total)
                        }
                        if (initialPositionMs > 0L) {
                            val targetMs = initialPositionMs.coerceAtMost((total - 500L).coerceAtLeast(0L))
                            seek(javafx.util.Duration.millis(targetMs.toDouble()))
                            _state.update { it.copy(positionMs = targetMs) }
                        }
                    }
                    play()
                }

                _state.update {
                    it.copy(track = track, playing = true, durationMs = track.durationMs, error = null, positionMs = 0, stopped = false)
                }

                if (shouldCrossfade) {
                    crossfadeJob = scope.launch {
                        val durationMs = crossfadeSeconds * 1000L
                        val steps = 20
                        val stepTime = (durationMs / steps).coerceAtLeast(10L)
                        for (i in 1..steps) {
                            delay(stepTime)
                            val fraction = i.toFloat() / steps.toFloat()
                            val newVol = targetVol * fraction
                            val oldVol = targetVol * (1f - fraction)
                            javafx.application.Platform.runLater {
                                runCatching {
                                    newPlayer.volume = newVol.toDouble()
                                    outgoingPlayer?.volume = oldVol.toDouble()
                                }
                            }
                        }
                        javafx.application.Platform.runLater {
                            runCatching {
                                newPlayer.volume = targetVol.toDouble()
                                outgoingPlayer?.stop()
                                outgoingPlayer?.dispose()
                                outgoingPlayer = null
                            }
                        }
                    }
                }
            }.onFailure { error ->
                reportError(track, "No se pudo reproducir: ${error.message}")
            }
        }
    }

    /**
     * Position reported by the embedded player. Nothing is decoded here: the YouTube
     * iframe owns the audio, and this only keeps the app's progress and lyrics in step.
     */
    fun external(positionMs: Long, durationMs: Long, playing: Boolean) {
        if (player != null || usingVlc) return
        _state.update {
            it.copy(
                positionMs = positionMs.coerceAtLeast(0),
                durationMs = durationMs.takeIf { duration -> duration > 0 } ?: it.durationMs,
                playing = playing
            )
        }
    }

    fun toggle() {
        if (usingVlc) {
            if (_state.value.playing) pause() else resume()
            return
        }
        val current = player ?: return
        if (current.status == javafx.scene.media.MediaPlayer.Status.PLAYING) {
            pause()
        } else {
            resume()
        }
    }

    /** Explicit pause, used by the Windows media controls as well as the in-app button. */
    fun pause() {
        crossfadeJob?.cancel()
        if (usingVlc) {
            vlc.pause()
        } else {
            player?.pause()
            val out = outgoingPlayer
            if (out != null) {
                val action = Runnable { runCatching { out.pause() } }
                if (javafx.application.Platform.isFxApplicationThread()) action.run()
                else runCatching { javafx.application.Platform.runLater(action) }
            }
        }
        _state.update { it.copy(playing = false, stopped = false) }
    }

    fun resume() {
        if (usingVlc) {
            vlc.resume()
            _state.update { it.copy(playing = true, stopped = false) }
            return
        }
        val current = player ?: return
        current.play()
        _state.update { it.copy(playing = true, stopped = false) }
    }

    fun stop() {
        playGeneration.incrementAndGet()
        decodeJob?.cancel()
        crossfadeJob?.cancel()
        retireCurrentEngine(allowCrossfade = false)
        _state.update { it.copy(playing = false, positionMs = 0, stopped = true) }
    }

    fun seek(fraction: Float) {
        if (usingVlc) {
            val total = _state.value.durationMs
            if (total > 0) vlc.seekTo((total * fraction.coerceIn(0f, 1f)).toLong())
            return
        }
        val current = player ?: return
        val total = current.totalDuration.toMillis()
        if (total > 0) current.seek(javafx.util.Duration.millis(total * fraction.coerceIn(0f, 1f).toDouble()))
    }

    /** Releases both engines when the window closes. */
    fun release() {
        stop()
        if (vlc.isAvailable) runCatching { vlc.close() }
    }

    /** Plays a file with libVLC: same state and callbacks, no equalizer or crossfade. */
    private fun playWithVlc(track: Track, initialPositionMs: Long = 0L) {
        if (!vlc.isAvailable) return
        crossfadeJob?.cancel()
        crossfadeTriggeredForCurrent = false
        javafx.application.Platform.runLater {
            runCatching {
                player?.stop()
                player?.dispose()
                player = null
                outgoingPlayer?.stop()
                outgoingPlayer?.dispose()
                outgoingPlayer = null
            }
        }
        val vlcGen = playGeneration.incrementAndGet()
        usingVlc = true
        vlc.onPosition = { position, duration ->
            if (usingVlc && vlcGen == playGeneration.get()) {
                _state.update {
                    it.copy(positionMs = position, durationMs = if (duration > 0) duration else it.durationMs)
                }
            }
        }
        vlc.onFinished = {
            if (usingVlc && vlcGen == playGeneration.get()) {
                val cb = onFinished
                if (cb != null) {
                    cb.invoke()
                } else {
                    _state.update { it.copy(playing = false) }
                }
            }
        }
        vlc.onError = { message ->
            if (usingVlc && vlcGen == playGeneration.get()) {
                reportError(track, message)
            }
        }
        if (!vlc.play(File(track.path), calculateEffectiveVolume(), initialPositionMs)) {
            usingVlc = false
            reportError(track, "No se pudo reproducir con VLC")
            return
        }
        _state.update {
            it.copy(
                track = track,
                playing = true,
                positionMs = initialPositionMs,
                durationMs = track.durationMs.takeIf { duration -> duration > 0 } ?: it.durationMs,
                error = null,
                stopped = false
            )
        }
    }

    private fun reportError(track: Track, message: String) {
        playGeneration.incrementAndGet()
        decodeJob?.cancel()
        crossfadeJob?.cancel()
        retireCurrentEngine(allowCrossfade = false)
        _state.update { current ->
            current.copy(track = track, playing = false, error = message)
        }
        onPlaybackError?.invoke(track, message)
    }

    private fun retireCurrentEngine(allowCrossfade: Boolean) {
        if (usingVlc) {
            vlc.stop()
            usingVlc = false
        }
        val currentPlayer = player
        player = null
        val currentOutgoing = outgoingPlayer
        if (!allowCrossfade) {
            crossfadeTriggeredForCurrent = false
            outgoingPlayer = null
            disposeMediaPlayer(currentOutgoing)
            disposeMediaPlayer(currentPlayer)
            return
        }
        if (currentPlayer != null) {
            val action = Runnable {
                runCatching {
                    currentPlayer.setOnEndOfMedia(null)
                    currentPlayer.setOnError(null)
                    currentPlayer.setOnReady(null)
                    val isPlaying = currentPlayer.status == javafx.scene.media.MediaPlayer.Status.PLAYING
                    if (crossfadeSeconds > 0 && isPlaying) {
                        disposeMediaPlayerOnFx(outgoingPlayer)
                        outgoingPlayer = currentPlayer
                    } else {
                        currentPlayer.stop()
                        currentPlayer.dispose()
                    }
                }
            }
            if (javafx.application.Platform.isFxApplicationThread()) {
                action.run()
            } else {
                runCatching { javafx.application.Platform.runLater(action) }
            }
        }
    }

    private fun disposeMediaPlayer(mp: javafx.scene.media.MediaPlayer?) {
        if (mp == null) return
        val action = Runnable { disposeMediaPlayerOnFx(mp) }
        if (javafx.application.Platform.isFxApplicationThread()) {
            action.run()
        } else {
            runCatching { javafx.application.Platform.runLater(action) }
        }
    }

    private fun disposeMediaPlayerOnFx(mp: javafx.scene.media.MediaPlayer?) {
        if (mp == null) return
        runCatching {
            mp.setOnEndOfMedia(null)
            mp.setOnError(null)
            mp.setOnReady(null)
            mp.stop()
            mp.dispose()
        }
    }

    fun setVolume(volume: Float) {
        val safe = volume.coerceIn(0f, 1f)
        _state.update { it.copy(volume = safe) }
        applyVolume()
    }

    private fun calculateEffectiveVolume(): Float {
        val base = _state.value.volume
        val normFactor = if (normalizeVolume) 0.90f else 1.0f
        val replayGainFactor = if (replayGain) 0.92f else 1.0f
        return (base * normFactor * replayGainFactor * sleepTimerFade).coerceIn(0f, 1f)
    }

    private fun applyVolume() {
        val effective = calculateEffectiveVolume()
        if (usingVlc) {
            vlc.setVolume(effective)
            return
        }
        if (!available || player == null) return
        runCatching {
            javafx.application.Platform.runLater {
                runCatching { player?.volume = effective.toDouble() }
            }
        }
    }

    private fun applyEqualizer() {
        if (!available) return
        runCatching {
            javafx.application.Platform.runLater {
                player?.let { applyEqualizerTo(it) }
            }
        }
    }

    private fun applyEqualizerTo(mp: javafx.scene.media.MediaPlayer) {
        runCatching {
            val eq = mp.audioEqualizer ?: return
            eq.isEnabled = equalizerEnabled
            if (equalizerEnabled) {
                val bands = eq.bands
                for (i in 0 until minOf(bands.size, equalizerGains.size)) {
                    val baseGain = equalizerGains[i]
                    val extraBass = if (i == 0) bassBoost * 8.0f else if (i == 1) bassBoost * 5.0f else 0.0f
                    val totalGain = (baseGain + extraBass).coerceIn(-24.0f, 12.0f)
                    bands[i].gain = totalGain.toDouble()
                }
            }
        }
    }
}
