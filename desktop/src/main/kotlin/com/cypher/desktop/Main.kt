package com.cypher.desktop

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.cypher.desktop.app.AppState
import com.cypher.desktop.ui.CypherApp
import com.cypher.desktop.ui.CypherTheme
import com.cypher.desktop.ui.WindowsChrome
import java.awt.Dimension
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    // Compose shows a dialog for UI exceptions but hides the stack trace; print it so a
    // real failure can be diagnosed instead of guessed from a class name.
    Thread.setDefaultUncaughtExceptionHandler { thread, error ->
        System.err.println("Fallo no controlado en ${thread.name}: ${error.stackTraceToString()}")
    }
    if (args.contains("--self-test")) {
        exitProcess(SelfTest.run())
    }
    if (args.contains("--cef-check")) {
        exitProcess(SelfTest.runCefCheck())
    }
    if (args.contains("--screenshots")) {
        ScreenshotTool.main(args)
    }
    if (args.contains("--glass-bench")) {
        exitProcess(GlassBench.run(args))
    }
    if (args.contains("--yt-save")) {
        val index = args.indexOf("--yt-save")
        val url = args.getOrNull(index + 1).orEmpty()
        val limit = args.getOrNull(index + 2)?.toIntOrNull() ?: 2
        exitProcess(SelfTest.runSave(url, limit))
    }
    if (args.contains("--yt-api-probe")) {
        exitProcess(SelfTest.runYouTubeProbe())
    }
    if (args.contains("--spotify-plan")) {
        val index = args.indexOf("--spotify-plan")
        val paths = args.drop(index + 1).filterNot { it.startsWith("--") }
        exitProcess(SelfTest.runSpotifyPlan(paths))
    }
    if (args.contains("--yt-import")) {
        val index = args.indexOf("--yt-import")
        exitProcess(SelfTest.runPlaylistImport(args.getOrNull(index + 1) ?: ""))
    }
    if (args.contains("--yt-playlist")) {
        val index = args.indexOf("--yt-playlist")
        exitProcess(SelfTest.runPlaylist(args.getOrNull(index + 1) ?: ""))
    }
    if (args.contains("--yt-install-test")) {
        exitProcess(SelfTest.runInstall())
    }
    if (args.contains("--yt-app-play")) {
        val index = args.indexOf("--yt-app-play")
        exitProcess(SelfTest.runAppPlay(args.getOrNull(index + 1) ?: "milo j"))
    }
    if (args.contains("--playlist-demo")) {
        val index = args.indexOf("--playlist-demo")
        val playlistId = args.getOrNull(index + 1).orEmpty()
        val cover = args.getOrNull(index + 2)
        exitProcess(SelfTest.runPlaylistDemo(playlistId, cover))
    }
    if (args.contains("--local-audio")) {
        val index = args.indexOf("--local-audio")
        exitProcess(SelfTest.runLocalAudio(args.getOrNull(index + 1) ?: "tono"))
    }
    if (args.contains("--vlc-check")) {
        val index = args.indexOf("--vlc-check")
        exitProcess(SelfTest.runVlcCheck(args.getOrNull(index + 1).orEmpty()))
    }
    if (args.contains("--yt-audio")) {
        val index = args.indexOf("--yt-audio")
        val query = args.getOrNull(index + 1) ?: "milo j"
        exitProcess(SelfTest.runAudio(query))
    }
    if (args.contains("--yt-selftest")) {
        val index = args.indexOf("--yt-selftest")
        val query = args.getOrNull(index + 1) ?: "milo j"
        exitProcess(SelfTest.runOnline(query))
    }
    if (args.contains("--import")) {
        val index = args.indexOf("--import")
        exitProcess(SelfTest.runImportBackup(args.getOrNull(index + 1).orEmpty()))
    }

    val initialPackArg = args.firstOrNull { it.endsWith(".cypherpack", ignoreCase = true) }
    var activeState: AppState? = null
    var restoreAction: ((String?, Boolean) -> Unit)? = null
    var requestShow: ((String?, Boolean) -> Unit)? = null
    val isPrimary = com.cypher.desktop.core.SingleInstance.acquireOrNotify(
        appDir = com.cypher.desktop.core.Storage.dataDir.toFile(),
        packPath = initialPackArg,
        onRestoreRequested = { packPath ->
            requestShow?.invoke(packPath, true)
        }
    )
    if (!isPrimary) {
        exitProcess(0)
    }

    application {
        val state = remember { AppState().also { activeState = it } }
        val ui by state.state.collectAsState()
        val accent = ui.data.preferences.accent
        var isVisible by remember { androidx.compose.runtime.mutableStateOf(true) }
        var nativeMaximized by remember { androidx.compose.runtime.mutableStateOf(false) }
        var pendingPackRestore by remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
        var pendingMaximizeRestore by remember { androidx.compose.runtime.mutableStateOf(false) }
        val windowState = rememberWindowState(size = DpSize(1320.dp, 860.dp))

        fun hideToTray() {
            isVisible = false
            restoreAction = null
            com.cypher.desktop.core.ArtworkStore.clearMemory()
            System.gc()
        }

        requestShow = { packPath, maximizeIfHidden ->
            if (isVisible) {
                restoreAction?.invoke(packPath, maximizeIfHidden)
            } else {
                if (!packPath.isNullOrBlank()) pendingPackRestore = packPath
                pendingMaximizeRestore = maximizeIfHidden
                windowState.isMinimized = false
                isVisible = true
            }
        }

        val cypherPackArg = initialPackArg
        LaunchedEffect(cypherPackArg) {
            if (cypherPackArg != null) {
                val packFile = java.io.File(cypherPackArg)
                if (packFile.isFile) {
                    state.importCypherPack(packFile)
                }
            }
        }

        androidx.compose.runtime.DisposableEffect(state) {
            state.onRestoreWindow = {
                requestShow(null, false)
            }
            state.onExitRequested = {
                com.cypher.desktop.core.SingleInstance.release()
                state.shutdown()
                exitApplication()
            }
            onDispose { }
        }

        // Unmount the Compose Window when hidden to tray so Skia/GPU surfaces, the UI tree,
        // and decoded bitmaps are released while the audio engine keeps running.
        if (isVisible) {
            val keyboardController = remember { com.cypher.desktop.ui.AppKeyboardController() }
            Window(
                visible = true,
                onCloseRequest = {
                    if (state.state.value.data.preferences.minimizeToTray) {
                        hideToTray()
                    } else {
                        com.cypher.desktop.core.SingleInstance.release()
                        state.shutdown()
                        exitApplication()
                    }
                },
                title = "Cypher",
                icon = painterResource("cypher.png"),
                state = windowState,
                undecorated = true,
                onPreviewKeyEvent = keyboardController::onPreviewKeyEvent,
                onKeyEvent = keyboardController::onKeyEvent
            ) {
                androidx.compose.runtime.DisposableEffect(window) {
                    val dropTarget = java.awt.dnd.DropTarget(
                        window,
                        java.awt.dnd.DnDConstants.ACTION_COPY,
                        object : java.awt.dnd.DropTargetAdapter() {
                            override fun drop(event: java.awt.dnd.DropTargetDropEvent) {
                                runCatching {
                                    event.acceptDrop(java.awt.dnd.DnDConstants.ACTION_COPY)
                                    val transferable = event.transferable
                                    if (transferable.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.javaFileListFlavor)) {
                                        @Suppress("UNCHECKED_CAST")
                                        val dropped = transferable.getTransferData(java.awt.datatransfer.DataFlavor.javaFileListFlavor) as? List<java.io.File>
                                        if (!dropped.isNullOrEmpty()) {
                                            state.handleDroppedFiles(dropped)
                                        }
                                        event.dropComplete(true)
                                    } else {
                                        event.dropComplete(false)
                                    }
                                }.onFailure {
                                    runCatching { event.dropComplete(false) }
                                }
                            }
                        },
                        true
                    )
                    onDispose {
                        runCatching { dropTarget.isActive = false }
                        WindowsChrome.cleanup(window)
                        restoreAction = null
                    }
                }
                LaunchedEffect(Unit) {
                    window.minimumSize = Dimension(520, 520)
                    WindowsChrome.applyBorderlessFrame(window) { zoomed ->
                        nativeMaximized = zoomed
                    }
                    restoreAction = { packPath, maximizeIfHidden ->
                        windowState.isMinimized = false
                        WindowsChrome.restoreAndFocus(window, maximize = maximizeIfHidden)
                        if (!packPath.isNullOrBlank()) {
                            val f = java.io.File(packPath)
                            if (f.isFile) activeState?.importCypherPack(f)
                        }
                    }
                    val packToImport = pendingPackRestore
                    val shouldMaximize = pendingMaximizeRestore
                    pendingPackRestore = null
                    pendingMaximizeRestore = false
                    WindowsChrome.restoreAndFocus(window, maximize = shouldMaximize)
                    if (!packToImport.isNullOrBlank()) {
                        val f = java.io.File(packToImport)
                        if (f.isFile) activeState?.importCypherPack(f)
                    }
                }
            // F11 karaoke: a borderless window that covers the monitor, not Windows'
            // exclusive fullscreen. That mode minimized the window as soon as another
            // window took focus, which is what made the karaoke look closed.
            var karaokeSaved by remember {
                androidx.compose.runtime.mutableStateOf<Pair<java.awt.Rectangle, Boolean>?>(null)
            }
            LaunchedEffect(ui.fullscreenKaraoke) {
                if (ui.fullscreenKaraoke) {
                    val maximized = window.extendedState and java.awt.Frame.MAXIMIZED_BOTH != 0
                    karaokeSaved = window.bounds to maximized
                    window.extendedState = java.awt.Frame.NORMAL
                    val screen = window.graphicsConfiguration?.bounds
                        ?: java.awt.Rectangle(java.awt.Toolkit.getDefaultToolkit().screenSize)
                    window.setBounds(screen)
                    // Covers the taskbar without taking exclusive control of the screen.
                    window.isAlwaysOnTop = true
                    window.toFront()
                } else {
                    window.isAlwaysOnTop = false
                    val saved = karaokeSaved
                    if (saved != null) {
                        window.setBounds(saved.first)
                        if (saved.second) window.extendedState = java.awt.Frame.MAXIMIZED_BOTH
                        karaokeSaved = null
                    }
                }
            }

            LaunchedEffect(isVisible) {
                if (isVisible) {
                    window.toFront()
                }
            }
            androidx.compose.runtime.CompositionLocalProvider(
                com.cypher.desktop.ui.LocalWindowMinimized provides windowState.isMinimized
            ) {
                CypherTheme(accent = androidx.compose.ui.graphics.Color(accent)) {
                    CypherApp(
                        state = state,
                        showWindowControls = true,
                        isMaximized = nativeMaximized || windowState.placement == WindowPlacement.Maximized,
                        onHeaderRegionChanged = { heightPx, rects ->
                            WindowsChrome.updateHeaderRegion(window, heightPx, rects)
                        },
                        onMinimize = { WindowsChrome.minimize(window) },
                        onToggleMaximize = { WindowsChrome.toggleMaximize(window) },
                        onCloseWindow = {
                            if (state.state.value.data.preferences.minimizeToTray) {
                                hideToTray()
                            } else {
                                com.cypher.desktop.core.SingleInstance.release()
                                state.shutdown()
                                exitApplication()
                            }
                        },
                        keyboardController = keyboardController
                    )
                }
            }
        }
        }

        // The tray menu is its own small window: it has to open outside the app window,
        // next to the clock, which a popup inside the main window cannot do.
        val trayAnchor = ui.trayMenu
        if (trayAnchor != null) {
            key(trayAnchor) {
                com.cypher.desktop.ui.TrayMenuWindow(
                    anchor = trayAnchor,
                    state = state,
                    onShow = {
                        state.closeTrayMenu()
                        requestShow(null, false)
                    },
                    onSettings = {
                        state.closeTrayMenu()
                        state.select(com.cypher.desktop.app.Screen.SETTINGS)
                        requestShow(null, false)
                    },
                    onExit = {
                        state.closeTrayMenu()
                        com.cypher.desktop.core.SingleInstance.release()
                        state.shutdown()
                        exitApplication()
                    }
                )
            }
        }
    }
}
