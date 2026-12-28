package com.cypher.music.data

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SearchTextMatcherAndAutoBackupTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `matches ignores Spanish accents and casing`() {
        assertTrue(SearchTextMatcher.matches("Música Electrónica", "musica"))
        assertTrue(SearchTextMatcher.matches("José Núñez", "jose nunez"))
        assertTrue(SearchTextMatcher.matchesAny("cancion", "Otro", "Canción Nueva"))
        assertFalse(SearchTextMatcher.matches("Rock Clásico", "jazz"))
    }

    @Test
    fun `rotateBackups keeps only newest N cypherpack files`() {
        val dir = tmp.newFolder("backups")
        val names = listOf(
            "cypher-auto-2026-12-01.cypherpack",
            "cypher-auto-2026-12-08.cypherpack",
            "cypher-auto-2026-12-15.cypherpack",
            "cypher-auto-2026-12-22.cypherpack",
            "cypher-auto-2026-12-26.cypherpack"
        )
        names.forEachIndexed { idx, name ->
            val f = File(dir, name)
            f.writeText("dummy")
            f.setLastModified(1_700_000_000_000L + idx * 86_400_000L)
        }

        AutoBackupManager.rotateBackups(dir, keep = 3)

        val remaining = dir.listFiles()?.map { it.name }?.sorted().orEmpty()
        assertEquals(
            listOf(
                "cypher-auto-2026-12-15.cypherpack",
                "cypher-auto-2026-12-22.cypherpack",
                "cypher-auto-2026-12-26.cypherpack"
            ),
            remaining
        )
    }
}
