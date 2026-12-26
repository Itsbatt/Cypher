package com.cypher.desktop.core

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap


/**
 * One place that answers "which picture belongs to this song", with a persistent cache.
 *
 * Before this, every screen decoded its own bytes and kept them only in memory: covers
 * vanished on restart, were downloaded again on every screen, and a dead URL left a
 * blank square. Here the rules are explicit:
 *
 *  1. A local file wins: it is the user's own artwork and never goes away.
 *  2. Otherwise a copy in `artwork-cache/` is used, so the cover keeps working offline
 *     even if the service removed the image.
 *  3. Otherwise the network is tried once; whatever comes back valid is written to the
 *     cache atomically (temp file + move), so a crash cannot leave a half image.
 *  4. A file that cannot be decoded is deleted and reported as corrupt instead of being
 *     retried forever.
 *
 * The store never invents a cover: when there is no real image the caller paints the
 * placeholder. It also never downloads audio, and it only reads http(s) URLs that the
 * service itself provided.
 */
object ArtworkStore {

    enum class Status {
        /** Being read right now. */
        LOADING,
        /** A real image is available. */
        AVAILABLE,
        /** No source at all, or the file/URL does not exist. */
        MISSING,
        /** The bytes exist but cannot be decoded; the cache entry was discarded. */
        CORRUPT,
        /** Network failed and there was no cached copy. */
        OFFLINE
    }

    data class Load(val bitmap: ImageBitmap?, val status: Status, val source: String?)

    /**
     * Decoded covers kept in memory, bounded by total pixels.
     *
     * It used to be an unbounded map: scrolling a big library decoded every cover and never
     * released it, so the heap grew with the library instead of with what is on screen.
     * A cover is about 3 MB once decoded from a 640 px JPEG, so the limit is counted in
     * bytes, not entries.
     */
    private class MemoryCache(private val maxBytes: Long) {
        private val entries = LinkedHashMap<String, Load>(32, 0.75f, true)
        private var bytes = 0L

        @Synchronized
        operator fun get(key: String): Load? = entries[key]

        @Synchronized
        fun put(key: String, load: Load) {
            entries.remove(key)?.let { bytes -= it.bytes() }
            entries[key] = load
            bytes += load.bytes()
            val iterator = entries.entries.iterator()
            while (bytes > maxBytes && entries.size > 1) {
                val eldest = iterator.next()
                iterator.remove()
                bytes -= eldest.value.bytes()
            }
        }

        @Synchronized
        fun remove(key: String) {
            entries.remove(key)?.let { bytes -= it.bytes() }
        }

        @Synchronized
        fun clear() {
            entries.clear()
            bytes = 0L
        }

        private fun Load.bytes(): Long =
            bitmap?.let { it.width.toLong() * it.height.toLong() * 4L } ?: 0L
    }

    private val memory = MemoryCache(48L * 1024 * 1024)
    private val locks = ConcurrentHashMap<String, kotlinx.coroutines.sync.Mutex>()

    private val cacheDir: File
        get() = File(Storage.dataDir.toFile(), "artwork-cache").also { it.mkdirs() }

    /** What is already known about a source, without starting any work. */
    fun peek(source: String?): Load? = source?.takeIf { it.isNotBlank() }?.let { memory[it] }

    /** Reads (or downloads) a cover. Safe to call from several screens at once. */
    suspend fun load(source: String?): Load {
        if (source.isNullOrBlank()) return Load(null, Status.MISSING, null)
        memory[source]?.takeIf { it.status != Status.LOADING }?.let { return it }
        // One lock per source: two screens asking for the same cover download it once.
        val lock = locks.getOrPut(source) { kotlinx.coroutines.sync.Mutex() }
        return lock.withLock {
            memory[source]?.takeIf { it.status != Status.LOADING } ?: run {
                val result = withContext(Dispatchers.IO) { resolve(source) }
                memory.put(source, result)
                // Locks are per-source and only useful while the work runs; dropping them
                // here keeps the map proportional to the covers in flight.
                locks.remove(source)
                result
            }
        }
    }

    private val folderCache = ConcurrentHashMap<String, String>()

