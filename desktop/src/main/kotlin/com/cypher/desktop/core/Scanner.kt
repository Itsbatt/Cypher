package com.cypher.desktop.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.jaudiotagger.audio.AudioFileIO
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger

/**
 * Reads a folder into [Track]s. Tags come from the files themselves, so the library
 * survives a reinstall and can be rebuilt without any server.
 */
object Scanner {

    private val extensions = setOf("mp3", "m4a", "aac", "flac", "ogg", "opus", "wav")
    private val artworkDir by lazy { Storage.dataDir.resolve("artwork").also { it.toFile().mkdirs() } }

    suspend fun scan(
        folder: File,
        onProgress: (found: Int) -> Unit = {}
    ): List<Track> = withContext(Dispatchers.IO) {
        if (!folder.isDirectory) return@withContext emptyList()
        val files = folder.walkTopDown()
            .onEnter { !it.name.startsWith(".") }
            .filter { it.isFile && it.extension.lowercase() in extensions }
            .toList()
        if (files.isEmpty()) {
            onProgress(0)
            return@withContext emptyList()
        }
        val parallelism = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
        val gate = Semaphore(parallelism)
        val found = AtomicInteger(0)
        val tracks = coroutineScope {
            files.map { file ->
                async {
                    gate.withPermit {
                        val track = readTrack(file)
                        if (track != null) {
                            val count = found.incrementAndGet()
                            if (count % 25 == 0) onProgress(count)
                        }
                        track
                    }
                }
            }.awaitAll().filterNotNull()
        }
        onProgress(tracks.size)
        tracks
    }

    /** Reads a single file, used when importing a download. */
    fun read(file: File): Track? = readTrack(file)

    private fun readTrack(file: File): Track? = runCatching {
        val audio = AudioFileIO.read(file)
        val tag = audio.tag
        val title = tag?.getFirst("TITLE")?.takeIf { it.isNotBlank() }
            ?: file.nameWithoutExtension
        val artist = tag?.getFirst("ARTIST")?.takeIf { it.isNotBlank() } ?: "Artista desconocido"
        val album = tag?.getFirst("ALBUM").orEmpty()
        val seconds = runCatching { audio.audioHeader.trackLength.toLong() }.getOrDefault(0L)
        val artwork = runCatching { tag?.firstArtwork?.binaryData }.getOrNull()
        val id = stableId(file.absolutePath)
        Track(
            id = id,
            title = title,
            artist = artist,
            album = album,
            durationMs = seconds * 1000L,
            path = file.absolutePath,
            artwork = artwork?.let { storeArtwork(it) },
            addedAt = file.lastModified(),
            updatedAt = file.lastModified()
        )
    }.getOrNull()

    /** Artwork is deduplicated by content hash so album tracks share a single file on disk. */
    private fun storeArtwork(bytes: ByteArray): String? = runCatching {
        val hash = sha1Hex(bytes).take(24)
        val target = artworkDir.resolve("$hash.img").toFile()
        if (!target.exists()) target.writeBytes(bytes)
        target.absolutePath
    }.getOrNull()

    fun stableId(seed: String): String = sha1Hex(seed.toByteArray()).take(24)

    private fun sha1Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }
}
