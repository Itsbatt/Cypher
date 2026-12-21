@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.cypher.desktop.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CropSquare
import androidx.compose.material.icons.rounded.FilterNone
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CropSquare
import androidx.compose.material.icons.rounded.FilterNone
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OpenInFull
import com.cypher.desktop.ui.glass.GlassBackdropProvider
import com.cypher.desktop.ui.glass.cypherGlass
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.cypher.desktop.app.AppState
import com.cypher.desktop.app.Screen
import com.cypher.desktop.app.UiState
import com.cypher.desktop.core.Lyrics
import com.cypher.desktop.core.RecentSearch
import com.cypher.desktop.player.PlaybackState

/**
 * Surface colours the shell should use. With a custom background they turn translucent
 * so the picture or the glass glows show through, while the text keeps its contrast.
 */
val LocalShellSurface = staticCompositionLocalOf { CypherColors.Surface }
val LocalShellCard = staticCompositionLocalOf { CypherColors.Card }

@Composable
fun CypherApp(
    state: AppState,
    showWindowControls: Boolean = false,
    isMaximized: Boolean = false,
    onHeaderRegionChanged: (Int, List<WindowsChrome.HeaderRect>) -> Unit = { _, _ -> },
    onMinimize: () -> Unit = {},
    onToggleMaximize: () -> Unit = {},
    onCloseWindow: () -> Unit = {}
) {
    val ui by state.state.collectAsState()
    val playback by state.playback.collectAsState()
    val accent = Color(ui.data.preferences.accent)
    // The palette is applied during composition on purpose: the very first frame has to
    // carry the saved colours, otherwise the window flashes the defaults while opening.
    // `apply` ignores equal values, so this never loops.
    CypherColors.apply(ui.data.preferences.colors.toPalette())
    val background = ui.data.preferences.backgroundSettings()
    // Real translucency: the glass and the picture must show through the panels, not
    // just behind them. Glass is lighter because its own glow already adds contrast.
    val surface = when (background.mode) {
        "GLASS" -> CypherColors.Surface.copy(alpha = 0.58f)
        "IMAGE" -> CypherColors.Surface.copy(alpha = 0.70f)
        else -> CypherColors.Surface
    }
    val card = when (background.mode) {
        "GLASS" -> CypherColors.Card.copy(alpha = 0.62f)
        "IMAGE" -> CypherColors.Card.copy(alpha = 0.74f)
        else -> CypherColors.Card
    }

    // The lyrics panel (and every other glass surface) refracts the cover of what is
    // playing. Until a cover exists it falls back to the chosen background.
    val playingView = playback.track?.let { track ->
        viewOf(ui.data, track.id) ?: TrackView(track.id, track.title, track.artist, track.album, track.durationMs, track.artwork)
    }
    val coverSource = playingView?.artwork?.takeIf { it.isNotBlank() } ?: playingView?.artworkUrl
    val coverLoad = rememberArtworkState(coverSource)
    var coverFile by remember(coverSource) { mutableStateOf(com.cypher.desktop.core.ArtworkStore.cachedFile(coverSource)) }
    LaunchedEffect(coverLoad.status, coverSource) {
        if (coverLoad.status == com.cypher.desktop.core.ArtworkStore.Status.AVAILABLE) {
            coverFile = com.cypher.desktop.core.ArtworkStore.cachedFile(coverSource)
        }
    }

    CompositionLocalProviderCompat(surface, card) {
        CypherBackground(background, accent) {
            // One backdrop texture per window; every glass panel samples this same one.
            GlassBackdropProvider(
                mode = background.mode,
                imagePath = background.image,
                accent = accent
            ) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val wideRight = maxWidth >= 1080.dp
                val searchFocus = remember { FocusRequester() }
                // The rail itself grows (54 -> 212) and pushes the content, exactly as the
                // two menu references: the names and counts never cover the library.
                var railHover by remember { mutableStateOf(false) }
                val railWidth by animateDpAsState(
                    if (railHover || ui.libraryPanelOpen) 220.dp else 62.dp,
                    androidx.compose.animation.core.tween(200)
                )
                // Fixed: the reference panel never grows when the pointer enters it.
                val panelWidth = 301.dp

                val compactWidth = maxWidth < 900.dp
                Column(
                    Modifier
                        .fillMaxSize()
                        .focusable()
                        .onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown && event.isCtrlPressed && event.key == Key.K) {
                                searchFocus.requestFocus()
                                state.openSearch()
                                true
                            } else if (event.type == KeyEventType.KeyDown && event.key == Key.F11) {
                                state.setFullscreenKaraoke(!ui.fullscreenKaraoke)
                                true
                            } else if (event.type == KeyEventType.KeyDown && event.key == Key.Escape) {
                                if (ui.fullscreenKaraoke) {
                                    state.setFullscreenKaraoke(false)
                                    true
                                } else if (ui.playerExpanded) {
                                    state.collapsePlayer()
                                    true
                                } else {
                                    state.closeSearch()
                                    false
                                }
                            } else false
                        }
                        .onKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown || event.isCtrlPressed) return@onKeyEvent false
                            when (event.key) {
                                Key.Spacebar -> {
                                    state.togglePlayback()
                                    true
                                }
                                Key.DirectionLeft -> {
                                    if (event.isShiftPressed) state.playPrevious() else state.seekDeltaMs(-5000L)
                                    true
                                }
                                Key.DirectionRight -> {
                                    if (event.isShiftPressed) state.playNext() else state.seekDeltaMs(5000L)
                                    true
                                }
                                Key.DirectionUp -> {
                                    state.setVolume((playback.volume + 0.05f).coerceIn(0f, 1f))
                                    true
                                }
                                Key.DirectionDown -> {
                                    state.setVolume((playback.volume - 0.05f).coerceIn(0f, 1f))
                                    true
                                }
                                Key.M -> {
                                    state.toggleMute()
                                    true
                                }
                                else -> false
                            }
                        }
                ) {
                    AppTopBar(
                        ui = ui,
                        accent = accent,
                        state = state,
                        searchFocus = searchFocus,
                        compactWidth = compactWidth,
                        showWindowControls = showWindowControls,
                        isMaximized = isMaximized,
                        onHeaderRegionChanged = onHeaderRegionChanged,
                        onMinimize = onMinimize,
                        onToggleMaximize = onToggleMaximize,
                        onCloseWindow = onCloseWindow
                    )
                    Row(
                        // The dock floats over the content, so the side panels stay full height
                        // while scrollable lists pad their bottom above the dock.
                        Modifier.weight(1f).fillMaxWidth()
                            // A press anywhere outside the dropdown dismisses it, the same way
                            // the field's focus loss does.
                            .onPointerEvent(PointerEventType.Press) { state.closeSearch() }
                    ) {
                        CompactRail(
                            ui, accent, state,
                            width = railWidth,
                            expanded = railWidth > 120.dp,
                            onHover = { railHover = it }
                        )
                        Box(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 22.dp)) {
                            val activeArtist = ui.artistFilter
                            if (activeArtist != null) {
                                ArtistProfileView(activeArtist, ui, accent, state) { state.clearFilter() }
                            } else {
                                when (ui.screen) {
                                    Screen.HOME -> HomeView(ui, accent, state)
                                    Screen.LIBRARY -> LibraryView(ui, accent, state)
                                    Screen.FAVORITES -> FavoritesView(ui, accent, state)
                                    Screen.PLAYLISTS -> PlaylistsView(ui, accent, state)
                                    // Las escuchas se ven solo en el móvil. El PC las guarda
                                    // y las envía por Cypher Connect, pero no las muestra.
                                    Screen.STATS, Screen.WRAPPED -> HomeView(ui, accent, state)
                                    Screen.DOWNLOADS -> DownloadsView(ui, accent, state)
                                    Screen.ONLINE -> YouTubeView(ui, accent, state)
                                    Screen.IMPORT -> ImportView(ui, accent, state)
                                    Screen.SETTINGS -> SettingsView(ui, accent, state)
                                }
                            }
                        }
                        if (wideRight) {
                            if (ui.rightPanelOpen) {
                                // Hovering the panel widens it and the centre shrinks by the
                                // same amount, so the layout keeps its proportions.
                                RightInfoPanel(
                                    ui, playback, accent, state,
                                    Modifier.width(panelWidth)
                                )
                            } else {
                                CollapsedRightRail(accent, state)
                            }
                        }
                    }
                }


                val queueEndPadding = when {
                    wideRight && ui.rightPanelOpen -> 316.dp
                    wideRight -> 56.dp
                    else -> 16.dp
                }
                val dockAlpha by animateFloatAsState(
                    targetValue = if (ui.playerExpanded) 0f else 1f,
                    animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                    label = "DesktopDockAlpha"
                )
                FloatingPlayer(
                    playback, ui, accent, state,
                    queueEndPadding = queueEndPadding,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .graphicsLayer { alpha = dockAlpha }
                        // Like the PDF: the dock runs from the rail to the right panel
                        // instead of floating in the middle as a small pill.
                        // Geometry from the reference: 26 dp above the bottom edge and
                        // flush with the content column, not a floating pill.
                        .padding(start = 12.dp, end = 12.dp, bottom = 26.dp)
                )

                // The expanded screen sits above the shell: same player, more room.
                AnimatedVisibility(
                    visible = ui.playerExpanded,
                    enter = fadeIn(tween(durationMillis = 260, easing = FastOutSlowInEasing)) +
                        slideInVertically(
                            animationSpec = spring(
                                stiffness = Spring.StiffnessMediumLow,
                                dampingRatio = Spring.DampingRatioNoBouncy
                            ),
                            initialOffsetY = { it / 8 }
                        ),
                    exit = fadeOut(tween(durationMillis = 220, easing = FastOutSlowInEasing)) +
                        slideOutVertically(
                            animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                            targetOffsetY = { it / 8 }
                        )
                ) {
                    ExpandedPlayer(playback, ui, accent, state)
                }

                if (ui.fullscreenKaraoke) {
                    FullscreenKaraokeView(playback, ui, accent, state)
                }

                ui.lyricCardDialogTrack?.let { cardTrack ->
                    LyricCardDialog(
                        track = cardTrack,
                        ui = ui,
                        accent = accent,
                        onDismiss = { state.closeLyricCardDialog() }
                    )
                }

                if (ui.connectServerDialogOpen) {
                    ConnectServerDialog(
                        state = state,
                        accent = accent,
                        onDismiss = { state.closeConnectServerDialog() }
                    )
                }

                // First run: the local name, straight away. Also reachable later from
                // the profile menu, so there is no second, different rename screen.
                if (ui.profileSetup || !ui.data.profileSetupDone) {
                    ProfileSetupDialog(
                        initialName = ui.data.profile.displayName,
                        initialAvatarPath = ui.data.profile.avatarPath,
                        accent = accent,
                        firstRun = !ui.data.profileSetupDone,
                        onPickAvatar = { onPicked ->
                            state.openFilePicker(
                                FilePickerConfig(
                                    title = "Elige tu foto de perfil",
                                    subtitle = "Imagen PNG, JPG o WEBP para tu avatar.",
                                    extensions = setOf("png", "jpg", "jpeg", "webp"),
                                    onPick = { files -> files.firstOrNull()?.let(onPicked) }
                                )
                            )
                        },
                        onDismiss = { state.closeProfileSetup() },
                        onSave = { name, avatarFile, clearAvatar ->
                            state.saveProfile(name, avatarFile, clearAvatar)
                        }
                    )
                }

                // One picker for the whole app, configured by whoever opened it.
                ui.filePicker?.let { picker ->
                    FilePickerDialog(picker, accent, onDismiss = { state.closeFilePicker() })
                }

                if (ui.searchOpen) {
                    Popup(
                        alignment = Alignment.TopCenter,
                        offset = IntOffset(0, 84),
                        onDismissRequest = { state.closeSearch() },
                        properties = PopupProperties(focusable = false)
                    ) {
                        SearchPanel(ui, accent, state)
                    }
                }

                val pendingUpdate = ui.updateState.available
                if (pendingUpdate != null && (!ui.updateState.bannerDismissed || ui.updateState.downloading)) {
                    UpdateNotificationCard(
                        update = pendingUpdate,
                        updateState = ui.updateState,
                        accent = accent,
                        onInstall = { state.installUpdate() },
                        onDismiss = { state.dismissUpdateBanner() },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 64.dp, end = 16.dp)
                    )
                }
            }
            }
        }
    }
}

