package com.cypher.desktop

import com.cypher.desktop.app.AppState
import com.cypher.desktop.connect.ConnectServer
import com.cypher.desktop.connect.PhoneCommandBatch
import com.cypher.desktop.connect.PhoneStatus
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ConnectPhoneControlTest {

    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    private fun freePort(): Int = ServerSocket(0).use { it.localPort }

    @Test
    fun `phone status registration and instant command delivery work end to end`() {
        val state = AppState()
        val port = freePort()
        val server = ConnectServer(state, port)
        server.start()
        try {
            // 1. Phone reports its current status to PC
            val status = PhoneStatus(
                deviceId = "phone-test-1",
                deviceName = "Pixel Test",
                videoId = "abc12345678",
                title = "Midnight City",
                artist = "M83",
                playing = true,
                positionMs = 42_000L,
                durationMs = 240_000L,
                volume = 0.7f
            )
            val postConn = URL("http://127.0.0.1:$port/api/phone/status").openConnection() as HttpURLConnection
            postConn.requestMethod = "POST"
            postConn.doOutput = true
            postConn.setRequestProperty("Content-Type", "application/json")
            postConn.outputStream.use { it.write(json.encodeToString(status).toByteArray(Charsets.UTF_8)) }
            assertEquals(200, postConn.responseCode)
            postConn.disconnect()

            assertTrue(state.state.value.isPhoneConnected)
            assertEquals("Pixel Test", state.state.value.connectedPhone?.deviceName)
            assertFalse(state.isControllingPhone())

            // 2. Sync initial command cursor with after=-1
            val initBatch = fetchCommands(port, -1L)
            assertTrue(initBatch.commands.isEmpty())
            var cursor = initBatch.latestId

            // 3. PC activates mobile control & sends commands via ConnectServer
            state.setControlPhoneActive(true)
            assertTrue(state.isControllingPhone())

            server.enqueuePhoneCommand("toggle")
            server.enqueuePhoneCommand("next")
            server.enqueuePhoneCommand("volume", "0.5")

            val batch = fetchCommands(port, cursor)
            val actions = batch.commands.map { it.action }
            assertTrue("toggle" in actions)
            assertTrue("next" in actions)
            assertTrue("volume" in actions)

            // 4. Mutual exclusion: if phone reports isControllingPc=true, PC releases remotePhoneActive
            state.onPhoneStatusReceived(status.copy(isControllingPc = true, updatedAt = System.currentTimeMillis()))
            assertFalse(state.isControllingPhone())
        } finally {
            server.stop()
        }
    }

    private fun fetchCommands(port: Int, after: Long): PhoneCommandBatch {
        val conn = URL("http://127.0.0.1:$port/api/phone/commands?after=$after").openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = 2000
        conn.readTimeout = 3000
        try {
            assertEquals(200, conn.responseCode)
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            return json.decodeFromString(text)
        } finally {
            conn.disconnect()
        }
    }
}
