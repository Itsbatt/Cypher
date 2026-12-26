package com.cypher.music.network.streaming

import com.cypher.music.playback.MediaCacheManager
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Direct InnerTube `player` call (~200 ms native HTTP, no Python subprocess).
 * Queries unencrypted clients (`ANDROID_VR`, `TVHTML5`) and verifies that the
 * resulting progressive audio URL is actually readable with ExoPlayer's own
 * User-Agent before returning it, avoiding 403 retry loops in the player.
 */
class InnertubeStreamApi(
    private val client: OkHttpClient = YouTubeHttp.client,
    private val userAgent: String = YouTubeHttp.ANDROID_USER_AGENT
) {

    private val probeClient: OkHttpClient by lazy {
        client.newBuilder()
            .followRedirects(true)
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    private data class PlayerClientProfile(
        val name: String,
        val version: String,
        val clientIdHeader: String,
        val ua: String,
        val extraFields: Map<String, Any> = emptyMap()
    )

    private val profiles = listOf(
        PlayerClientProfile(
            name = "ANDROID_VR",
            version = "1.60.19",
            clientIdHeader = "28",
            ua = "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
            extraFields = mapOf(
                "deviceMake" to "Oculus",
                "deviceModel" to "Quest 3",
                "osName" to "Android",
                "osVersion" to "12L",
                "androidSdkVersion" to 32
            )
        ),
        PlayerClientProfile(
            name = "IOS",
            version = "19.29.1",
            clientIdHeader = "5",
            ua = "com.google.ios.youtube/19.29.1 (iPhone16,2; U; CPU iOS 17_5_1 like Mac OS X;)",
            extraFields = mapOf(
                "deviceMake" to "Apple",
                "deviceModel" to "iPhone16,2",
                "osName" to "iOS",
                "osVersion" to "17.5.1.21F90"
            )
        ),
        PlayerClientProfile(
            name = "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
            version = "2.0",
            clientIdHeader = "85",
            ua = userAgent,
            extraFields = mapOf("clientScreen" to "EMBED")
        ),
        PlayerClientProfile(
            name = "TVHTML5",
            version = "7.20230405.08.01",
            clientIdHeader = "7",
            ua = userAgent
        )
    )

    /**
     * @return a verified direct progressive audio URL readable by ExoPlayer, or null
     * when YouTube requires cipher/PO-token resolution via yt-dlp.
     */
    fun fetchAudioUrl(videoId: String): String? = fetchAudioStream(videoId)?.url

    @Volatile
    private var preferredProfileName: String? = null

    /**
     * Resolves a direct stream URL along with the exact User-Agent expected by YouTube's CDN
     * for that client profile, preventing 403 Forbidden errors in ExoPlayer.
     */
    fun fetchAudioStream(videoId: String): ResolvedStream? {
        if (videoId.isBlank()) return null

        val ordered = preferredProfileName?.let { preferred ->
            val idx = profiles.indexOfFirst { it.name == preferred }
            if (idx > 0) listOf(profiles[idx]) + profiles.filterIndexed { i, _ -> i != idx } else profiles
        } ?: profiles

        var hlsFallback: ResolvedStream? = null
        for (profile in ordered) {
            val candidate = runCatching { queryClient(videoId, profile) }.getOrNull() ?: continue
            if (candidate.contains(".m3u8", ignoreCase = true)) {
                if (hlsFallback == null && isReachableByExoPlayer(candidate, profile.ua)) {
                    hlsFallback = ResolvedStream(candidate, StreamSource.INNERTUBE, tier = 1, userAgent = profile.ua)
                }
                continue
            }
            if (isReachableByExoPlayer(candidate, profile.ua)) {
                preferredProfileName = profile.name
                return ResolvedStream(candidate, StreamSource.INNERTUBE, tier = 1, userAgent = profile.ua)
            }
        }
        return hlsFallback
    }

    private fun queryClient(videoId: String, profile: PlayerClientProfile): String? {
        val payload = JSONObject().apply {
            put("context", JSONObject().apply {
                put("client", JSONObject().apply {
                    put("clientName", profile.name)
                    put("clientVersion", profile.version)
                    put("hl", "es")
                    put("gl", "ES")
                    for ((k, v) in profile.extraFields) {
                        put(k, v)
                    }
                })
            })
            put("videoId", videoId)
            if (profile.name == "TVHTML5_SIMPLY_EMBEDDED_PLAYER") {
                put("playbackContext", JSONObject().apply {
                    put("contentPlaybackContext", JSONObject().apply {
                        put("signatureTimestamp", 20073)
                    })
                })
                put("thirdParty", JSONObject().apply {
                    put("embedUrl", "https://www.youtube.com/")
                })
            }
            put("contentCheckOk", true)
            put("racyCheckOk", true)
        }

        val request = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
            .header("User-Agent", profile.ua)
            .header("X-YouTube-Client-Name", profile.clientIdHeader)
            .header("X-YouTube-Client-Version", profile.version)
            .header("Origin", "https://www.youtube.com")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        probeClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                android.util.Log.w("InnertubeStreamApi", "${profile.name} HTTP ${response.code} for $videoId")
                return null
            }
            val body = response.body?.string() ?: return null
            val url = InnertubeStreamParser.audioUrl(body)
            if (url == null) {
                val status = runCatching { JSONObject(body).optJSONObject("playabilityStatus")?.optString("status") }.getOrNull()
                android.util.Log.w("InnertubeStreamApi", "${profile.name} no stream URL for $videoId (status=$status)")
            }
            return url
        }
    }

    private fun isReachableByExoPlayer(url: String, ua: String): Boolean {
        return runCatching {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", ua)
                .header("Range", "bytes=0-1")
                .build()
            probeClient.newCall(request).execute().use { res ->
                if (res.code !in 200..299) {
                    android.util.Log.w("InnertubeStreamApi", "Probe failed HTTP ${res.code} for ${url.take(60)}")
                }
                res.code in 200..299
            }
        }.getOrDefault(false)
    }
}

