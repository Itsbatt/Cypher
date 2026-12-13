package com.cypher.music.network.streaming

import android.util.Log
import com.cypher.music.network.StreamingTelemetry
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Multi-tier YouTube audio stream resolver:
 * 1. Fast native InnerTube `player` (`ANDROID_VR` / `TVHTML5`, ~200 ms, verified reachable by ExoPlayer)
 *    for near-instant track starts without spawning a Python subprocess.
 * 2. Serialized `yt-dlp` (`android,ios,tv`) guarded by a [Mutex] so only one Python/yt-dlp
 *    process runs at a time, preventing multi-core CPU saturation.
 * 3. Serialized `yt-dlp` (`tv_embedded,android_vr`) without heavy `web_creator`/`mweb` `quickjs`
 *    decryption, plus a negative cooldown cache for age-restricted / unavailable videos.
 */
class YouTubeStreamResolver(
    private val innertube: InnertubeStreamApi = InnertubeStreamApi()
) : StreamResolver {

    override suspend fun resolve(videoId: String): ResolvedStream? {
        val cleanVid = videoId.removePrefix("yt_").trim()
        if (cleanVid.isEmpty()) return null
        if (isTemporarilyBlocked(cleanVid)) {
            Log.d(TAG, "Skipping $cleanVid (in negative cooldown after age/unavailable error)")
            return null
        }
        val targetUrl = "https://www.youtube.com/watch?v=$cleanVid"

        // FAST TIER (Tier 1): Native InnerTube HTTP (~200 ms, verified reachable).
        try {
            val fastStream = withContext(Dispatchers.IO) {
                innertube.fetchAudioStream(cleanVid)
            }
            if (fastStream != null && fastStream.url.isNotBlank()) {
                StreamingTelemetry.recordSuccess(tier = 1)
                StreamingTelemetry.recordTrackResolution(cleanVid, tier = 1)
                return fastStream
            }
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w(TAG, "Fast InnerTube tier skipped (${error.message}), falling back to yt-dlp...")
        }

        // Serialize yt-dlp subprocesses so concurrent playback + pre-caching never saturate CPU.
        return ytDlpMutex.withLock {
            if (isTemporarilyBlocked(cleanVid)) return@withLock null

            // TIER 2: yt-dlp with android,ios,tv extractor args (prefer direct HTTP progressive before HLS).
            try {
                val request = YoutubeDLRequest(targetUrl).apply {
                    addOption("-f", "140/bestaudio[protocol^=http][ext=m4a]/bestaudio[protocol^=http]/bestaudio[ext=m4a]/bestaudio/best")
                    addOption("-g")
                    addOption("--extractor-args", "youtube:player_client=android_vr,tv_embedded,ios")
                    addOption("--socket-timeout", "8")
                    addOption("--no-playlist")
                    addOption("--no-warnings")
                    addOption("--no-update")
                }
                // yt-dlp blocks on Thread.join() while the Python subprocess runs: never on Main.
                val directUrl = withContext(Dispatchers.IO) {
                    YoutubeDL.getInstance().execute(request)
                        .out.trim().lines().firstOrNull { it.startsWith("http") }
                }
                if (!directUrl.isNullOrBlank()) {
                    StreamingTelemetry.recordSuccess(tier = 2)
                    StreamingTelemetry.recordTrackResolution(cleanVid, tier = 2)
                    return@withLock ResolvedStream(directUrl, StreamSource.YT_DLP, tier = 2)
                }
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                val msg = error.message.orEmpty()
                if (isPermanentOrAgeError(msg)) {
                    markBlocked(cleanVid)
                    Log.w(TAG, "Video $cleanVid is restricted/unavailable; cooling down for 10m")
                    return@withLock null
                }
                StreamingTelemetry.recordError(errorCode = 403, message = msg, endpoint = "yt-dlp:tier2")
                Log.w(TAG, "yt-dlp tier 2 failed: $msg, falling back to tier 3...")
            }

            // TIER 3: yt-dlp with tv_embedded,android_vr (avoids heavy quickjs web player extraction).
            try {
                val request = YoutubeDLRequest(targetUrl).apply {
                    addOption("-f", "bestaudio[protocol^=http]/bestaudio/best")
                    addOption("-g")
                    addOption("--extractor-args", "youtube:player_client=tv,android,mweb")
                    addOption("--socket-timeout", "8")
                    addOption("--no-playlist")
                    addOption("--no-warnings")
                    addOption("--no-update")
                }
                val directUrl = withContext(Dispatchers.IO) {
                    YoutubeDL.getInstance().execute(request)
                        .out.trim().lines().firstOrNull { it.startsWith("http") }
                }
                if (!directUrl.isNullOrBlank()) {
                    StreamingTelemetry.recordSuccess(tier = 3)
                    StreamingTelemetry.recordTrackResolution(cleanVid, tier = 3)
                    return@withLock ResolvedStream(directUrl, StreamSource.YT_DLP, tier = 3)
                }
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                val msg = error.message.orEmpty()
                if (isPermanentOrAgeError(msg)) {
                    markBlocked(cleanVid)
                }
                StreamingTelemetry.recordError(errorCode = 500, message = msg, endpoint = "yt-dlp:tier3")
                Log.e(TAG, "yt-dlp tier 3 fallback failed: $msg")
            }

            null
        }
    }

    companion object {
        private const val TAG = "YouTubeStreamResolver"
        private const val NEGATIVE_COOLDOWN_MS = 10 * 60 * 1000L
        private val ytDlpMutex = Mutex()
        private val blockedUntilMs = ConcurrentHashMap<String, Long>()

        fun isTemporarilyBlocked(videoId: String): Boolean {
            val clean = videoId.removePrefix("yt_").trim()
            val until = blockedUntilMs[clean] ?: return false
            if (System.currentTimeMillis() < until) return true
            blockedUntilMs.remove(clean)
            return false
        }

        private fun markBlocked(videoId: String) {
            val now = System.currentTimeMillis()
            if (blockedUntilMs.size > 500) {
                blockedUntilMs.entries.removeIf { it.value <= now }
            }
            blockedUntilMs[videoId] = now + NEGATIVE_COOLDOWN_MS
        }

        private fun isPermanentOrAgeError(message: String): Boolean {
            val lower = message.lowercase()
            return lower.contains("confirm your age") ||
                lower.contains("age-restricted") ||
                lower.contains("video unavailable") ||
                lower.contains("private video") ||
                lower.contains("members-only") ||
                lower.contains("sign in to confirm")
        }
    }
}
