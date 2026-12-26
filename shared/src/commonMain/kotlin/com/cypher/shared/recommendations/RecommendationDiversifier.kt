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
     * round-robin order, deduplicating by [idOf], capping each normalized artist
     * at [maxPerArtist], and avoiding consecutive tracks from the same artist
     * whenever alternatives exist.
     */
    fun <T> interleaveAndDiversify(
        artistTracks: List<T>,
        relatedArtistTracks: List<T>,
        genreTracks: List<T>,
        idOf: (T) -> String,
        artistOf: (T) -> String,
        limit: Int = 20,
        maxPerArtist: Int = 2
    ): List<T> {
        if (limit <= 0) return emptyList()

        val seenIds = HashSet<String>()
        val distinctArtists = HashSet<String>()
        fun dedup(source: List<T>): ArrayDeque<T> {
            val deque = ArrayDeque<T>()
            for (item in source) {
                val id = idOf(item)
                if (id.isNotBlank() && seenIds.add(id)) {
                    deque.addLast(item)
                    val norm = normalizeArtist(artistOf(item))
                    if (norm.isNotBlank()) distinctArtists.add(norm)
                }
            }
            return deque
        }

        val buckets = listOf(
            dedup(relatedArtistTracks),
            dedup(genreTracks),
            dedup(artistTracks)
        )

        val cap = maxPerArtist.coerceAtLeast(1)
        val allowDegradedFallback = distinctArtists.size <= 2
        val artistCounts = HashMap<String, Int>()
        val result = ArrayList<T>(minOf(limit, seenIds.size))
        var lastArtist = ""
        var bucketIdx = 0

        val normalizedArtistCache = HashMap<T, String>(64)
        fun normalizedArtistOf(item: T): String =
            normalizedArtistCache.getOrPut(item) { normalizeArtist(artistOf(item)) }

        fun countOf(artist: String): Int = if (artist.isBlank()) 0 else (artistCounts[artist] ?: 0)

        fun pickMatching(predicate: (String) -> Boolean): T? {
            for (offset in buckets.indices) {
                val q = buckets[(bucketIdx + offset) % buckets.size]
                if (q.isEmpty()) continue
                val candidate = q.firstOrNull { predicate(normalizedArtistOf(it)) }
                if (candidate != null) {
                    q.remove(candidate)
                    bucketIdx = (bucketIdx + offset + 1) % buckets.size
                    return candidate
                }
            }
            return null
        }

        while (result.size < limit && buckets.any { it.isNotEmpty() }) {
            // 1. Strict: different from lastArtist and under maxPerArtist cap
            var picked = pickMatching { artist ->
                artist != lastArtist && countOf(artist) < cap
            }
            // 2. Relax adjacency only if still under maxPerArtist cap (e.g. only 1 artist left under cap)
            if (picked == null) {
                picked = pickMatching { artist -> countOf(artist) < cap }
            }
            // 3. Degraded fallback only when catalog has <= 2 distinct artists total
            if (picked == null && allowDegradedFallback) {
                picked = pickMatching { artist -> artist != lastArtist }
                    ?: pickMatching { true }
            }
            if (picked == null) break

            result.add(picked)
            val norm = normalizedArtistOf(picked)
            if (norm.isNotBlank()) {
                artistCounts[norm] = (artistCounts[norm] ?: 0) + 1
            }
            lastArtist = norm
        }

        return result
    }

    /**
     * Diversifies a flat list of [candidates] using round-robin interleaving across
     * normalized artists, enforcing at most [maxPerArtist] tracks per artist (when
     * >= 3 distinct artists exist) and forbidding consecutive tracks from the same
     * artist whenever alternatives are available.
     *
     * When [seedArtist] is non-null, tracks from other artists are prioritized before
     * any track by [seedArtist] so playback does not immediately repeat the seed artist.
     */
    fun <T> diversifyRecommendations(
        candidates: List<T>,
        idOf: (T) -> String,
        artistOf: (T) -> String,
        seedArtist: String? = null,
        seedId: String? = null,
        maxPerArtist: Int = 2,
        limit: Int = candidates.size
    ): List<T> {
        if (limit <= 0 || candidates.isEmpty()) return emptyList()

        val seenIds = HashSet<String>()
        if (!seedId.isNullOrBlank()) seenIds.add(seedId)

        val artistBuckets = LinkedHashMap<String, ArrayDeque<T>>()
        var totalUnique = 0
        for (item in candidates) {
            val id = idOf(item)
            if (id.isBlank() || !seenIds.add(id)) continue
            val normArtist = normalizeArtist(artistOf(item))
            artistBuckets.getOrPut(normArtist) { ArrayDeque() }.addLast(item)
            totalUnique++
        }
        if (totalUnique == 0) return emptyList()

        val normalizedSeed = seedArtist?.let(::normalizeArtist).orEmpty()
        // Order artist queues so non-seed artists come first in round-robin
        val orderedQueues = ArrayList<Pair<String, ArrayDeque<T>>>(artistBuckets.size)
        for ((artist, q) in artistBuckets) {
            if (artist != normalizedSeed) orderedQueues.add(artist to q)
        }
        if (normalizedSeed in artistBuckets) {
            orderedQueues.add(normalizedSeed to artistBuckets.getValue(normalizedSeed))
        }

        val cap = maxPerArtist.coerceAtLeast(1)
        val distinctNonBlankArtists = artistBuckets.keys.count { it.isNotBlank() }
        val allowDegradedFallback = distinctNonBlankArtists <= 2
        val artistCounts = HashMap<String, Int>()
        val result = ArrayList<T>(minOf(limit, totalUnique))
        var lastArtist = normalizedSeed
        var queueIdx = 0

        fun countOf(artist: String): Int = if (artist.isBlank()) 0 else (artistCounts[artist] ?: 0)

        fun pickNext(predicate: (String) -> Boolean): T? {
            for (offset in orderedQueues.indices) {
                val idx = (queueIdx + offset) % orderedQueues.size
                val (artist, q) = orderedQueues[idx]
                if (q.isEmpty()) continue
                if (predicate(artist)) {
                    val item = q.removeFirst()
                    queueIdx = (idx + 1) % orderedQueues.size
                    return item
                }
            }
            return null
        }

        while (result.size < limit) {
            var picked = pickNext { artist -> artist != lastArtist && countOf(artist) < cap }
            if (picked == null) {
                picked = pickNext { artist -> countOf(artist) < cap }
            }
            if (picked == null && allowDegradedFallback) {
                picked = pickNext { artist -> artist != lastArtist }
                    ?: pickNext { true }
            }
            if (picked == null) break

            result.add(picked)
            val norm = normalizeArtist(artistOf(picked))
            if (norm.isNotBlank()) {
                artistCounts[norm] = (artistCounts[norm] ?: 0) + 1
            }
            lastArtist = norm
        }

        return result
    }

    /**
     * Reorders [tracks] so consecutive songs from the same normalized artist are
     * spread out and no artist exceeds [maxPerArtist] whenever enough artists exist.
     */
    fun <T> diversifySequence(
        tracks: List<T>,
        idOf: (T) -> String,
        artistOf: (T) -> String,
        seedArtist: String? = null,
        maxPerArtist: Int = 2,
        limit: Int = tracks.size
    ): List<T> = diversifyRecommendations(
        candidates = tracks,
        idOf = idOf,
        artistOf = artistOf,
        seedArtist = seedArtist,
        maxPerArtist = maxPerArtist,
        limit = limit
    )
}
