package com.cypher.desktop

import com.cypher.desktop.app.AppState
import com.cypher.desktop.connect.ConnectServer
import com.cypher.desktop.connect.PlaybackIntent
import com.cypher.desktop.connect.parseRemoteTracks
import com.cypher.desktop.connect.playbackIntent
import com.cypher.desktop.core.Storage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import org.junit.jupiter.api.Test
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Pruebas de Cypher Connect contra el servidor real del PC, sin mocks:
 * el mismo HTTP que usa la app Android, hablando con el mismo `ConnectServer`.
 */
class ConnectAuditTest {

    private val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build()

    @BeforeTest
    fun setUp() {
        Storage.rootOverride = createTempDirectory("cypher-connect-audit")
    }

    @AfterTest
    fun tearDown() {
        Storage.rootOverride = null
    }

    private fun status(port: Int): HttpResponse<String> = client.send(
        HttpRequest.newBuilder(URI.create("http://127.0.0.1:$port/api/status")).GET().build(),
        HttpResponse.BodyHandlers.ofString()
    )

    private fun action(port: Int, body: String): HttpResponse<String> = client.send(
        HttpRequest.newBuilder(URI.create("http://127.0.0.1:$port/api/action"))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build(),
        HttpResponse.BodyHandlers.ofString()
    )

    /** Lee el `success` de la respuesta tal como lo lee la app Android. */
    private fun success(body: String): Boolean {
        val json = Json.parseToJsonElement(body) as kotlinx.serialization.json.JsonObject
        return json["success"]?.let { it as? kotlinx.serialization.json.JsonPrimitive }?.content == "true"
    }

    private fun connectThreads() =
        Thread.getAllStackTraces().keys.count { it.name.startsWith("cypher-connect") }

    @Test
    fun `veinticuatro peticiones a la vez reciben su respuesta`() {
        val appState = AppState()
        val server = ConnectServer(appState, 8491)
        try {
            server.start()
            val pool = Executors.newFixedThreadPool(24)
            val results = (1..24).map { pool.submit<Int> { status(8491).statusCode() } }
            pool.shutdown()
            assertTrue(pool.awaitTermination(20, TimeUnit.SECONDS), "el servidor no contestó a 24 clientes")
            assertEquals(24, results.count { it.get() == 200 })
        } finally {
            server.stop()
            appState.shutdown()
        }
    }

    @Test
    fun `reiniciar el servidor no deja hilos vivos`() {
        val appState = AppState()
        val before = connectThreads()
        val server = ConnectServer(appState, 8492)
        try {
            repeat(5) {
                server.start()
                assertEquals(200, status(8492).statusCode())
                server.stop()
            }
            // El cierre es inmediato, pero el sistema puede tardar un instante en retirar
            // los hilos: se espera un poco antes de darlos por perdidos.
            val deadline = System.currentTimeMillis() + 3000
            while (System.currentTimeMillis() < deadline && connectThreads() > before + 8) {
                Thread.sleep(50)
            }
            assertTrue(connectThreads() <= before + 8, "quedaron ${connectThreads() - before} hilos tras 5 reinicios")
        } finally {
            server.stop()
            appState.shutdown()
        }
    }

    @Test
    fun `play y pause no son lo mismo que toggle`() {
        assertEquals(PlaybackIntent.PLAY, playbackIntent("play"))
        assertEquals(PlaybackIntent.PAUSE, playbackIntent("pause"))
        assertEquals(PlaybackIntent.TOGGLE, playbackIntent("toggle"))
        assertEquals(null, playbackIntent("next"))
    }

    @Test
    fun `pausar sin nada sonando no arranca una cancion`() {
        val appState = AppState()
        try {
            assertFalse(appState.playback.value.playing)
            appState.setPlaying(false)
            assertFalse(appState.playback.value.playing)
        } finally {
            appState.shutdown()
        }
    }

