package com.cypher.music

import android.app.Application
import android.util.Log
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.cypher.music.network.YouTubeArtworkFallbackInterceptor
import com.cypher.music.network.streaming.YouTubeHttp
import com.cypher.music.ui.utils.isAndroidTv
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class CypherApplication : Application(), ImageLoaderFactory {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        // Boots the in-app error journal before anything else can fail.
        com.cypher.music.utils.DiagnosticsLog.attach(this)
        com.cypher.music.utils.DiagnosticsLog.installCrashHandler()
        appScope.launch {
            runCatching { com.cypher.music.wrapped.WrappedScheduler.schedule(this@CypherApplication) }

            try {
                com.cypher.music.playback.MediaCacheManager.syncDownloadedIds(this@CypherApplication)
            } catch (e: Exception) {
                Log.e("CypherApplication", "Failed to sync downloaded IDs", e)
            }

            try {
                // Downloads interrupted by a reboot or a kill resume here (initializes yt-dlp lazily only if needed).
                com.cypher.music.playback.MediaCacheManager.resumePendingDownloads(this@CypherApplication)
            } catch (e: Exception) {
                Log.e("CypherApplication", "Failed to resume pending downloads", e)
            }

            // Automatic weekly rotating local .cypherpack backup.
            runCatching { com.cypher.music.data.AutoBackupManager.runIfDue(this@CypherApplication) }

            // On Android TV, pre-warm yt-dlp in the background so audio-only ExoPlayer
            // playback starts quickly without touching the TV's buggy hardware video decoder.
            if (this@CypherApplication.isAndroidTv()) {
                runCatching { com.cypher.music.playback.MediaCacheManager.ensureInitialized(this@CypherApplication) }
            }
        }
    }

    /**
     * One shared Coil loader for the whole app: a bounded in-memory cache, a persistent
     * disk cache so covers are not re-downloaded on every launch, and the maxres fallback.
     * Palette extraction reuses this loader instead of building a second one per track.
     */
    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .crossfade(140)
        .allowRgb565(true)
        // Reuse the shared OkHttp connection pool & cached YouTubeDns.
        .okHttpClient {
            YouTubeHttp.client.newBuilder()
                .followRedirects(true)
                .followSslRedirects(true)
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .build()
        }
        .memoryCache {
            MemoryCache.Builder(this)
                .maxSizePercent(0.12)
                .build()
        }
        .diskCache {
            DiskCache.Builder()
                .directory(cacheDir.resolve("cypher_images"))
                .maxSizeBytes(192L * 1024L * 1024L)
                .build()
        }
        .components { add(YouTubeArtworkFallbackInterceptor()) }
        .build()
}
