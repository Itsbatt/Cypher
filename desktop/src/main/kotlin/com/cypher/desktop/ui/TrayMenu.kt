package com.cypher.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.rememberWindowState
import com.cypher.desktop.app.AppState
import com.cypher.desktop.app.TrayMenuAnchor
import java.awt.Rectangle

private val menuWidth = 300.dp
private val menuHeight = 272.dp

/**
 * The tray menu, drawn by Compose instead of Windows so it uses the same colours, radius
 * and type as the rest of Cypher: the current song, the three transport buttons and the
 * commands that were in the native popup.
 */
@Composable
fun TrayMenuWindow(
    anchor: TrayMenuAnchor,
    state: AppState,
    onShow: () -> Unit,
    onSettings: () -> Unit,
    onExit: () -> Unit
) {
    val playback by state.playback.collectAsState()
    val ui by state.state.collectAsState()
    val accent = Color(ui.data.preferences.accent)
    val dismiss = { state.closeTrayMenu() }
    val current = playback.track?.let { track ->
        viewOf(ui.data, track.id) ?: TrackView(
            id = track.id,
            title = track.title,
            artist = track.artist,
            album = track.album,
            durationMs = track.durationMs,
            artwork = track.artwork
        )
    }

    Window(
        onCloseRequest = dismiss,
        state = rememberWindowState(size = DpSize(menuWidth, menuHeight)),
        title = "Cypher",
        undecorated = true,
        transparent = true,
        resizable = false,
        alwaysOnTop = true,
        focusable = true,
        onPreviewKeyEvent = { event ->
            if (event.type == KeyEventType.KeyDown && event.key == Key.Escape) {
                dismiss()
                true
            } else {
                false
            }
        }
    ) {
        LaunchedEffect(Unit) {
            // UTILITY keeps the menu out of the taskbar and out of Alt+Tab. A window that is
            // already on screen rejects the change, so it is hidden for the assignment.
            runCatching {
                if (window.type != java.awt.Window.Type.UTILITY) {
                    val wasVisible = window.isVisible
                    if (wasVisible) window.isVisible = false
                    window.type = java.awt.Window.Type.UTILITY
                    if (wasVisible) window.isVisible = true
                }
            }
            val screen = screenFor(anchor)
            val width = window.width.takeIf { it > 0 } ?: 300
            val height = window.height.takeIf { it > 0 } ?: 272
            // Grows up and to the left from the cursor: the tray sits in the bottom-right.
            val x = (anchor.x - width + 28).coerceIn(screen.x + 6, screen.x + screen.width - width - 6)
            val above = anchor.y - height - 10
            val y = if (above < screen.y + 6) anchor.y + 16 else above
            window.setLocation(x, y)
            window.toFront()
            window.requestFocus()
        }

        var everFocused by remember { mutableStateOf(false) }
        DisposableEffect(Unit) {
            val listener = object : java.awt.event.WindowAdapter() {
                override fun windowGainedFocus(e: java.awt.event.WindowEvent) {
                    everFocused = true
                }

                override fun windowLostFocus(e: java.awt.event.WindowEvent) {
                    // Clicking anywhere else closes the menu, like a real popup.
                    if (everFocused) dismiss()
                }
            }
            window.addWindowFocusListener(listener)
            onDispose { window.removeWindowFocusListener(listener) }
        }

        CypherTheme(accent = accent) {
            Box(Modifier.fillMaxSize().padding(8.dp)) {
                TrayMenuCard(
                    track = current,
                    playing = playback.playing,
                    accent = accent,
                    onPlayPause = { state.togglePlayback() },
                    onNext = { state.playNext() },
                    onPrevious = { state.playPrevious() },
                    onShow = onShow,
                    onSettings = onSettings,
                    onExit = onExit
                )
            }
        }
    }
}

/** Visible to the screenshot tool, which captures it off-screen. */
@Composable
internal fun TrayMenuCard(
    track: TrackView?,
    playing: Boolean,
    accent: Color,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onShow: () -> Unit,
    onSettings: () -> Unit,
    onExit: () -> Unit
) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier
            .fillMaxSize()
            .clip(shape)
            // Two layers on purpose: a theme with a semi-transparent surface let the app
            // behind show through the menu. Background first makes it solid.
            .background(CypherColors.Background)
            .background(CypherColors.Surface)
            .border(1.dp, CypherColors.Border.copy(alpha = 0.5f), shape)
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Artwork(track, 42, accent)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = track?.title ?: "Cypher",
                    color = CypherColors.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = track?.artist?.takeIf { it.isNotBlank() } ?: "Sin reproducción",
                    color = CypherColors.TextTertiary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TrayControl(Icons.Rounded.SkipPrevious, onPrevious)
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(accent)
                    .border(1.dp, onAccent(accent).copy(alpha = 0.18f), CircleShape)
                    .clickable(onClick = onPlayPause),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (playing) "Pausa" else "Reproducir",
                    // A dark accent needs a light icon: the old fixed dark colour left the
                    // pause bars almost invisible on the user's own theme.
                    tint = onAccent(accent),
                    modifier = Modifier.size(22.dp)
                )
            }
            TrayControl(Icons.Rounded.SkipNext, onNext)
        }

        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(CypherColors.Border.copy(alpha = 0.8f)))
        Spacer(Modifier.height(6.dp))

        TrayMenuEntry("Mostrar Cypher", Icons.Rounded.DesktopWindows, CypherColors.TextPrimary, onShow)
        TrayMenuEntry("Ajustes", Icons.Rounded.Settings, CypherColors.TextPrimary, onSettings)
        TrayMenuEntry("Salir", Icons.Rounded.PowerSettingsNew, CypherColors.Danger, onExit)
    }
}

@Composable
private fun TrayControl(icon: ImageVector, onClick: () -> Unit) {
    Box(
        Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(CypherColors.Pill.copy(alpha = 0.9f))
            .border(1.dp, CypherColors.Border.copy(alpha = 0.7f), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        // Light icon on the pill: the accent colour is not readable here.
        Icon(icon, null, tint = CypherColors.TextPrimary, modifier = Modifier.size(18.dp))
    }
}

/** Black or white, whichever reads better on [background]. */
private fun onAccent(background: Color): Color {
    val luminance = 0.2126f * background.red + 0.7152f * background.green + 0.0722f * background.blue
    return if (luminance > 0.55f) Color(0xFF14101A) else Color(0xFFF7F1F7)
}

@Composable
private fun TrayMenuEntry(label: String, icon: ImageVector, tint: Color, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Row(
        Modifier
            .fillMaxWidth()
            .height(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (hovered) CypherColors.Pill.copy(alpha = 0.55f) else Color.Transparent)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = tint.copy(alpha = 0.85f), modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(10.dp))
        Text(label, color = CypherColors.TextPrimary, fontSize = 12.5.sp)
    }
}

/** Monitor the cursor was on, so a second screen gets a menu on its own border. */
private fun screenFor(anchor: TrayMenuAnchor): Rectangle {
    val devices = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices
    val device = devices.firstOrNull { it.defaultConfiguration.bounds.contains(anchor.x, anchor.y) }
    return device?.defaultConfiguration?.bounds
        ?: Rectangle(java.awt.Toolkit.getDefaultToolkit().screenSize)
}
