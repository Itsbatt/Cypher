use cypher_core::connect::ConnectBackend;
use cypher_core::models::{DailyStat, LibraryData, Preferences, Track};
use cypher_core::shared::ThemePaletteMath;
use cypher_core::wrapped::WrappedBuilder;
use cypher_desktop::state::AppState;
use cypher_desktop::ui::{
    map_keyboard_shortcut, CoverPalette, CypherPalette, GlassSurface, LyricCardRenderer,
    ShortcutAction, WrappedCardRenderer,
};
use iced::keyboard::{key::Named, Key, Modifiers};
use serde_json::json;
use tempfile::tempdir;

#[test]
fn app_state_playlists_favorites_accent_and_connect_backend() {
    let state = AppState::new(LibraryData {
        tracks: vec![Track {
            id: "t1".into(),
            title: "Nightcall".into(),
            artist: "Kavinsky".into(),
            album: "OutRun".into(),
            duration_ms: 258_000,
            path: "C:/nonexistent/nightcall.mp3".into(),
            artwork: None,
            added_at: 1,
            updated_at: 1,
        }],
        ..LibraryData::default()
    });

    // Accent derives WCAG palette
    state.set_accent(0xFF00_E5FF);
    let data = state.snapshot_data();
    assert_eq!(data.preferences.accent, 0xFF00_E5FF);
    assert!(data.theme_updated_at > 0);
    assert!(
        ThemePaletteMath::contrast_ratio(
            data.preferences.colors.text_primary,
            data.preferences.colors.background
        ) >= 12.0
    );

    // Playlists & Favorites
    let pl = state.create_playlist("Synthwave", "Night drive");
    state.add_track_to_playlist(&pl.id, "t1");
    state.toggle_favorite("t1");
    let data2 = state.snapshot_data();
    assert_eq!(data2.playlists.len(), 1);
    assert_eq!(data2.playlists[0].track_ids, vec!["t1"]);
    assert!(data2.is_favorite("t1"));

    // ConnectBackend contract
    let status = state.status();
    assert!(status.connected);
    assert!(state.handle_action(&json!({ "action": "volume", "value": "0.5" })));
    assert!((state.snapshot_data().preferences.volume - 0.5).abs() < 0.01);
    assert!(state.handle_action(&json!({ "action": "shuffle" })));
    assert!(state.snapshot_data().preferences.shuffle);
    assert!(state.handle_action(&json!({ "action": "repeat" })));
    assert_eq!(state.snapshot_data().preferences.repeat, "ALL");
}

#[test]
fn keyboard_shortcuts_respect_text_focus() {
    // Space plays/pauses when text input is NOT focused
    assert_eq!(
        map_keyboard_shortcut(&Key::Named(Named::Space), Modifiers::empty(), false),
        Some(ShortcutAction::PlayPause)
    );
    // Space is ignored when typing in a text input
    assert_eq!(
        map_keyboard_shortcut(&Key::Named(Named::Space), Modifiers::empty(), true),
        None
    );
    // Escape always closes overlays
    assert_eq!(
        map_keyboard_shortcut(&Key::Named(Named::Escape), Modifiers::empty(), true),
        Some(ShortcutAction::CloseOverlay)
    );
    // F11 toggles fullscreen karaoke
    assert_eq!(
        map_keyboard_shortcut(&Key::Named(Named::F11), Modifiers::empty(), false),
        Some(ShortcutAction::ToggleFullscreenKaraoke)
    );
    // Ctrl+Right skips next
    assert_eq!(
        map_keyboard_shortcut(&Key::Named(Named::ArrowRight), Modifiers::CTRL, false),
        Some(ShortcutAction::NextTrack)
    );
}

#[test]
fn glass_surface_and_cover_palette_derivation() {
    let prefs = Preferences::default();
    let palette = CypherPalette::from_preferences(&prefs);
    let cover = CoverPalette::from_accent(prefs.accent);
    let panel_style = GlassSurface::panel(palette, cover);
    let card_style = GlassSurface::card(palette, cover);
    assert!(panel_style.background.is_some());
    assert!(card_style.background.is_some());

    // Cover extraction from solid vibrant RGBA buffer
    let mut rgba = Vec::with_capacity(64 * 4);
    for _ in 0..64 {
        rgba.extend_from_slice(&[20, 220, 255, 255]);
    }
    let extracted = CoverPalette::from_rgba(&rgba, prefs.accent);
    assert_ne!(extracted, cover);
}

#[test]
fn lyric_card_and_wrapped_png_renderers_produce_valid_pngs() {
    let dir = tempdir().unwrap();
    let lyric_out = dir.path().join("lyric-card.png");
    LyricCardRenderer::render_png(
        0xFF9D_7BB0,
        "Nightcall",
        "Kavinsky",
        &["There's something inside you".into(), "It's hard to explain".into()],
        &lyric_out,
    )
    .unwrap();
    let img1 = image::open(&lyric_out).expect("valid lyric png");
    assert_eq!(img1.width(), 1080);
    assert_eq!(img1.height(), 1080);

    let data = LibraryData {
        stats: vec![DailyStat {
            day: "2026-12-25".into(),
            track_id: "t1".into(),
            listen_duration_ms: 600_000,
            play_count: 5,
            title: "Nightcall".into(),
            artist: "Kavinsky".into(),
            album: "OutRun".into(),
            artwork_url: None,
            last_listened_at: 100,
        }],
        ..LibraryData::default()
    };
    let summary = WrappedBuilder::build(&data, 2026);
    let wrapped_out = dir.path().join("wrapped-1080.png");
    WrappedCardRenderer::render_png(0xFF00_E5FF, &summary, &wrapped_out).unwrap();
    let img2 = image::open(&wrapped_out).expect("valid wrapped png");
    assert_eq!(img2.width(), 1080);
    assert_eq!(img2.height(), 1920);
}