    @Test
    fun `una accion desconocida se rechaza`() {
        val appState = AppState()
        val server = ConnectServer(appState, 8493)
        try {
            server.start()
            val response = action(8493, """{"action":"voltear_la_cancion"}""")
            assertEquals(200, response.statusCode())
            assertFalse(success(response.body()), response.body())
        } finally {
            server.stop()
            appState.shutdown()
        }
    }

    @Test
    fun `anadir a la cola una cancion que el PC no tiene falla`() {
        val appState = AppState()
        val server = ConnectServer(appState, 8494)
        try {
            server.start()
            val response = action(8494, """{"action":"queue_add","value":"no-existe"}""")
            assertFalse(success(response.body()), response.body())
            assertTrue(appState.state.value.queue.isEmpty())
        } finally {
            server.stop()
            appState.shutdown()
        }
    }

    @Test
    fun `las canciones locales del movil conservan su orden`() {
        val json = Json.parseToJsonElement(
            """
            {"tracks":[
              {"videoId":"dQw4w9WgXcQ","title":"Online","artist":"A","durationMs":1000},
              {"title":"Local del telefono","artist":"B"},
              {"videoId":"","query":"C D","title":"Sin video","artist":"C"}
            ]}
            """.trimIndent()
        ).let { it as kotlinx.serialization.json.JsonObject }["tracks"]!!.jsonArray

        val rows = parseRemoteTracks(json)
        assertEquals(3, rows.size, "ninguna fila debe perderse: startIndex apunta a la pedida")
        assertEquals("dQw4w9WgXcQ", rows[0].videoId)
        assertFalse(rows[1].isResolved)
        assertEquals("B Local del telefono", rows[1].query)
        assertEquals("C D", rows[2].query)
    }

    @Test
    fun `una lista de reproduccion del PC se puede arrancar por HTTP`() {
        val appState = AppState()
        val server = ConnectServer(appState, 8495)
        try {
            server.start()
            val playlists = client.send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:8495/api/playlists")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
            )
            assertEquals(200, playlists.statusCode())
            assertEquals("[]", playlists.body().trim())
            // El mando pide una lista que no existe: se responde, no se cae.
            val response = action(8495, """{"action":"play_playlist","value":"fantasma"}""")
            assertEquals(200, response.statusCode())
        } finally {
            server.stop()
            appState.shutdown()
        }
    }

    @Test
    fun `las estadisticas no mandan la misma cancion dos veces`() {
        val appState = AppState()
        val server = ConnectServer(appState, 8497)
        try {
            appState.replaceLibrary { data ->
                data.copy(
                    stats = listOf(
                        com.cypher.desktop.core.DailyStat("2026-12-01", "local-1", 1_000, 1, "Bajo La Piel", "Milo J"),
                        com.cypher.desktop.core.DailyStat("2026-12-01", "local-2", 2_000, 2, "Bajo La Piel", "Milo J"),
                        com.cypher.desktop.core.DailyStat("2026-12-01", "yt:dQw4w9WgXcQ", 5_000, 3, "Otra", "Otro")
                    )
                )
            }
            server.start()
            val body = client.send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:8497/api/stats")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
            ).body()
            val rows = Json.parseToJsonElement(body).jsonArray
            assertEquals(2, rows.size, "dos copias de la misma canción deben viajar como una fila: $body")
            val merged = rows.first { it.toString().contains("bajo la piel") }
            val text = merged.toString()
            assertTrue(text.contains("\"listenDurationMs\":3000"), text)
            assertTrue(text.contains("\"playCount\":3"), text)
        } finally {
            server.stop()
            appState.shutdown()
        }
    }

    @Test
    fun `el estado incluye la cola y el volumen`() {
        val appState = AppState()
        val server = ConnectServer(appState, 8496)
        try {
            server.start()
            val json = Json.parseToJsonElement(status(8496).body()) as kotlinx.serialization.json.JsonObject
            assertTrue(json.containsKey("queue"))
            assertTrue(json.containsKey("queueIndex"))
            assertTrue(json.containsKey("volume"))
            assertTrue(json.containsKey("repeat"))
            assertTrue(json.containsKey("shuffle"))
        } finally {
            server.stop()
            appState.shutdown()
        }
    }
}
