package com.cypher.desktop.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The Spotify preview used to find nothing on decorated titles. These cases are the
 * ones that came from real playlists.
 */
class SpotifyMatcherTest {

    private fun track(id: String, title: String, artist: String, durationMs: Long = 200_000) =
        Track(id = id, title = title, artist = artist, durationMs = durationMs, path = "C:\\music\\$id.m4a")

    private fun row(title: String, artist: String, durationMs: Long = 200_000, position: Int = 0) =
        SpotifyRow(
            playlist = "Lista",
            title = title,
            artist = artist,
            durationMs = durationMs,
            position = position
        )

    @Test
    fun `matches a remastered title to the plain library song`() {
        val pool = SpotifyMatcher.candidates(LibraryData(tracks = listOf(track("t1", "Blinding Lights", "The Weeknd"))))

        val match = SpotifyMatcher.match(row("Blinding Lights - Remastered 2011", "The Weeknd"), pool)

        assertNotNull(match)
        assertEquals("t1", match.first.id)
        assertTrue(match.second != MatchQuality.NONE)
    }

    @Test
    fun `matches a feat credit in brackets and in the title`() {
        val pool = SpotifyMatcher.candidates(
            LibraryData(tracks = listOf(
                track("t1", "Starboy", "The Weeknd"),
                track("t2", "Levitating", "Dua Lipa")
            ))
        )

        val bracketed = SpotifyMatcher.match(row("Levitating (feat. DaBaby)", "Dua Lipa"), pool)
        val plain = SpotifyMatcher.match(row("Starboy feat. Daft Punk", "The Weeknd"), pool)

        assertNotNull(bracketed)
        assertNotNull(plain)
        assertEquals("t2", bracketed.first.id)
        assertEquals("t1", plain.first.id)
    }

    @Test
    fun `a live recording is never swapped for the studio one`() {
        val pool = SpotifyMatcher.candidates(LibraryData(tracks = listOf(track("t1", "Yellow", "Coldplay"))))

        assertNull(SpotifyMatcher.match(row("Yellow (Live)", "Coldplay"), pool))
        assertNull(SpotifyMatcher.match(row("Yellow - Live at Wembley", "Coldplay"), pool))
    }

    @Test
    fun `does not invent a match for an unrelated song`() {
        val pool = SpotifyMatcher.candidates(LibraryData(tracks = listOf(track("t1", "Blinding Lights", "The Weeknd"))))

        assertNull(SpotifyMatcher.match(row("Bohemian Rhapsody", "Queen"), pool))
    }

    @Test
    fun `a playlist with more than a hundred songs is almost fully recognized`() {
        val songs = (1..150).map { index ->
            Triple("Canción número $index", "Artista ${index % 12}", 180_000L + index)
        }
        val library = songs.mapIndexed { index, (title, artist, duration) ->
            track("t$index", title, artist, duration)
        }
        val rows = songs.mapIndexed { index, (title, artist, duration) ->
            // Half of the rows arrive with the decorations Spotify adds.
            val decorated = if (index % 2 == 0) "$title - Remastered 2011" else "$title (feat. Otro)"
            row(decorated, artist, duration, position = index)
        }

        val plan = SpotifyMatcher.plan(rows, LibraryData(tracks = library))

        assertEquals(150, plan.songs)
        assertTrue(
            plan.recognized >= 145,
            "expected almost every song to match, got ${plan.recognized} of ${plan.songs}"
        )
        assertTrue(plan.playlists.single().entries.all { it.targetId.startsWith("t") })
    }

    @Test
    fun `a shared word never pulls in a different song`() {
        val pool = SpotifyMatcher.candidates(
            LibraryData(tracks = listOf(track("t1", "Love Me", "Someone Else")))
        )

        // "Love Me" is inside "Love Me Like You Do" but the artist is different.
        assertNull(SpotifyMatcher.match(row("Love Me Like You Do", "Ellie Goulding"), pool))
    }

    @Test
    fun `queries start with the plain title and the first artist`() {
        val list = SpotifyMatcher.queries("Love Me Like You Do - Remastered", "A, B & C")

        assertEquals("Love Me Like You Do - Remastered A", list.first())
        assertTrue("love me like you do" in list, "the plain title is one of the queries: $list")
    }

    @Test
    fun `picks the right YouTube result and refuses a live take`() {
        val hits = listOf(
            SpotifyMatcher.Candidate("yt_live", "Love Me Like You Do (Live)", "Ellie Goulding", 252_000),
            SpotifyMatcher.Candidate("yt_decoy", "Love Me", "Random Person", 200_000),
            SpotifyMatcher.Candidate("yt_ok", "Love Me Like You Do", "Ellie Goulding", 254_000),
            SpotifyMatcher.Candidate("yt_other", "Some Other Song", "Another Band", 190_000)
        )

        val picked = SpotifyMatcher.pick(row("Love Me Like You Do", "Ellie Goulding", 252_000), hits)

        assertNotNull(picked)
        assertEquals("yt_ok", picked.first.id)
        assertEquals(MatchQuality.MEDIUM, picked.second)
    }

    @Test
    fun `a search with only unrelated results matches nothing`() {
        val hits = listOf(
            SpotifyMatcher.Candidate("yt_1", "Minecraft Gameplay 4 hours", "Gamer", 14_400_000),
            SpotifyMatcher.Candidate("yt_2", "Funny Cat Compilation", "Cats", 600_000)
        )

        assertNull(SpotifyMatcher.pick(row("Bohemian Rhapsody", "Queen", 355_000), hits))
    }

    @Test
    fun `keeps an unmatched row visible with its own reference`() {
        val plan = SpotifyMatcher.plan(
            listOf(row("Bohemian Rhapsody", "Queen", 355_000, position = 0)),
            LibraryData(tracks = listOf(track("t1", "Blinding Lights", "The Weeknd")))
        )

        val entry = plan.playlists.single().entries.single()
        assertEquals(MatchQuality.NONE, entry.quality)
        assertTrue(entry.targetId.startsWith("sp_"))
        assertEquals(1, plan.unmatched)
    }
}