    /**
     * The cover that ships with an album folder. Local libraries rarely embed art in every
     * file, but almost always keep a cover.jpg next to the audio; using it is reading real
     * metadata, not inventing a picture.
     */
    fun folderArtworkFor(path: String?): String? {
        if (path.isNullOrBlank()) return null
        val folder = File(path).parentFile ?: return null
        val key = folder.absolutePath
        folderCache[key]?.let { return it }
        val found = listOf("cover", "folder", "front", "albumart", "Cover", "Folder", "Front")
            .flatMap { base -> listOf("jpg", "jpeg", "png", "webp").map { ext -> File(folder, "$base.$ext") } }
            .firstOrNull { it.isFile }
            ?.absolutePath
            ?: return null
        folderCache[key] = found
        return found
    }

    /**
     * The file this source would be drawn from, without touching the network: a local
     * path, or the entry already in the cache. Used by the glass backdrop.
     */
    fun cachedFile(source: String?): String? {
        if (source.isNullOrBlank()) return null
        if (!source.startsWith("http://") && !source.startsWith("https://")) {
            return source.takeIf { File(it).isFile }
        }
        return cacheFile(source).takeIf { it.isFile }?.absolutePath
    }

    /** Clears the in-memory decoded bitmap cache (e.g. when the UI window is closed to tray). */
    fun clearMemory() {
        memory.clear()
        folderCache.clear()
    }

    /**
     * Ensures [source] is available as a local file on disk, downloading http(s) URLs into
     * `artwork-cache/` if needed without decoding an [ImageBitmap] into UI memory.
     */
    suspend fun ensureCachedFile(source: String?): String? {
        if (source.isNullOrBlank()) return null
        cachedFile(source)?.let { return it }
        if (!source.startsWith("http://") && !source.startsWith("https://")) return null
        val lock = locks.getOrPut(source) { kotlinx.coroutines.sync.Mutex() }
        return lock.withLock {
            try {
                cachedFile(source)?.let { return@withLock it }
                withContext(Dispatchers.IO) {
                    val bytes = downloadWithFallback(source) ?: return@withContext null
                    if (bytes.isEmpty()) return@withContext null
                    val target = cacheFile(source)
                    store(target, bytes)
                    target.takeIf { it.isFile }?.absolutePath
                }
            } finally {
                locks.remove(source)
            }
        }
    }

    /** Removes a cached copy so the next request can fetch a fresh one. */
    fun invalidate(source: String?) {
        if (source.isNullOrBlank()) return
        memory.remove(source)
        runCatching { cacheFile(source).delete() }
    }

    private fun resolve(source: String): Load {
        val cached = cacheFile(source)

        // 1. A real local file chosen by the user.
        if (!source.startsWith("http://") && !source.startsWith("https://")) {
            val file = File(source)
            if (!file.isFile) return Load(null, Status.MISSING, source)
            val load = decode(file.readBytes(), source)
            return when (load.status) {
                Status.AVAILABLE -> load
                else -> Load(null, Status.CORRUPT, source)
            }
        }

        // 2. The offline copy.
        if (cached.isFile) {
            val load = decode(runCatching { cached.readBytes() }.getOrNull(), source)
            if (load.status == Status.AVAILABLE) return load
            // Corrupt cache entry: drop it and try the network once.
            runCatching { cached.delete() }
        }

        // 3. The service URL (with automatic lower-resolution fallback if maxres/w1080 is 404).
        val bytes = downloadWithFallback(source)
            ?: return Load(null, Status.OFFLINE, source)
        val load = decode(bytes, source)
        if (load.status == Status.AVAILABLE) store(cached, bytes)
        return load
    }

    private fun downloadWithFallback(source: String): ByteArray? {
        for (candidate in candidateUrls(source)) {
            val bytes = runCatching { download(candidate) }.getOrNull()
            if (bytes != null && bytes.isNotEmpty() && isValidImage(bytes)) {
                return bytes
            }
        }
        return null
    }

    private fun isValidImage(bytes: ByteArray): Boolean = runCatching {
        org.jetbrains.skia.Image.makeFromEncoded(bytes).use { image ->
            image.width > 0 && image.height > 0
        }
    }.getOrDefault(false)

