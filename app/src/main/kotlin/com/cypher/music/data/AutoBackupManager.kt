package com.cypher.music.data

import android.content.Context
import android.util.Log
import com.cypher.music.data.room.CypherDatabase
import com.cypher.music.data.room.toDomain
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject

/**
 * Automatic weekly rotating local `.cypherpack` backup.
 *
 * Writes a portable JSON/ZIP snapshot of playlists and liked tracks into
 * `<externalFilesDir>/backups/cypher-auto-YYYY-MM-DD.cypherpack` at most once every 7 days
 * and keeps the 3 most recent backups so users never lose their library.
 */
object AutoBackupManager {
    private const val PREFS = "cypher_auto_backup"
    private const val KEY_LAST_AT = "last_backup_at"
    private const val INTERVAL_MS = 7L * 24L * 60L * 60L * 1000L
    private const val MAX_ROTATED_BACKUPS = 3

    fun runIfDue(context: Context, nowMs: Long = System.currentTimeMillis()): File? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val lastAt = prefs.getLong(KEY_LAST_AT, 0L)
        if (lastAt > 0L && nowMs - lastAt < INTERVAL_MS) return null

        return runCatching {
            val db = CypherDatabase.getInstance(context)
            val playlists = db.playlistDao().getAllPlaylists().map { pl ->
                val ordered = db.playlistDao().getOrderedTracks(pl.id).map { it.toDomain() }
                pl to ordered
            }
            val favorites = db.trackDao().getFavoriteTracks().map { it.toDomain() }
            if (playlists.isEmpty() && favorites.isEmpty()) return null

            val root = JSONObject().apply {
                put("format", "cypherpack")
                put("version", 1)
                put("exportedAt", nowMs)
                put("source", "android-auto-backup")
                put(
                    "playlists",
                    JSONArray().apply {
                        playlists.forEach { (pl, tracks) ->
                            put(
                                JSONObject().apply {
                                    put("id", pl.id)
                                    put("name", pl.name ?: "Playlist")
                                    put("description", pl.description ?: "")
                                    put("tracks", JSONArray().apply {
                                        tracks.forEach { t ->
                                            put(
                                                JSONObject().apply {
                                                    put("id", t.id)
                                                    put("title", t.title)
                                                    put("artist", t.artist)
                                                    put("album", t.album)
                                                    put("durationMs", t.durationMs)
                                                    put("artworkUrl", t.artworkUrl ?: "")
                                                    put("streamUrl", t.streamUrl)
                                                    put("sourceType", t.sourceType.name)
                                                }
                                            )
                                        }
                                    })
                                }
                            )
                        }
                    }
                )
                put(
                    "favorites",
                    JSONArray().apply {
                        favorites.forEach { t ->
                            put(
                                JSONObject().apply {
                                    put("id", t.id)
                                    put("title", t.title)
                                    put("artist", t.artist)
                                    put("album", t.album)
                                    put("durationMs", t.durationMs)
                                    put("artworkUrl", t.artworkUrl ?: "")
                                    put("streamUrl", t.streamUrl)
                                    put("sourceType", t.sourceType.name)
                                }
                            )
                        }
                    }
                )
            }

            val backupDir = (context.getExternalFilesDir("backups") ?: File(context.filesDir, "backups"))
                .apply { mkdirs() }
            val stamp = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMs))
            val outFile = File(backupDir, "cypher-auto-$stamp.cypherpack")
            ZipOutputStream(outFile.outputStream().buffered()).use { zos ->
                zos.putNextEntry(ZipEntry("library.json"))
                zos.write(root.toString(2).toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }

            rotateBackups(backupDir)
            prefs.edit().putLong(KEY_LAST_AT, nowMs).apply()
            Log.i("AutoBackupManager", "Automatic backup written: ${outFile.name}")
            outFile
        }.onFailure {
            Log.w("AutoBackupManager", "Automatic backup skipped: ${it.message}")
        }.getOrNull()
    }

    internal fun rotateBackups(backupDir: File, keep: Int = MAX_ROTATED_BACKUPS) {
        val backups = backupDir.listFiles { file ->
            file.isFile && file.name.startsWith("cypher-auto-") && file.name.endsWith(".cypherpack")
        }?.sortedByDescending { it.lastModified() } ?: return
        backups.drop(keep).forEach { stale -> runCatching { stale.delete() } }
    }
}
