package com.cypher.shared.lyrics

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LrcParserTest {

    @Test
    fun `lee minutos segundos y fraccion`() {
        val lines = LrcParser.parse(
            """
            [00:00.00] Primera
            [01:05.50] Segunda
            [02:10.250] Tercera
            """.trimIndent()
        )
        assertEquals(listOf(0L, 65_500L, 130_250L), lines.map { it.atMs })
        assertEquals(listOf("Primera", "Segunda", "Tercera"), lines.map { it.text })
    }

    @Test
    fun `una marca alimenta varias lineas`() {
        val lines = LrcParser.parse("[00:12.00][00:48.00] estribillo")
        assertEquals(2, lines.size)
        assertEquals(12_000L, lines[0].atMs)
        assertEquals(48_000L, lines[1].atMs)
    }

    @Test
    fun `ignora lineas sin tiempo y las vacias`() {
        val lines = LrcParser.parse(
            """
            Cypher
            [00:03.00] Con tiempo

            """.trimIndent()
        )
        assertEquals(1, lines.size)
        assertEquals("Con tiempo", lines.single().text)
    }

    @Test
    fun `ordena por tiempo`() {
        val lines = LrcParser.parse("[00:20.00] B\n[00:10.00] A")
        assertEquals(listOf("A", "B"), lines.map { it.text })
    }

    @Test
    fun `detecta si esta sincronizado`() {
        assertTrue(LrcParser.isSynced("[00:10.00] texto"))
        assertFalse(LrcParser.isSynced("texto sin tiempos"))
        assertFalse(LrcParser.isSynced(null))
    }
}
