package com.cypher.music.playback

import com.cypher.music.model.Track
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * Manages playback queue mutations, shuffle backup/restore, and repeat mode transitions.
 */
internal class PlaybackQueueController(
    private val state: MutableStateFlow<PlayerState>,
    private val onPlayTrack: (Track, List<Track>) -> Unit,
    private val onStopEmptyQueue: () -> Unit,
    private val onQueueMutated: () -> Unit
) {
    private var shuffleBackup: List<Track>? = null

    fun clearShuffleBackup() {
        shuffleBackup = null
    }

    fun toggleShuffle() {
        val nextShuffle = !state.value.isShuffle
        val q = state.value.queue
        val curTrack = state.value.currentTrack
        if (nextShuffle && q.size > 2 && curTrack != null) {
            shuffleBackup = q
            val remaining = q.filter { it.id != curTrack.id }.shuffled()
            val newQ = listOf(curTrack) + remaining
            state.update { it.copy(isShuffle = true, queue = newQ, queueIndex = 0) }
        } else if (!nextShuffle) {
            val backup = shuffleBackup
            shuffleBackup = null
            if (backup != null && backup.isNotEmpty()) {
                val restoredIndex = backup.indexOfFirst { it.id == curTrack?.id }.coerceAtLeast(0)
                state.update {
                    it.copy(isShuffle = false, queue = backup, queueIndex = restoredIndex)
                }
            } else {
                state.update { it.copy(isShuffle = false) }
            }
        } else {
            state.update { it.copy(isShuffle = nextShuffle) }
        }
        onQueueMutated()
    }

    fun toggleRepeat() {
        val nextMode = when (state.value.repeatMode) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
        state.update { it.copy(repeatMode = nextMode) }
        onQueueMutated()
    }

    fun isTrackInQueue(track: Track): Boolean =
        state.value.queue.any { it.id == track.id && it.sourceType == track.sourceType }

    fun enqueueNext(track: Track): Boolean {
        if (isTrackInQueue(track)) return false
        val q = state.value.queue.toMutableList()
        val insertIdx = if (state.value.queueIndex >= 0) state.value.queueIndex + 1 else 0
        q.add(insertIdx.coerceAtMost(q.size), track)
        state.update { it.copy(queue = q) }
        onQueueMutated()
        return true
    }

    fun addToQueue(track: Track): Boolean {
        if (isTrackInQueue(track)) return false
        val q = state.value.queue.toMutableList()
        q.add(track)
        state.update { it.copy(queue = q) }
        onQueueMutated()
        return true
    }

    fun clearQueue() {
        val current = state.value.currentTrack
        val remaining = if (current != null) listOf(current) else emptyList()
        state.update {
            it.copy(queue = remaining, queueIndex = if (remaining.isEmpty()) -1 else 0)
        }
        onQueueMutated()
    }

    fun removeFromQueue(index: Int) {
        val snapshot = state.value
        val q = snapshot.queue.toMutableList()
        if (index !in q.indices) return
        val wasCurrent = index == snapshot.queueIndex
        q.removeAt(index)
        if (wasCurrent) {
            if (q.isEmpty()) {
                state.update {
                    it.copy(queue = emptyList(), queueIndex = -1, isPlaying = false, isBuffering = false)
                }
                onStopEmptyQueue()
                onQueueMutated()
                return
            }
            val nextIndex = index.coerceAtMost(q.size - 1)
            state.update { it.copy(queue = q, queueIndex = nextIndex) }
            onPlayTrack(q[nextIndex], q)
            return
        }
        val newIdx = if (index < snapshot.queueIndex) snapshot.queueIndex - 1 else snapshot.queueIndex
        state.update {
            it.copy(queue = q, queueIndex = newIdx.coerceIn(-1, (q.size - 1).coerceAtLeast(-1)))
        }
        onQueueMutated()
    }

    fun moveQueueItem(from: Int, to: Int) {
        val q = state.value.queue.toMutableList()
        if (from !in q.indices || to !in q.indices || from == to) return
        val moved = q.removeAt(from)
        q.add(to, moved)
        val current = state.value.queueIndex
        val newIndex = when {
            current == from -> to
            from < current && to >= current -> current - 1
            from > current && to <= current -> current + 1
            else -> current
        }
        state.update { it.copy(queue = q, queueIndex = newIndex.coerceIn(0, (q.size - 1).coerceAtLeast(0))) }
        onQueueMutated()
    }

    fun jumpToQueueIndex(index: Int) {
        val q = state.value.queue
        if (index in q.indices) {
            onPlayTrack(q[index], q)
        }
    }
}