    internal fun candidateUrls(source: String): List<String> = buildList {
        add(source)
        val ytMatch = YT_IMG_REGEX.find(source)
        if (ytMatch != null) {
            val videoId = ytMatch.groupValues[1]
            listOf("sddefault.jpg", "hqdefault.jpg", "mqdefault.jpg", "default.jpg").forEach { quality ->
                val fallback = "https://i.ytimg.com/vi/$videoId/$quality"
                if (fallback != source) add(fallback)
            }
        } else if (source.contains("googleusercontent.com") || source.contains("ggpht.com")) {
            val base = source.substringBefore("=").trimEnd()
            if (base.isNotEmpty() && base != source) {
                val medium = "$base=w544-h544-l90-rj"
                if (medium != source) add(medium)
                add(base)
            }
        }
    }

    private val YT_IMG_REGEX = Regex("""https?://i\.ytimg\.com/vi(?:_webp)?/([A-Za-z0-9_-]{6,})/""")

    private const val MAX_DECODE_DIM = 512

    private fun decode(bytes: ByteArray?, source: String): Load {
        if (bytes == null || bytes.isEmpty()) return Load(null, Status.CORRUPT, source)
        return runCatching {
            org.jetbrains.skia.Image.makeFromEncoded(bytes).use { image ->
                if (image.width <= 0 || image.height <= 0) {
                    Load(null, Status.CORRUPT, source)
                } else if (image.width <= MAX_DECODE_DIM && image.height <= MAX_DECODE_DIM) {
                    Load(image.toComposeImageBitmap(), Status.AVAILABLE, source)
                } else {
                    val scale = MAX_DECODE_DIM.toFloat() / maxOf(image.width, image.height)
                    val targetW = (image.width * scale).toInt().coerceAtLeast(1)
                    val targetH = (image.height * scale).toInt().coerceAtLeast(1)
                    org.jetbrains.skia.Surface.makeRasterN32Premul(targetW, targetH).use { surface ->
                        val canvas = surface.canvas
                        org.jetbrains.skia.Paint().use { paint ->
                            canvas.drawImageRect(
                                image,
                                org.jetbrains.skia.Rect.makeWH(image.width.toFloat(), image.height.toFloat()),
                                org.jetbrains.skia.Rect.makeWH(targetW.toFloat(), targetH.toFloat()),
                                org.jetbrains.skia.FilterMipmap(
                                    org.jetbrains.skia.FilterMode.LINEAR,
                                    org.jetbrains.skia.MipmapMode.LINEAR
                                ),
                                paint,
                                true
                            )
                        }
                        surface.makeImageSnapshot().use { resized ->
                            Load(resized.toComposeImageBitmap(), Status.AVAILABLE, source)
                        }
                    }
                }
            }
        }.getOrElse { Load(null, Status.CORRUPT, source) }
    }

    private val httpClient by lazy {
        java.net.http.HttpClient.newBuilder()
            .followRedirects(java.net.http.HttpClient.Redirect.ALWAYS)
            .connectTimeout(java.time.Duration.ofSeconds(10))
            .build()
    }

    private fun download(source: String): ByteArray {
        val request = java.net.http.HttpRequest.newBuilder()
            .uri(URI.create(source))
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36")
            .header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
            .timeout(java.time.Duration.ofSeconds(15))
            .GET()
            .build()

        val response = httpClient.send(request, java.net.http.HttpResponse.BodyHandlers.ofByteArray())
        if (response.statusCode() !in 200..299) error("HTTP ${response.statusCode()}")
        val bytes = response.body()
        if (bytes.size > 12 * 1024 * 1024) error("imagen demasiado grande")
        return bytes
    }

    /** Atomic write, so an interrupted download is never mistaken for a valid cover. */
    private fun store(target: File, bytes: ByteArray) {
        runCatching {
            val temp = File(target.parentFile, target.name + ".tmp")
            Files.write(temp.toPath(), bytes)
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun cacheFile(source: String): File {
        val digest = MessageDigest.getInstance("SHA-1").digest(source.toByteArray())
        val name = digest.joinToString("") { "%02x".format(it) }
        return File(cacheDir, "$name.img")
    }
}
