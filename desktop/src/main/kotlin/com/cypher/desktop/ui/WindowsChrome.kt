package com.cypher.desktop.ui

import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.platform.win32.BaseTSD.LONG_PTR
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinDef.HWND
import com.sun.jna.platform.win32.WinDef.LPARAM
import com.sun.jna.platform.win32.WinDef.LRESULT
import com.sun.jna.platform.win32.WinDef.POINT
import com.sun.jna.platform.win32.WinDef.RECT
import com.sun.jna.platform.win32.WinDef.WPARAM
import com.sun.jna.platform.win32.WinUser
import com.sun.jna.win32.StdCallLibrary
import com.sun.jna.win32.W32APIOptions
import java.awt.Window
import java.util.Collections
import java.util.WeakHashMap
import javax.swing.SwingUtilities
import javax.swing.Timer

/**
 * Integrates the native Windows 10/11 frame behaviour (Aero Snap, Win+Arrow shortcuts,
 * edge resizing, rounded corners and shadow) into an undecorated Compose window.
 */
object WindowsChrome {

    private const val DWMWA_USE_IMMERSIVE_DARK_MODE = 20
    private const val DWMWA_WINDOW_CORNER_PREFERENCE = 33
    private const val DWMWA_BORDER_COLOR = 34
    private const val DWMWCP_ROUND = 2

    private const val GWL_STYLE = -16
    private const val GWLP_WNDPROC = -4

    private const val WS_CAPTION = 0x00C00000
    private const val WS_SYSMENU = 0x00080000
    private const val WS_THICKFRAME = 0x00040000
    private const val WS_MINIMIZEBOX = 0x00020000
    private const val WS_MAXIMIZEBOX = 0x00010000

    private const val SWP_NOSIZE = 0x0001
    private const val SWP_NOMOVE = 0x0002
    private const val SWP_NOZORDER = 0x0004
    private const val SWP_NOACTIVATE = 0x0010
    private const val SWP_FRAMECHANGED = 0x0020

    private const val WM_NCCALCSIZE = 0x0083
    private const val WM_NCHITTEST = 0x0084
    private const val WM_SYSCOMMAND = 0x0112
    private const val SC_MOVE_HTCAPTION = 0xF012
    private const val HTLEFT = 10
    private const val HTRIGHT = 11
    private const val HTTOP = 12
    private const val HTTOPLEFT = 13
    private const val HTTOPRIGHT = 14
    private const val HTBOTTOM = 15
    private const val HTBOTTOMLEFT = 16
    private const val HTBOTTOMRIGHT = 17

    private const val MONITOR_DEFAULTTONEAREST = 0x00000002

