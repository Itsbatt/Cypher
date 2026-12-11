package com.cypher.desktop.core

import java.io.File
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.channels.FileLock
import kotlin.concurrent.thread

/**
 * Ensures only a single Cypher Desktop instance runs at a time.
 * Secondary launches signal the primary instance to restore/focus its window
 * (even when hidden in the system tray) and optionally pass a `.cypherpack` path.
 */
object SingleInstance {

    private var lockFile: RandomAccessFile? = null
    private var fileLock: FileLock? = null
    private var serverSocket: ServerSocket? = null

    fun acquireOrNotify(
        appDir: File,
        packPath: String? = null,
        onRestoreRequested: (String?) -> Unit
    ): Boolean {
        appDir.mkdirs()
        val lockTarget = File(appDir, "cypher.lock")
        val portFile = File(appDir, "cypher.port")

        val raf = runCatching { RandomAccessFile(lockTarget, "rw") }.getOrNull()
        val lock = runCatching { raf?.channel?.tryLock() }.getOrNull()
        if (lock == null) {
            runCatching { raf?.close() }
            notifyExistingInstance(portFile, packPath)
            return false
        }

        lockFile = raf
        fileLock = lock

        val server = runCatching {
            ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        }.getOrNull()
        if (server != null) {
            serverSocket = server
            runCatching { portFile.writeText(server.localPort.toString()) }
            thread(isDaemon = true, name = "CypherSingleInstance") {
                while (!server.isClosed) {
                    val client = runCatching { server.accept() }.getOrNull() ?: break
                    runCatching {
                        client.soTimeout = 1500
                        val line = client.getInputStream().bufferedReader(Charsets.UTF_8).readLine().orEmpty()
                        val pathArg = if (line.startsWith("OPEN:")) {
                            line.removePrefix("OPEN:").trim().takeIf { it.isNotBlank() }
                        } else null
                        client.getOutputStream().write("OK\n".toByteArray(Charsets.UTF_8))
                        client.getOutputStream().flush()
                        client.close()
                        onRestoreRequested(pathArg)
                    }
                }
            }
        }
        return true
    }

    private fun notifyExistingInstance(portFile: File, packPath: String?) {
        val port = runCatching { portFile.readText().trim().toIntOrNull() }.getOrNull()
        if (port != null && port in 1..65535) {
            runCatching {
                Socket("127.0.0.1", port).use { sock ->
                    sock.soTimeout = 1500
                    val msg = if (!packPath.isNullOrBlank()) "OPEN:$packPath\n" else "SHOW\n"
                    sock.getOutputStream().write(msg.toByteArray(Charsets.UTF_8))
                    sock.getOutputStream().flush()
                    sock.getInputStream().bufferedReader(Charsets.UTF_8).readLine()
                }
            }
        }
    }

    fun release() {
        runCatching { serverSocket?.close() }
        runCatching { fileLock?.release() }
        runCatching { lockFile?.close() }
    }
}
