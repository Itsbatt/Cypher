package com.cypher.music.network.streaming

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The InnerTube fallback is the last thing standing between a broken yt-dlp and no
 * playback at all, so its format-selection rules are pinned here instead of being trusted
 * to whatever YouTube returns next.
 */
class InnertubeStreamParserTest {

    @Test
    fun `prefers the audio adaptive format over a video one`() {
        val body = """
            {"streamingData":{"adaptiveFormats":[
              {"mimeType":"video/mp4; codecs=\"avc1.64002a\"","url":"https://video.example/v"},
              {"mimeType":"audio/webm; codecs=\"opus\"","url":"https://audio.example/a"}
            ]}}
        """.trimIndent()

        assertEquals("https://audio.example/a", InnertubeStreamParser.audioUrl(body))
    }

    @Test
    fun `skips formats without a direct url`() {
        // SABR-locked responses omit url and expose a cipher instead; they are unusable here.
        val body = """
            {"streamingData":{"adaptiveFormats":[
              {"mimeType":"audio/mp4; codecs=\"mp4a.40.2\""},
              {"mimeType":"audio/mp4; codecs=\"mp4a.40.2\"","url":"https://audio.example/ok"}
            ]}}
        """.trimIndent()

        assertEquals("https://audio.example/ok", InnertubeStreamParser.audioUrl(body))
    }

    @Test
    fun `falls back to the legacy formats array`() {
        val body = """
            {"streamingData":{"formats":[{"url":"https://legacy.example/muxed"}]}}
        """.trimIndent()

        assertEquals("https://legacy.example/muxed", InnertubeStreamParser.audioUrl(body))
    }

    @Test
    fun `prefers mp4 audio adaptive format when both webm and mp4 exist`() {
        val body = """
            {"streamingData":{"adaptiveFormats":[
              {"mimeType":"audio/webm; codecs=\"opus\"","url":"https://audio.example/webm"},
              {"mimeType":"audio/mp4; codecs=\"mp4a.40.2\"","url":"https://audio.example/m4a"}
            ]}}
        """.trimIndent()

        assertEquals("https://audio.example/m4a", InnertubeStreamParser.audioUrl(body))
    }

    @Test
    fun `selects highest bitrate mp4 audio format instead of first one`() {
        val body = """
            {"streamingData":{"adaptiveFormats":[
              {"mimeType":"audio/mp4; codecs=\"mp4a.40.2\"","bitrate":48000,"url":"https://audio.example/low"},
              {"mimeType":"audio/mp4; codecs=\"mp4a.40.2\"","bitrate":128000,"url":"https://audio.example/high"},
              {"mimeType":"audio/mp4; codecs=\"mp4a.40.2\"","averageBitrate":96000,"url":"https://audio.example/mid"}
            ]}}
        """.trimIndent()

        assertEquals("https://audio.example/high", InnertubeStreamParser.audioUrl(body))
    }

    @Test
    fun `falls back to hlsManifestUrl when direct formats are absent`() {
        val body = """
            {"streamingData":{"hlsManifestUrl":"https://manifest.googlevideo.com/api/manifest/hls_playlist/index.m3u8"}}
        """.trimIndent()

        assertEquals(
            "https://manifest.googlevideo.com/api/manifest/hls_playlist/index.m3u8",
            InnertubeStreamParser.audioUrl(body)
        )
    }

    @Test
    fun `returns null when YouTube reports no streaming data`() {
        val body = """{"playabilityStatus":{"status":"LOGIN_REQUIRED"}}"""

        assertNull(InnertubeStreamParser.audioUrl(body))
    }

    @Test
    fun `returns null instead of throwing on a body that is not JSON`() {
        assertNull(InnertubeStreamParser.audioUrl("<html>consent</html>"))
        assertNull(InnertubeStreamParser.audioUrl(""))
    }
}
