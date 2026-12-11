package com.cypher.desktop.player

import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.factory.discovery.NativeDiscovery
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Playback through libVLC (vlcj), used for the files JavaFX cannot decode: FLAC, OGG, Opus,
 * WebM and the leftovers of a bad yt-dlp conversion.
 *
 * JavaFX keeps the job it does well (mp3/m4a/wav, 10-band equalizer, crossfade, loudness
 * normalisation). VLC is the second engine, not a replacement, so the features that only
 * JavaFX has keep working.
 *
 * VLC's own binaries must be on the machine. [isAvailable] says whether they were found;
 * when they are not, nothing here is used and the app behaves exactly as before. A headless
 * media player is used because audio-only playback needs no video surface.
 */
class VlcEngine : AutoCloseable {

    private var factory: MediaPlayerFactory? = null
    private var player: MediaPlayer? = null
    private val loaded = AtomicBoolean(false)
    private var failed = false

    /** Position and total length, in milliseconds. Runs on a VLC thread. */
    var onPosition: ((positionMs: Long, durationMs: Long) -> Unit)? = null
    var onFinished: (() -> Unit)? = null
    var onError: ((String) -> Unit)? = null

    /** True when libvlc was found and the player was created. Loads VLC on the first call. */
    val isAvailable: Boolean
        get() = ensure()

    private fun ensure(): Boolean {
        if (loaded.get()) return !failed
        synchronized(this) {
            if (loaded.get()) return !failed
            loaded.set(true)
            failed = runCatching {
                // Looks in the usual install folder (Program Files\VideoLAN\VLC) and in
                // JAVA_LIBRARY_PATH, so an existing VLC install is enough.
                NativeDiscovery().discover()
                val createdFactory = MediaPlayerFactory()
                // No video surface: Cypher only needs the audio output.
                val createdPlayer = createdFactory.mediaPlayers().newMediaPlayer()
                createdPlayer.events().addMediaPlayerEventListener(object : MediaPlayerEventAdapter() {
                    override fun timeChanged(mediaPlayer: MediaPlayer, newTime: Long) {
                        val length = runCatching { mediaPlayer.status().length() }.getOrDefault(0L)
                        onPosition?.invoke(newTime.coerceAtLeast(0L), length)
                    }

                    override fun finished(mediaPlayer: MediaPlayer) {
                        onFinished?.invoke()
                    }

                    override fun error(mediaPlayer: MediaPlayer) {
                        onError?.invoke("VLC no pudo leer el archivo (formato o archivo dañado)")
                    }

                    override fun stopped(mediaPlayer: MediaPlayer) {
                        // A stop is not an error; keep the last position.
                    }
                })
                factory = createdFactory
                player = createdPlayer
                false
            }.getOrElse {
                failed = true
                true
            }
            return !failed
        }
    }

    /** Opens a local file and plays it from [startPositionMs]. */
    fun play(file: File, volume: Float, startPositionMs: Long): Boolean {
        if (!ensure()) return false
        val current = player ?: return false
        return runCatching {
            current.audio().setVolume((volume.coerceIn(0f, 1f) * 120).toInt())
            current.media().play(file.absolutePath)
            if (startPositionMs > 0) current.controls().setTime(startPositionMs)
            true
        }.getOrElse { error ->
            onError?.invoke(error.message ?: "VLC no pudo abrir el archivo")
            false
        }
    }

    fun pause() {
        runCatching { player?.controls()?.setPause(true) }
    }

    fun resume() {
        runCatching { player?.controls()?.setPause(false) }
    }

    fun stop() {
        runCatching { player?.controls()?.stop() }
    }

    fun seekTo(positionMs: Long) {
        runCatching { player?.controls()?.setTime(positionMs.coerceAtLeast(0L)) }
    }

    fun setVolume(volume: Float) {
        runCatching { player?.audio()?.setVolume((volume.coerceIn(0f, 1f) * 120).toInt()) }
    }

    override fun close() {
        runCatching { player?.release() }
        runCatching { factory?.release() }
        player = null
        factory = null
    }

    companion object {
        /** Extensions JavaFX Media cannot decode, so VLC takes them. */
        val JAVA_FX_UNSUPPORTED = setOf("flac", "ogg", "oga", "opus", "webm", "mka", "ape", "wma", "m4b")
    }
}