/**
 * Pure parsing of a `player` response, so the format rules are testable without a network
 * call: adaptiveFormats whose MIME type is audio first, then legacy formats, then HLS manifest.
 */
object InnertubeStreamParser {

    fun audioUrl(body: String): String? {
        val json = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val streamingData = json.optJSONObject("streamingData") ?: return null

        streamingData.optJSONArray("adaptiveFormats")?.let { formats ->
            var bestMp4Url: String? = null
            var bestMp4Bitrate = -1
            var bestFallbackUrl: String? = null
            var bestFallbackBitrate = -1
            for (index in 0 until formats.length()) {
                val format = formats.optJSONObject(index) ?: continue
                val mime = format.optString("mimeType", "")
                if (!mime.startsWith("audio/")) continue
                val url = format.optString("url")
                if (!url.startsWith("http")) continue
                val bitrate = format.optInt("averageBitrate", format.optInt("bitrate", 0))
                if (mime.startsWith("audio/mp4")) {
                    if (bitrate > bestMp4Bitrate) {
                        bestMp4Bitrate = bitrate
                        bestMp4Url = url
                    }
                } else if (bitrate > bestFallbackBitrate) {
                    bestFallbackBitrate = bitrate
                    bestFallbackUrl = url
                }
            }
            if (bestMp4Url != null) return bestMp4Url
            if (bestFallbackUrl != null) return bestFallbackUrl
        }

        val legacy = streamingData.optJSONArray("formats")
        if (legacy != null) {
            for (index in 0 until legacy.length()) {
                val url = legacy.optJSONObject(index)?.optString("url").orEmpty()
                if (url.startsWith("http")) return url
            }
        }

        val hlsUrl = streamingData.optString("hlsManifestUrl").orEmpty()
        if (hlsUrl.startsWith("http")) return hlsUrl

        return null
    }
}
