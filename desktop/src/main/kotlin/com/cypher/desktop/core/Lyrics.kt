package com.cypher.desktop.core

import com.cypher.shared.lyrics.LrcParser
import java.io.File
import java.util.concurrent.ConcurrentHashMap

data class LyricLine(val atMs: Long, val text: String)

/**
 * Sidecar lyrics: a `song.lrc` next to the audio file, with `[mm:ss.xx]` timestamps.
 * Cypher never fabricates lyrics; when the file is absent the player says so.
 *
 * The parsing itself lives in `:shared`, so Android and the PC read the same file the same
 * way. This object only adds the file lookup and a small cache.
 */
object Lyrics {

    private val cache = ConcurrentHashMap<String, List<LyricLine>>()

    fun forTrack(path: String?): List<LyricLine> {
        if (path.isNullOrBlank() || path.startsWith("http")) return emptyList()
        return cache.getOrPut(path) { runCatching { parse(File(path)) }.getOrDefault(emptyList()) }
    }

    /** Parses LRC text held in the library (a document that came from another device). */
    fun fromText(lrc: String?): List<LyricLine> = toLines(lrc)

    fun isSynced(lrc: String?): Boolean = LrcParser.isSynced(lrc)

    /** LRC text for the given (possibly imported) track, or null when there is none. */
    fun fromFile(file: File): List<LyricLine> = runCatching {
        toLines(file.readText(Charsets.UTF_8))
    }.getOrDefault(emptyList())

    fun parseText(raw: String): List<LyricLine> = toLines(raw)

    private fun toLines(raw: String?): List<LyricLine> =
        LrcParser.parse(raw).map { LyricLine(it.atMs, it.text) }

    private fun parse(audio: File): List<LyricLine> {
        val base = audio.nameWithoutExtension
        val candidates = listOf(File(audio.parentFile, "$base.lrc"), File(audio.parentFile, "$base.LRC"))
        val file = candidates.firstOrNull { it.isFile } ?: return emptyList()
        return toLines(file.readText(Charsets.UTF_8))
    }
}
