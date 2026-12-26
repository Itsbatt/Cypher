package com.cypher.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.cypher.desktop.app.AppState
import com.cypher.desktop.core.Storage
import com.cypher.desktop.ui.glass.cypherGlass
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

@Composable
fun TrackMetadataDialog(
    trackId: String,
    state: AppState,
    accent: Color,
    onDismiss: () -> Unit
) {
    val ui = state.state.value
    val data = ui.data
    val view = remember(trackId, data) { viewOf(data, trackId) }
    val existingLrc = remember(trackId, data) { data.lyrics.firstOrNull { it.trackId == trackId }?.lrc.orEmpty() }

    var title by remember(trackId) { mutableStateOf(view?.title.orEmpty()) }
    var artist by remember(trackId) { mutableStateOf(view?.artist.orEmpty()) }
    var album by remember(trackId) { mutableStateOf(view?.album.orEmpty()) }
    var artwork by remember(trackId) { mutableStateOf(view?.artwork ?: view?.artworkUrl.orEmpty()) }
    var lrcText by remember(trackId) { mutableStateOf(existingLrc) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        TextInputDismissContainer(modifier = Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.58f))
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.Center
        ) {
            Box(
                Modifier
                    .width(500.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .cypherGlass(accent = accent, cornerRadiusDp = 22f, opacity = 0.86f, density = 0.70f, strength = 0.90f)
                    .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(22.dp))
                    .clickable(enabled = false) {}
                    .padding(22.dp)
            ) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Edit, null, tint = accent, modifier = Modifier.size(19.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "Editar metadatos y letra",
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Rounded.Close, "Cerrar", tint = Color.White.copy(alpha = 0.7f))
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    val fieldColors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = accent,
                        unfocusedBorderColor = CypherColors.Border,
                        focusedTextColor = CypherColors.TextPrimary,
                        unfocusedTextColor = CypherColors.TextPrimary,
                        focusedLabelColor = accent,
                        unfocusedLabelColor = CypherColors.TextSecondary,
                        cursorColor = accent
                    )

                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Título") },
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth().trackTextInputFocus()
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = artist,
                        onValueChange = { artist = it },
                        label = { Text("Artista") },
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth().trackTextInputFocus()
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = album,
                        onValueChange = { album = it },
                        label = { Text("Álbum") },
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth().trackTextInputFocus()
                    )

                    Spacer(Modifier.height(12.dp))

                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = {
                                val fd = java.awt.FileDialog(null as java.awt.Frame?, "Elegir carátula", java.awt.FileDialog.LOAD)
                                fd.setFilenameFilter { _, name ->
                                    val low = name.lowercase()
                                    low.endsWith(".png") || low.endsWith(".jpg") || low.endsWith(".jpeg") || low.endsWith(".webp")
                                }
                                fd.isVisible = true
                                val dir = fd.directory
                                val file = fd.file
                                if (dir != null && file != null) {
                                    val src = File(dir, file)
                                    if (src.isFile) {
                                        val coversDir = Storage.dataDir.resolve("custom-covers").toFile().apply { mkdirs() }
                                        val safeId = trackId.map { if (it.isLetterOrDigit() || it == '-' || it == '_') it else '_' }.joinToString("").take(64)
                                        val dest = File(coversDir, "${safeId}_${System.currentTimeMillis()}.${src.extension.ifBlank { "jpg" }}")
                                        runCatching {
                                            Files.copy(src.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING)
                                            artwork = dest.absolutePath
                                        }
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = CypherColors.Pill),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Image, null, tint = accent, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (artwork.isBlank()) "Elegir carátula" else "Cambiar carátula",
                                color = CypherColors.TextPrimary,
                                fontSize = 12.sp
                            )
                        }

                        Button(
                            onClick = {
                                val fd = java.awt.FileDialog(null as java.awt.Frame?, "Cargar archivo .lrc", java.awt.FileDialog.LOAD)
                                fd.setFilenameFilter { _, name ->
                                    val low = name.lowercase()
                                    low.endsWith(".lrc") || low.endsWith(".txt")
                                }
                                fd.isVisible = true
                                val dir = fd.directory
                                val file = fd.file
                                if (dir != null && file != null) {
                                    val src = File(dir, file)
                                    if (src.isFile) {
                                        runCatching { lrcText = src.readText(Charsets.UTF_8) }
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = CypherColors.Pill),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.MusicNote, null, tint = accent, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Importar .lrc", color = CypherColors.TextPrimary, fontSize = 12.sp)
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    OutlinedTextField(
                        value = lrcText,
                        onValueChange = { lrcText = it },
                        label = { Text("Letra (.lrc o texto plano)") },
                        minLines = 5,
                        maxLines = 8,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth().trackTextInputFocus()
                    )

                    Spacer(Modifier.height(16.dp))

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Button(
                            onClick = onDismiss,
                            colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.08f)),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Cancelar", color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
                        }
                        Spacer(Modifier.width(10.dp))
                        Button(
                            onClick = {
                                state.updateTrackMetadata(
                                    trackId = trackId,
                                    title = title.trim(),
                                    artist = artist.trim(),
                                    album = album.trim(),
                                    artwork = artwork.trim().ifBlank { null },
                                    lrcText = lrcText.trim()
                                )
                                onDismiss()
                            },
                            enabled = title.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(containerColor = accent),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Guardar cambios", color = Color(0xFF14101A), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
        }
    }
}
