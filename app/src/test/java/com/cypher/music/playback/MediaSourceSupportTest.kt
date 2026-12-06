package com.cypher.music.playback

import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.source.MediaSource
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaSourceSupportTest {

    @Test
    fun `hls media source factory is present for reflective lookup`() {
        val clazz = Class.forName("androidx.media3.exoplayer.hls.HlsMediaSource\$Factory")
        assertTrue(MediaSource.Factory::class.java.isAssignableFrom(clazz))
        assertNotNull(clazz.getConstructor(DataSource.Factory::class.java))
    }

    @Test
    fun `dash media source factory is present for reflective lookup`() {
        val clazz = Class.forName("androidx.media3.exoplayer.dash.DashMediaSource\$Factory")
        assertTrue(MediaSource.Factory::class.java.isAssignableFrom(clazz))
        assertNotNull(clazz.getConstructor(DataSource.Factory::class.java))
    }
}
