package com.cypher.music.playback

import android.net.Uri
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Reproductor de mentira que enseña lo que suena en Cypher PC.
 *
 * El error que cubre: con el mando activo el teléfono no tenía sesión de reproducción
 * (`state=NONE`), así que la notificación multimedia, la pantalla de bloqueo y los
 * botones de los auriculares no hacían nada. Ahora la sesión del teléfono apunta a este
 * reproductor y cada botón del sistema se convierte en una orden para el PC.
 */
@UnstableApi
class RemoteMediaPlayer(
    private val scope: CoroutineScope,
    private val connect: CypherConnectManager,
    looper: Looper = Looper.getMainLooper()
) : SimpleBasePlayer(looper) {

    private val audioAttributes = AudioAttributes.Builder()
        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
        .setUsage(C.USAGE_MEDIA)
        .build()

    init {
        // Cada sondeo del PC refresca la notificación y la pantalla de bloqueo.
        scope.launch {
            connect.remotePlayerState.collect { invalidateState() }
        }
    }

    override fun getState(): State {
        val snapshot = connect.remotePlayerState.value
        val queue = snapshot.queue

        val data = ArrayList<MediaItemData>(queue.size.coerceAtLeast(1))
        if (queue.isEmpty()) {
            data.add(
                MediaItemData.Builder("remote-empty")
                    .setMediaItem(
                        MediaItem.Builder()
                            .setMediaId("remote-empty")
                            .setMediaMetadata(
                                MediaMetadata.Builder()
                                    .setTitle("Cypher PC")
                                    .setArtist("Sin reproducción")
                                    .setIsPlayable(false)
                                    .setIsBrowsable(false)
                                    .build()
                            )
                            .build()
                    )
                    .build()
            )
        } else {
            queue.forEachIndexed { index, track ->
                val item = MediaItem.Builder()
                    .setMediaId("remote:$index:${track.id}")
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle(track.title)
                            .setArtist(track.artist)
                            .setArtworkUri(track.artworkUrl?.takeIf { it.isNotBlank() }?.let(Uri::parse))
                            .setIsPlayable(true)
                            .setIsBrowsable(false)
                            .build()
                    )
                    .build()
                data.add(
                    MediaItemData.Builder(item.mediaId)
                        .setMediaItem(item)
                        .setDurationUs(if (track.durationMs > 0L) track.durationMs * 1000L else C.TIME_UNSET)
                        .setIsSeekable(track.durationMs > 0L)
                        .build()
                )
            }
        }

        val index = if (queue.isEmpty()) 0 else snapshot.queueIndex.coerceIn(0, queue.lastIndex)

        val commands = Player.Commands.Builder()
            .addAll(
                Player.COMMAND_PLAY_PAUSE,
                Player.COMMAND_PREPARE,
                Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                Player.COMMAND_GET_TIMELINE,
                Player.COMMAND_GET_METADATA,
                Player.COMMAND_GET_AUDIO_ATTRIBUTES,
                Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_NEXT,
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_PREVIOUS,
                Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                Player.COMMAND_SEEK_BACK,
                Player.COMMAND_SEEK_FORWARD
            )
            .build()

        return State.Builder()
            .setAvailableCommands(commands)
            .setPlaybackState(if (snapshot.currentTrack == null) Player.STATE_IDLE else Player.STATE_READY)
            .setPlayWhenReady(
                snapshot.isPlaying,
                Player.PLAY_WHEN_READY_CHANGE_REASON_REMOTE
            )
            .setAudioAttributes(audioAttributes)
            .setVolume(1f)
            .setSeekBackIncrementMs(10_000L)
            .setSeekForwardIncrementMs(10_000L)
            .setPlaylist(data)
            .setCurrentMediaItemIndex(index)
            .setContentPositionMs(snapshot.currentPositionMs.coerceAtLeast(0L))
            .build()
    }

    /** Botón de play/pausa de la notificación, los auriculares o la pantalla de bloqueo. */
    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        if (playWhenReady) connect.playIfPaused() else connect.pauseIfPlaying()
        return Futures.immediateVoidFuture()
    }

    /**
     * Mover las ruedas del coche o pulsar «siguiente» cambia de elemento; arrastrar la
     * barra de la notificación pide una posición dentro de la canción actual.
     */
    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        val snapshot = connect.remotePlayerState.value
        val index = snapshot.queueIndex
        if (mediaItemIndex != index && mediaItemIndex in snapshot.queue.indices) {
            connect.playQueueIndex(mediaItemIndex)
        } else {
            val duration = snapshot.queue.getOrNull(index)?.durationMs
                ?: snapshot.currentTrack?.durationMs
                ?: 0L
            if (duration > 0L) connect.seek((positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f))
        }
        return Futures.immediateVoidFuture()
    }

    override fun handlePrepare(): ListenableFuture<*> = Futures.immediateVoidFuture()
}
