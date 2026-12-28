package com.cypher.music.playback

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.cypher.music.model.Track

/**
 * Bridges Media3's MediaLibrarySession to whichever engine currently owns audio
 * (ExoPlayer for local/direct streams, or the WebView IFrame player for YouTube).
 */
@OptIn(UnstableApi::class)
internal class CypherForwardingPlayer(
    exoPlayer: ExoPlayer,
    private val getState: () -> PlayerState,
    private val isExoOwningAudio: () -> Boolean,
    private val getPlaybackPositionMs: () -> Long,
    private val hasPendingRestore: () -> Boolean,
    private val onSeekToFraction: (Float) -> Unit,
    private val onPlayNext: () -> Unit,
    private val onPlayPrevious: () -> Unit,
    private val onTogglePlayPause: () -> Unit,
    private val onJumpToQueueIndex: (Int) -> Unit = {}
) : ForwardingPlayer(exoPlayer) {

    private fun trackToMediaItem(t: Track): MediaItem = MediaItem.Builder()
        .setMediaId(t.id)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(t.title)
                .setArtist(t.artist)
                .setAlbumTitle(t.album)
                .setArtworkUri(t.artworkUrl?.takeIf { it.isNotBlank() }?.let(Uri::parse))
                .setIsBrowsable(false)
                .setIsPlayable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                .build()
        )
        .build()

    override fun getCurrentTimeline(): Timeline {
        val cur = getState()
        val queue = cur.queue
        if (queue.size <= 1 || cur.queueIndex !in queue.indices) return super.getCurrentTimeline()
        return QueueTimeline(queue.map(::trackToMediaItem), queue.map { it.durationMs })
    }

    override fun getCurrentMediaItemIndex(): Int {
        val cur = getState()
        return if (cur.queue.size > 1 && cur.queueIndex in cur.queue.indices) {
            cur.queueIndex
        } else {
            super.getCurrentMediaItemIndex()
        }
    }

    override fun getCurrentPeriodIndex(): Int {
        val cur = getState()
        return if (cur.queue.size > 1 && cur.queueIndex in cur.queue.indices) {
            cur.queueIndex
        } else {
            super.getCurrentPeriodIndex()
        }
    }

    override fun getCurrentMediaItem(): MediaItem? {
        val cur = getState()
        return if (cur.queue.size > 1 && cur.queueIndex in cur.queue.indices) {
            trackToMediaItem(cur.queue[cur.queueIndex])
        } else {
            super.getCurrentMediaItem()
        }
    }

    override fun getMediaMetadata(): MediaMetadata {
        val cur = getState()
        return if (cur.queue.size > 1 && cur.queueIndex in cur.queue.indices) {
            trackToMediaItem(cur.queue[cur.queueIndex]).mediaMetadata
        } else {
            super.getMediaMetadata()
        }
    }

    override fun getMediaItemCount(): Int {
        val cur = getState()
        return if (cur.queue.size > 1 && cur.queueIndex in cur.queue.indices) {
            cur.queue.size
        } else {
            super.getMediaItemCount()
        }
    }

    override fun getMediaItemAt(index: Int): MediaItem {
        val cur = getState()
        return if (cur.queue.size > 1 && cur.queueIndex in cur.queue.indices && index in cur.queue.indices) {
            trackToMediaItem(cur.queue[index])
        } else {
            super.getMediaItemAt(index)
        }
    }

    override fun hasNextMediaItem(): Boolean {
        val cur = getState()
        return if (cur.queue.isNotEmpty()) {
            cur.queueIndex < cur.queue.lastIndex || cur.repeatMode == RepeatMode.ALL
        } else {
            super.hasNextMediaItem()
        }
    }

    override fun hasPreviousMediaItem(): Boolean {
        val cur = getState()
        return if (cur.queue.isNotEmpty()) {
            cur.queueIndex > 0 || cur.repeatMode == RepeatMode.ALL
        } else {
            super.hasPreviousMediaItem()
        }
    }

    override fun getDuration(): Long {
        val cur = getState()
        return if (cur.currentTrack != null && !isExoOwningAudio()) {
            if (cur.durationMs > 0L) cur.durationMs else C.TIME_UNSET
        } else {
            super.getDuration()
        }
    }

    override fun getCurrentPosition(): Long {
        val cur = getState()
        return if (cur.currentTrack != null && !isExoOwningAudio()) {
            getPlaybackPositionMs().coerceAtLeast(0L)
        } else {
            super.getCurrentPosition()
        }
    }

    override fun isPlaying(): Boolean {
        val cur = getState()
        return if (cur.currentTrack != null && !isExoOwningAudio()) {
            cur.isPlaying
        } else {
            super.isPlaying()
        }
    }

    override fun getPlaybackState(): Int {
        val cur = getState()
        return if (cur.currentTrack != null && !isExoOwningAudio()) {
            if (cur.isBuffering) Player.STATE_BUFFERING else Player.STATE_READY
        } else {
            super.getPlaybackState()
        }
    }

    override fun getPlayWhenReady(): Boolean {
        val cur = getState()
        return if (cur.currentTrack != null && !isExoOwningAudio()) {
            cur.isPlaying
        } else {
            super.getPlayWhenReady()
        }
    }

    override fun isCommandAvailable(command: Int): Boolean {
        return when (command) {
            Player.COMMAND_SEEK_TO_NEXT,
            Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_PREVIOUS,
            Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
            Player.COMMAND_PLAY_PAUSE -> true
            else -> super.isCommandAvailable(command)
        }
    }

    override fun getAvailableCommands(): Player.Commands {
        return super.getAvailableCommands().buildUpon()
            .add(Player.COMMAND_SEEK_TO_NEXT)
            .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
            .add(Player.COMMAND_SEEK_TO_PREVIOUS)
            .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
            .add(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
            .add(Player.COMMAND_PLAY_PAUSE)
            .build()
    }

    override fun seekTo(positionMs: Long) {
        val cur = getState()
        if (cur.currentTrack != null && !isExoOwningAudio()) {
            val fraction = if (cur.durationMs > 0) positionMs.toFloat() / cur.durationMs else 0f
            onSeekToFraction(fraction)
        } else {
            super.seekTo(positionMs)
        }
    }

    override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
        val cur = getState()
        if (cur.queue.size > 1 && mediaItemIndex in cur.queue.indices && mediaItemIndex != cur.queueIndex) {
            onJumpToQueueIndex(mediaItemIndex)
            return
        }
        if (cur.currentTrack != null && !isExoOwningAudio()) {
            val fraction = if (cur.durationMs > 0) positionMs.toFloat() / cur.durationMs else 0f
            onSeekToFraction(fraction)
        } else {
            super.seekTo(mediaItemIndex, positionMs)
        }
    }

    override fun setPlayWhenReady(playWhenReady: Boolean) {
        if (playWhenReady) {
            play()
        } else {
            pause()
        }
    }

    override fun setMediaItems(mediaItems: MutableList<MediaItem>, resetPosition: Boolean) {
        if (shouldIgnoreExternalMediaItems(mediaItems)) return
        super.setMediaItems(mediaItems, resetPosition)
    }

    override fun setMediaItems(
        mediaItems: MutableList<MediaItem>,
        startIndex: Int,
        startPositionMs: Long
    ) {
        if (shouldIgnoreExternalMediaItems(mediaItems)) return
        super.setMediaItems(mediaItems, startIndex, startPositionMs)
    }

    private fun shouldIgnoreExternalMediaItems(mediaItems: List<MediaItem>): Boolean {
        if (mediaItems.isEmpty()) return false
        return mediaItems.any { item ->
            val uri = item.localConfiguration?.uri
            uri == null || uri.scheme == "cypher"
        }
    }

    override fun seekToNext() {
        onPlayNext()
    }

    override fun seekToNextMediaItem() {
        onPlayNext()
    }

    override fun seekToPrevious() {
        onPlayPrevious()
    }

    override fun seekToPreviousMediaItem() {
        onPlayPrevious()
    }

    override fun play() {
        if (hasPendingRestore()) {
            onTogglePlayPause()
            return
        }
        val cur = getState()
        if (cur.currentTrack != null && !isExoOwningAudio()) {
            if (!cur.isPlaying) onTogglePlayPause()
        } else {
            super.play()
        }
    }

    override fun pause() {
        val cur = getState()
        if (cur.currentTrack != null && !isExoOwningAudio()) {
            if (cur.isPlaying) onTogglePlayPause()
        } else {
            super.pause()
        }
    }

    private class QueueTimeline(
        private val items: List<MediaItem>,
        private val durationsMs: List<Long>
    ) : Timeline() {
        override fun getWindowCount(): Int = items.size

        override fun getWindow(windowIndex: Int, window: Window, defaultPositionProjectionUs: Long): Window {
            val item = items[windowIndex]
            val durMs = durationsMs.getOrElse(windowIndex) { 0L }
            return window.set(
                item.mediaId,
                item,
                null,
                C.TIME_UNSET,
                C.TIME_UNSET,
                C.TIME_UNSET,
                true,
                false,
                null,
                0L,
                if (durMs > 0L) durMs * 1000L else C.TIME_UNSET,
                windowIndex,
                windowIndex,
                0L
            )
        }

        override fun getPeriodCount(): Int = items.size

        override fun getPeriod(periodIndex: Int, period: Period, setIds: Boolean): Period {
            val id = if (setIds) items[periodIndex].mediaId else null
            val durMs = durationsMs.getOrElse(periodIndex) { 0L }
            return period.set(
                id,
                id,
                periodIndex,
                if (durMs > 0L) durMs * 1000L else C.TIME_UNSET,
                0L
            )
        }

        override fun getIndexOfPeriod(uid: Any): Int = items.indexOfFirst { it.mediaId == uid }

        override fun getUidOfPeriod(periodIndex: Int): Any = items[periodIndex].mediaId
    }
}
