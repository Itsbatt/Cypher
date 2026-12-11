package com.cypher.music.playback

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Lo que el mando lee de `/api/status`.
 *
 * El error que cubre: el estado remoto llegaba sin cola ni opciones, así que la cola que
 * abría el teléfono era la suya (una canción) y aleatorio/repetir enseñaban el estado del
 * móvil mientras el PC tenía otro.
 */
class RemoteStatusParserTest {

    private fun status(
        title: String = "Rojitas",
        playing: Boolean = true,
        queueIndex: Int = 1,
        shuffle: Boolean = true,
        repeat: String = "ALL"
    ) = JSONObject(
        """
        {
          "connected": true,
          "videoId": "DkGS0_IIfoU",
          "title": "$title",
          "artist": "Extrechinato y Tu",
          "album": "Cypher",
          "artwork": "https://i.ytimg.com/vi/DkGS0_IIfoU/maxresdefault.jpg",
          "playing": $playing,
          "positionMs": 61000,
          "durationMs": 232000,
          "volume": 0.31,
          "queueIndex": $queueIndex,
          "shuffle": $shuffle,
          "repeat": "$repeat",
          "queue": [
            {"id": "yt:DkGS0_IIfoU", "title": "Rojitas", "artist": "Extrechinato y Tu", "durationMs": 232000},
            {"id": "yt:abc12345678", "title": "Tribal", "artist": "D Lyro", "durationMs": 179000},
            {"id": "yt:def12345678", "title": "Blu?", "artist": "Raf", "durationMs": 200000}
          ]
        }
        """.trimIndent()
    )

    @Test
    fun `la cola del PC llega entera y en orden`() {
        val state = RemoteStatusParser.parse(status()).state
        assertEquals(3, state.queue.size)
        assertEquals("Rojitas", state.queue[0].title)
        assertEquals("Tribal", state.queue[1].title)
        assertEquals("Blu?", state.queue[2].title)
        assertEquals(1, state.queueIndex)
    }

    @Test
    fun `aleatorio y repeticion son los del PC`() {
        val parsed = RemoteStatusParser.parse(status(shuffle = true, repeat = "ALL"))
        assertTrue(parsed.state.isShuffle)
        assertEquals(RepeatMode.ALL, parsed.state.repeatMode)
        assertTrue(parsed.state.isRepeat)
        assertEquals("ALL", parsed.repeat)
    }

    @Test
    fun `repetir una se lee como ONE`() {
        assertEquals(RepeatMode.ONE, RemoteStatusParser.repeatMode("ONE"))
        assertEquals(RepeatMode.ONE, RemoteStatusParser.repeatMode("one"))
        assertEquals(RepeatMode.OFF, RemoteStatusParser.repeatMode("OFF"))
        assertEquals(RepeatMode.OFF, RemoteStatusParser.repeatMode(""))
    }

    @Test
    fun `sin reproduccion no inventa cancion`() {
        val parsed = RemoteStatusParser.parse(
            JSONObject("""{"title":"Sin reproducción","playing":false,"queue":[],"queueIndex":-1}""")
        )
        assertNull(parsed.state.currentTrack)
        assertEquals(-1, parsed.state.queueIndex)
        assertFalse(parsed.state.isPlaying)
        assertEquals(0, parsed.state.queue.size)
        assertEquals(0.8f, parsed.volume, 0.0001f)
    }

    @Test
    fun `un indice fuera de la cola no rompe el mando`() {
        val parsed = RemoteStatusParser.parse(status(queueIndex = 99))
        assertEquals(2, parsed.state.queueIndex)
        assertEquals(0f, parsed.state.progress - 61000f / 232000f, 0.0001f)
    }

    @Test
    fun `el volumen del PC se limita entre 0 y 1`() {
        assertEquals(1f, RemoteStatusParser.parse(JSONObject("""{"volume":3.4}""")).volume, 0.0001f)
        assertEquals(0f, RemoteStatusParser.parse(JSONObject("""{"volume":-1}""")).volume, 0.0001f)
    }
}
