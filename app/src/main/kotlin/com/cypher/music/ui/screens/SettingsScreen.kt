package com.cypher.music.ui.screens

import com.cypher.music.wrapped.WrappedAvailability

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AllInclusive
import androidx.compose.material.icons.filled.ArrowBackIosNew
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Dns
import androidx.compose.ui.text.style.TextOverflow
import com.cypher.music.ui.components.ProxyInstanceDialog
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cypher.music.data.AccentPalette
import com.cypher.music.data.BackgroundTones
import com.cypher.music.data.CardTones
import com.cypher.music.data.HexColor
import com.cypher.music.data.ThemePreferences
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material.icons.filled.FormatQuote
import com.cypher.music.data.LyricFontSize
import com.cypher.music.data.LyricAlignment
import com.cypher.music.data.LyricColorMode
import com.cypher.music.data.LyricShaderMode
import com.cypher.music.data.LyricsDisplaySettings
import com.cypher.music.data.LyricsSettingsManager

import com.cypher.music.data.User
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Storage
import androidx.compose.ui.platform.LocalContext
import com.cypher.music.data.BackupImportSummary
import com.cypher.music.data.CrossfadeOptions
import com.cypher.music.data.DownloadStats
import com.cypher.music.data.describeDownloadStats
import com.cypher.music.data.formatDownloadSize
import com.cypher.music.playback.SleepTimerMode
import com.cypher.music.data.UserListeningStats
import com.cypher.music.network.YouTubeAccountSession
import com.cypher.music.ui.components.HexColorPickerDialog
import androidx.compose.material.icons.filled.Home
import com.cypher.music.ui.components.HomeCustomizationSheet
import com.cypher.music.data.Playlist
import com.cypher.music.data.HomeSection
import com.cypher.music.data.HomePreferences
import com.cypher.music.ui.components.UsernameDialog
import com.cypher.music.ui.theme.ResolvedThemeColors
import com.cypher.music.ui.utils.AppHaptics
import com.cypher.music.data.LegalNoticeStore
import com.cypher.music.ui.components.LegalNoticeDialog
import com.cypher.music.utils.DiagnosticsLog
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Gavel
import com.cypher.music.BuildConfig
import androidx.compose.material.icons.filled.Info
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    user: User?,
    listeningStats: UserListeningStats = UserListeningStats(),
    ytSession: YouTubeAccountSession = YouTubeAccountSession(),
    isSyncingYouTube: Boolean = false,
    syncStatusMsg: String? = null,
    themePrefs: ThemePreferences,
    themeColors: ResolvedThemeColors,
    onUpdatePrefs: ((ThemePreferences) -> ThemePreferences) -> Unit,
    onResetDefaults: () -> Unit,
    onUpdateUsername: (String) -> Unit = {},
    onUpdateProfile: (name: String, avatarUri: android.net.Uri?, clearAvatar: Boolean) -> Unit = { name, _, _ -> onUpdateUsername(name) },
    onUpdateAvatar: (android.net.Uri?) -> Unit = {},
    onOpenYouTubeLogin: () -> Unit = {},
    onSyncYouTube: () -> Unit = {},
    onUnlinkYouTube: () -> Unit = {},
    onOpenSpotifyImport: () -> Unit = {},
    onImportSpotifyFile: () -> Unit = {},
    onOpenEqualizer: () -> Unit = {},
    isLoudnessNormalizationEnabled: Boolean = true,
    onToggleLoudnessNormalization: (Boolean) -> Unit = {},
    onOpenSleepTimer: () -> Unit = {},
    onOpenLiquidGlassSettings: () -> Unit = {},
    onOpenWrapped: () -> Unit = {},
    homePreferences: HomePreferences = HomePreferences(),
    appPlaylists: List<Playlist> = emptyList(),
    favoritePlaylistIds: Set<String> = emptySet(),
    onMoveHomeSection: (Int, Int) -> Unit = { _, _ -> },
    onToggleHomeSection: (HomeSection, Boolean) -> Unit = { _, _ -> },
    onResetHomeSections: () -> Unit = {},
    onToggleFavoritePlaylist: (String) -> Unit = {},
    sleepTimerMode: SleepTimerMode = SleepTimerMode.OFF,
    sleepTimerRemainingSeconds: Long? = null,
    onExportBackup: suspend () -> String = { "" },
    onExportZip: suspend () -> String? = { null },
    onImportBackup: (String) -> BackupImportSummary = { BackupImportSummary(0, 0, 0) },
    downloadStats: DownloadStats = DownloadStats(),
    onRefreshDownloadStats: () -> Unit = {},
    onDeleteAllDownloads: () -> Unit = {},
    reducedMotion: Boolean = false,
    onToggleReducedMotion: (Boolean) -> Unit = {},
    proxyStreamingEnabled: Boolean = false,
    proxyInstanceUrl: String = "",
    onToggleProxyStreaming: (Boolean) -> Unit = {},
    onUpdateProxyInstanceUrl: (String) -> Unit = {},
    bottomPadding: androidx.compose.ui.unit.Dp = 110.dp,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lyricsSettingsManager = remember { LyricsSettingsManager(context) }
    val lyricsSettings by lyricsSettingsManager.settings.collectAsState()
    // The recap only exists inside its end-of-year window; outside it there is no
    // entry here at all, so nothing can open an empty or off-season recap.
    val wrappedYear = WrappedAvailability.activeYear()
    var pendingAvatarCropUri by remember { mutableStateOf<android.net.Uri?>(null) }
    val avatarPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) pendingAvatarCropUri = uri
    }

    pendingAvatarCropUri?.let { cropSource ->
        com.cypher.music.ui.components.AvatarCropDialog(
            sourceUri = cropSource,
            themeColors = themeColors,
            onConfirm = { croppedUri ->
                pendingAvatarCropUri = null
                onUpdateAvatar(croppedUri)
            },
            onDismiss = { pendingAvatarCropUri = null }
        )
    }
    var isUsernameDialogOpen by remember { mutableStateOf(false) }
    var showHomeCustomization by remember { mutableStateOf(false) }
    var showLegalNotice by remember { mutableStateOf(false) }
    var showDeleteDownloadsConfirm by remember { mutableStateOf(false) }
    var showProxyDialog by remember { mutableStateOf(false) }
    val legalNoticeStore = remember { LegalNoticeStore(context) }
    val scope = rememberCoroutineScope()
    // The figure is scanned from disk, so it is refreshed every time this screen
    // opens instead of being cached from a previous session.
    LaunchedEffect(Unit) { onRefreshDownloadStats() }

    // Which theme colour the hex picker is editing: accent, background or card.
    var hexColorTarget by remember { mutableStateOf<String?>(null) }
    hexColorTarget?.let { target ->
        val title = when (target) {
            "accent" -> "Color distintivo"
            "background" -> "Color de fondo"
            else -> "Color de tarjetas"
        }
        val initial = when (target) {
            "accent" -> themePrefs.accentColor
            "background" -> themePrefs.customBackground
            else -> themePrefs.customCard
        }
        HexColorPickerDialog(
            title = title,
            initialColor = initial,
            accentColor = themeColors.accent,
            onDismiss = { hexColorTarget = null },
            onConfirm = { color ->
                AppHaptics.actionClick(themePrefs.hapticsEnabled)
                onUpdatePrefs {
                    when (target) {
                        "accent" -> it.withAdaptiveAccent(color)
                        "background" -> it.copy(customBackground = color)
                        else -> it.copy(customCard = color)
                    }
                }
                hexColorTarget = null
            }
        )
    }


    var showCypherRemote by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val json = onExportBackup()
                        if (json.isBlank()) error("no se pudo leer la base de datos")
                        context.contentResolver.openOutputStream(uri)?.use { stream ->
                            stream.write(json.toByteArray(Charsets.UTF_8))
                        } ?: error("el archivo elegido no se pudo abrir")
                    }
                }
                Toast.makeText(
                    context,
                    if (result.isSuccess) "Copia de seguridad exportada correctamente"
                    else "Error al exportar: ${result.exceptionOrNull()?.message}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    val diagnosticsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val report = DiagnosticsLog.buildReport(context)
                        context.contentResolver.openOutputStream(uri)?.use { stream ->
                            stream.write(report.toByteArray(Charsets.UTF_8))
                        }
                        report
                    }
                }
                Toast.makeText(
                    context,
                    if (result.isSuccess) "Log de errores exportado" else "No se pudo exportar el log: ${result.exceptionOrNull()?.message}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    val summary = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        val json = context.contentResolver.openInputStream(uri)?.use { stream ->
                            val bytes = stream.readBytes()
                            if (bytes.size > 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()) {
                                // ZIP / .cypherpack archive
                                var extracted = ""
                                var extractedLyrics = ""
                                val maxJsonBytes = 16 * 1024 * 1024
                                fun readBounded(zis: java.util.zip.ZipInputStream): String {
                                    val out = java.io.ByteArrayOutputStream()
                                    val buf = ByteArray(16 * 1024)
                                    var total = 0
                                    while (true) {
                                        val read = zis.read(buf)
                                        if (read <= 0) break
                                        total += read
                                        if (total > maxJsonBytes) {
                                            throw IllegalArgumentException("El respaldo supera el tamaño máximo permitido")
                                        }
                                        out.write(buf, 0, read)
                                    }
                                    return out.toString(Charsets.UTF_8.name())
                                }
                                java.util.zip.ZipInputStream(java.io.ByteArrayInputStream(bytes)).use { zis ->
                                    var entry = zis.nextEntry
                                    while (entry != null) {
                                        when (entry.name) {
                                            "library.json", "cypher-library.json" -> {
                                                if (extracted.isBlank()) {
                                                    extracted = readBounded(zis)
                                                }
                                            }
                                            "cypher-lyrics.json" -> {
                                                extractedLyrics = readBounded(zis)
                                            }
                                        }
                                        zis.closeEntry()
                                        entry = zis.nextEntry
                                    }
                                }
                                if (extractedLyrics.isNotBlank()) {
                                    com.cypher.music.data.LyricsStore.importJson(context, extractedLyrics)
                                }
                                extracted
                            } else {
                                String(bytes, Charsets.UTF_8)
                            }
                        } ?: ""
                        onImportBackup(json)
                    }
                    val settingsNote = if (summary.settingsRestored) " y los ajustes" else ""
                    Toast.makeText(
                        context,
                        "Restauradas ${summary.playlistsCount} playlists, ${summary.favoritesCount} favoritos$settingsNote",
                        Toast.LENGTH_LONG
                    ).show()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Toast.makeText(context, "Error al importar: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    var activeCategory by remember { mutableStateOf<SettingsCategory?>(null) }
    val listState = rememberLazyListState()

    BackHandler(enabled = activeCategory != null) {
        AppHaptics.actionClick(themePrefs.hapticsEnabled)
        activeCategory = null
    }

    LaunchedEffect(activeCategory) {
        listState.scrollToItem(0)
    }

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .background(themeColors.background)
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = bottomPadding + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())
    ) {
        // Navigation Header
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = {
                    if (activeCategory != null) {
                        AppHaptics.actionClick(themePrefs.hapticsEnabled)
                        activeCategory = null
                    } else {
                        onBack()
                    }
                }) {
                    Icon(
                        imageVector = Icons.Filled.ArrowBackIosNew,
                        contentDescription = "Volver",
                        tint = themeColors.accent,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Text(
                    text = activeCategory?.title ?: "Ajustes",
                    color = themeColors.textPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 6.dp)
                )
            }

            Spacer(modifier = Modifier.height(14.dp))
        }

        if (activeCategory == null) {
        // === 1. Perfil y Actividad (siempre visible en la portada de Ajustes) ===
        // Section: Cuenta y Sesión Local
        item {
            SettingsSectionHeader(
                title = "Perfil y Sesión Local",
                icon = Icons.Filled.Person,
                tint = themeColors.accent
            )

            SettingsCard(themeColors = themeColors) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    com.cypher.music.ui.components.ProfileAvatar(
                        avatarUri = user?.avatarUri,
                        backgroundColor = if (user != null) Color(user.avatarColor) else themeColors.accent,
                        size = 48.dp,
                        iconSize = 26.dp,
                        contentDescription = "Foto de perfil",
                        modifier = Modifier.clickable {
                            AppHaptics.actionClick(themePrefs.hapticsEnabled)
                            avatarPicker.launch(
                                androidx.activity.result.PickVisualMediaRequest(
                                    androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly
                                )
                            )
                        }
                    )

                    Spacer(modifier = Modifier.width(14.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = user?.displayName ?: "Usuario Local",
                            color = themeColors.textPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "@${user?.username ?: "default"}",
                            color = themeColors.textSecondary,
                            fontSize = 13.sp
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                AppHaptics.actionClick(themePrefs.hapticsEnabled)
                                isUsernameDialogOpen = true
                            }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = null,
                            tint = themeColors.accent,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Cambiar nombre",
                            color = themeColors.accent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }

                    Text(
                        text = if (user?.avatarUri.isNullOrBlank()) "Añadir foto" else "Cambiar foto",
                        color = themeColors.accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                AppHaptics.actionClick(themePrefs.hapticsEnabled)
                                avatarPicker.launch(
                                    androidx.activity.result.PickVisualMediaRequest(
                                        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly
                                    )
                                )
                            }
                            .padding(vertical = 10.dp, horizontal = 4.dp)
                    )

                    if (!user?.avatarUri.isNullOrBlank()) {
                        Text(
                            text = "Quitar",
                            color = themeColors.textSecondary,
                            fontSize = 13.sp,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    AppHaptics.actionClick(themePrefs.hapticsEnabled)
                                    onUpdateAvatar(null)
                                }
                                .padding(vertical = 10.dp, horizontal = 4.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }

        // Section: Estadísticas y Horas de Reproducción
        item {
            SettingsSubheader(title = "Estadísticas y Tiempo de Escucha", icon = Icons.Filled.BarChart, themeColors = themeColors)

            SettingsCard(themeColors = themeColors) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Tiempo total escuchado",
                            color = themeColors.textSecondary,
                            fontSize = 12.sp
                        )
                        Text(
                            text = listeningStats.formattedTotalTime,
                            color = themeColors.accent,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }

                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = "Reproducciones",
                            color = themeColors.textSecondary,
                            fontSize = 12.sp
                        )
                        Text(
                            text = "${listeningStats.totalPlays}",
                            color = themeColors.textPrimary,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                if (wrappedYear != null) run {
                    HorizontalDivider(color = themeColors.separator, modifier = Modifier.padding(vertical = 12.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                AppHaptics.actionClick(themePrefs.hapticsEnabled)
                                onOpenWrapped()
                            }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = themeColors.accent,
                            modifier = Modifier.size(18.dp)
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 10.dp)
                        ) {
                            Text(
                                text = "Cypher Wrapped $wrappedYear",
                                color = themeColors.textPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Minutos, artistas y pistas del año",
                                color = themeColors.textSecondary,
                                fontSize = 12.sp
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = "Abrir Wrapped",
                            tint = themeColors.textSecondary
                        )
                    }
                }

                if (listeningStats.topArtists.isNotEmpty()) {
                    HorizontalDivider(color = themeColors.separator, modifier = Modifier.padding(vertical = 12.dp))

                    Text(
                        text = "Artistas más escuchados",
                        color = themeColors.textSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(listeningStats.topArtists.take(5)) { art ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(themeColors.background)
                                    .border(1.dp, themeColors.separator, RoundedCornerShape(10.dp))
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = "${art.artist} · ${art.formattedTime}",
                                    color = themeColors.textPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }

                if (listeningStats.topTracks.isNotEmpty()) {
                    HorizontalDivider(color = themeColors.separator, modifier = Modifier.padding(vertical = 12.dp))

                    Text(
                        text = "Pistas más repetidas",
                        color = themeColors.textSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(bottom = 6.dp)
                    )

                    listeningStats.topTracks.take(3).forEach { trk ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = trk.title,
                                    color = themeColors.textPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1
                                )
                                Text(
                                    text = trk.artist,
                                    color = themeColors.textSecondary,
                                    fontSize = 11.sp,
                                    maxLines = 1
                                )
                            }
                            Text(
                                text = "${trk.playCount}x",
                                color = themeColors.accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }

        // === Menú de categorías (acceso directo a subpantallas) ===
        item {
            SettingsSectionHeader(
                title = "Configuración",
                icon = Icons.Filled.Tune,
                tint = themeColors.accent
            )

            SettingsCard(themeColors = themeColors) {
                val categories = listOf(
                    Triple(
                        SettingsCategory.PERSONALIZATION,
                        Icons.Filled.Palette,
                        "Colores adaptativos, fondo, tarjetas, Liquid Glass, letras e inicio"
                    ),
                    Triple(
                        SettingsCategory.PLAYBACK,
                        Icons.Filled.GraphicEq,
                        "Ecualizador DSP, temporizador, crossfade y reproducción automática"
                    ),
                    Triple(
                        SettingsCategory.CONNECTIVITY,
                        Icons.Filled.Dns,
                        "Cypher Connect, YouTube Music (Google) y migración de Spotify"
                    ),
                    Triple(
                        SettingsCategory.STORAGE,
                        Icons.Filled.Storage,
                        "Descargas, caché local y copias de seguridad .cypherpack"
                    ),
                    Triple(
                        SettingsCategory.ABOUT,
                        Icons.Filled.AutoAwesome,
                        "Versión, diagnóstico, aviso legal y restablecer valores"
                    )
                )

                categories.forEachIndexed { idx, (category, icon, subtitle) ->
                    SettingsCategoryRow(
                        title = category.title,
                        subtitle = subtitle,
                        icon = icon,
                        themeColors = themeColors,
                        onClick = {
                            AppHaptics.actionClick(themePrefs.hapticsEnabled)
                            activeCategory = category
                        }
                    )
                    if (idx < categories.lastIndex) {
                        HorizontalDivider(
                            color = themeColors.separator,
                            modifier = Modifier.padding(vertical = 10.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(48.dp))
        }
        } // end activeCategory == null

        if (activeCategory == SettingsCategory.PLAYBACK) {
        // === 2. Reproducción y Audio ===
        // Section: Audio y Reproducción (Crossfade, Ecualizador DSP & Temporizador)
        item {
            SettingsSectionHeader(
                title = "Reproducción y Audio",
                icon = Icons.Filled.GraphicEq,
                tint = themeColors.accent
            )

            SettingsCard(themeColors = themeColors) {
                // Ecualizador DSP
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            AppHaptics.actionClick(themePrefs.hapticsEnabled)
                            onOpenEqualizer()
                        }
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(themeColors.accent.copy(alpha = 0.15f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Equalizer,
                                contentDescription = null,
                                tint = themeColors.accent,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Ecualizador Nativo DSP",
                                color = themeColors.textPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Bandas de frecuencia, presets y Bass Boost",
                                color = themeColors.textSecondary,
                                fontSize = 12.sp
                            )
                        }
                    }

                    Text(
                        text = "Ajustar →",
                        color = themeColors.accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }

                HorizontalDivider(color = themeColors.separator, modifier = Modifier.padding(vertical = 12.dp))

                // Normalización de Volumen (-14 LUFS)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f).padding(end = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(themeColors.accent.copy(alpha = 0.15f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.GraphicEq,
                                contentDescription = null,
                                tint = themeColors.accent,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Normalización de Volumen",
                                color = themeColors.textPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Equipara el volumen sonoro (-14 LUFS) entre pistas",
                                color = themeColors.textSecondary,
                                fontSize = 12.sp
                            )
                        }
                    }

                    Switch(
                        checked = isLoudnessNormalizationEnabled,
                        onCheckedChange = {
                            AppHaptics.actionClick(themePrefs.hapticsEnabled)
                            onToggleLoudnessNormalization(it)
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = themeColors.accent
                        )
                    )
                }

                HorizontalDivider(color = themeColors.separator, modifier = Modifier.padding(vertical = 12.dp))

                // Temporizador de Apagado
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            AppHaptics.actionClick(themePrefs.hapticsEnabled)
                            onOpenSleepTimer()
                        }
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(themeColors.accent.copy(alpha = 0.15f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Bedtime,
                                contentDescription = null,
                                tint = themeColors.accent,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Temporizador de Apagado",
                                color = themeColors.textPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            val timerStatus = if (sleepTimerRemainingSeconds != null && sleepTimerRemainingSeconds > 0) {
                                "${sleepTimerRemainingSeconds / 60}m restantes"
                            } else {
                                sleepTimerMode.label
                            }
                            Text(
                                text = "Estado: $timerStatus (con desvanecimiento suave)",
                                color = themeColors.textSecondary,
                                fontSize = 12.sp
                            )
                        }
                    }

                    Text(
                        text = "Configurar →",
                        color = themeColors.accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }

                HorizontalDivider(color = themeColors.separator, modifier = Modifier.padding(vertical = 12.dp))

                // Transición Continua (Crossfade)
                Text(
                    text = "Transición Continua entre Pistas (Crossfade)",
                    color = themeColors.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 6.dp)
                )
                Text(
                    text = "Rampa de volumen suave entre canciones al finalizar",
                    color = themeColors.textSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(bottom = 10.dp)
                )

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CrossfadeOptions.forEach { (sec, label) ->
                        val isSelected = themePrefs.crossfadeSeconds == sec
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isSelected) themeColors.accent else themeColors.background)
                                .border(1.dp, if (isSelected) themeColors.accent else themeColors.separator, RoundedCornerShape(10.dp))
                                .clickable {
                                    AppHaptics.actionClick(themePrefs.hapticsEnabled)
                                    onUpdatePrefs { it.copy(crossfadeSeconds = sec) }
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = label,
                                color = if (isSelected) themeColors.onAccent else themeColors.textPrimary,
                                fontSize = 12.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }

                HorizontalDivider(color = themeColors.separator, modifier = Modifier.padding(vertical = 12.dp))

                // Autoplay Infinito (Radio Dinámica al acabar la cola)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(themeColors.accent.copy(alpha = 0.15f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AllInclusive,
                                contentDescription = null,
                                tint = themeColors.accent,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Autoplay Infinito (Radio Automática)",
                                color = themeColors.textPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (themePrefs.autoplayEnabled) "Continúa con canciones similares al acabar la cola" else "Detiene la música al finalizar la cola actual",
                                color = themeColors.textSecondary,
                                fontSize = 12.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Switch(
                        checked = themePrefs.autoplayEnabled,
                        onCheckedChange = { enabled ->
                            AppHaptics.actionClick(themePrefs.hapticsEnabled)
                            onUpdatePrefs { it.copy(autoplayEnabled = enabled) }
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = themeColors.accent
                        )
                    )
                }

                HorizontalDivider(color = themeColors.separator, modifier = Modifier.padding(vertical = 12.dp))

                // Streaming Proxy de Contingencia (Piped / Invidious)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(themeColors.accent.copy(alpha = 0.15f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Dns,
                                contentDescription = null,
                                tint = themeColors.accent,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Proxy de Contingencia (Piped/Invidious)",
                                color = themeColors.textPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            val instanceDesc = if (proxyInstanceUrl.isNotBlank()) {
                                proxyInstanceUrl
                            } else {
                                "https://pipedapi.kavin.rocks"
                            }
                            Text(
                                text = if (proxyStreamingEnabled) "Activo: $instanceDesc" else "Desactivado (usa yt-dlp e InnerTube directos)",
                                color = themeColors.textSecondary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Switch(
                        checked = proxyStreamingEnabled,
                        onCheckedChange = {
                            AppHaptics.actionClick(themePrefs.hapticsEnabled)
                            if (it && proxyInstanceUrl.isBlank()) {
                                onUpdateProxyInstanceUrl("https://pipedapi.kavin.rocks")
                            }
                            onToggleProxyStreaming(it)
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = themeColors.accent
                        )
                    )
                }

                if (proxyStreamingEnabled) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(themeColors.background)
                            .border(1.dp, themeColors.separator, RoundedCornerShape(10.dp))
                            .clickable {
                                AppHaptics.actionClick(themePrefs.hapticsEnabled)
                                showProxyDialog = true
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Instancia configurada:",
                                color = themeColors.textSecondary,
                                fontSize = 11.sp
                            )
                            Text(
                                text = proxyInstanceUrl.ifBlank { "https://pipedapi.kavin.rocks" },
                                color = themeColors.accent,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = "Editar instancia",
                            tint = themeColors.accent,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
        } // end PLAYBACK

        if (activeCategory == SettingsCategory.PERSONALIZATION) {
        // Section: Personalización de Letras Sincronizadas
        item {
            SettingsSubheader(title = "Personalización de Letras", icon = Icons.Filled.FormatQuote, themeColors = themeColors)

            SettingsCard(themeColors = themeColors) {
                // Live Preview Card
                Text(
                    text = "Vista Previa en Tiempo Real",
                    color = themeColors.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 6.dp)
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(themeColors.background.copy(alpha = 0.6f))
                        .border(1.dp, themeColors.separator, RoundedCornerShape(12.dp))
                        .padding(16.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = if (lyricsSettings.alignment == LyricAlignment.CENTER) Alignment.CenterHorizontally else Alignment.Start
                    ) {
                        Text(
                            text = "El cielo se vuelve carmesí al atardecer",
                            color = themeColors.textPrimary.copy(alpha = lyricsSettings.inactiveOpacity),
                            fontSize = lyricsSettings.fontSize.inactiveSp,
                            fontWeight = FontWeight.Normal,
                            textAlign = lyricsSettings.alignment.textAlign,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "Y la melodía resuena en nuestro corazón",
                            color = themeColors.accent,
                            fontSize = lyricsSettings.fontSize.activeSp,
                            fontWeight = FontWeight.Bold,
                            textAlign = lyricsSettings.alignment.textAlign,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "Bajo el eco de un verano inolvidable",
                            color = themeColors.textPrimary.copy(alpha = lyricsSettings.inactiveOpacity),
                            fontSize = lyricsSettings.fontSize.inactiveSp,
                            fontWeight = FontWeight.Normal,
                            textAlign = lyricsSettings.alignment.textAlign,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                HorizontalDivider(color = themeColors.separator, modifier = Modifier.padding(vertical = 14.dp))

                // Tamaño de Fuente
                Text(
                    text = "Tamaño de Fuente",
                    color = themeColors.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LyricFontSize.values().forEach { size ->
                        val isSelected = lyricsSettings.fontSize == size
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isSelected) themeColors.accent else themeColors.background)
                                .border(1.dp, if (isSelected) themeColors.accent else themeColors.separator, RoundedCornerShape(10.dp))
                                .clickable {
                                    AppHaptics.actionClick(themePrefs.hapticsEnabled)
                                    lyricsSettingsManager.updateSettings(lyricsSettings.copy(fontSize = size))
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = size.label,
                                color = if (isSelected) themeColors.onAccent else themeColors.textPrimary,
                                fontSize = 12.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }

                HorizontalDivider(color = themeColors.separator, modifier = Modifier.padding(vertical = 14.dp))

                // Alineación de Texto
                Text(
                    text = "Alineación de Texto",
                    color = themeColors.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LyricAlignment.values().forEach { align ->
                        val isSelected = lyricsSettings.alignment == align
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isSelected) themeColors.accent else themeColors.background)
                                .border(1.dp, if (isSelected) themeColors.accent else themeColors.separator, RoundedCornerShape(10.dp))
                                .clickable {
                                    AppHaptics.actionClick(themePrefs.hapticsEnabled)
                                    lyricsSettingsManager.updateSettings(lyricsSettings.copy(alignment = align))
                                }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = align.label,
                                color = if (isSelected) themeColors.onAccent else themeColors.textPrimary,
                                fontSize = 13.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }

                HorizontalDivider(color = themeColors.separator, modifier = Modifier.padding(vertical = 14.dp))

                // Opacidad de Líneas Inactivas
                Text(
                    text = "Atenuación de Versos Inactivos",
                    color = themeColors.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(0.25f to "Sutil (25%)", 0.45f to "Normal (45%)", 0.65f to "Clara (65%)", 0.85f to "Intensa (85%)").forEach { (op, label) ->
                        val isSelected = kotlin.math.abs(lyricsSettings.inactiveOpacity - op) < 0.05f
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isSelected) themeColors.accent else themeColors.background)
                                .border(1.dp, if (isSelected) themeColors.accent else themeColors.separator, RoundedCornerShape(10.dp))
                                .clickable {
                                    AppHaptics.actionClick(themePrefs.hapticsEnabled)
                                    lyricsSettingsManager.updateSettings(lyricsSettings.copy(inactiveOpacity = op))
                                }
                                .padding(vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label.substringBefore(" "),
                                color = if (isSelected) themeColors.onAccent else themeColors.textPrimary,
                                fontSize = 11.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }

                HorizontalDivider(color = themeColors.separator, modifier = Modifier.padding(vertical = 14.dp))

                // Shader de la Letra Activa
                Text(
                    text = "Shader de la Letra Activa",
                    color = themeColors.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    LyricShaderMode.values().forEach { mode ->
                        val isSelected = lyricsSettings.shaderMode == mode
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isSelected) themeColors.accent else themeColors.background)
                                .border(1.dp, if (isSelected) themeColors.accent else themeColors.separator, RoundedCornerShape(10.dp))
                                .clickable {
                                    AppHaptics.actionClick(themePrefs.hapticsEnabled)
                                    lyricsSettingsManager.updateSettings(lyricsSettings.copy(shaderMode = mode))
                                }
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = mode.label,
                                color = if (isSelected) themeColors.onAccent else themeColors.textPrimary,
                                fontSize = 10.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1
                            )
                        }
                    }
                }

                HorizontalDivider(color = themeColors.separator, modifier = Modifier.padding(vertical = 14.dp))

                // Color de la Letra Activa
                Text(
                    text = "Color de la Letra Activa",
                    color = themeColors.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LyricColorMode.values().forEach { mode ->
                        val isSelected = lyricsSettings.colorMode == mode
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isSelected) themeColors.accent else themeColors.background)
                                .border(1.dp, if (isSelected) themeColors.accent else themeColors.separator, RoundedCornerShape(10.dp))
                                .clickable {
                                    AppHaptics.actionClick(themePrefs.hapticsEnabled)
                                    lyricsSettingsManager.updateSettings(lyricsSettings.copy(colorMode = mode))
                                }
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = mode.label.substringBefore(" "),
                                color = if (isSelected) themeColors.onAccent else themeColors.textPrimary,
                                fontSize = 11.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }

        // === 3. Interfaz y Aspecto ===
        // Section: Color de Acento Principal
        item {
            SettingsSectionHeader(
                title = "Interfaz y Aspecto",
                icon = Icons.Filled.Palette,
                tint = themeColors.accent
            )

            SettingsCard(themeColors = themeColors) {
                Text(
                    text = "Elige un color o crea uno personalizado: toda la interfaz se adapta con sus variaciones",
                    color = themeColors.textSecondary,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(bottom = 14.dp)
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            AppHaptics.actionClick(themePrefs.hapticsEnabled)
                            hexColorTarget = "accent"
                        }
                        .padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Color HEX personalizado",
                        color = themeColors.textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = HexColor.toHex(themePrefs.accentColor),
                        color = themeColors.accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }


                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    AccentPalette.forEach { (colorHex, name) ->
                        val isSelected = themePrefs.accentColor == colorHex
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(Color(colorHex))
                                .border(
                                    width = if (isSelected) 3.dp else 1.dp,
                                    color = if (isSelected) Color.White else Color.Transparent,
                                    shape = CircleShape
                                )
                                .clickable {
                                    AppHaptics.actionClick(themePrefs.hapticsEnabled)
                                    onUpdatePrefs { it.withAdaptiveAccent(colorHex) }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = name,
                                    tint = if (colorHex == 0xFFFFFFFFL) Color.Black else Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                    // Botón de color personalizado (igual que en Cypher PC): adapta toda la interfaz.
                    val isCustomAccent = AccentPalette.none { it.first == themePrefs.accentColor }
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.sweepGradient(
                                    listOf(
                                        Color(0xFFFF4D4D),
                                        Color(0xFFFFD24D),
                                        Color(0xFF4DFF88),
                                        Color(0xFF4DD2FF),
                                        Color(0xFF7A5CFF),
                                        Color(0xFFFF4DD2),
                                        Color(0xFFFF4D4D)
                                    )
                                )
                            )
                            .border(
                                width = if (isCustomAccent) 3.dp else 2.dp,
                                color = if (isCustomAccent) Color.White else Color.White.copy(alpha = 0.55f),
                                shape = CircleShape
                            )
                            .clickable {
                                AppHaptics.actionClick(themePrefs.hapticsEnabled)
                                hexColorTarget = "accent"
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (isCustomAccent) {
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(Color(themePrefs.accentColor))
                                    .border(1.5.dp, Color.White, CircleShape)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.Palette,
                                contentDescription = "Color personalizado",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }

        // Section: Color de Fondo Base (OLED / Oscuro)
        item {
            SettingsSubheader(title = "Color de Fondo Base", icon = Icons.Filled.Tune, themeColors = themeColors)

            SettingsCard(themeColors = themeColors) {
                Text(
                    text = "Tonalidad base del sistema (OLED puro u oscuros profundos)",
                    color = themeColors.textSecondary,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(bottom = 12.dp)
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            AppHaptics.actionClick(themePrefs.hapticsEnabled)
                            hexColorTarget = "background"
                        }
                        .padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Color HEX personalizado",
                        color = themeColors.textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = HexColor.toHex(themePrefs.customBackground),
                        color = themeColors.accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }


                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    BackgroundTones.forEach { (bgHex, title) ->
                        val isSelected = themePrefs.customBackground == bgHex
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isSelected) themeColors.accent else themeColors.background)
                                .border(1.dp, if (isSelected) themeColors.accent else themeColors.separator, RoundedCornerShape(12.dp))
                                .clickable {
                                    AppHaptics.actionClick(themePrefs.hapticsEnabled)
                                    onUpdatePrefs { it.copy(customBackground = bgHex) }
                                }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = title,
                                color = if (isSelected) themeColors.onAccent else themeColors.textPrimary,
                                fontSize = 13.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }

        // Section: Tono de Tarjetas y Contenedores
        item {
            SettingsSubheader(title = "Tono de Tarjetas y Superficies", icon = Icons.Filled.Tune, themeColors = themeColors)

            SettingsCard(themeColors = themeColors) {
                Text(
                    text = "Nivel de elevación de las tarjetas sobre el fondo",
                    color = themeColors.textSecondary,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(bottom = 12.dp)
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            AppHaptics.actionClick(themePrefs.hapticsEnabled)
                            hexColorTarget = "card"
                        }
                        .padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Color HEX personalizado",
                        color = themeColors.textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = HexColor.toHex(themePrefs.customCard),
                        color = themeColors.accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }


                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CardTones.forEach { (cardHex, title) ->
                        val isSelected = themePrefs.customCard == cardHex
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isSelected) themeColors.accent else themeColors.background)
                                .border(1.dp, if (isSelected) themeColors.accent else themeColors.separator, RoundedCornerShape(12.dp))
                                .clickable {
                                    AppHaptics.actionClick(themePrefs.hapticsEnabled)
                                    onUpdatePrefs { it.copy(customCard = cardHex) }
                                }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = title,
                                color = if (isSelected) themeColors.onAccent else themeColors.textPrimary,
                                fontSize = 13.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }

                HorizontalDivider(
                    color = themeColors.separator,
                    modifier = Modifier.padding(vertical = 12.dp)
                )

                // Bordes discretos de 1 dp
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Bordes discretos de 1 dp",
                            color = themeColors.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Líneas de separación suave en tarjetas y dock",
                            color = themeColors.textSecondary,
                            fontSize = 12.sp
                        )
                    }
                    Switch(
                        checked = themePrefs.hasBorder,
                        onCheckedChange = { chk -> onUpdatePrefs { it.copy(hasBorder = chk) } },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = themeColors.accent
                        )
                    )
                }

                HorizontalDivider(
                    color = themeColors.separator,
                    modifier = Modifier.padding(vertical = 12.dp)
                )

                // Respuesta háptica
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Respuesta háptica",
                            color = themeColors.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Micro-ticks táctiles al pulsar botones y controles",
                            color = themeColors.textSecondary,
                            fontSize = 12.sp
                        )
                    }
                    Switch(
                        checked = themePrefs.hapticsEnabled,
                        onCheckedChange = { chk -> onUpdatePrefs { it.copy(hapticsEnabled = chk) } },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = themeColors.accent
                        )
                    )
                }

                HorizontalDivider(color = themeColors.separator, modifier = Modifier.padding(vertical = 12.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            AppHaptics.actionClick(themePrefs.hapticsEnabled)
                            onOpenLiquidGlassSettings()
                        }
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Shader AGSL Liquid Glass",
                            color = themeColors.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = if (themePrefs.liquidGlassConfig.isEnabled) "Activo • Modo ${themePrefs.liquidGlassConfig.colorMode.label}" else "Desactivado",
                            color = themeColors.textSecondary,
                            fontSize = 13.sp
                        )
                    }
                    Icon(
                        imageVector = Icons.Filled.Tune,
                        contentDescription = "Personalizar Shader",
                        tint = themeColors.accent,
                        modifier = Modifier.size(20.dp)
                    )
                }

                HorizontalDivider(color = themeColors.separator, modifier = Modifier.padding(vertical = 12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Movimiento reducido",
                            color = themeColors.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = if (reducedMotion) {
                                "Activo • shaders AGSL desactivados"
                            } else {
                                "Desactiva los shaders AGSL y el movimiento ambiental (sigue la preferencia del sistema)"
                            },
                            color = themeColors.textSecondary,
                            fontSize = 12.sp
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Switch(
                        checked = reducedMotion,
                        onCheckedChange = { checked ->
                            AppHaptics.actionClick(themePrefs.hapticsEnabled)
                            onToggleReducedMotion(checked)
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = themeColors.accent
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }

        // Section: Pantalla de inicio personalizable
        item {
            SettingsSubheader(title = "Pantalla de inicio", icon = Icons.Filled.Home, themeColors = themeColors)

            SettingsCard(themeColors = themeColors) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            AppHaptics.actionClick(themePrefs.hapticsEnabled)
                            showHomeCustomization = true
                        }
                        .padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(themeColors.accent.copy(alpha = 0.15f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Home,
                                contentDescription = null,
                                tint = themeColors.accent,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Secciones de inicio",
                                color = themeColors.textPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Elige qué aparece y en qué orden",
                                color = themeColors.textSecondary,
                                fontSize = 12.sp
                            )
                        }
                    }
                    Text(
                        text = "Abrir",
                        color = themeColors.accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            if (showHomeCustomization) {
                HomeCustomizationSheet(
                    preferences = homePreferences,
                    playlists = appPlaylists,
                    favoritePlaylistIds = favoritePlaylistIds,
                    themeColors = themeColors,
                    onMove = onMoveHomeSection,
                    onToggle = onToggleHomeSection,
                    onReset = onResetHomeSections,
                    onToggleFavoritePlaylist = onToggleFavoritePlaylist,
                    onDismiss = { showHomeCustomization = false }
                )
            }
        }
        } // end PERSONALIZATION

        if (activeCategory == SettingsCategory.CONNECTIVITY) {
        // === 4. Conectividad (Cypher Connect) ===
        // Section: Cypher Connect (Control Remoto)
        item {
            SettingsSectionHeader(
                title = "Conectividad (Cypher Connect)",
                icon = Icons.Filled.Dns,
                tint = themeColors.accent
            )

            SettingsCard(themeColors = themeColors) {
                Text(
                    text = "Control Remoto de PC (Cypher Remote)",
                    color = themeColors.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
                Text(
                    text = "Controla la música de tu ordenador (Cypher PC) desde este móvil en tiempo real sin moverte de la cama o el sofá.",
                    color = themeColors.textSecondary,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    modifier = Modifier.padding(bottom = 14.dp)
                )
                Button(
                    onClick = {
                        AppHaptics.actionClick(themePrefs.hapticsEnabled)
                        showCypherRemote = true
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = themeColors.accent,
                        contentColor = themeColors.onAccent
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(44.dp)
                ) {
                    Icon(imageVector = Icons.Filled.Dns, contentDescription = null, tint = themeColors.onAccent, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Abrir Cypher Remote", color = themeColors.onAccent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }

        // Section: Vinculación con YouTube Music & Google
        item {
            SettingsSubheader(title = "Sincronización YouTube Music (Google)", icon = Icons.Filled.CloudSync, themeColors = themeColors)

            SettingsCard(themeColors = themeColors) {
                if (!ytSession.isLoggedIn) {
                    Text(
                        text = "Vincula tu cuenta de Google para sincronizar tus playlists, biblioteca remota y canciones con 'Me gusta' de YouTube Music.",
                        color = themeColors.textSecondary,
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    Button(
                        onClick = {
                            AppHaptics.actionClick(themePrefs.hapticsEnabled)
                            onOpenYouTubeLogin()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = themeColors.accent,
                            contentColor = themeColors.onAccent
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Link,
                            contentDescription = null,
                            tint = themeColors.onAccent,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Iniciar sesión con Google",
                            color = themeColors.onAccent,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = Color(0xFF10B981),
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Conectado a YouTube Music",
                                color = themeColors.textPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = ytSession.accountEmail ?: "Sesión InnerTube activa",
                                color = themeColors.textSecondary,
                                fontSize = 12.sp
                            )
                        }
                    }

                    if (syncStatusMsg != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = syncStatusMsg,
                            color = themeColors.accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                AppHaptics.actionClick(themePrefs.hapticsEnabled)
                                onSyncYouTube()
                            },
                            enabled = !isSyncingYouTube,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = themeColors.accent,
                                contentColor = themeColors.onAccent
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                        ) {
                            if (isSyncingYouTube) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    color = themeColors.onAccent,
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.Sync,
                                    contentDescription = null,
                                    tint = themeColors.onAccent,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Sincronizar", color = themeColors.onAccent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }

                        Button(
                            onClick = {
                                AppHaptics.actionClick(themePrefs.hapticsEnabled)
                                onUnlinkYouTube()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = themeColors.background),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                                .border(1.dp, themeColors.separator, RoundedCornerShape(12.dp))
                        ) {
                            Icon(
                                imageVector = Icons.Filled.LinkOff,
                                contentDescription = null,
                                tint = Color(0xFFFF453A),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Desvincular", color = Color(0xFFFF453A), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }

        // Section: Migración desde Spotify (archivo o enlace)
        item {
            SettingsSubheader(title = "Migrar desde Spotify", icon = Icons.Filled.MusicNote, themeColors = themeColors)

            SettingsCard(themeColors = themeColors) {
                Text(
                    text = "Importa toda tu biblioteca con un ZIP que contenga todas tus playlists, o con un único CSV o JSON exportado gratis desde Spotify. Incluye playlists privadas y «Me gusta», sin cuenta ni Premium.",
                    color = themeColors.textSecondary,
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )

                Spacer(modifier = Modifier.height(14.dp))

                Button(
                    onClick = {
                        AppHaptics.actionClick(themePrefs.hapticsEnabled)
                        onImportSpotifyFile()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = themeColors.accent,
                        contentColor = themeColors.onAccent
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.FileUpload,
                        contentDescription = null,
                        tint = themeColors.onAccent,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Importar ZIP, CSV o JSON",
                        color = themeColors.onAccent,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }

                TextButton(
                    onClick = {
                        AppHaptics.actionClick(themePrefs.hapticsEnabled)
                        onOpenSpotifyImport()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Importar con un enlace de playlist",
                        color = themeColors.accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
        } // end CONNECTIVITY

        if (activeCategory == SettingsCategory.STORAGE) {
        // === 5. Almacenamiento y Caché ===
        // Section: Descargas
        item {
            SettingsSectionHeader(
                title = "Almacenamiento y Caché",
                icon = Icons.Filled.Storage,
                tint = themeColors.accent
            )

            SettingsCard(themeColors = themeColors) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(themeColors.accent.copy(alpha = 0.15f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CloudDownload,
                            contentDescription = null,
                            tint = themeColors.accent,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "Espacio ocupado",
                            color = themeColors.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = describeDownloadStats(downloadStats),
                            color = themeColors.textSecondary,
                            fontSize = 12.sp
                        )
                    }
                }

                if (downloadStats.activeDownloads > 0) {
                    Text(
                        text = if (downloadStats.activeDownloads == 1) {
                            "1 descarga en curso: no se borrará"
                        } else {
                            "${downloadStats.activeDownloads} descargas en curso: no se borrarán"
                        },
                        color = themeColors.accent,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 10.dp)
                    )
                }

                HorizontalDivider(color = themeColors.separator, modifier = Modifier.padding(vertical = 14.dp))

                Button(
                    onClick = {
                        AppHaptics.actionClick(themePrefs.hapticsEnabled)
                        showDeleteDownloadsConfirm = true
                    },
                    enabled = !downloadStats.isEmpty,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = themeColors.background,
                        disabledContainerColor = themeColors.background.copy(alpha = 0.5f)
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .border(1.dp, themeColors.separator, RoundedCornerShape(12.dp))
                ) {
                    Icon(
                        imageVector = Icons.Filled.DeleteForever,
                        contentDescription = null,
                        tint = if (downloadStats.isEmpty) themeColors.textSecondary else Color(0xFFFF453A),
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Borrar todas las descargas",
                        color = if (downloadStats.isEmpty) themeColors.textSecondary else Color(0xFFFF453A),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Text(
                    text = "Elimina los archivos descargados y libera su espacio. Las canciones siguen en tu biblioteca y se pueden volver a descargar.",
                    color = themeColors.textSecondary,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    modifier = Modifier.padding(top = 10.dp)
                )
            }

            Spacer(modifier = Modifier.height(24.dp))
        }

        // Section: Datos y Sincronización (.cypherpack)
        item {
            SettingsSubheader(title = "Copias de seguridad (.cypherpack)", icon = Icons.Filled.CloudDownload, themeColors = themeColors)

            SettingsCard(themeColors = themeColors) {
                Text(
                    text = "Sincronización Universal (.cypherpack)",
                    color = themeColors.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
                Text(
                    text = "Empaqueta toda tu biblioteca, playlists y ajustes en un archivo .cypherpack universal compatible entre este móvil y el PC. Al abrirlo o importarlo en cualquier dispositivo se sincroniza todo al instante.",
                    color = themeColors.textSecondary,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    modifier = Modifier.padding(bottom = 14.dp)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            AppHaptics.actionClick(themePrefs.hapticsEnabled)
                            scope.launch {
                                val path = withContext(Dispatchers.IO) { onExportZip() }
                                Toast.makeText(
                                    context,
                                    if (path != null) "Paquete guardado en $path" else "No se pudo exportar el paquete",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = themeColors.accent,
                            contentColor = themeColors.onAccent
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.FileDownload,
                            contentDescription = null,
                            tint = themeColors.onAccent,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Exportar .cypherpack", color = themeColors.onAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }

                    Button(
                        onClick = {
                            AppHaptics.actionClick(themePrefs.hapticsEnabled)
                            importLauncher.launch(arrayOf("*/*"))
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = themeColors.background),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .border(1.dp, themeColors.separator, RoundedCornerShape(12.dp))
                    ) {
                        Icon(
                            imageVector = Icons.Filled.FileUpload,
                            contentDescription = null,
                            tint = themeColors.accent,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Importar", color = themeColors.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
        } // end STORAGE

        if (activeCategory == SettingsCategory.ABOUT) {
        // === 6. Acerca de Cypher ===
        item {
            SettingsSectionHeader(
                title = "Acerca de Cypher",
                icon = Icons.Filled.Info,
                tint = themeColors.accent
            )

            SettingsCard(themeColors = themeColors) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Cypher Music",
                            color = themeColors.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Versión ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · Local-first",
                            color = themeColors.textSecondary,
                            fontSize = 12.sp
                        )
                    }
                    Text(
                        text = "GPL-3.0",
                        color = themeColors.accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(themeColors.accent.copy(alpha = 0.12f))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
        // Section: Diagnóstico y aviso legal
        item {
            SettingsSubheader(title = "Diagnóstico y Aviso Legal", icon = Icons.Filled.BugReport, themeColors = themeColors)

            SettingsCard(themeColors = themeColors) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            AppHaptics.actionClick(themePrefs.hapticsEnabled)
                            val name = "cypher_errores_${System.currentTimeMillis()}.txt"
                            diagnosticsLauncher.launch(name)
                        }
                        .padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Exportar log de errores",
                            color = themeColors.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "Errores de reproducción y descargas de esta sesión, con los datos del dispositivo",
                            color = themeColors.textSecondary,
                            fontSize = 12.sp
                        )
                    }
                    Icon(
                        imageVector = Icons.Filled.FileDownload,
                        contentDescription = "Exportar log de errores",
                        tint = themeColors.accent,
                        modifier = Modifier.size(20.dp)
                    )
                }

                HorizontalDivider(color = themeColors.separator, modifier = Modifier.padding(vertical = 12.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            AppHaptics.actionClick(themePrefs.hapticsEnabled)
                            showLegalNotice = true
                        }
                        .padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Aviso legal",
                            color = themeColors.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "Uso de YouTube, descargas personales y datos",
                            color = themeColors.textSecondary,
                            fontSize = 12.sp
                        )
                    }
                    Icon(
                        imageVector = Icons.Filled.Gavel,
                        contentDescription = "Aviso legal",
                        tint = themeColors.accent,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }

        // Section: Reset Defaults
        item {
            Button(
                onClick = {
                    AppHaptics.actionClick(themePrefs.hapticsEnabled)
                    onResetDefaults()
                },
                colors = ButtonDefaults.buttonColors(containerColor = themeColors.cardBackground),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .border(1.dp, themeColors.separator, RoundedCornerShape(14.dp))
            ) {
                Icon(
                    imageVector = Icons.Filled.RestartAlt,
                    contentDescription = null,
                    tint = Color(0xFFFF453A),
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Restaurar valores predeterminados",
                    color = Color(0xFFFF453A),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(modifier = Modifier.height(60.dp))
        }
        } // end ABOUT
    }

    if (showDeleteDownloadsConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteDownloadsConfirm = false },
            containerColor = Color(0xFF1C1C1E),
            title = {
                Text(
                    text = "¿Borrar todas las descargas?",
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                val files = if (downloadStats.fileCount == 1) {
                    "1 archivo"
                } else {
                    "${downloadStats.fileCount} archivos"
                }
                Text(
                    text = "$files ocupando ${formatDownloadSize(downloadStats.totalBytes)}. " +
                        "Esta acción no se puede deshacer; las canciones seguirán en tu biblioteca.",
                    color = Color.White.copy(alpha = 0.75f),
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        AppHaptics.actionClick(themePrefs.hapticsEnabled)
                        showDeleteDownloadsConfirm = false
                        onDeleteAllDownloads()
                    }
                ) {
                    Text("Borrar", color = Color(0xFFFF453A), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDownloadsConfirm = false }) {
                    Text("Cancelar", color = Color.White.copy(alpha = 0.7f))
                }
            }
        )
    }

    if (showLegalNotice) {
        LegalNoticeDialog(
            onDismiss = {
                legalNoticeStore.accept()
                showLegalNotice = false
            },
            confirmLabel = "Cerrar"
        )
    }

    if (isUsernameDialogOpen) {
        UsernameDialog(
            currentName = user?.displayName.orEmpty(),
            currentAvatarUri = user?.avatarUri,
            avatarColor = if (user != null) Color(user.avatarColor) else themeColors.accent,
            themeColors = themeColors,
            isOnboarding = false,
            onConfirm = { name, avatarUri, clearAvatar ->
                onUpdateProfile(name, avatarUri, clearAvatar)
                isUsernameDialogOpen = false
            },
            onDismiss = { isUsernameDialogOpen = false }
        )
    }

    if (showProxyDialog) {
        ProxyInstanceDialog(
            currentUrl = proxyInstanceUrl,
            themeColors = themeColors,
            onConfirm = { url ->
                onUpdateProxyInstanceUrl(url)
                showProxyDialog = false
            },
            onDismiss = { showProxyDialog = false }
        )
    }

    if (showCypherRemote) {
        com.cypher.music.ui.components.CypherDeviceSheet(
            onDismiss = { showCypherRemote = false }
        )
    }
}

private enum class SettingsCategory(val title: String) {
    PERSONALIZATION("Personalización"),
    PLAYBACK("Reproducción y Audio"),
    CONNECTIVITY("Conectividad y Cuentas"),
    STORAGE("Almacenamiento y Copias"),
    ABOUT("Acerca de Cypher")
}

@Composable
private fun SettingsCategoryRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    themeColors: ResolvedThemeColors,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(themeColors.accent.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = themeColors.accent,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = themeColors.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = subtitle,
                color = themeColors.textSecondary,
                fontSize = 12.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = themeColors.textSecondary,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun SettingsSectionHeader(title: String, icon: ImageVector, tint: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.padding(top = 4.dp, bottom = 12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(tint.copy(alpha = 0.14f))
                .border(1.dp, tint.copy(alpha = 0.25f), RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
        }
        Text(
            text = title.uppercase(),
            color = tint,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.1.sp
        )
    }
}

@Composable
private fun SettingsSubheader(title: String, icon: ImageVector, themeColors: ResolvedThemeColors) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.padding(bottom = 8.dp, start = 2.dp)
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = themeColors.textSecondary, modifier = Modifier.size(14.dp))
        Text(
            text = title,
            color = themeColors.textSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun SettingsCard(
    themeColors: ResolvedThemeColors,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(themeColors.cardBackground)
            .border(1.dp, themeColors.separator, RoundedCornerShape(16.dp))
            .padding(16.dp)
    ) {
        content()
    }
}