@Composable
private fun CompositionLocalProviderCompat(surface: Color, card: Color, content: @Composable () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(
        LocalShellSurface provides surface,
        LocalShellCard provides card,
        content = content
    )
}

/* ------------------------------------------------------------- icon rail */

@Composable
private fun CompactRail(
    ui: UiState,
    accent: Color,
    state: AppState,
    width: androidx.compose.ui.unit.Dp,
    expanded: Boolean,
    onHover: (Boolean) -> Unit
) {
    Column(
        Modifier
            .width(width)
            .fillMaxHeight()
            .padding(start = 8.dp)
            .background(CypherColors.Surface, RoundedCornerShape(18.dp))
            .border(1.dp, CypherColors.Border, RoundedCornerShape(18.dp))
            .onPointerEvent(PointerEventType.Enter) { onHover(true) }
            .onPointerEvent(PointerEventType.Exit) { onHover(false) }
            .padding(vertical = 12.dp, horizontal = 6.dp),
        horizontalAlignment = if (expanded) Alignment.Start else Alignment.CenterHorizontally
    ) {
        Box(
            Modifier.size(36.dp)
                .background(accent, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.MusicNote, "Cypher", tint = Color(0xFF14101A), modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.height(14.dp))
        RailButton(Lucide.Home, "Inicio", ui.screen == Screen.HOME, accent, expanded) { state.select(Screen.HOME) }
        Spacer(Modifier.height(12.dp))
        RailButton(Lucide.ListMusic, "Playlists", ui.screen == Screen.PLAYLISTS, accent, expanded) {
            state.setLibraryPanel(false)
            state.select(Screen.PLAYLISTS)
        }
        Spacer(Modifier.height(12.dp))
        RailButton(Lucide.Heart, "Favoritos", ui.screen == Screen.FAVORITES, accent, expanded) { state.select(Screen.FAVORITES) }

        if (expanded) {
            Spacer(Modifier.height(16.dp))
            Row(
                Modifier.fillMaxWidth().padding(start = 11.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "PLAYLISTS", color = CypherColors.TextTertiary, fontSize = 8.sp,
                    letterSpacing = 1.2.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f)
                )
                Box(
                    Modifier.size(22.dp).clip(CircleShape).background(accent.copy(alpha = 0.20f))
                        .clickable { state.createPlaylist("Nueva lista")?.let { id -> state.openPlaylist(id) } },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Lucide.Plus, "Crear playlist", tint = accent, modifier = Modifier.size(14.dp))
                }
            }
            Spacer(Modifier.height(6.dp))
            LazyColumn(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(bottom = 104.dp)
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        val fadeHeight = 28.dp.toPx().coerceAtMost(size.height)
                        if (fadeHeight > 0f && size.height > 0f) {
                            val startY = (size.height - fadeHeight).coerceAtLeast(0f)
                            drawRect(
                                brush = Brush.verticalGradient(
                                    colors = listOf(Color.Black, Color.Transparent),
                                    startY = startY,
                                    endY = size.height
                                ),
                                blendMode = BlendMode.DstIn
                            )
                        }
                    },
                contentPadding = PaddingValues(bottom = 26.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items(ui.data.playlists, key = { it.id }) { playlist ->
                    RailPlaylistRow(playlist, ui, accent, state)
                }
            }
        } else {
            Spacer(Modifier.weight(1f))
        }
    }
}

