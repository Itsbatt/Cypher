package com.cypher.desktop.player

import com.cypher.desktop.core.Storage
import org.jflac.FLACDecoder
import org.jflac.PCMProcessor
import org.jflac.metadata.StreamInfo
import org.jflac.util.ByteData
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Decodes local formats that JavaFX Media cannot read natively (FLAC in pure JVM via jflac,
 * and OGG/Opus/WebM/WMA/APE via ffmpeg when available) into a bounded WAV cache so playback
 * works out-of-the-box without requiring VLC installed, while keeping JavaFX EQ and crossfade.
 */
object EmbeddedAudioDecoder {

    private const val MAX_CACHE_FILES = 6
    private val FFMPEG_EXTENSIONS = setOf("ogg", "oga", "opus", "webm", "mka", "ape", "wma", "m4b", "flac")

    fun canDecodeNativelyOrWithFfmpeg(file: File): Boolean {
        val ext = file.extension.lowercase()
        if (ext == "flac") return true
        return ext in FFMPEG_EXTENSIONS && findFfmpeg() != null
    }

    /**
     * Returns a playable WAV file for [source] (either from cache or freshly decoded),
     * or `null` if decoding is not supported/fails.
     */
    fun decodeToWav(source: File, cacheRoot: File = Storage.dataDir.resolve("decoded-cache").toFile()): File? {
        if (!source.isFile) return null
        cacheRoot.mkdirs()
        val key = cacheKey(source)
        val target = File(cacheRoot, "$key.wav")
        if (target.isFile && target.length() > 44L) {
            target.setLastModified(System.currentTimeMillis())
            return target
        }

        val temp = File(cacheRoot, "$key.tmp.wav")
        val ext = source.extension.lowercase()
        val ok = when (ext) {
            "flac" -> decodeFlacToWav(source, temp) || decodeWithFfmpeg(source, temp)
            in FFMPEG_EXTENSIONS -> decodeWithFfmpeg(source, temp)
            else -> false
        }

        if (ok && temp.isFile && temp.length() > 44L) {
            if (target.exists()) target.delete()
            if (temp.renameTo(target)) {
                pruneCache(cacheRoot)
                return target
            }
        }
        temp.delete()
        return null
    }

    private fun decodeFlacToWav(source: File, dest: File): Boolean = runCatching {
        FileInputStream(source).use { fis ->
            val decoder = FLACDecoder(fis)
            var channels = 2
            var sampleRate = 44100
            var bitsPerSample = 16
            var dataBytes = 0L

            RandomAccessFile(dest, "rw").use { raf ->
                raf.setLength(0L)
                // Reserve 44-byte RIFF/WAV header
                raf.write(ByteArray(44))

                decoder.addPCMProcessor(object : PCMProcessor {
                    override fun processStreamInfo(info: StreamInfo) {
                        channels = info.channels.coerceAtLeast(1)
                        sampleRate = info.sampleRate.coerceAtLeast(8000)
                        bitsPerSample = info.bitsPerSample.coerceIn(8, 24)
                    }

                    override fun processPCM(pcm: ByteData) {
                        val len = pcm.len
                        if (len > 0) {
                            raf.write(pcm.data, 0, len)
                            dataBytes += len
                        }
                    }
                })
                decoder.decode()

                if (dataBytes <= 0L) return false
                raf.seek(0L)
                raf.write(buildWavHeader(dataBytes, sampleRate, channels, bitsPerSample))
            }
            true
        }
    }.getOrDefault(false)

    private fun decodeWithFfmpeg(source: File, dest: File): Boolean {
        val ffmpeg = findFfmpeg() ?: return false
        return runCatching {
            val pb = ProcessBuilder(
                ffmpeg.absolutePath,
                "-y",
                "-v", "error",
                "-i", source.absolutePath,
                "-vn",
                "-acodec", "pcm_s16le",
                "-f", "wav",
                dest.absolutePath
            )
            pb.redirectErrorStream(true)
            val proc = pb.start()
            val finished = proc.waitFor(45, TimeUnit.SECONDS)
            if (!finished) {
                proc.destroyForcibly()
                return false
            }
            proc.exitValue() == 0 && dest.isFile && dest.length() > 44L
        }.getOrDefault(false)
    }

    internal fun findFfmpeg(): File? {
        val candidates = listOf(
            Storage.dataDir.resolve("ffmpeg.exe").toFile(),
            Storage.dataDir.resolve("native/ffmpeg.exe").toFile()
        )
        candidates.firstOrNull { it.isFile }?.let { return it }

        System.getProperty("compose.application.resources.dir")?.let { resDir ->
            File(resDir, "native/ffmpeg.exe").takeIf { it.isFile }?.let { return it }
            File(resDir, "ffmpeg.exe").takeIf { it.isFile }?.let { return it }
        }

        val pathDirs = System.getenv("PATH")?.split(File.pathSeparatorChar).orEmpty()
        for (dir in pathDirs) {
            if (dir.isBlank()) continue
            val exe = File(dir.trim(), "ffmpeg.exe")
            if (exe.isFile) return exe
            val bin = File(dir.trim(), "ffmpeg")
            if (bin.isFile && bin.canExecute()) return bin
        }
        return null
    }

    internal fun buildWavHeader(dataBytes: Long, sampleRate: Int, channels: Int, bitsPerSample: Int): ByteArray {
        val byteRate = sampleRate * channels * (bitsPerSample / 8)
        val blockAlign = channels * (bitsPerSample / 8)
        val chunkSize = (36L + dataBytes).coerceAtMost(0xFFFFFFFFL).toInt()
        val subchunk2Size = dataBytes.coerceAtMost(0xFFFFFFFFL).toInt()

        return ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(chunkSize)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM subchunk size
            putShort(1) // AudioFormat = 1 (PCM)
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort(blockAlign.toShort())
            putShort(bitsPerSample.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(subchunk2Size)
        }.array()
    }

    private fun cacheKey(file: File): String {
        val raw = "${file.absolutePath}|${file.length()}|${file.lastModified()}"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }

    private fun pruneCache(cacheRoot: File) {
        val files = cacheRoot.listFiles { f -> f.isFile && f.extension == "wav" } ?: return
        if (files.size <= MAX_CACHE_FILES) return
        files.sortedBy { it.lastModified() }
            .take(files.size - MAX_CACHE_FILES)
            .forEach { runCatching { it.delete() } }
    }
}
