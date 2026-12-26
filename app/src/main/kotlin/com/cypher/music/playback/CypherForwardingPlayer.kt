package com.cypher.music.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer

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
    private val onTogglePlayPause: () -> Unit
) : ForwardingPlayer(exoPlayer) {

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
}
