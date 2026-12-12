package com.cypher.desktop.core

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * `.cypherpack` files travel between the phone and the PC in both directions. These tests
 * build the exact file each side writes and check that playlists arrive with their songs,
 * which is what used to be lost when a mobile package was opened on the PC.
 */
class CypherPackTest {

    private lateinit var tempDir: File

    @BeforeTest
    fun setUp() {
        tempDir = java.nio.file.Files.createTempDirectory("cypherpack-test").toFile()
        Storage.rootOverride = tempDir.toPath()
    }

    @AfterTest
    fun tearDown() {
        Storage.rootOverride = null
        tempDir.deleteRecursively()
    }

    private fun pack(libraryJson: String): File {
        val file = File(tempDir, "pack-${System.nanoTime()}.cypherpack")
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("manifest.json"))
            zip.write("""{"format":"cypherpack","version":1,"app":"Cypher"}""".toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("library.json"))
            zip.write(libraryJson.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        return file
    }

    /** The document the Android app writes: the songs live inside each playlist. */
    private val androidLibrary = """
        {
          "version": 4,
          "appName": "Cypher",
          "timestamp": 1700000000000,
          "playlists": [
            {
              "id": "pl-movil-1",
              "name": "Camino al trabajo",
              "description": "",
              "coverUri": "",
              "createdAt": 1700000000000,
              "updatedAt": 1700000000000,
              "tracks": [
                {
                  "id": "yt_aaa111bbb22",
                  "title": "Una bala",
                  "artist": "Milo J",
                  "album": "111",
                  "durationMs": 321000,
                  "artworkUrl": "https://img/1.jpg",
                  "streamUrl": "https://music.youtube.com/watch?v=aaa111bbb22",
                  "sourceType": "YOUTUBE"
                },
                {
                  "id": "yt_ccc333ddd44",
                  "title": "Cae el Sol",
                  "artist": "Airbag",
                  "album": "",
                  "durationMs": 172000,
                  "artworkUrl": "",
                  "streamUrl": "https://music.youtube.com/watch?v=ccc333ddd44",
                  "sourceType": "YOUTUBE"
                }
              ]
            }
          ],
          "favorites": [
            {
              "id": "yt_aaa111bbb22",
              "title": "Una bala",
              "artist": "Milo J",
              "album": "111",
              "durationMs": 321000,
              "artworkUrl": "",
              "streamUrl": "https://music.youtube.com/watch?v=aaa111bbb22",
              "sourceType": "YOUTUBE"
            }
          ]
        }
    """.trimIndent()

    @Test
    fun `mobile pack arrives with its playlists and every song`() {
        val imported = CypherPack.importPack(pack(androidLibrary), LibraryData())

        assertEquals(1, imported.playlists.size)
        val playlist = imported.playlists.single()
        assertEquals("Camino al trabajo", playlist.name)
        assertEquals(2, playlist.trackIds.size, "the songs inside the playlist must arrive")
        assertEquals(2, imported.remoteTracks.size)
        assertEquals(1, imported.favorites.size)
        // The songs are playable references, not empty rows.
        playlist.trackIds.forEach { id ->
            assertTrue(
                imported.remoteTrack(id) != null,
                "song $id of the playlist must exist in the library"
            )
        }
    }

    @Test
    fun `mobile pack fills a playlist that is already on this PC but empty`() {
        // The state left by the old importer: the playlist exists with no songs.
        val broken = LibraryData(
            playlists = listOf(
                Playlist(id = "pl-movil-1", name = "Camino al trabajo", trackIds = emptyList())
            )
        )
        val fixed = CypherPack.importPack(pack(androidLibrary), broken)

        assertEquals(1, fixed.playlists.size, "re-importing must not duplicate the playlist")
        assertEquals(2, fixed.playlists.single().trackIds.size)
        assertEquals(2, fixed.remoteTracks.size)
    }

    @Test
    fun `pc to pc round trip keeps playlists and songs`() {
        val library = LibraryData(
            tracks = listOf(
                Track(
                    id = "local-1",
                    title = "Archivo local",
                    artist = "Banda",
                    album = "Disco",
                    durationMs = 200_000,
                    path = "C:/Musica/archivo.flac"
                )
            ),
            remoteTracks = listOf(
                RemoteTrack(
                    id = "yt:zzz999yyy88",
                    videoId = "zzz999yyy88",
                    title = "Canción de YouTube",
                    artist = "Artista",
                    album = "Álbum",
                    durationMs = 180_000
                )
            ),
            playlists = listOf(
                Playlist(
                    id = "pl-pc-1",
                    name = "Mezcla",
                    description = "Local y YouTube",
                    trackIds = listOf("local-1", "yt:zzz999yyy88")
                )
            ),
            favorites = listOf("yt:zzz999yyy88")
        )

        val exported = CypherPack.export(library, File(tempDir, "salida.cypherpack"))
        val imported = CypherPack.importPack(exported, LibraryData())

        assertEquals(1, imported.playlists.size)
        assertEquals(2, imported.playlists.single().trackIds.size)
        assertEquals(1, imported.tracks.size)
        assertEquals(1, imported.remoteTracks.size)
        assertEquals(listOf("yt:zzz999yyy88"), imported.favorites)

        // Importing the same package again adds nothing and keeps the songs.
        val again = CypherPack.importPack(exported, imported)
        assertEquals(1, again.playlists.size)
        assertEquals(2, again.playlists.single().trackIds.size)
        assertEquals(1, again.tracks.size)
        assertEquals(1, again.remoteTracks.size)
    }

    @Test
    fun `pc export carries the fields the phone reads`() {
        val library = LibraryData(
            remoteTracks = listOf(
                RemoteTrack(id = "yt:abc123def45", videoId = "abc123def45", title = "Tema")
            ),
            playlists = listOf(
                Playlist(id = "pl-1", name = "Lista", trackIds = listOf("yt:abc123def45"))
            )
        )
        val exported = CypherPack.export(library, File(tempDir, "movil.cypherpack"))

        val json = java.util.zip.ZipFile(exported).use { zip ->
            zip.getInputStream(zip.getEntry("library.json")!!).use {
                it.readBytes().toString(Charsets.UTF_8)
            }
        }
        // The phone resolves playlist references against `remoteTracks` and `trackIds`.
        assertTrue(json.contains("\"remoteTracks\""), "the phone needs the song catalog")
        assertTrue(json.contains("\"trackIds\""), "the phone needs the references of each playlist")
        assertTrue(json.contains("yt:abc123def45"))
    }
}
