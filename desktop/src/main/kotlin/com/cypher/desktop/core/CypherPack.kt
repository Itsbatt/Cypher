package com.cypher.desktop.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

@Serializable
data class CypherPackManifest(
    val format: String = "cypherpack",
    val version: Int = 1,
    val app: String = "Cypher",
    val appVersion: String = "1.3.2",
    val createdAt: Long = System.currentTimeMillis(),
    val device: String = "Windows",
    val tracksCount: Int = 0,
    val playlistsCount: Int = 0,
    val description: String = "Copia de seguridad y sincronización de Cypher"
)

/**
 * Universal backup & synchronization engine for Cypher.
 * Produces and reads cross-platform `.cypherpack` bundles interoperable between
 * Windows PC and Android.
 */
object CypherPack {

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /**
     * Inspects a .cypherpack archive and returns its manifest without full decompression.
     */
    fun inspect(file: File): CypherPackManifest? {
        if (!file.isFile || file.length() < 32) return null
        return runCatching {
            ZipFile(file).use { zip ->
                val entry = zip.getEntry("manifest.json")
                if (entry != null) {
                    zip.getInputStream(entry).use { input ->
                        val text = input.bufferedReader(Charsets.UTF_8).readText()
                        json.decodeFromString<CypherPackManifest>(text)
                    }
                } else {
                    // Fallback for legacy zip backups
                    CypherPackManifest(
                        tracksCount = 0,
                        playlistsCount = 0,
                        description = "Paquete importado de Cypher"
                    )
                }
            }
        }.getOrNull()
    }

