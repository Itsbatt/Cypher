package com.cypher.music.network.streaming

import com.cypher.music.data.StreamingPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Resolver that queries an alternative Piped or Invidious instance when configured.
 *
 * It is placed after the native YouTube resolver (yt-dlp + InnerTube), serving as a
 * reliable contingency fallback when Google rate-limits, changes player tokens, or
 * blocks direct mobile endpoints.
 */
class ProxiedStreamResolver(
    private val instanceProvider: () -> String? = { StreamingPreferences.getInstanceUrl() },
    private val client: OkHttpClient = YouTubeHttp.client,
    private val userAgent: String = YouTubeHttp.ANDROID_USER_AGENT
) : StreamResolver {

    override suspend fun resolve(videoId: String): ResolvedStream? = withContext(Dispatchers.IO) {
        val rawInstance = instanceProvider()?.trim().orEmpty()
        val cleanId = videoId.trim()
        if (rawInstance.isBlank() || cleanId.isBlank()) return@withContext null
        if (cleanId.contains('/') || cleanId.contains("..") || cleanId.contains('?') || cleanId.contains('#')) {
            return@withContext null
        }

        val base = rawInstance.removeSuffix("/")
        val instanceUrl = if (base.startsWith("https://")) {
            base
        } else if (base.startsWith("http://")) {
            base.replaceFirst("http://", "https://")
        } else {
            "https://$base"
        }

        // Tier 4: Alternative proxy fallback
        // 1. Try Piped endpoint: {instance}/streams/{videoId}
        val pipedResult = runCatching {
            val request = Request.Builder()
                .url("$instanceUrl/streams/$cleanId")
                .header("User-Agent", userAgent)
                .build()

            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val body = response.body?.string()
                    if (body != null) ProxiedStreamParser.parsePiped(body) else null
                } else null
            }
        }.onFailure {
            if (it is CancellationException) throw it
        }.getOrNull()

        if (!pipedResult.isNullOrBlank()) {
            return@withContext ResolvedStream(
                url = pipedResult,
                source = StreamSource.PIPED,
                tier = 4
            )
        }

        // 2. Try Invidious endpoint: {instance}/api/v1/videos/{videoId}
        val invidiousResult = runCatching {
            val request = Request.Builder()
                .url("$instanceUrl/api/v1/videos/$cleanId")
                .header("User-Agent", userAgent)
                .build()

            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val body = response.body?.string()
                    if (body != null) ProxiedStreamParser.parseInvidious(body) else null
                } else null
            }
        }.onFailure {
            if (it is CancellationException) throw it
        }.getOrNull()

        if (!invidiousResult.isNullOrBlank()) {
            return@withContext ResolvedStream(
                url = invidiousResult,
                source = StreamSource.INVIDIOUS,
                tier = 4
            )
        }

        return@withContext null
    }
}
