package com.cypher.desktop.ui

import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.platform.win32.BaseTSD.LONG_PTR
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef.BOOL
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
import java.util.concurrent.ConcurrentHashMap
import javax.swing.SwingUtilities
import javax.swing.Timer

/**
 * Integrates the native Windows 10/11 frame behaviour (dragging, Aero Snap, Win+Arrow
 * shortcuts, double-click to maximize, edge resizing, rounded corners and shadow) into
 * an undecorated Compose window.
 */
object WindowsChrome {

    data class HeaderRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        fun contains(x: Int, y: Int): Boolean = x in left..right && y in top..bottom
    }

    private class HeaderRegion(
        @Volatile var heightPx: Int = 0,
        @Volatile var interactiveRects: List<HeaderRect> = emptyList()
    )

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

    private const val WM_GETMINMAXINFO = 0x0024
    private const val WM_NCCALCSIZE = 0x0083
    private const val WM_NCHITTEST = 0x0084

    private const val HTTRANSPARENT = -1
    private const val HTCAPTION = 2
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

    // Strong references so GC never collects active WndProc callbacks.
    private val installedParents = Collections.synchronizedMap(WeakHashMap<Window, Long>())
    private val parentProcs = ConcurrentHashMap<Long, WndProc>()
    private val childProcs = ConcurrentHashMap<Long, WndProc>()
    private val headerRegions = ConcurrentHashMap<Long, HeaderRegion>()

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
     * Updates the draggable header height and interactive child bounds (in window physical pixels)
     * so WM_NCHITTEST returns HTCAPTION on empty top-bar space and HTCLIENT on buttons/inputs.
     */
    fun updateHeaderRegion(window: Window, heightPx: Int, interactiveRects: List<HeaderRect>) {
        if (!isWindows) return
        val hwnd = hwndOf(window) ?: return
        val key = Pointer.nativeValue(hwnd.pointer)
        val region = headerRegions.computeIfAbsent(key) { HeaderRegion() }
        region.heightPx = heightPx
        region.interactiveRects = interactiveRects
        // Ensure any late-created SkiaLayer child HWNDs are also subclassed.
        subclassChildren(hwnd)
    }

    private fun hwndOf(window: Window): HWND? {
        val ptr = runCatching { Native.getWindowPointer(window) }.getOrNull() ?: return null
        if (Pointer.nativeValue(ptr) == 0L) return null
        return HWND(ptr)
    }

    private fun install(window: Window): Boolean {
        val hwnd = hwndOf(window) ?: return false
        val key = Pointer.nativeValue(hwnd.pointer)
        if (installedParents.containsKey(window)) {
            subclassChildren(hwnd)
            return true
        }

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
                    WM_GETMINMAXINFO -> {
                        val res = user32.CallWindowProc(origProc, hWnd, uMsg, wParam, lParam)
                        val mmi = MinMaxInfo(Pointer(lParam.toLong()))
                        mmi.read()
                        val monitor = User32.INSTANCE.MonitorFromWindow(hWnd, MONITOR_DEFAULTTONEAREST)
                        val info = WinUser.MONITORINFO()
                        if (User32.INSTANCE.GetMonitorInfo(monitor, info).booleanValue()) {
                            mmi.ptMaxPosition.x = info.rcWork.left - info.rcMonitor.left
                            mmi.ptMaxPosition.y = info.rcWork.top - info.rcMonitor.top
                            mmi.ptMaxSize.x = info.rcWork.right - info.rcWork.left
                            mmi.ptMaxSize.y = info.rcWork.bottom - info.rcWork.top
                            mmi.write()
                        }
                        return res
                    }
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
                        val hit = computeHitTest(user32, hWnd, lParam)
                        if (hit != 0) return LRESULT(hit.toLong())
                    }
                }
                return user32.CallWindowProc(origProc, hWnd, uMsg, wParam, lParam)
            }
        }

        val prev = user32.SetWindowLongPtr(hwnd, GWLP_WNDPROC, proc)
        origProc = Pointer(prev.toLong())
        parentProcs[key] = proc
        installedParents[window] = key

        subclassChildren(hwnd)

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

    private fun subclassChildren(parentHwnd: HWND) {
        val user32 = User32Ex.INSTANCE
        User32.INSTANCE.EnumChildWindows(parentHwnd, { childHwnd, _ ->
            val childKey = Pointer.nativeValue(childHwnd.pointer)
            if (!childProcs.containsKey(childKey)) {
                var childOrig = Pointer.NULL
                val childProc = object : WndProc {
                    override fun callback(hWnd: HWND, uMsg: Int, wParam: WPARAM, lParam: LPARAM): LRESULT {
                        if (uMsg == WM_NCHITTEST) {
                            // Returning HTTRANSPARENT lets Windows route WM_NCHITTEST to the parent JFrame,
                            // which returns HTCAPTION or HTLEFT/HTRIGHT/etc. natively without Skia capturing.
                            if (computeHitTest(user32, parentHwnd, lParam) != 0) {
                                return LRESULT(HTTRANSPARENT.toLong())
                            }
                        }
                        return user32.CallWindowProc(childOrig, hWnd, uMsg, wParam, lParam)
                    }
                }
                val prev = user32.SetWindowLongPtr(childHwnd, GWLP_WNDPROC, childProc)
                childOrig = Pointer(prev.toLong())
                childProcs[childKey] = childProc
            }
            true
        }, Pointer.NULL)
    }

    private fun computeHitTest(user32: User32Ex, parentHwnd: HWND, lParam: LPARAM): Int {
        val raw = lParam.toInt()
        val x = (raw and 0xFFFF).toShort().toInt()
        val y = ((raw ushr 16) and 0xFFFF).toShort().toInt()
        val rect = RECT()
        if (!User32.INSTANCE.GetWindowRect(parentHwnd, rect)) return 0

        if (!user32.IsZoomed(parentHwnd)) {
            val border = 6
            val onLeft = x < rect.left + border
            val onRight = x >= rect.right - border
            val onTop = y < rect.top + border
            val onBottom = y >= rect.bottom - border
            val edgeHit = when {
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
            if (edgeHit != 0) return edgeHit
        }

        val region = headerRegions[Pointer.nativeValue(parentHwnd.pointer)] ?: return 0
        val cx = x - rect.left
        val cy = y - rect.top
        if (cy in 0 until region.heightPx) {
            if (region.interactiveRects.none { it.contains(cx, cy) }) {
                return HTCAPTION
            }
        }
        return 0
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

        companion object {
            val INSTANCE: User32Ex = Native.load("user32", User32Ex::class.java, W32APIOptions.DEFAULT_OPTIONS)
        }
    }

    @Structure.FieldOrder("ptReserved", "ptMaxSize", "ptMaxPosition", "ptMinTrackSize", "ptMaxTrackSize")
    open class MinMaxInfo(p: Pointer? = null) : Structure(p) {
        @JvmField var ptReserved: POINT = POINT()
        @JvmField var ptMaxSize: POINT = POINT()
        @JvmField var ptMaxPosition: POINT = POINT()
        @JvmField var ptMinTrackSize: POINT = POINT()
        @JvmField var ptMaxTrackSize: POINT = POINT()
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