    /**
     * Exports the given [data] to a standalone [.cypherpack] file.
     */
    fun export(data: LibraryData, targetFile: File, onStatus: (String) -> Unit = {}): File {
        targetFile.parentFile?.mkdirs()
        val manifest = CypherPackManifest(
            tracksCount = data.tracks.size,
            playlistsCount = data.playlists.size,
            createdAt = System.currentTimeMillis()
        )
        val manifestJson = json.encodeToString(manifest)
        val libraryJson = json.encodeToString(data)

        onStatus("Empaquetando biblioteca...")
        val tmp = File(targetFile.parentFile, "${targetFile.name}.tmp")
        ZipOutputStream(BufferedOutputStream(FileOutputStream(tmp))).use { zos ->
            // 1. Manifest
            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write(manifestJson.toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            // 2. Full Library (Desktop format)
            zos.putNextEntry(ZipEntry("library.json"))
            zos.write(libraryJson.toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            // 3. Android-compatible library entry
            zos.putNextEntry(ZipEntry("cypher-library.json"))
            zos.write(libraryJson.toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            // 4. Playlists directory
            data.playlists.forEach { pl ->
                val safeName = pl.name.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(32)
                val plEntry = ZipEntry("playlists/${pl.id}_$safeName.json")
                zos.putNextEntry(plEntry)
                zos.write(json.encodeToString(pl).toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }

            // 5. Cached cover artwork
            val artDir = Storage.dataDir.resolve("artwork-cache").toFile()
            if (artDir.isDirectory) {
                artDir.listFiles()?.filter { it.isFile && it.length() > 0 }?.take(100)?.forEach { cover ->
                    zos.putNextEntry(ZipEntry("covers/${cover.name}"))
                    FileInputStream(cover).use { fis -> fis.copyTo(zos) }
                    zos.closeEntry()
                }
            }
        }

        if (targetFile.exists()) targetFile.delete()
        if (!tmp.renameTo(targetFile)) {
            tmp.copyTo(targetFile, overwrite = true)
            tmp.delete()
        }
        onStatus("Paquete creado: ${targetFile.name}")
        return targetFile
    }

    /**
     * Imports a .cypherpack archive into [current].
     * Supports both desktop and Android exported archives.
     */
    fun importPack(file: File, current: LibraryData, merge: Boolean = true, onStatus: (String) -> Unit = {}): LibraryData {
        require(file.isFile) { "El archivo .cypherpack no existe: ${file.absolutePath}" }
        onStatus("Descomprimiendo paquete Cypher...")

        var incomingData: LibraryData? = null
        val artCache = Storage.dataDir.resolve("artwork-cache").toFile().apply { mkdirs() }

        ZipFile(file).use { zip ->
            val libEntry = zip.getEntry("library.json") ?: zip.getEntry("cypher-library.json")
                ?: throw IllegalArgumentException("El archivo no es un .cypherpack válido (falta library.json)")

            zip.getInputStream(libEntry).use { input ->
                val raw = input.bufferedReader(Charsets.UTF_8).readText()
                incomingData = readLibrary(raw, current)
            }

            zip.getEntry("cypher-lyrics.json")?.let { lyricsEntry ->
                runCatching {
                    val lyricsRaw = zip.getInputStream(lyricsEntry).use { it.bufferedReader(Charsets.UTF_8).readText() }
                    val extraLyrics = parseAndroidLyrics(lyricsRaw)
                    if (extraLyrics.isNotEmpty() && incomingData != null) {
                        incomingData = incomingData!!.copy(
                            lyrics = (incomingData!!.lyrics + extraLyrics).distinctBy { it.trackId }
                        )
                    }
                }
            }

            // Extract covers into local cache (guarding against Zip Slip path traversal)
            val canonicalArtCache = artCache.canonicalFile
            val canonicalPrefix = canonicalArtCache.path + File.separator
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.name.startsWith("covers/") && !entry.isDirectory) {
                    val coverName = entry.name.removePrefix("covers/")
                    val dest = File(canonicalArtCache, coverName).canonicalFile
                    if (!dest.path.startsWith(canonicalPrefix)) continue
                    if (!dest.exists()) {
                        dest.parentFile?.mkdirs()
                        zip.getInputStream(entry).use { input ->
                            FileOutputStream(dest).use { output -> input.copyTo(output) }
                        }
                    }
                }
            }
        }

        val incoming = incomingData ?: throw IllegalStateException("No se pudo leer la biblioteca del paquete.")

        return if (merge) {
            val existingTrackIds = current.tracks.map { it.id }.toSet()
            val newTracks = incoming.tracks.filter { it.id !in existingTrackIds }

            // Playlists are merged, never replaced: a playlist that already exists on this
            // PC gets the songs that were missing, so re-importing fills an empty one.
            val mergedPlaylists = current.playlists.toMutableList()
            incoming.playlists.forEach { incomingPlaylist ->
                val byId = mergedPlaylists.indexOfFirst { it.id == incomingPlaylist.id }
                val index = if (byId >= 0) {
                    byId
                } else {
                    mergedPlaylists.indexOfFirst {
                        it.name.equals(incomingPlaylist.name, ignoreCase = true)
                    }
                }
                if (index >= 0) {
                    val existing = mergedPlaylists[index]
                    mergedPlaylists[index] = existing.copy(
                        trackIds = (existing.trackIds + incomingPlaylist.trackIds).distinct(),
                        description = existing.description.ifBlank { incomingPlaylist.description },
                        artwork = existing.artwork ?: incomingPlaylist.artwork,
                        updatedAt = System.currentTimeMillis()
                    )
                } else {
                    mergedPlaylists += incomingPlaylist
                }
            }

            val combinedFavorites = (current.favorites + incoming.favorites).distinct()
            // The same song can arrive with `yt:` or `yt_`; keep one copy only.
            val seenVideoIds = HashSet<String>()
            val combinedRemote = (current.remoteTracks + incoming.remoteTracks)
                .distinctBy { it.id }
                .filter { track ->
                    track.videoId.isBlank() || seenVideoIds.add(track.videoId)
                }
            val combinedLyrics = (current.lyrics + incoming.lyrics).distinctBy { it.trackId }

            current.copy(
                tracks = current.tracks + newTracks,
                playlists = mergedPlaylists,
                favorites = combinedFavorites,
                remoteTracks = combinedRemote,
                lyrics = combinedLyrics,
                lastScanAt = System.currentTimeMillis()
            )
        } else {
            incoming.copy(
                preferences = current.preferences,
                lastScanAt = System.currentTimeMillis()
            )
        }
    }

    /**
     * Reads `library.json` from either device.
     *
     * Android writes the songs inside each playlist (`tracks`) and the desktop writes
     * references (`trackIds`). Kotlin can decode the Android document into [LibraryData]
     * without errors because every field has a default, so the songs of each playlist would
     * silently become an empty list. That is why the document is inspected first.
     */
    private fun readLibrary(raw: String, current: LibraryData): LibraryData {
        val root = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
        val playlistArray = root?.get("playlists")?.let { runCatching { it.jsonArray }.getOrNull() }
        val androidStyle = root != null && (
            root["appName"] != null ||
                playlistArray?.any { element ->
                    (element as? JsonObject)?.get("tracks") != null
                } == true
            )
        if (androidStyle) return parseAndroidBackup(raw, current)
        return runCatching { json.decodeFromString<LibraryData>(raw) }
            .getOrElse { parseAndroidBackup(raw, current) }
    }

    /** A song read from an Android package, before it lands in the library. */
    private data class IncomingSong(
        val id: String,
        val local: Track? = null,
        val remote: RemoteTrack? = null
    )

    private fun parseAndroidBackup(raw: String, current: LibraryData): LibraryData {
        val root = json.parseToJsonElement(raw).jsonObject
        val playlistsJson = root["playlists"]?.jsonArray ?: emptyList()
        val favoritesJson = root["favorites"]?.jsonArray ?: emptyList()

        val songs = LinkedHashMap<String, IncomingSong>()
        // Id written in the file -> id used by this PC (`yt_<video>` becomes `yt:<video>`).
        val aliases = HashMap<String, String>()

        fun songFrom(obj: JsonObject): IncomingSong? {
            val rawId = obj.text("id") ?: return null
            val title = obj.text("title") ?: "Desconocido"
            val artist = obj.text("artist") ?: "Desconocido"
            val album = obj.text("album").orEmpty()
            val durationMs = obj.text("durationMs")?.toLongOrNull() ?: 0L
            val artwork = obj.text("artworkUrl") ?: obj.text("artwork")
            val streamUrl = obj.text("streamUrl").orEmpty()
            val sourceType = obj.text("sourceType").orEmpty()
            val declaredVideoId = obj.text("videoId").orEmpty()

            val isYouTube = declaredVideoId.isNotEmpty() ||
                rawId.startsWith("yt_") || rawId.startsWith("yt:") ||
                sourceType.equals("YOUTUBE", ignoreCase = true)

            if (!isYouTube) {
                aliases[rawId] = rawId
                val song = IncomingSong(
                    id = rawId,
                    local = Track(
                        id = rawId,
                        title = title,
                        artist = artist,
                        album = album,
                        durationMs = durationMs,
                        artwork = artwork,
                        path = streamUrl
                    )
                )
                if (!songs.containsKey(rawId)) songs[rawId] = song
                return songs[rawId]
            }

            val videoId = when {
                declaredVideoId.isNotEmpty() -> declaredVideoId
                rawId.startsWith("yt_") -> rawId.removePrefix("yt_")
                rawId.startsWith("yt:") -> rawId.removePrefix("yt:")
                else -> streamUrl
                    .substringAfterLast("v=", "")
                    .substringAfterLast("/")
                    .substringBefore("?")
                    .substringBefore("&")
            }.trim()
            // Without a video id the song cannot be played on this PC.
            if (videoId.isEmpty()) return null

            val desktopId = existingYouTubeId(current, videoId) ?: "yt:$videoId"
            aliases[rawId] = desktopId
            aliases[videoId] = desktopId
            if (!songs.containsKey(desktopId)) {
                songs[desktopId] = IncomingSong(
                    id = desktopId,
                    remote = RemoteTrack(
                        id = desktopId,
                        videoId = videoId,
                        title = title,
                        artist = artist,
                        album = album,
                        durationMs = durationMs,
                        artworkUrl = artwork,
                        source = "YOUTUBE"
                    )
                )
            }
            return songs[desktopId]
        }

        val parsedPlaylists = mutableListOf<Playlist>()
        for (pElem in playlistsJson) {
            val pObj = pElem as? JsonObject ?: continue
            val name = pObj.text("name") ?: "Playlist"
            val ids = LinkedHashSet<String>()

            pObj["tracks"]?.jsonArray?.forEach { element ->
                val song = (element as? JsonObject)?.let(::songFrom)
                if (song != null) ids += song.id
            }
            pObj["trackIds"]?.jsonArray?.forEach { element ->
                val reference = (element as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                if (reference.isNotEmpty()) ids += aliases[reference] ?: resolveReference(reference, current)
            }

            parsedPlaylists += Playlist(
                id = pObj.text("id") ?: java.util.UUID.randomUUID().toString(),
                name = name,
                description = pObj.text("description").orEmpty(),
                trackIds = ids.toList(),
                createdAt = pObj.text("createdAt")?.toLongOrNull() ?: 0L,
                updatedAt = pObj.text("updatedAt")?.toLongOrNull() ?: 0L,
                artwork = pObj.text("coverUri") ?: pObj.text("artwork")
            )
        }

        val parsedFavorites = LinkedHashSet<String>()
        favoritesJson.forEach { element ->
            when (element) {
                is JsonObject -> element.let(::songFrom)?.let { parsedFavorites += it.id }
                is JsonPrimitive -> {
                    val reference = element.contentOrNull?.trim().orEmpty()
                    if (reference.isNotEmpty()) {
                        parsedFavorites += aliases[reference] ?: resolveReference(reference, current)
                    }
                }
                else -> Unit
            }
        }

        return LibraryData(
            tracks = songs.values.mapNotNull { it.local }.distinctBy { it.id },
            remoteTracks = songs.values.mapNotNull { it.remote }.distinctBy { it.id },
            playlists = parsedPlaylists,
            favorites = parsedFavorites.toList(),
            preferences = current.preferences
        )
    }

    /** Id this library already uses for the same video, if it has one. */
    private fun existingYouTubeId(current: LibraryData, videoId: String): String? {
        val underscore = "yt_$videoId"
        val colon = "yt:$videoId"
        current.tracks.firstOrNull { it.id == underscore || it.id == colon }?.let { return it.id }
        current.remoteTracks.firstOrNull {
            it.id == underscore || it.id == colon || it.videoId == videoId
        }?.let { return it.id }
        return null
    }

    /** `yt:<id>` and `yt_<id>` both point at the same song; use this library's shape. */
    private fun resolveReference(reference: String, current: LibraryData): String {
        val videoId = when {
            reference.startsWith("yt:") -> reference.removePrefix("yt:")
            reference.startsWith("yt_") -> reference.removePrefix("yt_")
            else -> return reference
        }
        return existingYouTubeId(current, videoId) ?: reference
    }

    private fun JsonObject.text(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

    private fun parseAndroidLyrics(raw: String): List<LyricDoc> {
        val root = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return emptyList()
        val entries = root["entries"]?.jsonArray ?: return emptyList()
        val result = mutableListOf<LyricDoc>()
        for (elem in entries) {
            val obj = elem.jsonObject
            val rawId = obj["trackId"]?.jsonPrimitive?.content ?: continue
            val desktopId = if (rawId.startsWith("yt_")) "yt:${rawId.removePrefix("yt_")}" else rawId
            val lrc = obj["lrc"]?.jsonPrimitive?.content ?: continue
            if (lrc.isNotBlank()) {
                result.add(
                    LyricDoc(
                        trackId = desktopId,
                        lrc = lrc,
                        source = "IMPORTED",
                        synced = lrc.contains("[")
                    )
                )
            }
        }
        return result
    }
}
