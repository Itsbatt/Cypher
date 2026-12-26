@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.cypher.desktop.ui

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import com.cypher.desktop.app.AppState
import com.cypher.desktop.app.Screen

/**
 * Tracks whether any text field across the window (main layout, popups, dropdowns, or dialogs)
 * currently holds keyboard focus so single-key media shortcuts (Space, M, Arrows) never
 * interfere with typing.
 */
@Stable
class TextInputFocusTracker {
    private val focusedTokens = LinkedHashSet<Any>()
    private val activeLayers = LinkedHashSet<TextInputLayerScope>()
    private var focusedCount by mutableIntStateOf(0)
    private var platformSessionCount by mutableIntStateOf(0)

    val isTextInputFocused: Boolean
        get() = focusedCount > 0 || platformSessionCount > 0

    internal fun setFocused(token: Any, focused: Boolean) {
        val changed = if (focused) focusedTokens.add(token) else focusedTokens.remove(token)
        if (changed) {
            focusedCount = focusedTokens.size
        }
    }

    internal fun enterPlatformSession() {
        platformSessionCount += 1
    }

    internal fun exitPlatformSession() {
        platformSessionCount = (platformSessionCount - 1).coerceAtLeast(0)
    }

    internal fun registerLayer(layer: TextInputLayerScope) {
        activeLayers.add(layer)
    }

    internal fun unregisterLayer(layer: TextInputLayerScope) {
        activeLayers.remove(layer)
    }

    fun clearAllTextFocus() {
        activeLayers.toList().forEach { it.clearTextFocus() }
    }
}

val LocalTextInputFocusTracker = compositionLocalOf<TextInputFocusTracker?> { null }

/**
 * Per-layer focus & hit-test scope (main window layer vs each Dialog layer).
 * Clicking outside all protected text-input regions in a layer blurs the active text field
 * in that layer so media controls immediately work again.
 */
@Stable
class TextInputLayerScope(
    private val tracker: TextInputFocusTracker,
    private val focusManager: FocusManager,
    private val fallbackFocusRequester: FocusRequester? = null
) {
    private val focusedInLayer = LinkedHashSet<Any>()
    private val protectedRegions = LinkedHashMap<Any, LayoutCoordinates>()
    var rootCoordinates: LayoutCoordinates? = null

    val hasFocusedField: Boolean
        get() = focusedInLayer.isNotEmpty()

    fun setFieldFocused(token: Any, focused: Boolean) {
        if (focused) focusedInLayer.add(token) else focusedInLayer.remove(token)
        tracker.setFocused(token, focused)
    }

    fun updateProtectedRegion(token: Any, coordinates: LayoutCoordinates) {
        protectedRegions[token] = coordinates
    }

    fun removeToken(token: Any) {
        protectedRegions.remove(token)
        if (focusedInLayer.remove(token)) {
            tracker.setFocused(token, false)
        }
    }

    fun isInsideProtectedRegion(positionInRoot: Offset): Boolean {
        val root = rootCoordinates?.takeIf { it.isAttached } ?: return false
        for (coords in protectedRegions.values) {
            if (!coords.isAttached) continue
            val bounds = runCatching {
                root.localBoundingBoxOf(coords, clipBounds = false)
            }.getOrNull() ?: continue
            if (bounds.inflate(4f).contains(positionInRoot)) {
                return true
            }
        }
        return false
    }

    fun clearTextFocus() {
        val hadFocus = focusedInLayer.isNotEmpty() || tracker.isTextInputFocused
        if (focusedInLayer.isNotEmpty()) {
            focusedInLayer.toList().forEach { token ->
                focusedInLayer.remove(token)
                tracker.setFocused(token, false)
            }
        }
        if (hadFocus) {
            runCatching { focusManager.clearFocus(force = true) }
        }
        fallbackFocusRequester?.let { requester ->
            runCatching { requester.requestFocus() }
        }
    }
}

val LocalTextInputLayerScope = compositionLocalOf<TextInputLayerScope?> { null }

/**
 * Wraps a window or dialog root so that:
 * 1. Any Compose text input session automatically marks [TextInputFocusTracker.isTextInputFocused].
 * 2. Clicking outside a focused text input cleanly unfocuses it.
 * 3. When [provideFocusSink] is true (main app shell), an invisible leaf focus target keeps
 *    root keyboard shortcuts active even before the first click or after blurring a text input.
 */
