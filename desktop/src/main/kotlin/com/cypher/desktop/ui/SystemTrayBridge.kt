package com.cypher.desktop.ui

import com.cypher.desktop.core.Track
import java.awt.AWTException
import java.awt.Image
import java.awt.MenuItem
import java.awt.MouseInfo
import java.awt.Point
import java.awt.PopupMenu
import java.awt.SystemTray
import java.awt.Toolkit
import java.awt.TrayIcon
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import javax.swing.SwingUtilities

/**
 * Windows System Tray (bandeja del sistema) integration.
 * Allows Cypher to minimize to tray when the close button is clicked, providing background
 * controls and status next to the taskbar clock.
 *
 * Right click does not open the native AWT popup: that menu is painted by Windows and can
 * never use Cypher's colours. The click is forwarded to [onMenuRequested] instead and the
 * window draws [TrayMenuCard]. The native popup stays only as a fallback for the case where
 * nobody handles the request.
 */
class SystemTrayBridge : AutoCloseable {

    private var trayIcon: TrayIcon? = null

    var onPlayPause: (() -> Unit)? = null
    var onNext: (() -> Unit)? = null
    var onPrevious: (() -> Unit)? = null
    var onRestore: (() -> Unit)? = null
    var onExit: (() -> Unit)? = null
    var onVolumeUp: (() -> Unit)? = null
    var onVolumeDown: (() -> Unit)? = null

    /** Right click on the tray icon, with the cursor position in screen pixels. */
    var onMenuRequested: ((Int, Int) -> Unit)? = null

    fun initialize(iconImage: Image? = null) {
        if (!SystemTray.isSupported()) return
        if (trayIcon != null) return

        SwingUtilities.invokeLater {
            try {
                val tray = SystemTray.getSystemTray()
                val img = iconImage ?: defaultImage() ?: return@invokeLater
                val nativePopup = if (onMenuRequested == null) buildNativePopup() else null

                val created = if (nativePopup != null) {
                    TrayIcon(img, "Cypher Desktop", nativePopup)
                } else {
                    TrayIcon(img, "Cypher Desktop")
                }.apply {
                    isImageAutoSize = true
                    addMouseListener(object : MouseAdapter() {
                        override fun mouseReleased(e: MouseEvent) {
                            when {
                                e.button == MouseEvent.BUTTON1 -> onRestore?.invoke()
                                e.button == MouseEvent.BUTTON3 || e.isPopupTrigger -> {
                                    val handler = onMenuRequested ?: return
                                    val point = cursorPoint()
                                    handler(point.x, point.y)
                                }
                            }
                        }
                    })
                }

                tray.add(created)
                trayIcon = created
            } catch (_: AWTException) {
                // System tray unavailable
            }
        }
    }

    fun updateTooltip(track: Track?, playing: Boolean) {
        val icon = trayIcon ?: return
        val text = when {
            track != null -> "Cypher · ${track.title} - ${track.artist} (${if (playing) "▶" else "❚❚"})"
            else -> "Cypher Desktop"
        }
        SwingUtilities.invokeLater {
            icon.toolTip = text.take(127)
        }
    }

    /** Native menu of last resort: the same commands, painted by Windows. */
    private fun buildNativePopup(): PopupMenu {
        val popup = PopupMenu()
        popup.add(MenuItem("Mostrar Cypher").apply {
            addActionListener { onRestore?.invoke() }
        })
        popup.addSeparator()
        popup.add(MenuItem("Reproducir / Pausa").apply {
            addActionListener { onPlayPause?.invoke() }
        })
        popup.add(MenuItem("Siguiente").apply {
            addActionListener { onNext?.invoke() }
        })
        popup.add(MenuItem("Anterior").apply {
            addActionListener { onPrevious?.invoke() }
        })
        popup.addSeparator()
        popup.add(MenuItem("Salir").apply {
            addActionListener { onExit?.invoke() }
        })
        return popup
    }

    /**
     * TrayIcon mouse events do not carry a reliable position, so the real cursor position is
     * read instead. When there is no pointer (a keyboard-triggered click), the bottom-right
     * corner is used: that is where the tray lives.
     */
    private fun cursorPoint(): Point =
        runCatching { MouseInfo.getPointerInfo()?.location }.getOrNull() ?: fallbackPoint()

    private fun fallbackPoint(): Point {
        val bounds = runCatching {
            java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
        }.getOrNull() ?: java.awt.Rectangle(Toolkit.getDefaultToolkit().screenSize)
        return Point(bounds.x + bounds.width - 8, bounds.y + bounds.height - 8)
    }

    private fun defaultImage(): Image? {
        val url = javaClass.classLoader.getResource("cypher.png") ?: return null
        return Toolkit.getDefaultToolkit().getImage(url)
    }

    override fun close() {
        val icon = trayIcon ?: return
        trayIcon = null
        SwingUtilities.invokeLater {
            runCatching {
                SystemTray.getSystemTray().remove(icon)
            }
        }
    }
}
