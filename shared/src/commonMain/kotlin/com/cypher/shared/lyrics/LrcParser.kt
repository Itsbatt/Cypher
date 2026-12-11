package com.cypher.shared.lyrics

/** Una línea con su minuto exacto dentro de la canción. */
data class LrcLine(val atMs: Long, val text: String)

/**
 * Lectura de archivos `.lrc` (`[mm:ss.xx] texto`), la misma en el móvil y en el PC.
 *
 * Antes cada app tenía su propia expresión regular. Al vivir en un módulo común, una
 * corrección vale para las dos y las dos devuelven los mismos tiempos.
 *
 * Una línea puede traer varias marcas (`[00:12.00][00:48.00] estribillo`): se devuelve una
 * entrada por marca. Las líneas sin marca de tiempo se ignoran, porque sin tiempo no se
 * pueden mostrar sincronizadas.
 */
object LrcParser {

    private val timeTag = Regex("\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?]")

    /** True cuando el texto trae al menos una marca de tiempo. */
    fun isSynced(raw: String?): Boolean = !raw.isNullOrBlank() && timeTag.containsMatchIn(raw)

    /** Líneas ordenadas por tiempo; lista vacía si el texto no tiene marcas. */
    fun parse(raw: String?): List<LrcLine> {
        if (raw.isNullOrBlank()) return emptyList()
        val lines = mutableListOf<LrcLine>()
        for (line in raw.lineSequence()) {
            val tags = timeTag.findAll(line).toList()
            if (tags.isEmpty()) continue
            val text = line.replace(timeTag, "").trim()
            if (text.isEmpty()) continue
            for (tag in tags) {
                val minutes = tag.groupValues[1].toLongOrNull() ?: continue
                val seconds = tag.groupValues[2].toLongOrNull() ?: continue
                val fraction = tag.groupValues[3]
                    .takeIf { it.isNotEmpty() }
                    ?.let { it.padEnd(3, '0').take(3).toLongOrNull() }
                    ?: 0L
                lines += LrcLine(minutes * 60_000L + seconds * 1_000L + fraction, text)
            }
        }
        return lines.sortedBy { it.atMs }
    }
}
