pub struct WindowsChrome;

impl WindowsChrome {
    /// Applies Windows 10/11 immersive dark mode title bar to a native HWND.
    pub fn apply_dark_titlebar(hwnd_raw: isize, dark: bool) {
        #[cfg(windows)]
        unsafe {
            use windows::Win32::Foundation::{BOOL, HWND};
            use windows::Win32::Graphics::Dwm::{
                DwmSetWindowAttribute, DWMWA_USE_IMMERSIVE_DARK_MODE,
            };
            if hwnd_raw == 0 {
                return;
            }
            let hwnd = HWND(hwnd_raw as *mut core::ffi::c_void);
            let value = BOOL::from(dark);
            let _ = DwmSetWindowAttribute(
                hwnd,
                DWMWA_USE_IMMERSIVE_DARK_MODE,
                (&value as *const BOOL).cast(),
                std::mem::size_of::<BOOL>() as u32,
            );
        }
        #[cfg(not(windows))]
        {
            let _ = (hwnd_raw, dark);
        }
    }

    pub fn show_and_focus(hwnd_raw: isize) {
        #[cfg(windows)]
        unsafe {
            use windows::Win32::Foundation::HWND;
            use windows::Win32::UI::WindowsAndMessaging::{
                SetForegroundWindow, ShowWindow, SW_RESTORE, SW_SHOW,
            };
            if hwnd_raw == 0 {
                return;
            }
            let hwnd = HWND(hwnd_raw as *mut core::ffi::c_void);
            let _ = ShowWindow(hwnd, SW_SHOW);
            let _ = ShowWindow(hwnd, SW_RESTORE);
            let _ = SetForegroundWindow(hwnd);
        }
        #[cfg(not(windows))]
        {
            let _ = hwnd_raw;
        }
    }

    pub fn hide_to_tray(hwnd_raw: isize) {
        #[cfg(windows)]
        unsafe {
            use windows::Win32::Foundation::HWND;
            use windows::Win32::UI::WindowsAndMessaging::{ShowWindow, SW_HIDE};
            if hwnd_raw == 0 {
                return;
            }
            let hwnd = HWND(hwnd_raw as *mut core::ffi::c_void);
            let _ = ShowWindow(hwnd, SW_HIDE);
        }
        #[cfg(not(windows))]
        {
            let _ = hwnd_raw;
        }
    }
}
