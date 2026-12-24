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

        assertEquals(6, mixed.size)
        assertEquals(6, mixed.map { it.id }.toSet().size)
        assertTrue(mixed.count { it.artist == "Artist A" } <= 2)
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

    @Test
    fun `diversifyRecommendations enforces maxPerArtist and no consecutive same artist`() {
        val candidates = listOf(
            FakeTrack("s0", "Seed Artist"),
            FakeTrack("s1", "Seed Artist"),
            FakeTrack("s2", "Seed Artist"),
            FakeTrack("s3", "Seed Artist feat. Guest"),
            FakeTrack("s4", "Seed Artist"),
            FakeTrack("s5", "Seed Artist"),
            FakeTrack("b1", "Artist B"),
            FakeTrack("b2", "Artist B"),
            FakeTrack("b3", "Artist B"),
            FakeTrack("c1", "Artist C"),
            FakeTrack("c2", "Artist C"),
            FakeTrack("d1", "Artist D"),
            FakeTrack("d2", "Artist D"),
            FakeTrack("e1", "Artist E"),
            FakeTrack("f1", "Artist F")
        )

        val result = RecommendationDiversifier.diversifyRecommendations(
            candidates = candidates,
            idOf = { it.id },
            artistOf = { it.artist },
            seedArtist = "Seed Artist",
            seedId = "s0",
            maxPerArtist = 2,
            limit = 10
        )

        assertEquals(10, result.size)
        assertTrue(result.none { it.id == "s0" }, "Seed track must be excluded")
        assertTrue(
            RecommendationDiversifier.normalizeArtist(result.first().artist) != "seed artist",
            "First recommended track should not repeat seed artist"
        )

        val countsByArtist = result
            .groupingBy { RecommendationDiversifier.normalizeArtist(it.artist) }
            .eachCount()
        assertTrue(
            countsByArtist.values.all { it <= 2 },
            "No artist should exceed maxPerArtist=2, got: $countsByArtist"
        )

        for (i in 1 until result.size) {
            val prev = RecommendationDiversifier.normalizeArtist(result[i - 1].artist)
            val curr = RecommendationDiversifier.normalizeArtist(result[i].artist)
            assertTrue(prev != curr, "Consecutive tracks shared artist $prev at index $i")
        }
    }

    @Test
    fun `diversifyRecommendations degrades gracefully with single artist catalog`() {
        val singleArtistPool = (1..5).map { FakeTrack("id_$it", "Solo Artist") }

        val result = RecommendationDiversifier.diversifyRecommendations(
            candidates = singleArtistPool,
            idOf = { it.id },
            artistOf = { it.artist },
            seedArtist = "Solo Artist",
            maxPerArtist = 2,
            limit = 5
        )

        assertEquals(5, result.size)
        assertEquals(5, result.map { it.id }.toSet().size)
    }

    @Test
    fun `diversifyRecommendations degrades gracefully with two artist catalog and no consecutives`() {
        val twoArtistPool = listOf(
            FakeTrack("a1", "Artist A"),
            FakeTrack("a2", "Artist A"),
            FakeTrack("a3", "Artist A"),
            FakeTrack("b1", "Artist B"),
            FakeTrack("b2", "Artist B"),
            FakeTrack("b3", "Artist B")
        )

        val result = RecommendationDiversifier.diversifyRecommendations(
            candidates = twoArtistPool,
            idOf = { it.id },
            artistOf = { it.artist },
            seedArtist = "Artist A",
            maxPerArtist = 2,
            limit = 6
        )

        assertEquals(6, result.size)
        for (i in 1 until result.size) {
            val prev = RecommendationDiversifier.normalizeArtist(result[i - 1].artist)
            val curr = RecommendationDiversifier.normalizeArtist(result[i].artist)
            assertTrue(prev != curr, "Two-artist fallback should still alternate artists")
        }
    }

    @Test
    fun `diversifyRecommendations handles empty pool and zero limit safely`() {
        assertTrue(
            RecommendationDiversifier.diversifyRecommendations<FakeTrack>(
                candidates = emptyList(),
                idOf = { it.id },
                artistOf = { it.artist }
            ).isEmpty()
        )
        assertTrue(
            RecommendationDiversifier.diversifyRecommendations(
                candidates = listOf(FakeTrack("1", "Artist A")),
                idOf = { it.id },
                artistOf = { it.artist },
                limit = 0
            ).isEmpty()
        )
    }
}
