package com.cypher.shared.recommendations

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RecommendationDiversifierTest {

    private data class FakeTrack(val id: String, val artist: String)

    @Test
    fun `interleaveAndDiversify combines buckets and avoids consecutive same artist`() {
        val currentArtist = listOf(
            FakeTrack("a1", "Artist A"),
            FakeTrack("a2", "Artist A"),
            FakeTrack("a3", "Artist A")
        )
        val related = listOf(
            FakeTrack("b1", "Artist B"),
            FakeTrack("b2", "Artist C")
        )
        val genre = listOf(
            FakeTrack("g1", "Artist D"),
            FakeTrack("g2", "Artist E")
        )

        val mixed = RecommendationDiversifier.interleaveAndDiversify(
            artistTracks = currentArtist,
            relatedArtistTracks = related,
            genreTracks = genre,
            idOf = { it.id },
            artistOf = { it.artist },
            limit = 10
        )

        assertEquals(7, mixed.size)
        assertEquals(7, mixed.map { it.id }.toSet().size)
        for (i in 1 until mixed.size) {
            val prev = RecommendationDiversifier.normalizeArtist(mixed[i - 1].artist)
            val curr = RecommendationDiversifier.normalizeArtist(mixed[i].artist)
            assertTrue(prev != curr, "Consecutive tracks had same artist: $prev at index $i")
        }
    }

    @Test
    fun `diversifySequence spreads repeated artist away from seed`() {
        val queue = listOf(
            FakeTrack("1", "Seed Artist"),
            FakeTrack("2", "Seed Artist"),
            FakeTrack("3", "Other Artist"),
            FakeTrack("4", "Third Artist")
        )

        val diversified = RecommendationDiversifier.diversifySequence(
            tracks = queue,
            idOf = { it.id },
            artistOf = { it.artist },
            seedArtist = "Seed Artist"
        )

        assertEquals(4, diversified.size)
        assertTrue(diversified.first().artist != "Seed Artist")
    }
}
