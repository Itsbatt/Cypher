package com.cypher.desktop.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

@Serializable
data class SavedOnlineHit(
    val videoId: String,
    val title: String,
    val artist: String = "",
    val durationMs: Long = 0L,
    val thumbnail: String? = null
)

@Serializable
data class SavedPlaybackSession(
    val version: Int = 1,
    val track: Track? = null,
    val queue: List<String> = emptyList(),
    val queueIndex: Int = -1,
    val onlineQueue: List<SavedOnlineHit> = emptyList(),
    val onlineIndex: Int = -1,
    val onlineListName: String? = null,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val savedAt: Long = 0L
)

/**
 * Durable snapshot of the desktop player (active track, queue, online queue and exact
 * playback position) saved in `playback-session.json` so reopening Cypher PC restores
 * the exact state where the user left off (paused, ready to resume on Play).
 */
object PlaybackSessionStore {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private fun defaultFile(): File = Storage.dataDir.resolve("playback-session.json").toFile()

    fun save(session: SavedPlaybackSession, target: File = defaultFile()) {
        if (session.track == null) return
        runCatching {
            target.parentFile?.mkdirs()
            val tmp = File(target.parentFile, "${target.name}.tmp")
            tmp.writeText(json.encodeToString(session), Charsets.UTF_8)
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        }.onFailure {
            runCatching { target.writeText(json.encodeToString(session), Charsets.UTF_8) }
        }
    }

    fun load(target: File = defaultFile()): SavedPlaybackSession? = runCatching {
        if (!target.isFile || target.length() == 0L) return null
        val parsed = json.decodeFromString<SavedPlaybackSession>(target.readText(Charsets.UTF_8))
        if (parsed.track == null) null else parsed
    }.getOrNull()

    fun clear(target: File = defaultFile()) {
        runCatching { target.delete() }
    }
}