@Composable
fun TextInputDismissContainer(
    modifier: Modifier = Modifier,
    tracker: TextInputFocusTracker? = null,
    provideFocusSink: Boolean = false,
    onOutsideTextPress: () -> Unit = {},
    content: @Composable () -> Unit
) {
    val activeTracker = tracker ?: LocalTextInputFocusTracker.current ?: remember { TextInputFocusTracker() }
    val focusManager = LocalFocusManager.current
    val sinkFocusRequester = remember { if (provideFocusSink) FocusRequester() else null }
    val layerScope = remember(activeTracker, focusManager, sinkFocusRequester) {
        TextInputLayerScope(activeTracker, focusManager, sinkFocusRequester)
    }

    DisposableEffect(activeTracker, layerScope) {
        activeTracker.registerLayer(layerScope)
        onDispose {
            activeTracker.unregisterLayer(layerScope)
        }
    }

    if (sinkFocusRequester != null) {
        LaunchedEffect(sinkFocusRequester) {
            runCatching { sinkFocusRequester.requestFocus() }
        }
    }

    CompositionLocalProvider(
        LocalTextInputFocusTracker provides activeTracker,
        LocalTextInputLayerScope provides layerScope
    ) {
        InterceptPlatformTextInput(
            interceptor = { request, nextHandler ->
                activeTracker.enterPlatformSession()
                try {
                    nextHandler.startInputMethod(request)
                } finally {
                    activeTracker.exitPlatformSession()
                }
            }
        ) {
            Box(
                modifier = modifier
                    .onGloballyPositioned { layerScope.rootCoordinates = it }
                    .onPointerEvent(PointerEventType.Press, pass = PointerEventPass.Initial) { event ->
                        val pressPos = event.changes.firstOrNull()?.position ?: return@onPointerEvent
                        if (layerScope.hasFocusedField && !layerScope.isInsideProtectedRegion(pressPos)) {
                            layerScope.clearTextFocus()
                            onOutsideTextPress()
                        }
                    }
            ) {
                if (sinkFocusRequester != null) {
                    Box(
                        Modifier
                            .size(0.dp)
                            .focusRequester(sinkFocusRequester)
                            .focusProperties { canFocus = true }
                            .focusable()
                    )
                }
                content()
            }
        }
    }
}

/**
 * Marks a [BasicTextField] or [OutlinedTextField] so app-wide playback shortcuts are suppressed
 * while it holds focus and restored as soon as it blurs or unmounts.
 */
fun Modifier.trackTextInputFocus(): Modifier = composed {
    val tracker = LocalTextInputFocusTracker.current
    val layerScope = LocalTextInputLayerScope.current
    val token = remember { Any() }

    DisposableEffect(token, tracker, layerScope) {
        onDispose {
            if (layerScope != null) {
                layerScope.removeToken(token)
            } else {
                tracker?.setFocused(token, false)
            }
        }
    }

    this
        .onGloballyPositioned { coords ->
            layerScope?.updateProtectedRegion(token, coords)
        }
        .onFocusChanged { focusState ->
            if (layerScope != null) {
                layerScope.setFieldFocused(token, focusState.isFocused)
            } else {
                tracker?.setFocused(token, focusState.isFocused)
            }
        }
}

/**
 * Marks companion controls around a text input (such as a search pill's clear button) so clicking
 * them does not trigger outside-click blur on the text input.
 */
fun Modifier.keepTextFocusOnClick(): Modifier = composed {
    val layerScope = LocalTextInputLayerScope.current
    val token = remember { Any() }

    DisposableEffect(token, layerScope) {
        onDispose {
            layerScope?.removeToken(token)
        }
    }

    this.onGloballyPositioned { coords ->
        layerScope?.updateProtectedRegion(token, coords)
    }
}

/**
 * Centralized window-wide keyboard controller for Cypher Desktop.
 * Works across all screens, floating/expanded/karaoke players, and non-text dialogs, while
 * automatically yielding to any focused text field.
 */
@Stable
class AppKeyboardController {
    val textFocusTracker = TextInputFocusTracker()

    private var state: AppState? = null
    private var searchFocusRequester: FocusRequester? = null

    internal fun bind(appState: AppState, searchFocus: FocusRequester) {
        state = appState
        searchFocusRequester = searchFocus
    }

