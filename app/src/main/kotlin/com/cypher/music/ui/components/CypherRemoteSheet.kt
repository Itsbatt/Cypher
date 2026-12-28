package com.cypher.music.ui.components

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.cypher.music.playback.CypherConnectManager
import com.cypher.music.ui.theme.CypherLavender
import com.cypher.music.ui.theme.contrastingContentColor

/**
 * Cypher Remote (Control remoto de PC desde la app móvil).
 * Usa [CypherConnectManager] como única fuente de estado para estar sincronizado
 * con [CypherDeviceSheet] y el reproductor principal.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CypherRemoteSheet(
    accentColor: Color = CypherLavender,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val connectManager = remember { CypherConnectManager.getInstance(context) }

    val isConnected by connectManager.isConnected.collectAsStateWithLifecycle()
    val isScanning by connectManager.isScanning.collectAsStateWithLifecycle()
    val savedPcIp by connectManager.pcIp.collectAsStateWithLifecycle()
    val remoteState by connectManager.remotePlayerState.collectAsStateWithLifecycle()
    val volume by connectManager.remoteVolume.collectAsStateWithLifecycle()
    val queue by connectManager.remoteQueue.collectAsStateWithLifecycle()
    val queueIndex by connectManager.remoteQueueIndex.collectAsStateWithLifecycle()
    val remotePlaylists by connectManager.remotePlaylists.collectAsStateWithLifecycle()
    val shuffleOn by connectManager.remoteShuffle.collectAsStateWithLifecycle()
    val repeatMode by connectManager.remoteRepeat.collectAsStateWithLifecycle()

    // La cola y las listas llegan del PC al conectar; se piden también al abrir el mando.
    LaunchedEffect(isConnected) {
        if (isConnected) connectManager.refreshPlaylists()
    }
    var panel by remember { mutableStateOf(0) }

    var ipInput by remember(savedPcIp) { mutableStateOf(savedPcIp ?: "192.168.1.") }
    var isConnectingManual by remember { mutableStateOf(false) }
    // Mientras el dedo arrastra la barra se enseña esa posición; al soltar se pide al PC.
    val progress by connectManager.remoteProgress.collectAsStateWithLifecycle()
    var dragProgress by remember { mutableStateOf<Float?>(null) }

    val trackTitle = remoteState.currentTrack?.title ?: "Sin reproducción"
    val trackArtist = remoteState.currentTrack?.artist?.takeIf { it.isNotBlank() } ?: "Cypher PC"
    val trackArtwork = remoteState.currentTrack?.artworkUrl
    val isPlaying = remoteState.isPlaying

    val themePrefs = com.cypher.music.data.LocalThemePreferences.current
    val glassConfig = themePrefs.liquidGlassConfig
    val blurRadiusDp = if (glassConfig.isEnabled) (24f * glassConfig.distortionScale.coerceIn(0.6f, 1.8f)).dp else 0.dp

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = cypherSheetContainerColor(themePrefs, baseColor = Color(0xFF14101A)),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        ApplySheetWindowBlur(enabled = glassConfig.isEnabled, blurRadiusDp = blurRadiusDp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .cypherGlassSheetSurface(themePrefs)
                .padding(horizontal = 24.dp)
                .padding(top = 12.dp, bottom = 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Dns, contentDescription = null, tint = accentColor, modifier = Modifier.size(22.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Cypher Remote", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = "Cerrar", tint = Color.White.copy(alpha = 0.7f))
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Con un PC ya conocido se mantiene el mando en pantalla aunque una petición
            // tarde: antes la hoja volvía al formulario de conexión y parecía que la
            // conexión se había caído del todo.
            val showRemotePanel = isConnected || savedPcIp != null
            if (!showRemotePanel) {
                Text(
                    "Introduce la dirección IP de tu ordenador (la que muestra Cypher PC en Ajustes o en el código QR):",
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(16.dp))

                OutlinedTextField(
                    value = ipInput,
                    onValueChange = { ipInput = it },
                    label = { Text("IP de Cypher PC (ej. 192.168.1.50)") },
                    singleLine = true,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.White.copy(alpha = 0.05f),
                        unfocusedContainerColor = Color.White.copy(alpha = 0.05f),
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedLabelColor = accentColor,
                        focusedIndicatorColor = accentColor
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(18.dp))

                Button(
                    onClick = {
                        isConnectingManual = true
                        connectManager.connect(ipInput, activateRemote = true) { ok ->
                            isConnectingManual = false
                            if (ok) {
                                Toast.makeText(context, "¡Conectado con Cypher PC (${connectManager.cleanIp(ipInput)})!", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(
                                    context,
                                    "No se pudo conectar con ${connectManager.cleanIp(ipInput)}:8484. Verifica que Cypher PC esté abierto en la misma red Wi-Fi.",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    },
                    enabled = !isConnectingManual && !isScanning,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accentColor,
                        contentColor = accentColor.contrastingContentColor()
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Text(
                        if (isConnectingManual) "Conectando…" else "Conectar con PC",
                        color = accentColor.contrastingContentColor(),
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Button(
                    onClick = {
                        connectManager.autoScan(
                            onFound = { ip ->
                                connectManager.setRemoteActive(true)
                                Toast.makeText(context, "¡Conectado con Cypher PC ($ip)!", Toast.LENGTH_SHORT).show()
                            },
                            onNotFound = {
                                Toast.makeText(
                                    context,
                                    "No se encontró ningún Cypher PC activo en tu red Wi-Fi. Introduce la IP manualmente.",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        )
                    },
                    enabled = !isConnectingManual && !isScanning,
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.10f)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(44.dp)
                ) {
                    Text(
                        if (isScanning) "Buscando PC en Wi-Fi…" else "🔍 Buscar PC automáticamente en Wi-Fi",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            } else {
                if (!isConnected) {
                    Text(
                        "Sin respuesta del PC. Reintentando…",
                        color = Color(0xFFE0B05A),
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(bottom = 12.dp)
                    )
                }
                // Connected Remote Control Panel
                Box(
                    modifier = Modifier
                        .size(180.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color(0xFF221A2C)),
                    contentAlignment = Alignment.Center
                ) {
                    if (trackArtwork != null) {
                        AsyncImage(
                            model = trackArtwork,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.matchParentSize()
                        )
                    } else {
                        Icon(Icons.Filled.Dns, contentDescription = null, tint = accentColor, modifier = Modifier.size(54.dp))
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                Text(trackTitle, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                Spacer(modifier = Modifier.height(4.dp))
                Text(trackArtist, color = Color.White.copy(alpha = 0.65f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)

                Spacer(modifier = Modifier.height(14.dp))

                // Barra de progreso del PC: se puede buscar una posición desde el mando.
                Slider(
                    value = dragProgress ?: progress,
                    onValueChange = { dragProgress = it },
                    onValueChangeFinished = {
                        dragProgress?.let { connectManager.seek(it) }
                        dragProgress = null
                    },
                    colors = SliderDefaults.colors(
                        thumbColor = accentColor,
                        activeTrackColor = accentColor,
                        inactiveTrackColor = Color.White.copy(alpha = 0.18f)
                    ),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)
                )

                Spacer(modifier = Modifier.height(10.dp))

                // Playback Buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { connectManager.playPrevious() }, modifier = Modifier.size(52.dp)) {
                        Icon(Icons.Filled.SkipPrevious, "Anterior", tint = Color.White, modifier = Modifier.size(32.dp))
                    }
                    Spacer(modifier = Modifier.width(18.dp))
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(accentColor)
                            .clickable { connectManager.togglePlayPause() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            "Reproducir / Pausar",
                            tint = accentColor.contrastingContentColor(),
                            modifier = Modifier.size(36.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(18.dp))
                    IconButton(onClick = { connectManager.playNext() }, modifier = Modifier.size(52.dp)) {
                        Icon(Icons.Filled.SkipNext, "Siguiente", tint = Color.White, modifier = Modifier.size(32.dp))
                    }
                }

                Spacer(modifier = Modifier.height(26.dp))

                // Volume slider
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(12.dp))
                    Slider(
                        value = volume,
                        onValueChange = { connectManager.setVolume(it) },
                        colors = SliderDefaults.colors(
                            thumbColor = accentColor,
                            activeTrackColor = accentColor
                        ),
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                // ---- cola y listas del PC, con el móvil como mando
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PanelChip("Cola (${queue.size})", panel == 0, accentColor) { panel = 0 }
                    Spacer(modifier = Modifier.width(8.dp))
                    PanelChip("Listas (${remotePlaylists.size})", panel == 1, accentColor) { panel = 1 }
                    Spacer(modifier = Modifier.width(8.dp))
                    IconButton(onClick = { connectManager.toggleRemoteShuffle() }, modifier = Modifier.size(40.dp)) {
                        Icon(
                            Icons.Filled.Shuffle,
                            "Aleatorio",
                            tint = if (shuffleOn) accentColor else Color.White.copy(alpha = 0.5f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { connectManager.cycleRemoteRepeat() }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        Text(
                            when (repeatMode) { "ALL" -> "Repetir todo"; "ONE" -> "Repetir 1"; else -> "Sin repetir" },
                            color = if (repeatMode == "OFF") Color.White.copy(alpha = 0.5f) else accentColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                if (panel == 0) {
                    if (queue.isEmpty()) {
                        Text("La cola del PC está vacía", color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp)
                    } else {
                        LazyColumn(modifier = Modifier.fillMaxWidth().height(220.dp)) {
                            itemsIndexed(queue) { index, item ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { connectManager.playQueueIndex(index) }
                                        .background(
                                            if (index == queueIndex) accentColor.copy(alpha = 0.16f) else Color.Transparent
                                        )
                                        .padding(horizontal = 8.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "${index + 1}",
                                        color = Color.White.copy(alpha = 0.45f),
                                        fontSize = 11.sp,
                                        modifier = Modifier.width(24.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            item.title,
                                            color = if (index == queueIndex) accentColor else Color.White,
                                            fontSize = 13.sp,
                                            fontWeight = if (index == queueIndex) FontWeight.Bold else FontWeight.Normal,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            item.artist.ifBlank { "Cypher PC" },
                                            color = Color.White.copy(alpha = 0.55f),
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (index > 0) {
                                        IconButton(
                                            onClick = { connectManager.moveRemoteQueueItem(index, index - 1) },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(Icons.Filled.KeyboardArrowUp, "Subir en la cola", tint = Color.White.copy(alpha = 0.5f), modifier = Modifier.size(18.dp))
                                        }
                                    }
                                    if (index < queue.lastIndex) {
                                        IconButton(
                                            onClick = { connectManager.moveRemoteQueueItem(index, index + 1) },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(Icons.Filled.KeyboardArrowDown, "Bajar en la cola", tint = Color.White.copy(alpha = 0.5f), modifier = Modifier.size(18.dp))
                                        }
                                    }
                                    IconButton(onClick = { connectManager.removeQueueItem(index) }, modifier = Modifier.size(32.dp)) {
                                        Icon(Icons.Filled.Close, "Quitar de la cola", tint = Color.White.copy(alpha = 0.45f), modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                } else {
                    if (remotePlaylists.isEmpty()) {
                        Text("No hay listas en el PC", color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp)
                    } else {
                        LazyColumn(modifier = Modifier.fillMaxWidth().height(220.dp)) {
                            itemsIndexed(remotePlaylists) { _, playlist ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { connectManager.playPlaylistOnPc(playlist.id) }
                                        .padding(horizontal = 8.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.List, contentDescription = null, tint = accentColor, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        playlist.name,
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("${playlist.count} pistas", color = Color.White.copy(alpha = 0.45f), fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    "Desconectar",
                    color = Color(0xFFE06A6A),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable { connectManager.disconnect() }.padding(8.dp)
                )
            }
        }
    }
}

/** Pestaña pequeña para cambiar entre la cola y las listas del PC. */
@Composable
private fun PanelChip(label: String, selected: Boolean, accent: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp)
    ) {
        Text(
            label,
            color = if (selected) accent else Color.White.copy(alpha = 0.7f),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}
