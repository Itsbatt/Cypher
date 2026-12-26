use iced::keyboard::{key::Named, Key, Modifiers};

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ShortcutAction {
    PlayPause,
    NextTrack,
    PreviousTrack,
    VolumeUp,
    VolumeDown,
    FocusSearch,
    ToggleLyrics,
    ToggleFullscreenKaraoke,
    CloseOverlay,
}

/// Maps window keyboard events to Cypher actions while respecting focused text inputs.
pub fn map_keyboard_shortcut(
    key: &Key,
    modifiers: Modifiers,
    text_input_focused: bool,
) -> Option<ShortcutAction> {
    if matches!(key, Key::Named(Named::Escape)) {
        return Some(ShortcutAction::CloseOverlay);
    }
    if matches!(key, Key::Named(Named::F11)) {
        return Some(ShortcutAction::ToggleFullscreenKaraoke);
    }
    if modifiers.control() {
        match key {
            Key::Named(Named::ArrowRight) => return Some(ShortcutAction::NextTrack),
            Key::Named(Named::ArrowLeft) => return Some(ShortcutAction::PreviousTrack),
            Key::Named(Named::ArrowUp) => return Some(ShortcutAction::VolumeUp),
            Key::Named(Named::ArrowDown) => return Some(ShortcutAction::VolumeDown),
            Key::Character(c) if c.eq_ignore_ascii_case("f") => {
                return Some(ShortcutAction::FocusSearch);
            }
            Key::Character(c) if c.eq_ignore_ascii_case("l") => {
                return Some(ShortcutAction::ToggleLyrics);
            }
            _ => {}
        }
    }
    if !text_input_focused && matches!(key, Key::Named(Named::Space)) && modifiers.is_empty() {
        return Some(ShortcutAction::PlayPause);
    }
    None
}