    internal fun unbind(appState: AppState) {
        if (state === appState) {
            state = null
            searchFocusRequester = null
        }
    }

    private fun hasBlockingModalDialog(appState: AppState): Boolean {
        val ui = appState.state.value
        return ui.filePicker != null ||
            ui.editingTrackMetadataId != null ||
            ui.profileSetup ||
            !ui.data.profileSetupDone ||
            ui.connectServerDialogOpen ||
            ui.lyricCardDialogTrack != null ||
            ui.playlistShare != null
    }

    fun onPreviewKeyEvent(event: KeyEvent): Boolean {
        val appState = state ?: return false
        if (event.type != KeyEventType.KeyDown) return false
        val ui = appState.state.value

        // Ctrl shortcuts (ignoring AltGr on European/Spanish keyboards where Ctrl+Alt are both pressed).
        if (event.isCtrlPressed && !event.isAltPressed && !event.isMetaPressed) {
            if (hasBlockingModalDialog(appState)) return false
            return when (event.key) {
                Key.K, Key.F -> {
                    runCatching { searchFocusRequester?.requestFocus() }
                    appState.openSearch()
                    true
                }
                Key.L -> {
                    textFocusTracker.clearAllTextFocus()
                    appState.toggleRightPanel()
                    true
                }
                Key.One -> {
                    textFocusTracker.clearAllTextFocus()
                    appState.select(Screen.HOME)
                    true
                }
                Key.Two -> {
                    textFocusTracker.clearAllTextFocus()
                    appState.select(Screen.LIBRARY)
                    true
                }
                Key.Three -> {
                    textFocusTracker.clearAllTextFocus()
                    appState.select(Screen.FAVORITES)
                    true
                }
                Key.Four -> {
                    textFocusTracker.clearAllTextFocus()
                    appState.select(Screen.PLAYLISTS)
                    true
                }
                Key.Five -> {
                    textFocusTracker.clearAllTextFocus()
                    appState.select(Screen.SETTINGS)
                    true
                }
                else -> false
            }
        }

        if (event.isCtrlPressed || event.isAltPressed || event.isMetaPressed) {
            return false
        }

        if (event.key == Key.F11 && !hasBlockingModalDialog(appState)) {
            textFocusTracker.clearAllTextFocus()
            appState.setFullscreenKaraoke(!ui.fullscreenKaraoke)
            return true
        }

        // Never hijack typing or caret movement while any text input field is focused.
        if (textFocusTracker.isTextInputFocused) {
            return false
        }

        val playback = appState.playback.value
        val currentVolume = if (ui.isControllingPhone) {
            ui.connectedPhone?.volume ?: playback.volume
        } else {
            playback.volume
        }

        return when (event.key) {
            Key.Spacebar -> {
                appState.togglePlayback()
                true
            }
            Key.DirectionLeft -> {
                if (event.isShiftPressed) appState.playPrevious() else appState.seekDeltaMs(-5000L)
                true
            }
            Key.DirectionRight -> {
                if (event.isShiftPressed) appState.playNext() else appState.seekDeltaMs(5000L)
                true
            }
            Key.DirectionUp -> {
                appState.setVolume((currentVolume + 0.05f).coerceIn(0f, 1f))
                true
            }
            Key.DirectionDown -> {
                appState.setVolume((currentVolume - 0.05f).coerceIn(0f, 1f))
                true
            }
            Key.M -> {
                appState.toggleMute()
                true
            }
            else -> false
        }
    }

    fun onKeyEvent(event: KeyEvent): Boolean {
        val appState = state ?: return false
        if (event.type != KeyEventType.KeyDown || event.key != Key.Escape) return false
        val ui = appState.state.value

        if (textFocusTracker.isTextInputFocused) {
            if (ui.searchOpen) {
                appState.closeSearch()
            }
            textFocusTracker.clearAllTextFocus()
            return true
        }

        return when {
            ui.filePicker != null -> {
                appState.closeFilePicker()
                true
            }
            ui.fullscreenKaraoke -> {
                appState.setFullscreenKaraoke(false)
                true
            }
            ui.playerExpanded -> {
                appState.collapsePlayer()
                true
            }
            ui.searchOpen -> {
                appState.closeSearch()
                true
            }
            else -> false
        }
    }
}
