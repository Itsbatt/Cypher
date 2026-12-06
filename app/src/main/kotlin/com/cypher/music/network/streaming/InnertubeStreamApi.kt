package com.cypher.music.network.streaming

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/**
 * Direct InnerTube `player` call (~200 ms native HTTP, no Python subprocess).
 * Tries fast unencrypted clients (`ANDROID_VR`, `IOS`, `TVHTML5`) and verifies stream
 * reachability so blocked URLs seamlessly fall through to yt-dlp when needed.
 */
class InnertubeStreamApi(
    private val client: OkHttpClient = YouTubeHttp.client,
    private val userAgent: String = YouTubeHttp.ANDROID_USER_AGENT
) {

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
            version = "20.03.02",
            clientIdHeader = "5",
            ua = "com.google.ios.youtube/20.03.02 (iPhone16,2; U; CPU iOS 18_2_1 like Mac OS X;)",
            extraFields = mapOf(
                "deviceMake" to "Apple",
                "deviceModel" to "iPhone16,2",
                "osName" to "iPhone",
                "osVersion" to "18.2.1.22C161"
            )
        ),
        PlayerClientProfile(
            name = "TVHTML5",
            version = "7.20230405.08.01",
            clientIdHeader = "7",
            ua = userAgent
        )
    )

    /** @return a verified direct audio (or HLS) URL, or null when YouTube answered without one. */
    fun fetchAudioUrl(videoId: String): String? {
        if (videoId.isBlank()) return null

        for (profile in profiles) {
            val candidate = runCatching { queryClient(videoId, profile) }.getOrNull()
            if (!candidate.isNullOrBlank() && isReachableStream(candidate, profile.ua)) {
                return candidate
            }
        }
        return null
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

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body?.string() ?: return null
            return InnertubeStreamParser.audioUrl(body)
        }
    }

    private fun isReachableStream(url: String, ua: String): Boolean {
        return runCatching {
            val builder = Request.Builder()
                .url(url)
                .header("User-Agent", ua)
            if (!url.contains(".m3u8", ignoreCase = true)) {
                builder.header("Range", "bytes=0-1")
            }
            client.newCall(builder.build()).execute().use { res ->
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
            var fallbackAudio: String? = null
            for (index in 0 until formats.length()) {
                val format = formats.optJSONObject(index) ?: continue
                val mime = format.optString("mimeType", "")
                if (!mime.startsWith("audio/")) continue
                val url = format.optString("url")
                if (!url.startsWith("http")) continue
                if (mime.startsWith("audio/mp4")) return url
                if (fallbackAudio == null) fallbackAudio = url
            }
            if (fallbackAudio != null) return fallbackAudio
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
