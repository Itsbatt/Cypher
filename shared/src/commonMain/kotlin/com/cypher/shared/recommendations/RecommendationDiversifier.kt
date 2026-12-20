package com.cypher.shared.recommendations

/**
 * Pure Kotlin Multiplatform helper that combines and interleaves recommendation
 * candidates from multiple sources (current/favorite artists, related artists,
 * and genre matches) while avoiding monotonous same-artist streaks.
 */
object RecommendationDiversifier {

    fun normalizeArtist(raw: String): String {
        val cleaned = raw.trim().lowercase()
        if (cleaned.isBlank()) return ""
        return cleaned
            .replace(Regex("\\s*(feat\\.|ft\\.|featuring|with|x|&|,)\\s+.*$"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    /**
     * Interleaves [artistTracks], [relatedArtistTracks], and [genreTracks] in a
     * round-robin order, deduplicating by [idOf] and avoiding consecutive tracks
     * from the same normalized artist whenever alternatives exist.
     */
    fun <T> interleaveAndDiversify(
        artistTracks: List<T>,
        relatedArtistTracks: List<T>,
        genreTracks: List<T>,
        idOf: (T) -> String,
        artistOf: (T) -> String,
        limit: Int = 20
    ): List<T> {
        if (limit <= 0) return emptyList()

        val seenIds = HashSet<String>()
        fun dedup(source: List<T>): ArrayDeque<T> {
            val deque = ArrayDeque<T>()
            for (item in source) {
                val id = idOf(item)
                if (id.isNotBlank() && seenIds.add(id)) {
                    deque.addLast(item)
                }
            }
            return deque
        }

        val buckets = listOf(
            dedup(artistTracks),
            dedup(relatedArtistTracks),
            dedup(genreTracks)
        )

        val result = ArrayList<T>(minOf(limit, seenIds.size))
        var lastArtist = ""
        var bucketIdx = 0

        while (result.size < limit && buckets.any { it.isNotEmpty() }) {
            var picked: T? = null
            // Try starting from current bucketIdx, looking for a different artist first.
            for (offset in buckets.indices) {
                val q = buckets[(bucketIdx + offset) % buckets.size]
                if (q.isEmpty()) continue
                val candidate = q.firstOrNull { normalizeArtist(artistOf(it)) != lastArtist }
                if (candidate != null) {
                    q.remove(candidate)
                    picked = candidate
                    bucketIdx = (bucketIdx + offset + 1) % buckets.size
                    break
                }
            }
            // Fallback: all remaining items share lastArtist, take the next non-empty bucket head.
            if (picked == null) {
                for (offset in buckets.indices) {
                    val q = buckets[(bucketIdx + offset) % buckets.size]
                    if (q.isNotEmpty()) {
                        picked = q.removeFirst()
                        bucketIdx = (bucketIdx + offset + 1) % buckets.size
                        break
                    }
                }
            }
            if (picked == null) break
            result.add(picked)
            lastArtist = normalizeArtist(artistOf(picked))
        }

        return result
    }

    /**
     * Reorders [tracks] so consecutive songs from the same normalized artist are
     * spread out whenever other artists are available in the pool.
     */
    fun <T> diversifySequence(
        tracks: List<T>,
        idOf: (T) -> String,
        artistOf: (T) -> String,
        seedArtist: String? = null
    ): List<T> {
        if (tracks.size <= 1) return tracks
        val seen = HashSet<String>()
        val pool = ArrayDeque<T>()
        for (item in tracks) {
            val id = idOf(item)
            if (id.isNotBlank() && seen.add(id)) {
                pool.addLast(item)
            }
        }
        val result = ArrayList<T>(pool.size)
        var lastArtist = seedArtist?.let(::normalizeArtist).orEmpty()

        while (pool.isNotEmpty()) {
            val next = pool.firstOrNull { normalizeArtist(artistOf(it)) != lastArtist }
                ?: pool.first()
            pool.remove(next)
            result.add(next)
            lastArtist = normalizeArtist(artistOf(next))
        }
        return result
    }
}
