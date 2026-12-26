use std::path::Path;
use tray_icon::menu::{Menu, MenuEvent, MenuId, MenuItem, PredefinedMenuItem};
use tray_icon::{Icon, TrayIcon, TrayIconBuilder, TrayIconEvent};

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum TrayCommand {
    ToggleWindow,
    PlayPause,
    Next,
    Previous,
    Quit,
}

pub struct SystemTrayBridge {
    _tray: Option<TrayIcon>,
    id_toggle: MenuId,
    id_play_pause: MenuId,
    id_next: MenuId,
    id_prev: MenuId,
    id_quit: MenuId,
}

impl SystemTrayBridge {
    pub fn create(icon_path: Option<&Path>) -> Self {
        let menu = Menu::new();
        let item_toggle = MenuItem::new("Mostrar / Ocultar Cypher", true, None);
        let item_play = MenuItem::new("Reproducir / Pausar", true, None);
        let item_next = MenuItem::new("Siguiente", true, None);
        let item_prev = MenuItem::new("Anterior", true, None);
        let item_quit = MenuItem::new("Salir", true, None);

        let id_toggle = item_toggle.id().clone();
        let id_play_pause = item_play.id().clone();
        let id_next = item_next.id().clone();
        let id_prev = item_prev.id().clone();
        let id_quit = item_quit.id().clone();

        let _ = menu.append(&item_toggle);
        let _ = menu.append(&PredefinedMenuItem::separator());
        let _ = menu.append(&item_play);
        let _ = menu.append(&item_prev);
        let _ = menu.append(&item_next);
        let _ = menu.append(&PredefinedMenuItem::separator());
        let _ = menu.append(&item_quit);

        let icon = load_tray_icon(icon_path);
        let tray = TrayIconBuilder::new()
            .with_menu(Box::new(menu))
            .with_tooltip("Cypher Music Desktop")
            .with_icon(icon)
            .build()
            .ok();

        Self {
            _tray: tray,
            id_toggle,
            id_play_pause,
            id_next,
            id_prev,
            id_quit,
        }
    }

    pub fn poll_command(&self) -> Option<TrayCommand> {
        if let Ok(ev) = MenuEvent::receiver().try_recv() {
            if ev.id == self.id_toggle {
                return Some(TrayCommand::ToggleWindow);
            } else if ev.id == self.id_play_pause {
                return Some(TrayCommand::PlayPause);
            } else if ev.id == self.id_next {
                return Some(TrayCommand::Next);
            } else if ev.id == self.id_prev {
                return Some(TrayCommand::Previous);
            } else if ev.id == self.id_quit {
                return Some(TrayCommand::Quit);
            }
        }
        if let Ok(TrayIconEvent::DoubleClick { .. }) = TrayIconEvent::receiver().try_recv() {
            return Some(TrayCommand::ToggleWindow);
        }
        None
    }
}

fn load_tray_icon(icon_path: Option<&Path>) -> Icon {
    if let Some(p) = icon_path {
        if let Ok(img) = image::open(p) {
            let rgba = img.resize_exact(32, 32, image::imageops::FilterType::Triangle).to_rgba8();
            if let Ok(icon) = Icon::from_rgba(rgba.into_raw(), 32, 32) {
                return icon;
            }
        }
    }
    // Fallback solid accent purple 16x16 icon so tray never panics
    let mut pixels = Vec::with_capacity(16 * 16 * 4);
    for _ in 0..(16 * 16) {
        pixels.extend_from_slice(&[0x9D, 0x7B, 0xB0, 0xFF]);
    }
    Icon::from_rgba(pixels, 16, 16).expect("fallback icon")
}
