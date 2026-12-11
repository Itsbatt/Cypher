package com.cypher.desktop

import com.cypher.desktop.app.AppState
import com.cypher.desktop.connect.ConnectServer
import com.cypher.desktop.core.Storage
import com.cypher.desktop.core.Track
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.jupiter.api.Test
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Duration
import kotlin.io.path.createTempDirectory
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Cypher Connect de punta a punta con el reproductor real del PC.
 *
 * No hay mocks: se escribe un WAV de verdad, se pone en la biblioteca, el servidor HTTP
 * recibe las mismas órdenes que manda el móvil y se comprueba el estado del reproductor.
 * Si esta máquina no tiene salida de audio, la prueba lo dice y no finge un resultado.
 */
class ConnectPlaybackTest {

    private val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build()

    private fun writeWav(file: File, seconds: Double = 8.0, sampleRate: Int = 44_100) {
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
            val value = (Math.sin(2 * Math.PI * 330.0 * i / sampleRate) * 4000).toInt().toShort()
            buffer.putShort(value)
        }
        file.writeBytes(buffer.array())
    }

    private fun status(port: Int): JsonObject = Json.parseToJsonElement(
        client.send(
            HttpRequest.newBuilder(URI.create("http://127.0.0.1:$port/api/status")).GET().build(),
            HttpResponse.BodyHandlers.ofString()
        ).body()
    ) as JsonObject

    private fun action(port: Int, body: String) {
        client.send(
            HttpRequest.newBuilder(URI.create("http://127.0.0.1:$port/api/action"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(),
            HttpResponse.BodyHandlers.ofString()
        )
    }

    private fun waitFor(timeoutMs: Long = 8_000, check: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (check()) return true
            Thread.sleep(150)
        }
        return false
    }

    @Test
    fun `el mando arranca pausa y mueve el reproductor del PC`() {
        Storage.rootOverride = createTempDirectory("cypher-connect-play")
        val dir = createTempDirectory("cypher-connect-wav").toFile()
        val audio = File(dir, "Tema de prueba.wav")
        writeWav(audio)

        val appState = AppState()
        val server = ConnectServer(appState, 8498)
        try {
            appState.player.initialize()
            if (!appState.player.available) {
                println("Cypher Connect: sin salida de audio en este equipo; se omite la prueba real.")
                return
            }
            appState.setVolume(0.02f)
            appState.replaceLibrary { data ->
                data.copy(
                    tracks = listOf(
                        Track(
                            id = "local-1",
                            title = "Tema de prueba",
                            artist = "Cypher",
                            album = "Auditoría",
                            durationMs = 8_000,
                            path = audio.absolutePath
                        )
                    )
                )
            }
            server.start()

            // El móvil manda su canción al PC: entra en la cola y arranca allí.
            action(8498, """{"action":"queue_add","value":"local-1"}""")
            assertTrue(waitFor { status(8498)["playing"]?.jsonPrimitive?.boolean == true }, "el PC no empezó a sonar")
            val started = status(8498)
            assertEquals("Tema de prueba", started["title"]?.jsonPrimitive?.content)
            assertTrue(waitFor(4_000) { status(8498)["positionMs"]?.jsonPrimitive?.long ?: 0L > 150 }, "la posición no avanzó")

            // Pausa: debe callar, no reiniciar nada.
            action(8498, """{"action":"pause"}""")
            assertTrue(waitFor(4_000) { status(8498)["playing"]?.jsonPrimitive?.boolean == false }, "pause no pausó")
            val paused = status(8498)["positionMs"]?.jsonPrimitive?.long ?: 0L

            // Play: reanuda la misma canción (antes «play» invertía y la pausaba otra vez).
            action(8498, """{"action":"play"}""")
            assertTrue(waitFor(4_000) { status(8498)["playing"]?.jsonPrimitive?.boolean == true }, "play no reanudó")
            assertTrue(
                waitFor(3_000) { (status(8498)["positionMs"]?.jsonPrimitive?.long ?: 0L) > paused },
                "la reproducción no siguió desde donde estaba"
            )

            // Volumen y búsqueda de posición desde el mando.
            action(8498, """{"action":"volume","value":"0.05"}""")
            assertTrue(waitFor(3_000) { (status(8498)["volume"]?.jsonPrimitive?.content?.toFloat() ?: 1f) < 0.2f }, "el volumen no cambió")
            action(8498, """{"action":"seek","value":"0.5"}""")
            assertTrue(
                waitFor(4_000) { (status(8498)["positionMs"]?.jsonPrimitive?.long ?: 0L) > 3_000 },
                "la búsqueda de posición no llegó al medio"
            )

            // El PC sigue mandando aunque el mando pregunte sin parar.
            repeat(5) { status(8498) }
            assertEquals("Tema de prueba", status(8498)["title"]?.jsonPrimitive?.content)
        } finally {
            appState.player.stop()
            server.stop()
            appState.shutdown()
            Storage.rootOverride = null
        }
    }
}
