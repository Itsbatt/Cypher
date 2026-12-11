package com.cypher.shared.stats

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StatsSyncTest {

    private fun row(durationMs: Long, plays: Int, trackKey: String = "yt:abc12345678") = ListeningRow(
        device = "movil",
        day = "2026-12-01",
        trackKey = trackKey,
        title = "Septiembre",
        artist = "Natos",
        listenDurationMs = durationMs,
        playCount = plays
    )

    @Test
    fun `la primera vez se suma todo lo que trae el otro equipo`() {
        val delta = StatsSync.deltaFor(row(54 * 3_600_000L, 30), known = null)
        assertEquals(54 * 3_600_000L, delta.listenDurationMs)
        assertEquals(30, delta.playCount)
    }

    @Test
    fun `la segunda vez solo se suma lo nuevo`() {
        val known = KnownTotals(54 * 3_600_000L, 30)
        val delta = StatsSync.deltaFor(row(56 * 3_600_000L, 32), known)
        assertEquals(2 * 3_600_000L, delta.listenDurationMs)
        assertEquals(2, delta.playCount)
    }

    @Test
    fun `sin escucha nueva no hay nada que sumar`() {
        val known = KnownTotals(54 * 3_600_000L, 30)
        assertTrue(StatsSync.deltaFor(row(54 * 3_600_000L, 30), known).isEmpty)
    }

    @Test
    fun `un contador que baja no resta`() {
        val known = KnownTotals(10_000L, 5)
        val delta = StatsSync.deltaFor(row(2_000L, 1), known)
        assertEquals(0L, delta.listenDurationMs)
        assertEquals(0, delta.playCount)
    }

    @Test
    fun `la clave de cancion usa el video de youtube`() {
        assertEquals("yt:9GCyD6HexgM", StatsSync.trackKey("yt:9GCyD6HexgM", "Bajo La Piel", "Milo J"))
        assertEquals("yt:9GCyD6HexgM", StatsSync.trackKey("yt_9GCyD6HexgM", "Bajo La Piel", "Milo J"))
    }

    @Test
    fun `la clave de cancion usa titulo y artista cuando es local`() {
        assertEquals(
            "txt:bajo la piel|milo j",
            StatsSync.trackKey("file-12", "Bajo La Piel", "Milo  J")
        )
    }

    @Test
    fun `la clave no depende del dispositivo`() {
        val a = StatsSync.key("movil", "2026-12-01", "yt:abc")
        val b = StatsSync.key("pc", "2026-12-01", "yt:abc")
        assertTrue(a != b)
    }
}
