@file:OptIn(
    androidx.compose.ui.ExperimentalComposeUiApi::class,
    androidx.compose.ui.InternalComposeUiApi::class
)

package com.cypher.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.cypher.desktop.app.AppState
import com.cypher.desktop.app.Screen
import com.cypher.desktop.core.Storage
import com.cypher.desktop.core.Track
import com.cypher.desktop.ui.AppKeyboardController
import com.cypher.desktop.ui.CypherApp
import com.cypher.desktop.ui.CypherColors
import com.cypher.desktop.ui.CypherField
import com.cypher.desktop.ui.CypherTheme
import com.cypher.desktop.ui.TextInputDismissContainer
import java.awt.Canvas
import java.awt.event.KeyEvent as AwtKeyEvent
import java.nio.file.Files
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KeyboardShortcutsTest {

    @BeforeTest
    fun setUp() {
        Storage.rootOverride = Files.createTempDirectory("cypher-keyboard-test")
    }

    @AfterTest
    fun tearDown() {
        Storage.rootOverride = null
    }

    private fun keyDown(
        key: Key,
        codePoint: Int = 0,
        ctrl: Boolean = false,
        shift: Boolean = false,
        alt: Boolean = false
    ): KeyEvent = KeyEvent(
        key = key,
        type = KeyEventType.KeyDown,
        codePoint = codePoint,
        isCtrlPressed = ctrl,
        isMetaPressed = false,
        isAltPressed = alt,
        isShiftPressed = shift
    )

    private fun keyUp(key: Key): KeyEvent = KeyEvent(
        key = key,
        type = KeyEventType.KeyUp
    )

    private fun keyForChar(ch: Char): Key = when (ch.lowercaseChar()) {
        ' ' -> Key.Spacebar
        'a' -> Key.A
        'c' -> Key.C
        'f' -> Key.F
        'g' -> Key.G
        'i' -> Key.I
        'm' -> Key.M
        'n' -> Key.N
        'o' -> Key.O
        'r' -> Key.R
        's' -> Key.S
        't' -> Key.T
        'v' -> Key.V
        'x' -> Key.X
        else -> Key.Unknown
    }

    private val awtSource = Canvas()

    private fun keyTyped(ch: Char): KeyEvent = KeyEvent(
        key = Key.Unknown,
        type = KeyEventType.Unknown,
        codePoint = ch.code,
        nativeEvent = AwtKeyEvent(
            awtSource,
            AwtKeyEvent.KEY_TYPED,
            System.currentTimeMillis(),
            0,
            AwtKeyEvent.VK_UNDEFINED,
            ch
        )
    )

    private fun typeText(scene: ImageComposeScene, text: String) {
        text.forEach { ch ->
            val k = keyForChar(ch)
            scene.sendKeyEvent(keyDown(k, codePoint = ch.code, shift = ch.isUpperCase()))
            scene.sendKeyEvent(keyTyped(ch))
            scene.sendKeyEvent(keyUp(k))
        }
    }

    private fun seededState(): AppState {
        val state = AppState()
        // Mark first-run profile setup done so ProfileSetupDialog does not block main shell shortcuts.
        state.saveProfile("Tester", null, false)
        state.importTracks(
            listOf(
                Track("t1", "Canción Uno", "Artista A", "Álbum 1", 120_000L, "C:/nonexistent/1.mp3", addedAt = 1L),
                Track("t2", "Canción Dos", "Artista B", "Álbum 1", 140_000L, "C:/nonexistent/2.mp3", addedAt = 2L)
            )
        )
        state.setVolume(0.50f)
        return state
    }

    @Test
    fun `media shortcuts work across the app including expanded and karaoke views`() {
        val state = seededState()
        val controller = AppKeyboardController()
        val scene = ImageComposeScene(width = 1280, height = 820, density = Density(1f)) {
            CypherTheme(accent = CypherColors.Lavender) {
                CypherApp(state = state, keyboardController = controller)
            }
        }

        try {
            scene.render()
            assertFalse(controller.textFocusTracker.isTextInputFocused)

            // Volume Up / Mute works immediately on startup without clicking anything.
            assertTrue(controller.onPreviewKeyEvent(keyDown(Key.DirectionUp)))
            assertTrue(abs(state.snapshot().preferences.volume - 0.55f) < 0.01f)

            assertTrue(controller.onPreviewKeyEvent(keyDown(Key.M, 'm'.code)))
            assertTrue(state.snapshot().preferences.volume <= 0.001f)

            assertTrue(controller.onPreviewKeyEvent(keyDown(Key.M, 'm'.code)))
            assertTrue(abs(state.snapshot().preferences.volume - 0.55f) < 0.01f)

            // Navigation shortcuts work across screens, expanded player, and F11 karaoke.
            assertTrue(controller.onPreviewKeyEvent(keyDown(Key.Four, '4'.code, ctrl = true)))
            assertEquals(Screen.PLAYLISTS, state.state.value.screen)

            state.expandPlayer()
            scene.render()
            assertTrue(state.state.value.playerExpanded)
            assertTrue(controller.onPreviewKeyEvent(keyDown(Key.DirectionDown)))
            assertTrue(abs(state.snapshot().preferences.volume - 0.50f) < 0.01f)

            assertTrue(controller.onPreviewKeyEvent(keyDown(Key.F11)))
            scene.render()
            assertTrue(state.state.value.fullscreenKaraoke)
            assertTrue(controller.onPreviewKeyEvent(keyDown(Key.Spacebar, ' '.code)))

            // Escape exits karaoke first, then collapses expanded player.
            assertTrue(controller.onKeyEvent(keyDown(Key.Escape)))
            assertFalse(state.state.value.fullscreenKaraoke)
            assertTrue(controller.onKeyEvent(keyDown(Key.Escape)))
            assertFalse(state.state.value.playerExpanded)
        } finally {
            scene.close()
            state.shutdown()
        }
    }

    @Test
    fun `search box suppresses spacebar mute and arrows while focused and restores on escape or outside click`() {
        val state = seededState()
        val controller = AppKeyboardController()
        val scene = ImageComposeScene(width = 1280, height = 820, density = Density(1f)) {
            CypherTheme(accent = CypherColors.Lavender) {
                CypherApp(state = state, keyboardController = controller)
            }
        }

        try {
            scene.render()

            // Open search with Ctrl+K -> search box takes focus.
            assertTrue(controller.onPreviewKeyEvent(keyDown(Key.K, 'k'.code, ctrl = true)))
            scene.render()
            assertTrue(state.state.value.searchOpen)
            assertTrue(controller.textFocusTracker.isTextInputFocused, "Search box must report text focus")

            val initialVolume = state.snapshot().preferences.volume

            // Spacebar, M, and Arrow keys must NOT be intercepted by playback shortcuts while typing.
            assertFalse(controller.onPreviewKeyEvent(keyDown(Key.Spacebar, ' '.code)))
            assertFalse(controller.onPreviewKeyEvent(keyDown(Key.M, 'm'.code)))
            assertFalse(controller.onPreviewKeyEvent(keyDown(Key.DirectionUp)))
            assertFalse(controller.onPreviewKeyEvent(keyDown(Key.DirectionDown)))
            assertFalse(controller.onPreviewKeyEvent(keyDown(Key.DirectionLeft)))
            assertFalse(controller.onPreviewKeyEvent(keyDown(Key.DirectionRight, shift = true)))
            assertEquals(initialVolume, state.snapshot().preferences.volume)

            // Typing "mi song" with a space inserts the space into query without muting.
            typeText(scene, "mi song")
            scene.render()
            assertEquals("mi song", state.state.value.query)
            assertEquals(initialVolume, state.snapshot().preferences.volume)

            // Pressing Escape closes search AND unfocuses the search field so controls work immediately.
            assertTrue(controller.onKeyEvent(keyDown(Key.Escape)))
            scene.render()
            assertFalse(state.state.value.searchOpen)
            assertFalse(controller.textFocusTracker.isTextInputFocused)

            assertTrue(controller.onPreviewKeyEvent(keyDown(Key.M, 'm'.code)))
            assertTrue(state.snapshot().preferences.volume <= 0.001f)
            assertTrue(controller.onPreviewKeyEvent(keyDown(Key.M, 'm'.code)))

            // Re-focus search and click outside the search pill -> blurs search and restores shortcuts.
            assertTrue(controller.onPreviewKeyEvent(keyDown(Key.K, 'k'.code, ctrl = true)))
            scene.render()
            assertTrue(controller.textFocusTracker.isTextInputFocused)

            scene.sendPointerEvent(PointerEventType.Press, Offset(640f, 500f))
            scene.sendPointerEvent(PointerEventType.Release, Offset(640f, 500f))
            scene.render()
            assertFalse(controller.textFocusTracker.isTextInputFocused)
            assertFalse(state.state.value.searchOpen)

            assertTrue(controller.onPreviewKeyEvent(keyDown(Key.Spacebar, ' '.code)))
        } finally {
            scene.close()
            state.shutdown()
        }
    }

    @Test
    fun `playlist CypherField suppresses playback shortcuts while naming playlist and submits on Enter`() {
        val state = seededState()
        val controller = AppKeyboardController()
        val playlistFieldFocus = FocusRequester()
        val searchFocus = FocusRequester()
        var playlistName by mutableStateOf("")
        var submittedName by mutableStateOf<String?>(null)

        val scene = ImageComposeScene(width = 800, height = 600, density = Density(1f)) {
            CypherTheme(accent = CypherColors.Lavender) {
                TextInputDismissContainer(
                    modifier = Modifier.fillMaxSize(),
                    tracker = controller.textFocusTracker,
                    provideFocusSink = true
                ) {
                    Column(Modifier.fillMaxSize().padding(24.dp)) {
                        CypherField(
                            value = playlistName,
                            onChange = { playlistName = it },
                            placeholder = "Nombre de la playlist",
                            accent = CypherColors.Lavender,
                            modifier = Modifier.focusRequester(playlistFieldFocus),
                            onEnter = { submittedName = playlistName }
                        )
                        Spacer(Modifier.height(300.dp))
                        Box(Modifier.height(100.dp))
                    }
                }
            }
        }

        try {
            controller.bind(state, searchFocus)
            scene.render()
            assertFalse(controller.textFocusTracker.isTextInputFocused)

            // Focus the playlist name field and type a title with spaces and 'm'.
            playlistFieldFocus.requestFocus()
            scene.render()
            assertTrue(controller.textFocusTracker.isTextInputFocused)

            val initialVolume = state.snapshot().preferences.volume
            assertFalse(controller.onPreviewKeyEvent(keyDown(Key.Spacebar, ' '.code)))
            assertFalse(controller.onPreviewKeyEvent(keyDown(Key.M, 'm'.code)))
            assertFalse(controller.onPreviewKeyEvent(keyDown(Key.DirectionUp)))
            assertEquals(initialVolume, state.snapshot().preferences.volume)

            typeText(scene, "Mi Mix Favorito")
            scene.render()
            assertEquals("Mi Mix Favorito", playlistName)

            // Pressing Enter submits the playlist name.
            scene.sendKeyEvent(keyDown(Key.Enter, '\n'.code))
            scene.sendKeyEvent(keyUp(Key.Enter))
            scene.render()
            assertEquals("Mi Mix Favorito", submittedName)

            // Clicking outside the playlist text field unfocuses it so media shortcuts work again.
            scene.sendPointerEvent(PointerEventType.Press, Offset(400f, 450f))
            scene.sendPointerEvent(PointerEventType.Release, Offset(400f, 450f))
            scene.render()
            assertFalse(controller.textFocusTracker.isTextInputFocused)
            assertTrue(controller.onPreviewKeyEvent(keyDown(Key.Spacebar, ' '.code)))
        } finally {
            controller.unbind(state)
            scene.close()
            state.shutdown()
        }
    }
}
