package com.cypher.music.ui.components

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cypher.music.data.LocalThemePreferences
import com.cypher.music.data.LyricsStore
import com.cypher.music.data.room.CypherDatabase
import com.cypher.music.model.Track
import com.cypher.music.ui.theme.ThemeResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun TrackMetadataEditorDialog(
    track: Track,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val themePrefs = LocalThemePreferences.current
    val themeColors = remember(themePrefs) { ThemeResolver.resolve(themePrefs) }

    var title by remember(track.id) { mutableStateOf(track.title) }
    var artist by remember(track.id) { mutableStateOf(track.artist) }
    var album by remember(track.id) { mutableStateOf(track.album) }
    var artworkUri by remember(track.id) { mutableStateOf(track.displayArtworkUrl.orEmpty()) }
    var lrcText by remember(track.id) { mutableStateOf(LyricsStore.load(context, track.id).orEmpty()) }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val savedPath = withContext(Dispatchers.IO) {
                    runCatching {
                        val coversDir = File(context.filesDir, "custom_track_covers").apply { mkdirs() }
                        val safeId = track.id.map { if (it.isLetterOrDigit() || it == '-' || it == '_') it else '_' }.joinToString("").take(64)
                        val dest = File(coversDir, "${safeId}_${System.currentTimeMillis()}.jpg")
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            dest.outputStream().use { out -> input.copyTo(out) }
                        }
                        if (dest.isFile && dest.length() > 0L) Uri.fromFile(dest).toString() else null
                    }.getOrNull()
                }
                if (savedPath != null) artworkUri = savedPath
            }
        }
    }

    val lrcPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val text = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    }.getOrNull()
                }
                if (!text.isNullOrBlank()) lrcText = text
            }
        }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = themeColors.accent,
        unfocusedBorderColor = themeColors.separator,
        focusedTextColor = themeColors.textPrimary,
        unfocusedTextColor = themeColors.textPrimary,
        focusedLabelColor = themeColors.accent,
        unfocusedLabelColor = themeColors.textSecondary,
        cursorColor = themeColors.accent
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = themeColors.cardBackground,
        title = {
            Text(
                "Editar metadatos y letra",
                color = themeColors.textPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Título") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = artist,
                    onValueChange = { artist = it },
                    label = { Text("Artista") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = album,
                    onValueChange = { album = it },
                    label = { Text("Álbum") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { imagePicker.launch("image/*") },
                        colors = ButtonDefaults.buttonColors(containerColor = themeColors.background),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Filled.Image, null, tint = themeColors.accent, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Carátula", color = themeColors.textPrimary, fontSize = 12.sp)
                    }
                    Button(
                        onClick = { lrcPicker.launch(arrayOf("text/*", "application/octet-stream")) },
                        colors = ButtonDefaults.buttonColors(containerColor = themeColors.background),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Filled.MusicNote, null, tint = themeColors.accent, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Archivo .lrc", color = themeColors.textPrimary, fontSize = 12.sp)
                    }
                }

                OutlinedTextField(
                    value = lrcText,
                    onValueChange = { lrcText = it },
                    label = { Text("Letra (.lrc o texto)") },
                    minLines = 4,
                    maxLines = 7,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleanTitle = title.trim().ifBlank { track.title }
                    val cleanArtist = artist.trim()
                    val cleanAlbum = album.trim()
                    val cleanArt = artworkUri.trim().ifBlank { null }
                    val cleanLrc = lrcText.trim()
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            runCatching {
                                CypherDatabase.getInstance(context).trackDao().updateTrackMetadata(
                                    id = track.id,
                                    title = cleanTitle,
                                    artist = cleanArtist,
                                    album = cleanAlbum,
                                    durationMs = track.durationMs,
                                    artworkUrl = cleanArt,
                                    streamUrl = track.streamUrl,
                                    updatedAt = System.currentTimeMillis()
                                )
                            }
                            if (cleanLrc.isNotBlank()) {
                                LyricsStore.save(context, track.id, cleanLrc)
                            }
                        }
                        Toast.makeText(context, "Metadatos guardados", Toast.LENGTH_SHORT).show()
                        onDismiss()
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = themeColors.accent,
                    contentColor = themeColors.onAccent
                )
            ) {
                Text("Guardar", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar", color = themeColors.textSecondary)
            }
        }
    )
}
