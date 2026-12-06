package com.cypher.music.network.streaming

import android.util.Log
import com.cypher.music.network.StreamingTelemetry
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest

/**
 * Multi-tier YouTube audio stream resolver:
 * 1. Fast native InnerTube `player` (`ANDROID_VR` / `IOS` / `TVHTML5`, ~200 ms, verified 2xx)
 *    for near-instant track starts without spawning a Python subprocess.
 * 2. yt-dlp with `android,ios,tv` player clients (prefers progressive HTTP before HLS).
 * 3. yt-dlp with `tv_embedded,web_creator,mweb` and a relaxed format selector.
 */
class YouTubeStreamResolver(
    private val innertube: InnertubeStreamApi = InnertubeStreamApi()
) : StreamResolver {

    override suspend fun resolve(videoId: String): ResolvedStream? {
        val cleanVid = videoId.removePrefix("yt_").trim()
        if (cleanVid.isEmpty()) return null
        val targetUrl = "https://www.youtube.com/watch?v=$cleanVid"

        // FAST TIER (Tier 1): Native InnerTube HTTP (~200 ms, verified reachable).
        try {
            val fastUrl = innertube.fetchAudioUrl(cleanVid)
            if (!fastUrl.isNullOrBlank()) {
                StreamingTelemetry.recordSuccess(tier = 1)
                StreamingTelemetry.recordTrackResolution(cleanVid, tier = 1)
                return ResolvedStream(fastUrl, StreamSource.INNERTUBE, tier = 1)
            }
        } catch (error: Exception) {
            Log.w(TAG, "Fast InnerTube tier skipped (${error.message}), falling back to yt-dlp...")
        }

        // TIER 2: yt-dlp with android,ios,tv extractor args (prefer direct HTTP progressive before HLS).
        try {
            val request = YoutubeDLRequest(targetUrl).apply {
                addOption("-f", "140/bestaudio[protocol^=http][ext=m4a]/bestaudio[protocol^=http]/bestaudio[ext=m4a]/bestaudio/best")
                addOption("-g")
                addOption("--extractor-args", "youtube:player_client=android,ios,tv")
                addOption("--no-playlist")
                addOption("--no-warnings")
                addOption("--no-update")
            }
            val directUrl = YoutubeDL.getInstance().execute(request)
                .out.trim().lines().firstOrNull { it.startsWith("http") }
            if (!directUrl.isNullOrBlank()) {
                StreamingTelemetry.recordSuccess(tier = 2)
                StreamingTelemetry.recordTrackResolution(cleanVid, tier = 2)
                return ResolvedStream(directUrl, StreamSource.YT_DLP, tier = 2)
            }
        } catch (error: Exception) {
            StreamingTelemetry.recordError(errorCode = 403, message = error.message, endpoint = "yt-dlp:tier2")
            Log.w(TAG, "yt-dlp tier 2 failed: ${error.message}, falling back to tier 3...")
        }

        // TIER 3: yt-dlp with tv_embedded and a relaxed format.
        try {
            val request = YoutubeDLRequest(targetUrl).apply {
                addOption("-f", "bestaudio[protocol^=http]/bestaudio/best")
                addOption("-g")
                addOption("--extractor-args", "youtube:player_client=tv_embedded,web_creator,mweb")
                addOption("--no-playlist")
                addOption("--no-warnings")
                addOption("--no-update")
            }
            val directUrl = YoutubeDL.getInstance().execute(request)
                .out.trim().lines().firstOrNull { it.startsWith("http") }
            if (!directUrl.isNullOrBlank()) {
                StreamingTelemetry.recordSuccess(tier = 3)
                StreamingTelemetry.recordTrackResolution(cleanVid, tier = 3)
                return ResolvedStream(directUrl, StreamSource.YT_DLP, tier = 3)
            }
        } catch (error: Exception) {
            StreamingTelemetry.recordError(errorCode = 500, message = error.message, endpoint = "yt-dlp:tier3")
            Log.e(TAG, "yt-dlp tier 3 fallback failed: ${error.message}")
        }

        return null
    }

    private companion object {
        const val TAG = "YouTubeStreamResolver"
    }
}
