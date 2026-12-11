package com.cypher.music.playback

import com.cypher.music.model.AudioSourceType
import com.cypher.music.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Lo que el mando envía al PC cuando la canción debe sonar allí.
 *
 * El error que cubre: una canción descargada guarda en `streamUrl` la ruta del archivo.
 * El código tomaba el último tramo de esa ruta como si fuera el vídeo de YouTube, y el PC
 * intentaba reproducir «cancion.mp3» como vídeo: la lista se quedaba muda.
 */
class ConnectPayloadTest {

    private fun youTube(id: String, streamUrl: String = id) = Track(
        id = id,
        title = "Bajo La Piel",
        artist = "Milo J",
        streamUrl = streamUrl,
        sourceType = AudioSourceType.YOUTUBE
    )

    @Test
    fun `una cancion en streaming manda su video`() {
        assertEquals("dQw4w9WgXcQ", ConnectPayload.videoIdFor(youTube("dQw4w9WgXcQ")))
        assertEquals("dQw4w9WgXcQ", ConnectPayload.videoIdFor(youTube("yt_dQw4w9WgXcQ")))
        assertEquals("dQw4w9WgXcQ", ConnectPayload.videoIdFor(youTube("yt:dQw4w9WgXcQ")))
    }

    @Test
    fun `una cancion descargada usa el id y no la ruta del archivo`() {
        val downloaded = Track(
            id = "yt_dQw4w9WgXcQ",
            title = "Bajo La Piel",
            artist = "Milo J",
            streamUrl = "C:/Users/bat/Downloads/Cypher/dQw4w9WgXcQ.m4a",
            sourceType = AudioSourceType.YOUTUBE
        )
        assertEquals("dQw4w9WgXcQ", ConnectPayload.videoIdFor(downloaded))
    }

    @Test
    fun `un archivo local se busca por titulo y artista`() {
        val local = Track(
            id = "file-12",
            title = "Sincera Te",
            artist = "Milo J",
            streamUrl = "content://media/external/audio/media/12",
            sourceType = AudioSourceType.LOCAL
        )
        assertEquals("", ConnectPayload.videoIdFor(local))
        assertEquals("Milo J Sincera Te", ConnectPayload.queryFor(local))
    }

    @Test
    fun `un id que no es de youtube no se envia`() {
        assertFalse(ConnectPayload.isVideoId("dQw4w9WgXc"))
        assertFalse(ConnectPayload.isVideoId("dQw4w9WgXcQQ"))
        assertFalse(ConnectPayload.isVideoId("cancion.mp3"))
        assertTrue(ConnectPayload.isVideoId("dQw4w9WgXcQ"))
    }

    @Test
    fun `una url de youtube se limpia hasta el video`() {
        assertEquals("dQw4w9WgXcQ", ConnectPayload.cleanVideoId("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=10"))
        assertEquals("dQw4w9WgXcQ", ConnectPayload.cleanVideoId("https://youtu.be/dQw4w9WgXcQ?t=10"))
    }
}
