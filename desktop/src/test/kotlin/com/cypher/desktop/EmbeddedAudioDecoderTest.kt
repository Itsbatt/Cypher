package com.cypher.desktop

import com.cypher.desktop.player.EmbeddedAudioDecoder
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EmbeddedAudioDecoderTest {

    @Test
    fun `buildWavHeader writes valid RIFF WAVE PCM header`() {
        val header = EmbeddedAudioDecoder.buildWavHeader(
            dataBytes = 88200L,
            sampleRate = 44100,
            channels = 2,
            bitsPerSample = 16
        )
        assertEquals(44, header.size)
        assertEquals("RIFF", String(header.copyOfRange(0, 4), Charsets.US_ASCII))
        assertEquals("WAVE", String(header.copyOfRange(8, 12), Charsets.US_ASCII))
        assertEquals("fmt ", String(header.copyOfRange(12, 16), Charsets.US_ASCII))
        assertEquals("data", String(header.copyOfRange(36, 40), Charsets.US_ASCII))
    }

    @Test
    fun `flac is always marked decodable without requiring VLC`() {
        val tempDir = Files.createTempDirectory("cypher-dec-test").toFile()
        try {
            val fakeFlac = File(tempDir, "song.flac").apply { writeBytes(byteArrayOf(0, 1, 2, 3)) }
            assertTrue(EmbeddedAudioDecoder.canDecodeNativelyOrWithFfmpeg(fakeFlac))
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
