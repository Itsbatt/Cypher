package com.cypher.desktop.core

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The account sync must behave like Android's: every page is walked, the liked songs
 * list is part of the library and a song YouTube no longer serves stays visible
 * instead of disappearing from the import.
 */
class YouTubeDataTest {

    private val originalTransport = YouTubeData.transport

    @AfterTest
    fun restoreTransport() {
        YouTubeData.transport = originalTransport
    }

    private fun playlistPage(vararg ids: String, next: String? = null): String {
        val items = ids.joinToString(",") { id ->
            """{"id":"$id","snippet":{"title":"Lista $id","description":"d","channelTitle":"Canal",
               "thumbnails":{"high":{"url":"https://img/$id"}}},"contentDetails":{"itemCount":3}}"""
        }
        val token = next?.let { ""","nextPageToken":"$it"""" } ?: ""
        return """{"items":[$items]$token}"""
    }

    private fun item(videoId: String, title: String, artist: String = "Artista"): String =
        """{"snippet":{"title":"$title","videoOwnerChannelTitle":"$artist - Topic",
            "resourceId":{"videoId":"$videoId"},"thumbnails":{"high":{"url":"https://img/$videoId"}}}}"""

    @Test
    fun `walks every playlist page and puts liked music first`() {
        val requested = mutableListOf<String>()
        YouTubeData.transport = { url, _ ->
            requested += url
            when {
                url.contains("/channels") ->
                    """{"items":[{"contentDetails":{"relatedPlaylists":{"likes":"LL","uploads":"UU"}}}]}"""
                url.contains("pageToken=second") -> playlistPage("PL3")
                url.contains("/playlists") -> playlistPage("PL1", "PL2", next = "second")
                else -> error("unexpected URL: $url")
            }
        }

        val progress = mutableListOf<Int>()
        val all = YouTubeData.allPlaylists("token") { progress += it }

        assertEquals(4, all.size)
        assertTrue(all[0].isLiked, "liked songs must be the first entry")
        assertEquals("LL", all[0].id)
        assertEquals(YouTubeData.LIKED_TITLE, all[0].title)
        assertEquals(listOf("PL1", "PL2", "PL3"), all.drop(1).map { it.id })
        assertEquals(listOf(2, 3), progress)
        // Two playlist pages plus the channels call that finds the liked list.
        assertEquals(3, requested.size)
    }

    @Test
    fun `walks every item page and reports progress`() {
        YouTubeData.transport = { url, _ ->
            if (url.contains("pageToken=next")) {
                """{"items":[${item("ccccccccccc", "Tercera")}]}"""
            } else {
                """{"items":[${item("aaaaaaaaaaa", "Primera")},${item("bbbbbbbbbbb", "Segunda")}],"nextPageToken":"next"}"""
            }
        }

        val progress = mutableListOf<Int>()
        val hits = YouTubeData.allItems("token", "PL1") { progress += it }

        assertEquals(listOf("Primera", "Segunda", "Tercera"), hits.map { it.title })
        assertEquals(listOf(2, 3), progress)
        assertEquals(0L, hits[1].durationMs)
        assertTrue(hits.all { it.available })
    }

    @Test
    fun `keeps a song YouTube no longer serves instead of dropping it`() {
        val raw = """{"items":[
            ${item("aaaaaaaaaaa", "Canción real", "Artista")},
            {"snippet":{"title":"Private video","resourceId":{"videoId":"bbbbbbbbbbb"}}},
            {"snippet":{"title":"Deleted video","resourceId":{"videoId":"ccccccccccc"}}}
        ]}"""

        val page = YouTubeData.parseItems(raw)

        assertEquals(3, page.items.size)
        assertTrue(page.items[0].available)
        assertEquals("Artista", page.items[0].artist)
        assertFalse(page.items[1].available)
        assertFalse(page.items[2].available)
        assertEquals("Private video", page.items[1].title)
    }

    @Test
    fun `a repeated page token cannot loop forever`() {
        var calls = 0
        YouTubeData.transport = { _, _ ->
            calls++
            """{"items":[${item("aaaaaaaaaaa", "Uno")}],"nextPageToken":"same"}"""
        }

        val hits = YouTubeData.allItems("token", "PL1")

        assertEquals(1, hits.size)
        assertEquals(2, calls, "the walk must stop on the repeated token")
    }

    @Test
    fun `retries a server error once`() {
        var calls = 0
        YouTubeData.transport = { _, _ ->
            calls++
            if (calls == 1) throw YouTubeData.apiError(500, """{"error":{"message":"boom"}}""")
            playlistPage("PL1")
        }

        val all = YouTubeData.allPlaylists("token", includeLiked = false)

        assertEquals(1, all.size)
        assertEquals(2, calls)
    }

    @Test
    fun `a dead session is reported and not retried`() {
        var calls = 0
        YouTubeData.transport = { _, _ ->
            calls++
            throw YouTubeData.apiError(401, """{"error":{"message":"Invalid Credentials"}}""")
        }

        val error = assertFailsWith<YouTubeApiException> {
            YouTubeData.allPlaylists("token", includeLiked = false)
        }

        assertEquals(401, error.status)
        assertEquals(1, calls)
        assertTrue(error.message!!.contains("caducó"))
    }

    @Test
    fun `builds a music list from an API page`() {
        val summary = YouTubePlaylistSummary(
            id = "PL9",
            title = "Mi lista",
            description = "desc",
            cover = null,
            itemCount = 2
        )
        val hits = YouTubeData.parseItems(
            "{\"items\":[" + item("aaaaaaaaaaa", "Uno") + "," + item("bbbbbbbbbbb", "Dos") + "]}"
        ).items

        val list = YouTubeData.toMusicList(summary, hits)

        assertEquals("Mi lista", list.title)
        assertEquals("yt:PL9", list.sourceKey)
        assertEquals(listOf("Uno", "Dos"), list.hits.map { it.title })
        assertEquals("https://img/aaaaaaaaaaa", list.cover)
    }
}
