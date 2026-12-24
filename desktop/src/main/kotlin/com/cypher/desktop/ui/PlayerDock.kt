package com.cypher.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cypher.desktop.app.AppState
import com.cypher.desktop.app.UiState
import com.cypher.desktop.player.PlaybackState
import com.cypher.desktop.ui.glass.cypherGlass

@Composable
internal fun FloatingPlayer(
    playback: PlaybackState,
    ui: UiState,
    accent: Color,
    state: AppState,
    modifier: Modifier = Modifier,
    queueEndPadding: Dp = 316.dp
) {
    val controllingPhone = ui.isControllingPhone
    val connectHighlight = remember(accent) { accent.vividConnectAccent() }
    val phone = ui.connectedPhone
    val repeat = if (controllingPhone && phone != null) phone.repeat else ui.data.preferences.repeat
    val shuffleOn = if (controllingPhone && phone != null) phone.shuffle else ui.data.preferences.shuffle
    val isPlayingNow = if (controllingPhone && phone != null) phone.playing else playback.playing
    val positionMsNow = if (controllingPhone && phone != null) phone.positionMs else playback.positionMs
    val durationMsNow = if (controllingPhone && phone != null) phone.durationMs else playback.durationMs
    val volumeNow = if (controllingPhone && phone != null) phone.volume else playback.volume
    val hasActiveTrack = if (controllingPhone && phone != null) phone.title.isNotBlank() else playback.track != null
    var queueOpen by remember { mutableStateOf(false) }
    val currentView = if (controllingPhone && phone != null && phone.title.isNotBlank()) {
        TrackView(
            id = phone.videoId?.let { "yt:$it" } ?: "phone_current",
            title = phone.title,
            artist = phone.artist.ifBlank { phone.deviceName },
            album = phone.album,
            durationMs = phone.durationMs,
            artwork = phone.artwork
        )
    } else {
        playback.track?.let { track ->
            viewOf(ui.data, track.id) ?: TrackView(track.id, track.title, track.artist, track.album, track.durationMs, track.artwork)
        }
    }

    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(84.dp)
                .background(CypherColors.Surface, RoundedCornerShape(22.dp))
                .cypherGlass(accent, cornerRadiusDp = 22f, opacity = 1f, density = 1f, strength = 0f)
                .border(
                    width = if (controllingPhone) 1.dp else 0.dp,
                    color = if (controllingPhone) connectHighlight.copy(alpha = 0.45f) else Color.Transparent,
                    shape = RoundedCornerShape(22.dp)
                )
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {}
                .padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                Modifier
                    .weight(0.28f)
                    .widthIn(min = 120.dp, max = 300.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(enabled = !controllingPhone && playback.track != null) { state.expandPlayer() }
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Artwork(currentView, 50, accent)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        currentView?.title ?: if (controllingPhone) "Sin reproducción en móvil" else "Nada en reproducción",
                        color = CypherColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        currentView?.artist ?: if (controllingPhone) (phone?.deviceName ?: "Cypher Móvil") else "Elige una pista de tu biblioteca",
                        color = CypherColors.TextTertiary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    if (controllingPhone && phone != null) {
                        Text(
                            "Escuchando en ${phone.deviceName.ifBlank { "Cypher Móvil" }}",
                            color = connectHighlight,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable { state.openConnectServerDialog() }
                        )
                    } else {
                        val status = playback.error ?: if (ui.onlineBusy) ui.onlineStatus else null
                        status?.let {
                            Text(
                                it,
                                color = if (playback.error != null) CypherColors.Danger else CypherColors.TextTertiary,
                                fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                if (!controllingPhone) {
                    playback.track?.let { playing ->
                        val isFav = playing.id in ui.data.favorites
                        Spacer(Modifier.width(4.dp))
                        IconButton(
                            onClick = { state.toggleFavorite(playing.id) },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                if (isFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                if (isFav) "Quitar de favoritos" else "Añadir a favoritos",
                                tint = if (isFav) accent else CypherColors.TextTertiary,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                }
            }
            Column(Modifier.weight(0.44f).padding(horizontal = 12.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = state::toggleShuffle) {
                        Icon(
                            Lucide.Shuffle, "Aleatorio",
                            tint = if (shuffleOn) accent else CypherColors.TextTertiary,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                    IconButton(onClick = state::playPrevious) {
                        Icon(Lucide.SkipBack, "Anterior", tint = CypherColors.TextSecondary, modifier = Modifier.size(20.dp))
                    }
                    IconButton(onClick = state::togglePlayback) {
                        Box(Modifier.size(38.dp).background(accent, CircleShape), contentAlignment = Alignment.Center) {
                            Icon(
                                if (isPlayingNow) Lucide.Pause else Lucide.Play,
                                "Reproducir o pausar", tint = Color(0xFF14101A),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    IconButton(onClick = { state.playNext() }) {
                        Icon(Lucide.SkipForward, "Siguiente", tint = CypherColors.TextSecondary, modifier = Modifier.size(20.dp))
                    }
                    IconButton(onClick = state::cycleRepeat) {
                        Icon(
                            if (repeat == "ONE") Lucide.RepeatOne else Lucide.Repeat,
                            if (repeat == "OFF") "Repetición desactivada" else "Repetición ${if (repeat == "ONE") "una" else "toda la cola"}",
                            tint = if (repeat == "OFF") CypherColors.TextTertiary else accent,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(formatTime(positionMsNow), color = CypherColors.TextTertiary, fontSize = 10.sp)
                    Box(Modifier.weight(1f).widthIn(max = 400.dp).padding(horizontal = 10.dp)) {
                        SlimSlider(
                            value = if (durationMsNow > 0) (positionMsNow.toFloat() / durationMsNow).coerceIn(0f, 1f) else 0f,
                            onValueChange = state::seek,
                            color = if (controllingPhone) connectHighlight else accent,
                            enabled = hasActiveTrack,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Text(formatTime(durationMsNow), color = CypherColors.TextTertiary, fontSize = 10.sp)
                }
            }
            Row(
                Modifier.weight(0.28f).widthIn(min = 175.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { state.openConnectServerDialog() },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        Icons.Rounded.Smartphone,
                        if (controllingPhone) "Controlando móvil · Cypher Connect" else "Dispositivos Cypher Connect",
                        tint = when {
                            controllingPhone -> connectHighlight
                            ui.isPhoneConnected -> accent
                            else -> CypherColors.TextSecondary
                        },
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(
                    onClick = { queueOpen = !queueOpen },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        Lucide.ListMusic,
                        if (queueOpen) "Cerrar la cola" else "Cola de reproducción",
                        tint = if (queueOpen) accent else CypherColors.TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(
                    onClick = { state.setFullscreenKaraoke(!ui.fullscreenKaraoke) },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        Icons.Rounded.OpenInFull,
                        "Pantalla completa (F11)",
                        tint = if (ui.fullscreenKaraoke) accent else CypherColors.TextSecondary,
                        modifier = Modifier.size(17.dp)
                    )
                }
                IconButton(onClick = state::toggleMute, modifier = Modifier.size(30.dp)) {
                    Icon(Lucide.Volume, "Silenciar (M)", tint = if (volumeNow <= 0.001f) accent else CypherColors.TextTertiary, modifier = Modifier.size(16.dp))
                }
                Box(Modifier.widthIn(min = 64.dp, max = 96.dp).weight(1f, fill = false).padding(start = 4.dp, end = 4.dp)) {
                    SlimSlider(
                        value = volumeNow,
                        onValueChange = state::setVolume,
                        color = if (controllingPhone) connectHighlight else accent
                    )
                }
            }
        }

        if (queueOpen) {
            if (controllingPhone && phone != null) {
                val startIdx = phone.queueIndex.coerceAtLeast(0)
                val pendingPhone = phone.queue.mapIndexed { idx, item -> idx to item }.drop(startIdx).take(12)
                Column(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(start = 16.dp, end = queueEndPadding, bottom = 104.dp)
                        .widthIn(max = 320.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .cypherGlass(accent = accent, cornerRadiusDp = 16f, opacity = 0.74f, density = 0.60f, strength = 0.95f)
                        .border(1.dp, connectHighlight.copy(alpha = 0.30f), RoundedCornerShape(16.dp))
                        .padding(vertical = 10.dp)
                ) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "COLA DEL MÓVIL · ${pendingPhone.size}",
                            color = connectHighlight,
                            fontSize = 10.sp,
                            letterSpacing = 1.2.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        if (phone.queue.isNotEmpty()) {
                            Text(
                                "Vaciar",
                                color = accent,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { state.clearQueue() }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                        }
                        IconButton(onClick = { queueOpen = false }, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Rounded.Close, "Cerrar la cola", tint = CypherColors.TextTertiary, modifier = Modifier.size(14.dp))
                        }
                    }
                    if (pendingPhone.isEmpty()) {
                        Text("La cola del móvil está vacía", color = CypherColors.TextSecondary, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                    } else {
                        pendingPhone.forEach { (idx, item) ->
                            val view = TrackView(item.id, item.title, item.artist, "", item.durationMs, item.artwork)
                            Row(
                                Modifier.fillMaxWidth()
                                    .clickable {
                                        state.playPhoneQueueIndex(idx)
                                        queueOpen = false
                                    }
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Artwork(view, 28, accent)
                                Spacer(Modifier.width(9.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(view.title, color = CypherColors.TextPrimary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(view.artist.ifBlank { phone.deviceName }, color = CypherColors.TextTertiary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                if (idx == phone.queueIndex) {
                                    Icon(Icons.Rounded.Equalizer, null, tint = connectHighlight, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                }
                                IconButton(
                                    onClick = { state.removeFromQueue(idx) },
                                    modifier = Modifier.size(22.dp)
                                ) {
                                    Icon(Icons.Rounded.Close, "Quitar de la cola", tint = CypherColors.TextTertiary, modifier = Modifier.size(12.dp))
                                }
                            }
                        }
                    }
                }
            } else {
                val startIdx = ui.queueIndex.coerceAtLeast(0)
                val pending = ui.queue.mapIndexed { idx, id -> idx to id }.drop(startIdx).take(12)
                Column(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(start = 16.dp, end = queueEndPadding, bottom = 104.dp)
                        .widthIn(max = 320.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .cypherGlass(accent = accent, cornerRadiusDp = 16f, opacity = 0.74f, density = 0.60f, strength = 0.95f)
                        .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(16.dp))
                        .padding(vertical = 10.dp)
                ) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("COLA · ${pending.size}", color = CypherColors.TextTertiary, fontSize = 10.sp, letterSpacing = 1.2.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        if (ui.queue.isNotEmpty()) {
                            Text(
                                "Vaciar",
                                color = accent,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { state.clearQueue() }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                        }
                        IconButton(onClick = { queueOpen = false }, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Rounded.Close, "Cerrar la cola", tint = CypherColors.TextTertiary, modifier = Modifier.size(14.dp))
                        }
                    }
                    if (pending.isEmpty()) {
                        Text("La cola está vacía", color = CypherColors.TextSecondary, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                    } else {
                        pending.forEach { (idx, id) ->
                            val view = viewOf(ui.data, id)
                            if (view != null) {
                                Row(
                                    Modifier.fillMaxWidth()
                                        .clickable {
                                            state.playQueue(ui.queue, idx)
                                            queueOpen = false
                                        }
                                        .padding(horizontal = 12.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Artwork(view, 28, accent)
                                    Spacer(Modifier.width(9.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(view.title, color = CypherColors.TextPrimary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(view.artist, color = CypherColors.TextTertiary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    if (id == playback.track?.id) {
                                        Icon(Icons.Rounded.Equalizer, null, tint = accent, modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(4.dp))
                                    }
                                    IconButton(
                                        onClick = { state.removeFromQueue(idx) },
                                        modifier = Modifier.size(22.dp)
                                    ) {
                                        Icon(Icons.Rounded.Close, "Quitar de la cola", tint = CypherColors.TextTertiary, modifier = Modifier.size(12.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
