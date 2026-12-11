package com.cypher.shared.stats

import kotlinx.serialization.Serializable

/**
 * Una fila de escucha de un día, tal como viaja entre el móvil y el PC.
 *
 * [device] dice qué equipo escuchó esas horas. Así el mismo día puede traer la fila del PC
 * y la del móvil sin que se pisen.
 */
@Serializable
data class ListeningRow(
    val device: String,
    val day: String,
    val trackKey: String,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val artworkUrl: String? = null,
    val listenDurationMs: Long = 0,
    val playCount: Int = 0,
    val lastListenedAt: Long = 0
)

/** Lo último que sabíamos de ese dispositivo para esa fila. */
@Serializable
data class KnownTotals(val listenDurationMs: Long, val playCount: Int)

/** Lo que falta por sumar. Vacío cuando el otro equipo no escuchó nada nuevo. */
data class Delta(val listenDurationMs: Long, val playCount: Int) {
    val isEmpty: Boolean get() = listenDurationMs <= 0 && playCount <= 0
}

/**
 * Reglas del intercambio de estadísticas entre dispositivos.
 *
 * El problema: cada equipo lleva su propio contador y no se puede sumar dos veces lo mismo.
 * La solución: cada equipo recuerda cuánto le había contado el otro la última vez, y suma
 * solo la diferencia. La primera vez no hay referencia, así que se suma todo lo que trae:
 * son horas que este equipo nunca tuvo.
 */
object StatsSync {

    /** Clave estable entre dispositivos: dispositivo + día + canción. */
    fun key(device: String, day: String, trackKey: String): String = "$device|$day|$trackKey"

    fun deltaFor(row: ListeningRow, known: KnownTotals?): Delta = Delta(
        listenDurationMs = (row.listenDurationMs - (known?.listenDurationMs ?: 0L)).coerceAtLeast(0L),
        playCount = (row.playCount - (known?.playCount ?: 0)).coerceAtLeast(0)
    )

    /** Identidad de la canción: el vídeo de YouTube, o el título y el artista. */
    fun trackKey(trackId: String, title: String, artist: String): String {
        val id = trackId.trim()
        if (id.startsWith("yt:") || id.startsWith("yt_")) {
            val video = id.removePrefix("yt:").removePrefix("yt_").trim()
            if (video.isNotEmpty()) return "yt:$video"
        }
        return "txt:${normalize(title)}|${normalize(artist)}"
    }

    /** Minúsculas y sin signos, para que "Milo J" y "milo  j" sean la misma canción. */
    fun normalize(value: String): String {
        val builder = StringBuilder()
        for (char in value.lowercase().trim()) {
            when {
                char.isLetterOrDigit() -> builder.append(char)
                char == ' ' || char == '-' || char == '_' || char == '/' -> builder.append(' ')
            }
        }
        return builder.toString().split(' ').filter { it.isNotEmpty() }.joinToString(" ")
    }
}
