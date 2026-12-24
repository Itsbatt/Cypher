package com.cypher.desktop

import com.cypher.desktop.core.PlaybackSessionStore
import com.cypher.desktop.core.SavedOnlineHit
import com.cypher.desktop.core.SavedPlaybackSession
import com.cypher.desktop.core.Track
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PlaybackSessionStoreTest {

    @Test
    fun `save and load preserve active track, local queue, online queue and position`() {
        val tempDir = Files.createTempDirectory("cypher-session-test").toFile()
        val file = File(tempDir, "playback-session.json")
        try {
            val track = Track(
                id = "yt:abc123",
                title = "Nightcall",
                artist = "Kavinsky",
                album = "OutRun",
                durationMs = 258_000L,
                path = "C:/Music/nightcall.m4a"
            )
            val session = SavedPlaybackSession(
                track = track,
                queue = listOf("yt:abc123", "t2", "t3"),
                queueIndex = 0,
                onlineQueue = listOf(SavedOnlineHit("abc123", "Nightcall", "Kavinsky", 258_000L)),
                onlineIndex = 0,
                onlineListName = "Synthwave",
                positionMs = 94_500L,
                durationMs = 258_000L,
                savedAt = 123456789L
            )
            PlaybackSessionStore.save(session, file)

            val loaded = PlaybackSessionStore.load(file)
            assertNotNull(loaded)
            assertEquals("Nightcall", loaded.track?.title)
            assertEquals(listOf("yt:abc123", "t2", "t3"), loaded.queue)
            assertEquals(0, loaded.queueIndex)
            assertEquals(94_500L, loaded.positionMs)
            assertEquals("Synthwave", loaded.onlineListName)

            PlaybackSessionStore.clear(file)
            assertNull(PlaybackSessionStore.load(file))
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
