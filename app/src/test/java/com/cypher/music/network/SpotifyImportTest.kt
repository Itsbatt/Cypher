package com.cypher.music.network

import com.cypher.music.data.SpotifyImporter
import com.cypher.music.model.AudioSourceType
import com.cypher.music.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpotifyImportTest {

    @Test
    fun `parses share links uris and raw ids`() {
        assertEquals(
            "37i9dQZF1DXcBWIGoYBM5M",
            SpotifyImportService.parsePlaylistId("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M?si=abc")
        )
        assertEquals(
            "37i9dQZF1DXcBWIGoYBM5M",
            SpotifyImportService.parsePlaylistId("spotify:playlist:37i9dQZF1DXcBWIGoYBM5M")
        )
        assertEquals(
            "37i9dQZF1DXcBWIGoYBM5M",
            SpotifyImportService.parsePlaylistId("spotify:user:spotify:playlist:37i9dQZF1DXcBWIGoYBM5M")
        )
        assertEquals(
            "37i9dQZF1DXcBWIGoYBM5M",
            SpotifyImportService.parsePlaylistId("37i9dQZF1DXcBWIGoYBM5M")
        )
    }

    @Test
    fun `rejects unrelated input`() {
        assertNull(SpotifyImportService.parsePlaylistId(""))
        assertNull(SpotifyImportService.parsePlaylistId("https://youtube.com/watch?v=abc"))
        assertNull(SpotifyImportService.parsePlaylistId("hola"))
    }

    @Test
    fun `reads playlist metadata and tracks from embed payload`() {
        val html = """
            <html><head></head><body>
            <script id="__NEXT_DATA__" type="application/json">{"props":{"pageProps":{"state":{"data":{"entity":{
              "name":"Mix de prueba",
              "subtitle":"Spotify",
              "coverArt":{"sources":[{"url":"https://i.scdn.co/image/cover"}]},
              "trackList":[
                {"title":"Stop The Wedding!","subtitle":"Ashe","duration":198840,"uri":"spotify:track:1"},
                {"title":"Otra","subtitle":"Artista B","duration":1000}
              ]
            }}}}}}</script>
            </body></html>
        """.trimIndent()

        val playlist = SpotifyImportService.parseEmbed(html, "abc123")

        assertNotNull(playlist)
        playlist!!
        assertEquals("Mix de prueba", playlist.name)
        assertEquals("abc123", playlist.id)
        assertEquals("https://i.scdn.co/image/cover", playlist.coverUrl)
        assertNull(playlist.owner)
        assertEquals(2, playlist.tracks.size)
        assertEquals("Ashe", playlist.tracks[0].artist)
        assertEquals(198840L, playlist.tracks[0].durationMs)
        assertEquals("spotify:track:1", playlist.tracks[0].spotifyUri)
    }

    @Test
    fun `returns null when the embed payload has no playlist`() {
        assertNull(SpotifyImportService.parseEmbed("<html>sin datos</html>", "id"))
    }

    @Test
    fun `keeps the matching candidate well above an unrelated one`() {
        val reference = SpotifyTrackRef("Stop The Wedding!", "Ashe", 198840, null)
        val match = track("yt_stop", "Stop The Wedding!", "Ashe")
        val unrelated = track("yt_other", "Otra canción distinta", "Otro artista")

        val matchScore = SpotifyImporter.score(reference, match)
        val unrelatedScore = SpotifyImporter.score(reference, unrelated)

        assertTrue("match should clear the 0.45 threshold", matchScore >= 0.45)
        assertTrue("unrelated should stay below the threshold", unrelatedScore < 0.45)
        assertTrue(matchScore > unrelatedScore)
    }

    @Test
    fun `ignores youtube decorations when comparing`() {
        val reference = SpotifyTrackRef("Niño", "Milo J", 180000, null)
        val decorated = track("yt_nino", "Niño (Official Video)", "Milo J - Topic")
        assertTrue(SpotifyImporter.score(reference, decorated) >= 0.45)
    }

    @Test
    fun `reads a long embed and flags the 50 song cut`() {
        val items = (1..50).joinToString(",") {
            """{"title":"Cancion $it","subtitle":"Artista $it","duration":180000}"""
        }
        val html = """
            <script id="__NEXT_DATA__" type="application/json">{"props":{"pageProps":{"state":{"data":{"entity":{
              "name":"Lista larga","trackCount":180,"trackList":[$items]
            }}}}}}</script>
        """.trimIndent()

        val playlist = SpotifyImportService.parseEmbed(html, "id")!!

        // Spotify publishes only the first 50 songs; the screen has to say so.
        assertEquals(50, playlist.tracks.size)
        assertTrue(playlist.truncated)
        assertEquals("Cancion 50", playlist.tracks.last().title)
    }

    @Test
    fun `a short playlist is not flagged as truncated`() {
        val html = """
            <script id="__NEXT_DATA__" type="application/json">{"props":{"pageProps":{"state":{"data":{"entity":{
              "name":"Corta","trackList":[
                {"title":"Una","subtitle":"A","duration":1000},
                {"title":"Dos","subtitle":"B","duration":2000}
              ]
            }}}}}}</script>
        """.trimIndent()

        val playlist = SpotifyImportService.parseEmbed(html, "id")!!

        assertEquals(2, playlist.tracks.size)
        assertTrue(!playlist.truncated)
    }

    @Test
    fun `reads the newer embed shape with tracks items`() {
        val html = """
            <script id="__NEXT_DATA__" type="application/json">{"props":{"pageProps":{"state":{"data":{"entity":{
              "name":"Nueva forma",
              "tracks":{"items":[
                {"name":"Uno","artists":[{"name":"A"},{"name":"B"}],"duration_ms":123000,"id":"abc"}
              ]}
            }}}}}}</script>
        """.trimIndent()

        val playlist = SpotifyImportService.parseEmbed(html, "id")!!

        assertEquals(1, playlist.tracks.size)
        assertEquals("Uno", playlist.tracks[0].title)
        assertEquals("A, B", playlist.tracks[0].artist)
        assertEquals(123000L, playlist.tracks[0].durationMs)
        assertEquals("spotify:track:abc", playlist.tracks[0].spotifyUri)
    }

    @Test
    fun `matches remaster and feat decorations instead of missing them`() {
        val remaster = SpotifyTrackRef("Blinding Lights - Remastered 2011", "The Weeknd", 198_000, null)
        val feat = SpotifyTrackRef("Levitating (feat. DaBaby)", "Dua Lipa", 198_000, null)

        assertTrue(SpotifyImporter.score(remaster, track("yt_1", "Blinding Lights", "The Weeknd")) >= 0.45)
        assertTrue(SpotifyImporter.score(feat, track("yt_2", "Levitating", "Dua Lipa")) >= 0.45)
        assertTrue(
            "the decorated title must also be searched without its decorations",
            SpotifyImporter.queriesFor(remaster.title, remaster.artist)
                .any { it.equals("blinding lights The Weeknd", ignoreCase = true) }
        )
    }

    @Test
    fun `a big playlist scores every song above the threshold`() {
        val found = (1..150).count { index ->
            val reference = SpotifyTrackRef(
                "Cancion $index (feat. Alguien)",
                "Artista ${index % 10}",
                180_000,
                null
            )
            val candidate = track("yt_$index", "Cancion $index - Remastered 2011", "Artista ${index % 10}")
            SpotifyImporter.score(reference, candidate) >= 0.45
        }

        assertEquals(150, found)
    }

    @Test
    fun `a live take is still kept apart`() {
        val live = SpotifyTrackRef("Yellow (Live)", "Coldplay", 200_000, null)
        val studio = track("yt_y", "Yellow", "Coldplay")
        // The words match, so the score alone cannot tell them apart; the variant check
        // is what stops a live recording from replacing the studio one.
        assertTrue(SpotifyImporter.normalize(live.title) == SpotifyImporter.normalize(studio.title))
        assertTrue(SpotifyImporter.variantMismatch(live.title, studio.title))
        assertTrue(!SpotifyImporter.variantMismatch("Yellow", "Yellow (Official Video)"))
    }

    private fun track(id: String, title: String, artist: String) = Track(
        id = id,
        title = title,
        artist = artist,
        durationMs = 198_000,
        sourceType = AudioSourceType.YOUTUBE
    )
}
