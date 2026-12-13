package com.cypher.music.data

import android.util.Log
import com.cypher.music.model.Track
import com.cypher.music.network.SpotifyPlaylistRef
import com.cypher.music.network.SpotifyTrackRef
import com.cypher.music.network.YouTubeRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * Turns Spotify track metadata into playable Cypher tracks by searching each song on
 * YouTube and keeping only convincing matches. Spotify's own audio is not used: Cypher
 * plays everything through YouTube, so a bad match would be worse than a missing song.
 *
 * Two things used to make big playlists look empty:
 * - the comparison demanded the exact same words, so "Song - Remastered 2011" or
 *   "Song (feat. X)" missed the plain "Song" that YouTube returns;
 * - every song was searched back to back, and YouTube starts answering with empty
 *   pages after a burst.
 *
 * The title comparison now ignores decorations on both sides and accepts a title that
 * holds the other one's words. Searches run in small batches with a short pause, and a
 * song is retried with a shorter query before it is reported as missing.
 */
class SpotifyImporter(private val youTubeRepository: YouTubeRepository) {

    data class Resolution(
        val tracks: List<Track>,
        val failed: List<SpotifyTrackRef>,
        val total: Int
    ) {
        val missed: Int get() = failed.size
    }

    suspend fun resolve(
        playlist: SpotifyPlaylistRef,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): Resolution = withContext(Dispatchers.IO) {
        val total = playlist.tracks.size
        if (total == 0) return@withContext Resolution(emptyList(), emptyList(), 0)

        val done = AtomicInteger(0)
        val matched = mutableListOf<Track?>()
        // Small batches keep YouTube happy while still cutting a long playlist's wait.
        playlist.tracks.chunked(MAX_PARALLEL).forEach { chunk ->
            val batch = coroutineScope {
                chunk.map { ref ->
                    async {
                        val found = runCatching { matchTrack(ref) }
                            .onFailure {
                                if (it is kotlinx.coroutines.CancellationException) throw it
                                Log.w(TAG, "Match failed for '${ref.title}': ${it.message}")
                            }
                            .getOrNull()
                        onProgress(done.incrementAndGet(), total)
                        found
                    }
                }.awaitAll()
            }
            matched += batch
            // A 200-song playlist is 100 batches; without a pause YouTube starts
            // returning empty result pages and every later song "disappears".
            if (matched.size < total) delay(BATCH_DELAY_MS)
        }

        val seen = HashSet<String>()
        val tracks = matched.filterNotNull().filter { seen.add(it.id) }
        val failed = playlist.tracks
            .filterIndexed { index, _ -> matched[index] == null }
            .distinctBy { it.title.lowercase() + "|" + it.artist.lowercase() }
        Resolution(tracks, failed, total)
    }

    private suspend fun matchTrack(ref: SpotifyTrackRef): Track? {
        for (query in queriesFor(ref.title, ref.artist)) {
            val candidates = runCatching { youTubeRepository.searchTracks(query) }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
                .getOrDefault(emptyList())
                // A live or remixed take is a different recording: never swap it in.
                .filterNot { variantMismatch(ref.title, it.title) }
            if (candidates.isEmpty()) continue
            val best = candidates.maxByOrNull { score(ref, it) } ?: continue
            if (score(ref, best) >= MIN_SCORE) return best
        }
        return null
    }

