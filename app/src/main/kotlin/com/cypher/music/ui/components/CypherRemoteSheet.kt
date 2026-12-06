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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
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
import androidx.compose.runtime.collectAsState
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

    val isConnected by connectManager.isConnected.collectAsState()
    val isScanning by connectManager.isScanning.collectAsState()
    val savedPcIp by connectManager.pcIp.collectAsState()
    val remoteState by connectManager.remotePlayerState.collectAsState()
    val volume by connectManager.remoteVolume.collectAsState()

    var ipInput by remember(savedPcIp) { mutableStateOf(savedPcIp ?: "192.168.1.") }
    var isConnectingManual by remember { mutableStateOf(false) }

    val trackTitle = remoteState.currentTrack?.title ?: "Sin reproducción"
    val trackArtist = remoteState.currentTrack?.artist?.takeIf { it.isNotBlank() } ?: "Cypher PC"
    val trackArtwork = remoteState.currentTrack?.artworkUrl
    val isPlaying = remoteState.isPlaying

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF14101A)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 36.dp),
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

            if (!isConnected) {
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
                    colors = ButtonDefaults.buttonColors(containerColor = accentColor),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Text(
                        if (isConnectingManual) "Conectando…" else "Conectar con PC",
                        color = Color(0xFF14101A),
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

                Spacer(modifier = Modifier.height(24.dp))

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
                            tint = Color(0xFF14101A),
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
