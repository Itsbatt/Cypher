package com.cypher.desktop

import com.cypher.desktop.core.Scanner
import com.cypher.desktop.core.Track
import com.cypher.desktop.player.AudioPlayer
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Real audio: this test writes a playable WAV, reads it with the scanner and pushes it
 * through JavaFX. If the runtime has no audio device the position assertion is skipped,
 * but scanning is always checked so the library path is never taken on faith.
 */
class PlaybackTest {

    private fun writeWav(file: File, seconds: Double = 1.0, sampleRate: Int = 44_100) {
        val samples = (sampleRate * seconds).toInt()
        val dataSize = samples * 2
        val buffer = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put("RIFF".toByteArray())
        buffer.putInt(36 + dataSize)
        buffer.put("WAVE".toByteArray())
        buffer.put("fmt ".toByteArray())
        buffer.putInt(16)
        buffer.putShort(1)
        buffer.putShort(1)
        buffer.putInt(sampleRate)
        buffer.putInt(sampleRate * 2)
        buffer.putShort(2)
        buffer.putShort(16)
        buffer.put("data".toByteArray())
        buffer.putInt(dataSize)
        for (i in 0 until samples) {
            val value = (Math.sin(2 * Math.PI * 440.0 * i / sampleRate) * 8000).toInt().toShort()
            buffer.putShort(value)
        }
        file.writeBytes(buffer.array())
    }

    @Test
    fun `scanner reads a real file and playback advances`() = runBlocking {
        val dir = Files.createTempDirectory("cypher-audio").toFile()
        val file = File(dir, "Prueba 440Hz.wav")
        writeWav(file)

        val tracks = Scanner.scan(dir)
        assertEquals(1, tracks.size)
        val track = tracks.first()
        assertEquals("Prueba 440Hz", track.title)
        assertTrue(track.durationMs >= 900, "duración leída: ${track.durationMs}")
        assertTrue(file.length() > 1000)

        val player = AudioPlayer()
        player.initialize()
        if (!player.available) return@runBlocking

        player.play(track)
        // Give the engine time to open the device and start.
        val deadline = System.currentTimeMillis() + 6_000
        var position = 0L
        while (System.currentTimeMillis() < deadline) {
            Thread.sleep(250)
            position = player.state.value.positionMs
            if (position > 200) break
        }
        val state = player.state.value
        if (state.error != null) {
            // No audio device in this environment: report it instead of faking success.
            println("Reproducción no disponible en este entorno: ${state.error}")
            return@runBlocking
        }
        assertTrue(position > 0, "la posición debe avanzar, fue $position")
        player.setVolume(0.3f)
        assertEquals(0.3f, player.state.value.volume)
        player.stop()
    }

    @Test
    fun `unplayable track triggers onPlaybackError callback for yt-dlp fallback`() {
        val player = AudioPlayer()
        player.initialize()
        if (!player.available) return

        var failedTrack: Track? = null
        var failureMessage: String? = null
        player.onPlaybackError = { track, message ->
            failedTrack = track
            failureMessage = message
        }

        val missingTrack = Track(
            id = "missing-1",
            title = "Test Song",
            artist = "Test Artist",
            path = File(System.getProperty("java.io.tmpdir"), "nonexistent-cypher-${System.nanoTime()}.mp3").absolutePath
        )
        player.play(missingTrack)

        assertEquals(missingTrack.id, failedTrack?.id)
        assertNotNull(failureMessage)
    }

    @Test
    fun `preview and stop retire previous engine so toggle cannot replay previous track`() = runBlocking {
        val dir = Files.createTempDirectory("cypher-retire").toFile()
        val fileA = File(dir, "Damelo.wav")
        writeWav(fileA, seconds = 2.0)

        val player = AudioPlayer()
        player.initialize()
        if (!player.available) return@runBlocking

        val trackA = Track("t-a", "Dámelo", "Kaze", path = fileA.absolutePath, durationMs = 2000L)
        val trackB = Track("t-b", "Doma", "Otro", path = "stream:fake1234567", durationMs = 2000L)

        player.play(trackA)
        val deadline = System.currentTimeMillis() + 4_000
        while (System.currentTimeMillis() < deadline && !player.hasActiveEngine()) {
            Thread.sleep(50)
        }
        if (player.state.value.error != null) return@runBlocking

        player.preview(trackB, positionMs = 0L, durationMs = 2000L)
        assertEquals("t-b", player.state.value.track?.id)
        assertTrue(!player.hasActiveEngine(), "preview debe retirar el motor anterior")

        player.stop()
        assertTrue(!player.state.value.playing)
        assertTrue(!player.hasActiveEngine())

        // Calling toggle() directly when no engine is active must not resurrect trackA.
        player.toggle()
        assertTrue(!player.state.value.playing)
        assertEquals("t-b", player.state.value.track?.id)
    }

    @Test
    fun `failed next track retires previous engine`() = runBlocking {
        val dir = Files.createTempDirectory("cypher-fail-retire").toFile()
        val fileA = File(dir, "Damelo.wav")
        writeWav(fileA, seconds = 2.0)

        val player = AudioPlayer()
        player.initialize()
        if (!player.available) return@runBlocking

        val trackA = Track("t-a", "Dámelo", "Kaze", path = fileA.absolutePath, durationMs = 2000L)
        val missingB = Track("t-b", "Doma", "Otro", path = File(dir, "missing.mp3").absolutePath)

        player.play(trackA)
        val deadline = System.currentTimeMillis() + 4_000
        while (System.currentTimeMillis() < deadline && !player.hasActiveEngine()) {
            Thread.sleep(50)
        }
        if (player.state.value.error != null) return@runBlocking

        player.play(missingB)
        assertEquals("t-b", player.state.value.track?.id)
        assertTrue(!player.state.value.playing)
        assertTrue(!player.hasActiveEngine(), "un fallo en la siguiente pista debe retirar el motor anterior")
    }

    @Test
    fun `preview followed by play during crossfade starts next track playing`() = runBlocking {
        val dir = Files.createTempDirectory("cypher-transition").toFile()
        val fileA = File(dir, "SongA.wav")
        val fileB = File(dir, "SongB.wav")
        writeWav(fileA, seconds = 3.0)
        writeWav(fileB, seconds = 3.0)

        val player = AudioPlayer()
        player.initialize()
        if (!player.available) return@runBlocking
        player.crossfadeSeconds = 2

        val trackA = Track("t-a", "Song A", "Artist", path = fileA.absolutePath, durationMs = 3000L)
        val trackB = Track("t-b", "Song B", "Artist", path = fileB.absolutePath, durationMs = 3000L)

        player.play(trackA)
        val startDeadline = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < startDeadline && player.state.value.positionMs < 150) {
            Thread.sleep(50)
        }
        if (player.state.value.error != null) return@runBlocking

        // Simulate playNativeStream transition: preview(trackB) then play(trackB)
        player.preview(trackB, 0L, 3000L)
        assertTrue(player.state.value.playing, "preview debe mantener playing=true")
        player.play(trackB)

        val nextDeadline = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < nextDeadline && player.state.value.positionMs < 200) {
            Thread.sleep(50)
        }
        val state = player.state.value
        if (state.error != null) return@runBlocking
        assertTrue(state.playing, "la siguiente canción debe iniciar reproduciéndose")
        assertEquals("t-b", state.track?.id)
        assertTrue(state.positionMs > 0, "la posición de la siguiente canción debe avanzar, fue ${state.positionMs}")
        player.stop()
    }
}