    companion object {
        private const val TAG = "SpotifyImporter"
        private const val MAX_PARALLEL = 2
        private const val MIN_SCORE = 0.45
        private const val BATCH_DELAY_MS = 180L

        /** Words that name a release, not the song: they never help a match. */
        private val DECORATIONS = Regex(
            "\\b(feat|ft|featuring|prod|remaster|remastered|remasterizado|deluxe|edition|edicion|" +
                "expanded|anniversary|bonus|explicit|mono|stereo|radio edit|album version|" +
                "single version|version|official|video|oficial|audio|lyrics?|letra|visualizer|" +
                "extended|live|acoustic|demo|instrumental|sped up|slowed|reverb)\\b"
        )
        private val BRACKETS = Regex("\\(.*?\\)|\\[.*?\\]")
        /** "Song - Remastered 2011", "Song - Live at Wembley", "Song - Radio Edit". */
        private val TRAILING = Regex(
            "\\s*[-–—]\\s*(remaster(ed|izado)?.*|live.*|radio edit.*|album version.*|" +
                "single version.*|deluxe.*|bonus track.*|mono.*|stereo.*|remix.*|" +
                "feat\\..*|ft\\..*|with .*|from .*)$"
        )
        private val NON_ALPHANUMERIC = Regex("[^a-z0-9 ]")
        private val SPACES = Regex("\\s+")

        internal fun normalize(text: String): String =
            Normalizer.normalize(text, Normalizer.Form.NFD)
                .replace(Regex("\\p{M}+"), "")
                .lowercase(Locale.ROOT)
                .replace(BRACKETS, " ")
                .replace(TRAILING, " ")
                .replace(DECORATIONS, " ")
                .replace(NON_ALPHANUMERIC, " ")
                .replace(SPACES, " ")
                .trim()

        private fun tokens(text: String): Set<String> =
            normalize(text).split(' ').filter { it.length > 1 }.toSet()

        /**
         * Queries tried for one song, longest first. Spotify titles carry decorations
         * that YouTube does not, and the full artist list ("A, B & C") is too narrow, so
         * the later queries are short on purpose.
         */
        internal fun queriesFor(title: String, artist: String): List<String> {
            val cleanTitle = normalize(title).ifBlank { title.trim() }
            val firstArtist = artist.substringBefore(',')
                .substringBefore(" & ")
                .substringBefore(" feat")
                .trim()
            return listOf(
                "$title $firstArtist",
                "$cleanTitle $firstArtist",
                "$cleanTitle $artist",
                cleanTitle
            ).map { it.replace(SPACES, " ").trim() }
                .filter { it.isNotEmpty() }
                .distinct()
        }

        private val VARIANT_MARKERS =
            listOf("live", "remix", "acoustic", "instrumental", "cover", "sped up", "slowed")

        /** True when only one side is a live/remix/acoustic take of the same title. */
        internal fun variantMismatch(wanted: String, found: String): Boolean {
            val a = wanted.lowercase(Locale.ROOT)
            val b = found.lowercase(Locale.ROOT)
            return VARIANT_MARKERS.any { a.contains(it) != b.contains(it) }
        }

        internal fun score(spotify: SpotifyTrackRef, candidate: Track): Double {
            val wantedTitle = tokens(spotify.title)
            if (wantedTitle.isEmpty()) return 0.0
            val candidateTitle = tokens(candidate.title)
            if (candidateTitle.isEmpty()) return 0.0

            val overlap = wantedTitle.count { it in candidateTitle }.toDouble() / wantedTitle.size
            val reverse = candidateTitle.count { it in wantedTitle }.toDouble() / candidateTitle.size
            val exact = if (normalize(spotify.title) == normalize(candidate.title)) 1.0 else 0.0
            val titleScore = (overlap * 0.60 + reverse * 0.20 + exact * 0.20).coerceIn(0.0, 1.0)

            val wantedArtist = tokens(spotify.artist)
            val candidateArtist = tokens(ArtistNormalizer.normalize(candidate.artist))
            val artistScore = if (wantedArtist.isEmpty()) {
                0.5
            } else {
                wantedArtist.count { it in candidateArtist }.toDouble() / wantedArtist.size
            }

            val durationScore = if (spotify.durationMs > 0 && candidate.durationMs > 0) {
                val diff = kotlin.math.abs(spotify.durationMs - candidate.durationMs)
                (1.0 - diff / 30_000.0).coerceIn(0.0, 1.0)
            } else {
                0.5
            }

            return titleScore * 0.55 + artistScore * 0.30 + durationScore * 0.15
        }
    }
}