/** One playlist in the expanded rail: cover, name and the song count underneath. */
@Composable
private fun RailPlaylistRow(playlist: com.cypher.desktop.core.Playlist, ui: UiState, accent: Color, state: AppState) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Row(
        Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(10.dp))
            .background(if (hovered) CypherColors.Pill.copy(alpha = 0.5f) else Color.Transparent)
            .hoverable(interaction)
            .clickable { state.openPlaylist(playlist.id) }
            .padding(horizontal = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PlaylistArtwork(ui.data, playlist, 36, accent)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                playlist.name, color = CypherColors.TextPrimary, fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Text(
                "${playlist.trackIds.size} canciones", color = CypherColors.TextTertiary,
                fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun RailButton(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    accent: Color,
    showLabel: Boolean = false,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Row(
        Modifier.height(42.dp).fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(
                when {
                    selected -> accent.copy(alpha = 0.18f)
                    hovered -> CypherColors.Pill.copy(alpha = 0.6f)
                    else -> Color.Transparent
                }
            )
            .hoverable(interaction)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            icon, label,
            tint = if (selected) accent else CypherColors.TextSecondary,
            modifier = Modifier.size(20.dp)
        )
        // Collapsed the rail is icons only, like the reference; expanded it names itself.
        if (showLabel) {
            Spacer(Modifier.width(12.dp))
            Text(
                label, color = if (selected) CypherColors.TextPrimary else CypherColors.TextSecondary,
                fontSize = 12.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/* --------------------------------------------------------- library flyout */

@Composable
private fun LibraryFlyout(
    ui: UiState,
    accent: Color,
    state: AppState,
    onHover: (Boolean) -> Unit,
    onClose: () -> Unit
) {
    Column(
        Modifier
            .width(304.dp)
            .fillMaxHeight()
            // Flat like the reference drawing: no glass, no shadow, just a surface.
            .background(CypherColors.Surface, RoundedCornerShape(20.dp))
            .border(1.dp, CypherColors.Border, RoundedCornerShape(20.dp))
            .onPointerEvent(PointerEventType.Enter) { onHover(true) }
            .onPointerEvent(PointerEventType.Exit) { onHover(false) }
            .padding(top = 14.dp)
    ) {
        // Only playlists live here: no favorites, no stats, no downloads, no history.
        // One header, one "+", then the list.
        Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Playlists", color = CypherColors.TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Box(
                Modifier.size(32.dp).clip(CircleShape)
                    .background(accent.copy(alpha = 0.20f))
                    .clickable { state.createPlaylist("Nueva lista")?.let { id -> state.openPlaylist(id) }; onClose() },
                contentAlignment = Alignment.Center
            ) {
                Icon(Lucide.Plus, "Crear playlist", tint = accent, modifier = Modifier.size(18.dp))
            }
        }
        if (ui.data.playlists.isEmpty()) {
            Text(
                "Todavía no hay playlists. Crea la primera con el botón de arriba.",
                color = CypherColors.TextTertiary,
                fontSize = 11.sp,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)
            )
        }
        LazyColumn(Modifier.fillMaxSize().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items(ui.data.playlists, key = { it.id }) { playlist ->
                val interaction = remember { MutableInteractionSource() }
                val hovered by interaction.collectIsHoveredAsState()
                Row(
                    Modifier.fillMaxWidth()
                        .background(if (hovered) CypherColors.Pill.copy(alpha = 0.5f) else Color.Transparent)
                        .hoverable(interaction)
                        .clickable { state.openPlaylist(playlist.id); onClose() }
                        .height(56.dp)
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PlaylistArtwork(ui.data, playlist, 42, accent)
                    Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                        Text(
                            playlist.name,
                            color = CypherColors.TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            "${playlist.trackIds.size} canciones",
                            color = CypherColors.TextTertiary,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

/**
 * A full-height hover sensor. Without it the panel could only be opened with the
 * keyboard shortcut, because an empty list has no pointer target.
 */
@Composable
private fun ScaffoldHoverArea(onHover: (Boolean) -> Unit, content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .onPointerEvent(PointerEventType.Enter) { onHover(true) }
            .onPointerEvent(PointerEventType.Exit) { onHover(false) },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        content()
    }
}

@Composable
private fun UpdateNotificationCard(
    update: com.cypher.desktop.core.AvailableUpdate,
    updateState: com.cypher.desktop.app.UpdateState,
    accent: Color,
    onInstall: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier
            .width(332.dp)
            .shadow(18.dp, RoundedCornerShape(16.dp))
            .clip(RoundedCornerShape(16.dp))
            .background(CypherColors.Surface.copy(alpha = 0.97f))
            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(accent.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Download, null, tint = accent, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "Actualización disponible",
                    color = CypherColors.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Cypher PC ${update.version}",
                    color = accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            if (!updateState.downloading) {
                IconButton(onClick = onDismiss, modifier = Modifier.size(26.dp)) {
                    Icon(Icons.Rounded.Close, "Cerrar", tint = CypherColors.TextTertiary, modifier = Modifier.size(15.dp))
                }
            }
        }
        val notes = update.releaseNotes?.trim().orEmpty()
        if (notes.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                notes,
                color = CypherColors.TextSecondary,
                fontSize = 11.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(10.dp))
        if (updateState.downloading) {
            Text(
                "Descargando instalador… ${(updateState.progress * 100).toInt()}%",
                color = accent,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(6.dp))
            Box(
                Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(CypherColors.Pill)
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(updateState.progress.coerceIn(0f, 1f))
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(accent)
                )
            }
        } else {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss) {
                    Text("Más tarde", color = CypherColors.TextSecondary, fontSize = 11.sp)
                }
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(accent)
                        .clickable(onClick = onInstall)
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Text("Actualizar ahora", color = Color(0xFF14101A), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        updateState.error?.let { err ->
            Spacer(Modifier.height(6.dp))
            Text(err, color = CypherColors.Danger, fontSize = 10.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/* --------------------------------------------------------------- top bar */

@Composable
private fun AppTopBar(
    ui: UiState,
    accent: Color,
    state: AppState,
    searchFocus: FocusRequester,
    compactWidth: Boolean = false,
    showWindowControls: Boolean = false,
    isMaximized: Boolean = false,
    onHeaderRegionChanged: (Int, List<WindowsChrome.HeaderRect>) -> Unit = { _, _ -> },
    onMinimize: () -> Unit = {},
    onToggleMaximize: () -> Unit = {},
    onCloseWindow: () -> Unit = {}
) {
    var searchFocused by remember { mutableStateOf(false) }
    var headerHeightPx by remember { mutableStateOf(0) }
    var leftRect by remember { mutableStateOf<WindowsChrome.HeaderRect?>(null) }
    var centerRect by remember { mutableStateOf<WindowsChrome.HeaderRect?>(null) }
    var rightRect by remember { mutableStateOf<WindowsChrome.HeaderRect?>(null) }

    LaunchedEffect(showWindowControls, headerHeightPx, leftRect, centerRect, rightRect) {
        if (showWindowControls && headerHeightPx > 0) {
            onHeaderRegionChanged(headerHeightPx, listOfNotNull(leftRect, centerRect, rightRect))
        }
    }

    Row(
        Modifier
            .fillMaxWidth()
            .height(54.dp)
            .onGloballyPositioned { headerHeightPx = it.size.height }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Left zone: one circular button, and it means Settings. It is not a home button,
        // it is not the library, and it never changes its meaning with the screen.
        Box(
            Modifier.padding(end = 8.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                Modifier.size(40.dp).clip(CircleShape)
                    .onGloballyPositioned { coords ->
                        val b = coords.boundsInWindow()
                        leftRect = WindowsChrome.HeaderRect(b.left.toInt(), b.top.toInt(), b.right.toInt(), b.bottom.toInt())
                    }
                    .background(
                        if (ui.screen == Screen.SETTINGS) accent.copy(alpha = 0.22f)
                        else CypherColors.Pill.copy(alpha = 0.55f)
                    )
                    .clickable { state.select(Screen.SETTINGS) },
                contentAlignment = Alignment.Center
            ) {
                // The three dots are the settings button, as in the reference layout.
                Icon(
                    Lucide.MoreHorizontal, "Ajustes",
                    tint = if (ui.screen == Screen.SETTINGS) accent else CypherColors.TextSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Box(
            Modifier.weight(1f).padding(horizontal = if (compactWidth) 8.dp else 14.dp),
            contentAlignment = Alignment.Center
        ) {
            // One circle and one pill, both 42 dp tall. Using BasicTextField avoids Material 3's
            // default 16dp vertical padding that clipped the placeholder inside a 42dp pill.
            Row(
                Modifier
                    .widthIn(max = 504.dp)
                    .fillMaxWidth()
                    .onGloballyPositioned { coords ->
                        val b = coords.boundsInWindow()
                        centerRect = WindowsChrome.HeaderRect(b.left.toInt(), b.top.toInt(), b.right.toInt(), b.bottom.toInt())
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Box(
                    Modifier.size(42.dp).clip(CircleShape)
                        .background(if (ui.query.isNotBlank()) accent.copy(alpha = 0.22f) else CypherColors.Pill.copy(alpha = 0.75f))
                        .clickable { searchFocus.requestFocus(); state.openSearch() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Lucide.Search, "Buscar", tint = CypherColors.TextSecondary, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(6.dp))
                Row(
                    Modifier
                        .weight(1f)
                        .widthIn(max = 456.dp)
                        .height(42.dp)
                        .clip(RoundedCornerShape(21.dp))
                        .background(CypherColors.Pill.copy(alpha = 0.45f))
                        .border(
                            width = 1.dp,
                            color = if (searchFocused) accent.copy(alpha = 0.55f) else CypherColors.Border,
                            shape = RoundedCornerShape(21.dp)
                        )
                        .padding(start = 16.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BasicTextField(
                        value = ui.query,
                        onValueChange = { state.setQuery(it); state.openSearch() },
                        singleLine = true,
                        textStyle = TextStyle(color = CypherColors.TextPrimary, fontSize = 13.sp),
                        cursorBrush = SolidColor(accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = {
                            state.recordQuerySearch(ui.query)
                            state.openSearch()
                        }),
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(searchFocus)
                            .onFocusChanged {
                                searchFocused = it.isFocused
                                if (it.isFocused) state.openSearch()
                            },
                        decorationBox = { innerTextField ->
                            Box(contentAlignment = Alignment.CenterStart) {
                                if (ui.query.isEmpty()) {
                                    Text(
                                        "¿Qué quieres reproducir?",
                                        color = CypherColors.TextTertiary,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                innerTextField()
                            }
                        }
                    )
                    if (ui.query.isNotBlank()) {
                        IconButton(onClick = { state.setQuery("") }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.Close, "Limpiar", tint = CypherColors.TextTertiary, modifier = Modifier.size(16.dp))
                        }
                    } else if (!compactWidth) {
                        Box(Modifier.padding(end = 4.dp).background(CypherColors.Pill, RoundedCornerShape(7.dp)).padding(horizontal = 7.dp, vertical = 3.dp)) {
                            Text("Ctrl K", color = CypherColors.TextTertiary, fontSize = 10.sp)
                        }
                    }
                }
            }
        }
        // Right zone: local profile + integrated window controls (natural width so buttons never clip).
        Box(
            Modifier.padding(start = 8.dp),
            contentAlignment = Alignment.CenterEnd
        ) {
            Row(
                Modifier.onGloballyPositioned { coords ->
                    val b = coords.boundsInWindow()
                    rightRect = WindowsChrome.HeaderRect(b.left.toInt(), b.top.toInt(), b.right.toInt(), b.bottom.toInt())
                },
                verticalAlignment = Alignment.CenterVertically
            ) {
            Box(contentAlignment = Alignment.CenterEnd) {
                var profileMenu by remember { mutableStateOf(false) }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .hoverable(remember { MutableInteractionSource() })
                        .clickable { profileMenu = true }
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                ) {
                    ProfileAvatar(
                        displayName = ui.data.profile.displayName,
                        avatarPath = ui.data.profile.avatarPath,
                        size = 34,
                        accent = accent,
                        fontSizeSp = 11
                    )
                    if (!compactWidth) {
                        Spacer(Modifier.width(9.dp))
                        Column {
                            Text(
                                ui.data.profile.displayName.ifBlank { "Tu perfil" },
                                color = CypherColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "Perfil local",
                                color = CypherColors.TextTertiary, fontSize = 10.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(Modifier.width(4.dp))
                    Icon(Lucide.ChevronDown, "Opciones del perfil", tint = CypherColors.TextTertiary, modifier = Modifier.size(16.dp))
                }
                androidx.compose.material3.DropdownMenu(
                    expanded = profileMenu,
                    onDismissRequest = { profileMenu = false },
                    shape = RoundedCornerShape(14.dp),
                    containerColor = Color.Transparent,
                    border = null,
                    shadowElevation = 14.dp
                ) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .cypherGlass(accent = accent, cornerRadiusDp = 14f, opacity = 0.78f, density = 0.70f, strength = 0.85f)
                            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(14.dp))
                    ) {
                        Column {
                            androidx.compose.material3.DropdownMenuItem(
                                text = { Text("Cambiar nombre", fontSize = 13.sp) },
                                onClick = { profileMenu = false; state.openProfileSetup() }
                            )
                            androidx.compose.material3.DropdownMenuItem(
                                text = { Text(if (ui.data.profile.avatarPath.isNullOrBlank()) "Añadir foto" else "Cambiar foto", fontSize = 13.sp) },
                                onClick = {
                                    profileMenu = false
                                    state.openFilePicker(
                                        FilePickerConfig(
                                            title = "Elige tu foto de perfil",
                                            subtitle = "Imagen PNG, JPG o WEBP para tu avatar.",
                                            extensions = setOf("png", "jpg", "jpeg", "webp"),
                                            onPick = { files -> files.firstOrNull()?.let { state.setProfileAvatar(it) } }
                                        )
                                    )
                                }
                            )
                            if (!ui.data.profile.avatarPath.isNullOrBlank()) {
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { Text("Quitar foto", fontSize = 13.sp) },
                                    onClick = { profileMenu = false; state.setProfileAvatar(null) }
                                )
                            }
                            androidx.compose.material3.DropdownMenuItem(
                                text = { Text("Ajustes", fontSize = 13.sp) },
                                onClick = { profileMenu = false; state.select(Screen.SETTINGS) }
                            )
                        }
                    }
                }
            }
            if (showWindowControls) {
                Spacer(Modifier.width(8.dp))
                WindowCaptionButton(
                    icon = Icons.Rounded.Remove,
                    contentDescription = "Minimizar",
                    onClick = onMinimize
                )
                WindowCaptionButton(
                    icon = if (isMaximized) Icons.Rounded.FilterNone else Icons.Rounded.CropSquare,
                    contentDescription = if (isMaximized) "Restaurar" else "Maximizar",
                    onClick = onToggleMaximize,
                    iconSize = 14
                )
                WindowCaptionButton(
                    icon = Icons.Rounded.Close,
                    contentDescription = "Cerrar",
                    isClose = true,
                    onClick = onCloseWindow
                )
            }
            }
        }
    }
}

@Composable
private fun WindowCaptionButton(
    icon: ImageVector,
    contentDescription: String,
    isClose: Boolean = false,
    iconSize: Int = 16,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val bg = when {
        hovered && isClose -> CypherColors.Danger.copy(alpha = 0.85f)
        hovered -> Color.White.copy(alpha = 0.10f)
        else -> Color.Transparent
    }
    val tint = if (hovered && isClose) Color.White else CypherColors.TextSecondary
    Box(
        Modifier
            .width(36.dp)
            .height(32.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .hoverable(interactionSource)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription, tint = tint, modifier = Modifier.size(iconSize.dp))
    }
}

/* ------------------------------------------------------------ search menu */

private data class SearchEntry(
    val kind: String,
    val title: String,
    val subtitle: String,
    val artwork: String?,
    val onClick: () -> Unit
)

@Composable
private fun SearchPanel(ui: UiState, accent: Color, state: AppState) {
    val data = ui.data
    val query = ui.query.trim()
    // YouTube Music is part of the search, not a separate screen: a short pause after
    // typing is enough, so the field never fires a request per keystroke.
    LaunchedEffect(query) {
        if (query.length >= 2) {
            kotlinx.coroutines.delay(450)
            if (state.state.value.query.trim() == query && !ui.onlineBusy) {
                state.setOnlineQuery(query)
                state.searchOnline()
            }
        }
    }
    val entries = remember(query, data) {
        if (query.isBlank()) emptyList() else buildList {
            val q = query.lowercase()
            data.search(query).take(6).forEach { track ->
                add(
                    SearchEntry("Canción", track.title, track.artist.ifBlank { "Sin artista" }, track.artwork) {
                        state.recordEntitySearch("TRACK", track.id)
                        state.playQueue(listOf(track.id))
                        state.closeSearch()
                    }
                )
            }
            data.remoteTracks.filter {
                it.title.lowercase().contains(q) || it.artist.lowercase().contains(q)
            }.take(3).forEach { remote ->
                add(
                    SearchEntry("Canción · YouTube", remote.title, remote.artist, remote.artworkUrl) {
                        state.recordEntitySearch("REMOTE", remote.id)
                        state.playQueue(listOf(remote.id))
                        state.closeSearch()
                    }
                )
            }
            data.albums.filter { it.name.lowercase().contains(q) || it.artist.lowercase().contains(q) }
                .take(3).forEach { album ->
                    add(SearchEntry("Álbum", album.name, album.artist, null) {
                        state.recordEntitySearch("ALBUM", album.name)
                        state.select(Screen.LIBRARY)
                        state.setLibrarySection(com.cypher.desktop.app.LibrarySection.ALBUMS)
                        state.openAlbum(album.name)
                        state.closeSearch()
                    })
                }
            val onlineMatchedArtists = if (ui.onlineQuery.equals(query, ignoreCase = true)) {
                ui.onlineArtistHits
            } else {
                emptyList()
            }
            onlineMatchedArtists.take(3).forEach { ytArtist ->
                add(
                    SearchEntry(
                        "Artista · YouTube Music",
                        ytArtist.name,
                        ytArtist.subtitle.ifBlank { "Perfil de artista" },
                        ytArtist.thumbnailUrl
                    ) {
                        state.recordEntitySearch("ARTIST", ytArtist.name)
                        state.openArtist(ytArtist.name, ytArtist.browseId)
                        state.closeSearch()
                    }
                )
            }
            val onlineNames = onlineMatchedArtists.map { it.name.lowercase() }.toSet()
            data.artists
                .filter { it.name.lowercase().contains(q) && it.name.lowercase() !in onlineNames }
                .take(3)
                .forEach { artist ->
                    add(SearchEntry("Artista", artist.name, "${artist.tracks.size} pistas", artist.tracks.firstOrNull()?.artwork) {
                        state.recordEntitySearch("ARTIST", artist.name)
                        state.openArtist(artist.name)
                        state.closeSearch()
                    })
                }
            data.playlists.filter { it.name.lowercase().contains(q) }.take(3).forEach { playlist ->
                add(SearchEntry("Lista", playlist.name, data.profile.displayName, playlist.artwork) {
                    state.recordEntitySearch("PLAYLIST", playlist.id)
                    state.openPlaylist(playlist.id)
                    state.closeSearch()
                })
            }
            // Results from the YouTube Music search, when the user already ran it for
            // this same query. Nothing is fetched just by typing.
            if (ui.onlineQuery.equals(query, ignoreCase = true)) {
                ui.onlineHits.take(4).forEach { hit ->
                    add(SearchEntry("YouTube Music", hit.title, hit.artist, hit.thumbnail) {
                        state.recordQuerySearch(query)
                        state.playOnline(hit)
                        state.closeSearch()
                    })
                }
            }
        }
    }

    Column(
        Modifier
            .width(560.dp)
            .background(CypherColors.Surface, RoundedCornerShape(16.dp))
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
            .padding(vertical = 10.dp)
    ) {
        if (query.isBlank()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Búsquedas recientes", color = CypherColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (data.recentSearches.isNotEmpty()) {
                    TextButton(onClick = { state.clearRecentSearches() }) {
                        Text("Limpiar", color = accent, fontSize = 11.sp)
                    }
                }
            }
            if (data.recentSearches.isEmpty()) {
                Text(
                    "Busca canciones, álbumes, artistas o listas. Lo que abras quedará aquí.",
                    color = CypherColors.TextTertiary,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                )
            }
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(data.recentSearches, key = { it.key }) { entry ->
                    RecentRow(entry, accent, state)
                }
            }
        } else if (entries.isEmpty()) {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Text("Sin resultados para «$query»", color = CypherColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text("Tu biblioteca no tiene coincidencias.", color = CypherColors.TextTertiary, fontSize = 11.sp)
                Spacer(Modifier.height(8.dp))
                if (ui.onlineBusy) {
                    Text("Buscando en YouTube Music…", color = accent, fontSize = 12.sp)
                } else {
                    TextButton(onClick = { state.setOnlineQuery(query); state.searchOnline() }) {
                        Text("Buscar «$query» en YouTube Music", color = accent, fontSize = 12.sp)
                    }
                }
            }
        } else {
            LazyColumn(Modifier.heightIn(max = 440.dp)) {
                item {
                    if (ui.onlineBusy) {
                        Text(
                            "Buscando también en YouTube Music…",
                            color = CypherColors.TextTertiary, fontSize = 10.sp,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                    } else if (!ui.onlineQuery.equals(query, ignoreCase = true)) {
                        TextButton(
                            onClick = { state.setOnlineQuery(query); state.searchOnline() },
                            modifier = Modifier.padding(start = 6.dp)
                        ) { Text("Añadir resultados de YouTube Music", color = accent, fontSize = 11.sp) }
                    }
                }
                items(entries) { entry ->
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable { entry.onClick() }
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.size(40.dp).clip(RoundedCornerShape(9.dp))) {
                            if (entry.artwork != null) {
                                Artwork(TrackView(entry.title, entry.title, "", "", 0, entry.artwork), 40, accent)
                            } else {
                                Box(Modifier.fillMaxSize().background(CypherColors.Pill), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Rounded.Album, null, tint = accent, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                            Text(entry.title, color = CypherColors.TextPrimary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${entry.kind} · ${entry.subtitle}", color = CypherColors.TextTertiary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Icon(Lucide.Play, null, tint = CypherColors.TextTertiary, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentRow(entry: RecentSearch, accent: Color, state: AppState) {
    val label = when (entry.kind) {
        "QUERY" -> "Búsqueda"
        "PLAYLIST" -> "Lista"
        "ALBUM" -> "Álbum"
        "ARTIST" -> "Artista"
        else -> "Canción"
    }
    Row(
        Modifier.fillMaxWidth()
            .clickable { state.openRecentSearch(entry) }
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(9.dp))) {
            if (entry.artwork != null) {
                Artwork(TrackView(entry.key, entry.title, "", "", 0, entry.artwork), 40, accent)
            } else {
                Box(Modifier.fillMaxSize().background(CypherColors.Pill), contentAlignment = Alignment.Center) {
                    Icon(
                        if (entry.kind == "QUERY") Lucide.Search else Icons.Rounded.Album,
                        null, tint = accent, modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(entry.title, color = CypherColors.TextPrimary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOf(label, entry.subtitle).filter { it.isNotBlank() && it != label }.distinct().joinToString(" · ").ifBlank { label },
                color = CypherColors.TextTertiary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = { state.removeRecentSearch(entry.key) }) {
            Icon(Icons.Rounded.Delete, "Quitar de recientes", tint = CypherColors.TextTertiary, modifier = Modifier.size(15.dp))
        }
    }
}

/* ------------------------------------------------------------ right panel */

@Composable
private fun RightInfoPanel(ui: UiState, playback: PlaybackState, accent: Color, state: AppState, modifier: Modifier) {
    val track = playback.track
    val view = track?.let { viewOf(ui.data, it.id) ?: TrackView(it.id, it.title, it.artist, it.album, it.durationMs, it.artwork) }
    val storedLyrics = view?.let { ui.data.lyric(it.id) }
    val lyricsState = rememberSongLyrics(ui.data, view, track?.path)
    val lyrics = lyricsState.lines
    // The panel paints with the record's own tones when the lyrics ask for them.
    val coverBitmap = rememberArtwork(view?.artwork?.takeIf { it.isNotBlank() } ?: view?.artworkUrl)
    val coverColors = rememberCoverPalette(coverBitmap, accent)
    Column(
        modifier
            .fillMaxHeight()
            .padding(end = 12.dp)
            .clip(RoundedCornerShape(20.dp))
            .cypherGlass(accent = accent, cornerRadiusDp = 20f, opacity = 0.72f, density = 0.58f, strength = 0.90f)
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(20.dp))
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("EN REPRODUCCIÓN", color = CypherColors.TextSecondary, fontSize = 9.sp, letterSpacing = 1.3.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            IconButton(onClick = state::expandPlayer) {
                Icon(Icons.Rounded.OpenInFull, "Vista ampliada", tint = CypherColors.TextTertiary, modifier = Modifier.size(17.dp))
            }
            IconButton(onClick = state::toggleRightPanel) {
                Icon(Lucide.ChevronRight, "Contraer panel", tint = CypherColors.TextTertiary, modifier = Modifier.size(18.dp))
            }
        }
        Spacer(Modifier.height(6.dp))
        // Square by construction: the panel is narrower than 292 dp, so a fixed height
        // left a portrait rectangle. The cover now follows the panel width.
        BoxWithConstraints(
            Modifier.fillMaxWidth().aspectRatio(1f)
                .clip(RoundedCornerShape(20.dp))
                .background(CypherColors.Pill),
            contentAlignment = Alignment.Center
        ) {
            if (view != null) {
                Artwork(view, maxWidth.value.toInt(), accent)
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Album, null, tint = accent.copy(alpha = 0.5f), modifier = Modifier.size(56.dp))
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(
                    view?.title ?: "Nada en reproducción",
                    color = CypherColors.TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    view?.artist?.ifBlank { "Elige una canción" } ?: "Elige una canción de tu biblioteca",
                    color = CypherColors.TextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = if (view?.artist?.isNotBlank() == true) {
                        Modifier.clickable { state.openArtist(view.artist) }
                    } else Modifier
                )
            }
            if (view != null) {
                IconButton(onClick = { state.toggleFavorite(view.id) }) {
                    val fav = ui.data.isFavorite(view.id)
                    Icon(
                        if (fav) Lucide.Heart else Lucide.Heart,
                        if (fav) "Quitar de favoritos" else "Añadir a favoritos",
                        tint = if (fav) accent else CypherColors.TextTertiary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
        if (view?.album?.isNotBlank() == true) {
            Spacer(Modifier.height(6.dp))
            Text(
                view.album,
                color = accent, fontSize = 11.sp,
                modifier = Modifier.clickable {
                    state.select(Screen.LIBRARY)
                    state.setLibrarySection(com.cypher.desktop.app.LibrarySection.ALBUMS)
                    state.openAlbum(view.album)
                }
            )
        }
        Spacer(Modifier.height(14.dp))
        RightPanelTabs(ui, accent, state)
        Spacer(Modifier.height(10.dp))
        if (ui.rightPanelTab == "COLA") {
            QueueTab(ui, playback, accent, state, Modifier.fillMaxWidth().weight(1f))
            return@Column
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("LETRAS", color = CypherColors.TextSecondary, fontSize = 9.sp, letterSpacing = 1.3.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            if (storedLyrics != null) {
                Text(
                    when (storedLyrics.source) {
                        "IMPORTED" -> "Importada · ${if (storedLyrics.synced) "LRC" else "sin tiempos"}"
                        "SYNCED" -> "Sincronizada"
                        else -> "Guardada · ${if (storedLyrics.synced) "LRC" else "sin tiempos"}"
                    },
                    color = accent.copy(alpha = 0.85f), fontSize = 9.sp
                )
                if (storedLyrics.source == "IMPORTED" && view != null) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "Cambiar",
                        color = CypherColors.TextTertiary.copy(alpha = 0.75f),
                        fontSize = 9.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .clickable {
                                state.openFilePicker(
                                    FilePickerConfig(
                                        title = "Cambiar letra",
                                        subtitle = "Archivos .lrc o .txt con la letra sincronizada.",
                                        extensions = setOf("lrc", "txt"),
                                        onPick = { files ->
                                            files.firstOrNull()?.let { state.notify(state.importLyricsFile(it, view.id)) }
                                        }
                                    )
                                )
                            }
                            .padding(horizontal = 5.dp, vertical = 2.dp)
                    )
                }
            } else if (track != null) {
                // The cached YouTube audio lives in a local file, so the path no longer
                // tells the source; the id does.
                val fromYouTube = track.id.startsWith("yt:") || track.path.contains("stream-cache")
                Text(
                    if (fromYouTube) "YouTube Music" else "Local",
                    color = CypherColors.TextTertiary, fontSize = 9.sp
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        if (lyrics.isEmpty()) {
            Box(
                // No filled card: an empty panel with a big grey block reads as a broken
                // component, a quiet centred note reads as "there is nothing here yet".
                Modifier.fillMaxWidth().weight(1f).padding(14.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Lucide.ListMusic, null, tint = CypherColors.TextTertiary.copy(alpha = 0.7f), modifier = Modifier.size(22.dp))
                    Spacer(Modifier.height(8.dp))
                    Text("Sin letras disponibles", color = CypherColors.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Cypher no ha encontrado letras para esta canción.",
                        color = CypherColors.TextTertiary, fontSize = 10.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    if (view != null) {
                        Spacer(Modifier.height(10.dp))
                        TextButton(onClick = {
                            state.openFilePicker(
                                FilePickerConfig(
                                    title = "Elige la letra",
                                    subtitle = "Archivos .lrc o .txt con la letra sincronizada.",
                                    extensions = setOf("lrc", "txt"),
                                    onPick = { files ->
                                        files.firstOrNull()?.let { state.notify(state.importLyricsFile(it, view.id)) }
                                    }
                                )
                            )
                        }) {
                            Text("Añadir letra .lrc", color = accent, fontSize = 11.sp)
                        }
                    }
                }
            }
        } else {
            LyricsStage(
                lines = lyrics,
                positionMs = playback.positionMs,
                prefs = ui.data.preferences,
                accent = accent,
                artworkColors = coverColors,
                fullscreen = false,
                playing = playback.playing,
                durationMs = playback.durationMs,
                modifier = Modifier.fillMaxWidth().weight(1f)
            )
        }
    }
}

/** LETRAS / COLA: the two things the info panel shows without leaving the song. */
@Composable
private fun RightPanelTabs(ui: UiState, accent: Color, state: AppState) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("LETRAS", "COLA").forEach { id ->
            val selected = ui.rightPanelTab == id
            Box(
                Modifier
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (selected) accent.copy(alpha = 0.18f) else Color.Transparent)
                    .clickable { state.setRightPanelTab(id) }
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(
                    id,
                    color = if (selected) accent else CypherColors.TextTertiary,
                    fontSize = 9.sp, letterSpacing = 1.3.sp, fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

/** The queue as a plain list: tapping a row jumps to it, so nothing is hidden. */
@Composable
private fun QueueTab(ui: UiState, playback: PlaybackState, accent: Color, state: AppState, modifier: Modifier) {
    if (ui.queue.isEmpty()) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Text("La cola está vacía", color = CypherColors.TextSecondary, fontSize = 12.sp)
        }
        return
    }
    val current = ui.queue.getOrNull(ui.queueIndex)
    Column(modifier) {
        Row(
            Modifier.fillMaxWidth().padding(bottom = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "${ui.queue.size} en cola",
                color = CypherColors.TextTertiary,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                "Vaciar",
                color = accent,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { state.clearQueue() }
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            )
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(ui.queue.size) { index ->
                val id = ui.queue[index]
                val view = viewOf(ui.data, id) ?: return@items
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { state.playQueue(ui.queue, index) }
                        .padding(vertical = 6.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Artwork(view, 34, accent)
                    Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                        Text(
                            view.title,
                            color = if (id == playback.track?.id) accent else CypherColors.TextPrimary,
                            fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            view.artist, color = CypherColors.TextTertiary, fontSize = 10.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (id == current && id == playback.track?.id) {
                        Icon(Icons.Rounded.Equalizer, null, tint = accent, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                    }
                    IconButton(
                        onClick = { state.removeFromQueue(index) },
                        modifier = Modifier.size(24.dp)
                    ) {
                        Icon(Icons.Rounded.Close, "Quitar de la cola", tint = CypherColors.TextTertiary, modifier = Modifier.size(13.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun CollapsedRightRail(accent: Color, state: AppState) {
    Column(
        Modifier.width(44.dp).fillMaxHeight().padding(end = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        IconButton(onClick = state::toggleRightPanel) {
            Icon(Icons.Rounded.ChevronLeft, "Expandir panel", tint = accent, modifier = Modifier.size(18.dp))
        }
    }
}

/* -------------------------------------------------------- floating player */

@Composable
private fun FloatingPlayer(
    playback: PlaybackState,
    ui: UiState,
    accent: Color,
    state: AppState,
    modifier: Modifier = Modifier,
    queueEndPadding: androidx.compose.ui.unit.Dp = 316.dp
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
                // The shell is flat, so the dock needs an opaque plate: at 0.55 the cards
                // behind showed through and looked like a broken bright band. The glass
                // shader still runs at full density, which keeps the paint path alive.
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
                        // The row under the title is the app's only place for "what is it doing":
                        // without it, a YouTube hit looks like it does nothing while it downloads.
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

        // In-window queue instead of a DropdownMenu: at the bottom edge the popup was
        // clipped/placed off-screen, so the button looked dead. This panel is part of the
        // layout and always visible above the player.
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
