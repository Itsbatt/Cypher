use std::sync::atomic::{AtomicBool, AtomicU32, Ordering};
use std::sync::mpsc::{self, Receiver, Sender};
use std::sync::{Arc, Mutex};
use std::thread::{self, JoinHandle};

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum HotkeyEvent {
    PlayPause,
    Next,
    Previous,
    VolumeUp,
    VolumeDown,
}

/// Global Win32 media hotkeys (`Ctrl+Alt+Space/Right/Left/Up/Down`) using blocking `GetMessageW`
/// for 0% CPU usage while idle.
pub struct GlobalHotkeys {
    running: Arc<AtomicBool>,
    thread_id: Arc<AtomicU32>,
    tx: Sender<HotkeyEvent>,
    rx: Mutex<Receiver<HotkeyEvent>>,
    handle: Mutex<Option<JoinHandle<()>>>,
}

impl Default for GlobalHotkeys {
    fn default() -> Self {
        Self::new()
    }
}

impl GlobalHotkeys {
    pub fn new() -> Self {
        let (tx, rx) = mpsc::channel();
        Self {
            running: Arc::new(AtomicBool::new(false)),
            thread_id: Arc::new(AtomicU32::new(0)),
            tx,
            rx: Mutex::new(rx),
            handle: Mutex::new(None),
        }
    }

    pub fn poll_event(&self) -> Option<HotkeyEvent> {
        self.rx.lock().ok()?.try_recv().ok()
    }

    pub fn start(&self) {
        if self.running.swap(true, Ordering::AcqRel) {
            return;
        }
        #[cfg(windows)]
        {
            let running = Arc::clone(&self.running);
            let tid_slot = Arc::clone(&self.thread_id);
            let tx = self.tx.clone();
            let h = thread::Builder::new()
                .name("cypher-global-hotkeys".into())
                .spawn(move || {
                    use windows::Win32::System::Threading::GetCurrentThreadId;
                    use windows::Win32::UI::Input::KeyboardAndMouse::{
                        RegisterHotKey, UnregisterHotKey, HOT_KEY_MODIFIERS, MOD_ALT, MOD_CONTROL,
                    };
                    use windows::Win32::UI::WindowsAndMessaging::{GetMessageW, MSG, WM_HOTKEY};

                    const HK_PLAY_PAUSE: i32 = 101;
                    const HK_NEXT: i32 = 102;
                    const HK_PREV: i32 = 103;
                    const HK_VOL_UP: i32 = 104;
                    const HK_VOL_DOWN: i32 = 105;

                    const VK_SPACE: u32 = 0x20;
                    const VK_LEFT: u32 = 0x25;
                    const VK_UP: u32 = 0x26;
                    const VK_RIGHT: u32 = 0x27;
                    const VK_DOWN: u32 = 0x28;

                    unsafe {
                        tid_slot.store(GetCurrentThreadId(), Ordering::Release);
                        let mods = HOT_KEY_MODIFIERS(MOD_CONTROL.0 | MOD_ALT.0);
                        let _ = RegisterHotKey(None, HK_PLAY_PAUSE, mods, VK_SPACE);
                        let _ = RegisterHotKey(None, HK_NEXT, mods, VK_RIGHT);
                        let _ = RegisterHotKey(None, HK_PREV, mods, VK_LEFT);
                        let _ = RegisterHotKey(None, HK_VOL_UP, mods, VK_UP);
                        let _ = RegisterHotKey(None, HK_VOL_DOWN, mods, VK_DOWN);

                        let mut msg = MSG::default();
                        while running.load(Ordering::Acquire)
                            && GetMessageW(&mut msg, None, 0, 0).as_bool()
                        {
                            if msg.message == WM_HOTKEY {
                                let ev = match msg.wParam.0 as i32 {
                                    HK_PLAY_PAUSE => Some(HotkeyEvent::PlayPause),
                                    HK_NEXT => Some(HotkeyEvent::Next),
                                    HK_PREV => Some(HotkeyEvent::Previous),
                                    HK_VOL_UP => Some(HotkeyEvent::VolumeUp),
                                    HK_VOL_DOWN => Some(HotkeyEvent::VolumeDown),
                                    _ => None,
                                };
                                if let Some(e) = ev {
                                    let _ = tx.send(e);
                                }
                            }
                        }

                        let _ = UnregisterHotKey(None, HK_PLAY_PAUSE);
                        let _ = UnregisterHotKey(None, HK_NEXT);
                        let _ = UnregisterHotKey(None, HK_PREV);
                        let _ = UnregisterHotKey(None, HK_VOL_UP);
                        let _ = UnregisterHotKey(None, HK_VOL_DOWN);
                        tid_slot.store(0, Ordering::Release);
                    }
                })
                .ok();
            if let Ok(mut guard) = self.handle.lock() {
                *guard = h;
            }
        }
    }

    pub fn stop(&self) {
        self.running.store(false, Ordering::Release);
        #[cfg(windows)]
        {
            let tid = self.thread_id.swap(0, Ordering::AcqRel);
            if tid != 0 {
                unsafe {
                    use windows::Win32::Foundation::{LPARAM, WPARAM};
                    use windows::Win32::UI::WindowsAndMessaging::{PostThreadMessageW, WM_QUIT};
                    let _ = PostThreadMessageW(tid, WM_QUIT, WPARAM(0), LPARAM(0));
                }
            }
        }
        if let Ok(mut guard) = self.handle.lock() {
            if let Some(h) = guard.take() {
                let _ = h.join();
            }
        }
    }
}

impl Drop for GlobalHotkeys {
    fn drop(&mut self) {
        self.stop();
    }
}