    private val isWindows = System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)

    // Keep strong references to installed WndProc callbacks so GC never collects them.
    private val installedProcs = Collections.synchronizedMap(WeakHashMap<Window, WndProc>())

    private fun colorRef(rgb: Int): Int =
        ((rgb shr 16) and 0xFF) or (rgb and 0x00FF00) or ((rgb and 0xFF) shl 16)

    fun apply(window: Window) {
        if (!isWindows) return
        SwingUtilities.invokeLater {
            runCatching {
                val hwnd = hwndOf(window) ?: return@invokeLater
                val dwm = Native.load("dwmapi", DwmApi::class.java)
                setDwm(dwm, hwnd, DWMWA_USE_IMMERSIVE_DARK_MODE, 1)
                setDwm(dwm, hwnd, DWMWA_BORDER_COLOR, colorRef(0x2C2738))
            }
        }
    }

    fun applyBorderlessFrame(window: Window) {
        if (!isWindows) return
        val attempting = intArrayOf(0)
        val timer = Timer(120) { event ->
            attempting[0]++
            val ok = runCatching { install(window) }.getOrElse {
                System.err.println("WindowsChrome borderless setup skipped: ${it.message}")
                false
            }
            if (ok || attempting[0] >= 12) (event.source as Timer).stop()
        }
        timer.isRepeats = true
        timer.start()
    }

    /**
     * Hands window dragging off to Windows' native move loop (WM_SYSCOMMAND / SC_MOVE + HTCAPTION)
     * so dragging, Aero Snap (drag to top to maximize, drag to sides to split) and multi-monitor
     * snapping work natively.
     */
    fun startDrag(window: Window) {
        if (!isWindows) return
        SwingUtilities.invokeLater {
            runCatching {
                val hwnd = hwndOf(window) ?: return@invokeLater
                User32Ex.INSTANCE.ReleaseCapture()
                User32.INSTANCE.PostMessage(hwnd, WM_SYSCOMMAND, WPARAM(SC_MOVE_HTCAPTION.toLong()), LPARAM(0))
            }
        }
    }

    private fun hwndOf(window: Window): HWND? {
        val ptr = runCatching { Native.getWindowPointer(window) }.getOrNull() ?: return null
        if (Pointer.nativeValue(ptr) == 0L) return null
        return HWND(ptr)
    }

    private fun install(window: Window): Boolean {
        if (installedProcs.containsKey(window)) return true
        val hwnd = hwndOf(window) ?: return false

        val user32 = User32Ex.INSTANCE
        val style = user32.GetWindowLongPtr(hwnd, GWL_STYLE).toLong()
        val newStyle = style or
            WS_CAPTION.toLong() or
            WS_SYSMENU.toLong() or
            WS_THICKFRAME.toLong() or
            WS_MINIMIZEBOX.toLong() or
            WS_MAXIMIZEBOX.toLong()
        user32.SetWindowLongPtr(hwnd, GWL_STYLE, LONG_PTR(newStyle))

        var origProc = Pointer.NULL
        val proc = object : WndProc {
            override fun callback(hWnd: HWND, uMsg: Int, wParam: WPARAM, lParam: LPARAM): LRESULT {
                when (uMsg) {
                    WM_NCCALCSIZE -> {
                        if (wParam.toInt() != 0) {
                            if (user32.IsZoomed(hWnd)) {
                                val params = NcCalcSizeParams(Pointer(lParam.toLong()))
                                params.read()
                                val monitor = User32.INSTANCE.MonitorFromWindow(hWnd, MONITOR_DEFAULTTONEAREST)
                                val info = WinUser.MONITORINFO()
                                if (User32.INSTANCE.GetMonitorInfo(monitor, info).booleanValue()) {
                                    params.rgrc0.left = info.rcWork.left
                                    params.rgrc0.top = info.rcWork.top
                                    params.rgrc0.right = info.rcWork.right
                                    params.rgrc0.bottom = info.rcWork.bottom
                                    params.write()
                                }
                            }
                            return LRESULT(0)
                        }
                    }
                    WM_NCHITTEST -> {
                        if (!user32.IsZoomed(hWnd)) {
                            val raw = lParam.toInt()
                            val x = (raw and 0xFFFF).toShort().toInt()
                            val y = ((raw ushr 16) and 0xFFFF).toShort().toInt()
                            val rect = RECT()
                            if (User32.INSTANCE.GetWindowRect(hWnd, rect)) {
                                val border = 6
                                val onLeft = x < rect.left + border
                                val onRight = x >= rect.right - border
                                val onTop = y < rect.top + border
                                val onBottom = y >= rect.bottom - border
                                val hit = when {
                                    onTop && onLeft -> HTTOPLEFT
                                    onTop && onRight -> HTTOPRIGHT
                                    onBottom && onLeft -> HTBOTTOMLEFT
                                    onBottom && onRight -> HTBOTTOMRIGHT
                                    onLeft -> HTLEFT
                                    onRight -> HTRIGHT
                                    onTop -> HTTOP
                                    onBottom -> HTBOTTOM
                                    else -> 0
                                }
                                if (hit != 0) return LRESULT(hit.toLong())
                            }
                        }
                    }
                }
                return user32.CallWindowProc(origProc, hWnd, uMsg, wParam, lParam)
            }
        }

        val prev = user32.SetWindowLongPtr(hwnd, GWLP_WNDPROC, proc)
        origProc = Pointer(prev.toLong())
        installedProcs[window] = proc

        // Re-trigger WM_NCCALCSIZE so the native title bar collapses immediately.
        user32.SetWindowPos(
            hwnd, null, 0, 0, 0, 0,
            SWP_NOMOVE or SWP_NOSIZE or SWP_NOZORDER or SWP_NOACTIVATE or SWP_FRAMECHANGED
        )

        runCatching {
            val dwm = Native.load("dwmapi", DwmApi::class.java)
            setDwm(dwm, hwnd, DWMWA_USE_IMMERSIVE_DARK_MODE, 1)
            setDwm(dwm, hwnd, DWMWA_WINDOW_CORNER_PREFERENCE, DWMWCP_ROUND)
            setDwm(dwm, hwnd, DWMWA_BORDER_COLOR, colorRef(0x2C2738))
        }
        return true
    }

    private fun setDwm(dwm: DwmApi, hwnd: HWND, attribute: Int, value: Int) {
        val data = Memory(4)
        data.setInt(0, value)
        dwm.DwmSetWindowAttribute(hwnd, attribute, data, 4)
    }

    private interface WndProc : StdCallLibrary.StdCallCallback {
        fun callback(hWnd: HWND, uMsg: Int, wParam: WPARAM, lParam: LPARAM): LRESULT
    }

    private interface User32Ex : StdCallLibrary {
        fun GetWindowLongPtr(hWnd: HWND, nIndex: Int): LONG_PTR
        fun SetWindowLongPtr(hWnd: HWND, nIndex: Int, dwNewLong: LONG_PTR): LONG_PTR
        fun SetWindowLongPtr(hWnd: HWND, nIndex: Int, wndProc: WndProc): LONG_PTR
        fun CallWindowProc(lpPrevWndFunc: Pointer, hWnd: HWND, msg: Int, wParam: WPARAM, lParam: LPARAM): LRESULT
        fun SetWindowPos(hWnd: HWND, hWndInsertAfter: HWND?, X: Int, Y: Int, cx: Int, cy: Int, uFlags: Int): Boolean
        fun IsZoomed(hWnd: HWND): Boolean
        fun ReleaseCapture(): Boolean
        fun GetCursorPos(lpPoint: POINT): Boolean

        companion object {
            val INSTANCE: User32Ex = Native.load("user32", User32Ex::class.java, W32APIOptions.DEFAULT_OPTIONS)
        }
    }

    @Structure.FieldOrder("rgrc0", "rgrc1", "rgrc2", "lppos")
    open class NcCalcSizeParams(p: Pointer? = null) : Structure(p) {
        @JvmField var rgrc0: RECT = RECT()
        @JvmField var rgrc1: RECT = RECT()
        @JvmField var rgrc2: RECT = RECT()
        @JvmField var lppos: Pointer? = null
    }

    private interface DwmApi : StdCallLibrary {
        fun DwmSetWindowAttribute(hwnd: HWND, attribute: Int, value: Pointer, size: Int): Int
    }
}
