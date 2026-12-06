package com.cypher.music.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Keeps the lyrics Cypher already downloaded so they survive a reinstall and travel in the
 * backup ZIP. They are plain `.lrc` text, one file per song, named after the track id: small,
 * greppable and readable by the desktop importer without any parsing of our own format.
 */
object LyricsStore {

    private const val FOLDER = "lyrics"

    private fun dir(context: Context): File =
        File(context.filesDir, FOLDER).apply { if (!exists()) mkdirs() }

    fun save(context: Context, trackId: String, lrc: String) {
        if (trackId.isBlank() || lrc.isBlank()) return
        runCatching { File(dir(context), safeName(trackId) + ".lrc").writeText(lrc, Charsets.UTF_8) }
    }

    fun load(context: Context, trackId: String): String? =
        runCatching { File(dir(context), safeName(trackId) + ".lrc").takeIf { it.isFile }?.readText(Charsets.UTF_8) }
            .getOrNull()?.takeIf { it.isNotBlank() }

    /** Every stored lyric, as the JSON array the backup carries. */
    fun exportJson(context: Context): String {
        val array = JSONArray()
        dir(context).listFiles()?.sortedBy { it.name }?.forEach { file ->
            if (!file.isFile || file.extension != "lrc") return@forEach
            val lrc = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return@forEach
            if (lrc.isBlank()) return@forEach
            array.put(JSONObject().apply {
                put("trackId", file.nameWithoutExtension)
                put("lrc", lrc)
            })
        }
        return array.toString()
    }

    /** Restores lyrics from either `cypher-lyrics.json` or a desktop `lyrics` JSONArray. */
    fun importJson(context: Context, rawJson: String): Int {
        val trimmed = rawJson.trim()
        if (trimmed.isBlank()) return 0
        val array = runCatching { JSONArray(trimmed) }.getOrNull() ?: return 0
        var imported = 0
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val rawId = obj.optString("trackId").trim()
            val normalizedId = if (rawId.startsWith("yt:")) "yt_${rawId.removePrefix("yt:")}" else rawId
            val lrc = obj.optString("lrc").ifBlank {
                // Desktop CachedLyrics stores `lines: [{timeMs, text}]` or `plain`
                val lines = obj.optJSONArray("lines")
                if (lines != null && lines.length() > 0) {
                    buildString {
                        for (j in 0 until lines.length()) {
                            val lineObj = lines.optJSONObject(j) ?: continue
                            val ms = lineObj.optLong("timeMs", 0L).coerceAtLeast(0L)
                            val min = ms / 60_000L
                            val sec = (ms % 60_000L) / 1000L
                            val cs = (ms % 1000L) / 10L
                            val txt = lineObj.optString("text")
                            append("[%02d:%02d.%02d]%s\n".format(min, sec, cs, txt))
                        }
                    }.trim()
                } else {
                    obj.optString("plain")
                }
            }
            if (normalizedId.isNotBlank() && lrc.isNotBlank()) {
                save(context, normalizedId, lrc)
                imported++
            }
        }
        return imported
    }

    fun count(context: Context): Int =
        dir(context).listFiles()?.count { it.isFile && it.extension == "lrc" } ?: 0

    /** Track ids are ours, but they can come from an import, so never trust them in a path. */
    private fun safeName(raw: String): String =
        raw.map { if (it.isLetterOrDigit() || it == '-' || it == '_') it else '_' }.joinToString("")
            .take(96)
            .ifBlank { "track" }
}
