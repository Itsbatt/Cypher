use crate::audio::{AudioPlayer, Equalizer10Band};
use crate::state::AppState;
use crate::ui::renderers::{LyricCardRenderer, WrappedCardRenderer};
use cypher_core::connect::ConnectServer;
use cypher_core::importers::{SpotifyMatcher, SpotifyRow};
use cypher_core::models::{DailyStat, LibraryData, Playlist, ThemeColors, Track};
use cypher_core::pack::{BackupImport, CypherPack, QrService, ShareCode, SharePayload, SharedTrack};
use cypher_core::shared::ThemePaletteMath;
use cypher_core::storage::Storage;
use cypher_core::wrapped::WrappedBuilder;
use std::fs::File;
use std::io::Write;
use std::path::Path;
use std::sync::Arc;

/// Headless automated self-test validating every core + desktop subsystem inside `CYPHER_DATA_DIR`.
pub fn run_self_test() -> Result<(), String> {
    let data_dir = Storage::data_dir();
    println!("[self-test] data_dir = {}", data_dir.display());

    // 1. Storage atomic save/load
    let test_track = Track {
        id: "self-t1".into(),
        title: "SelfTest Song".into(),
        artist: "Cypher".into(),
        album: "Suite".into(),
        duration_ms: 180_000,
        path: data_dir.join("selftest.wav").to_string_lossy().into(),
        artwork: None,
        added_at: 1,
        updated_at: 1,
    };
    let lib = LibraryData {
        tracks: vec![test_track.clone()],
        playlists: vec![Playlist {
            id: "self-p1".into(),
            name: "SelfTest Playlist".into(),
            description: String::new(),
            track_ids: vec!["self-t1".into()],
            created_at: 1,
            updated_at: 1,
            artwork: None,
            origin: "LOCAL".into(),
            source_url: None,
        }],
        favorites: vec!["self-t1".into()],
        stats: vec![DailyStat {
            day: "2026-12-25".into(),
            track_id: "self-t1".into(),
            listen_duration_ms: 180_000,
            play_count: 3,
            title: "SelfTest Song".into(),
            artist: "Cypher".into(),
            album: "Suite".into(),
            artwork_url: None,
            last_listened_at: 100,
        }],
        ..LibraryData::default()
    };
    Storage::save_default(&lib).map_err(|e| format!("Storage::save_default failed: {e}"))?;
    let reloaded = Storage::load_default();
    if reloaded.tracks.len() != 1 || reloaded.playlists.len() != 1 {
        return Err("Storage reload mismatch".into());
    }
    println!("[self-test] 1/8 Storage atomic save/load OK");

    // 2. CypherPack & BackupImport roundtrip
    let pack_path = data_dir.join("selftest.cypherpack");
    CypherPack::export(&lib, &pack_path, |_| {}).map_err(|e| e.to_string())?;
    let imported = CypherPack::import_pack(&pack_path, &LibraryData::default(), true, |_| {})
        .map_err(|e| e.to_string())?;
    if imported.playlists.len() != 1 || imported.tracks.len() != 1 {
        return Err("CypherPack roundtrip mismatch".into());
    }
    let backup_json = BackupImport::export_json(&lib);
    let backup_path = data_dir.join("selftest-backup.json");
    std::fs::write(&backup_path, backup_json).map_err(|e| e.to_string())?;
    let (b_merged, _) =
        BackupImport::import(&backup_path, &LibraryData::default()).map_err(|e| e.to_string())?;
    if b_merged.playlists.len() != 1 {
        return Err("BackupImport roundtrip mismatch".into());
    }
    println!("[self-test] 2/8 CypherPack & BackupImport OK");

    // 3. ShareCode + QR
    let code = ShareCode::encode(&SharePayload {
        name: "SelfTest".into(),
        description: String::new(),
        tracks: vec![SharedTrack {
            title: "SelfTest Song".into(),
            artist: "Cypher".into(),
            album: String::new(),
            duration_ms: 180_000,
            video_id: None,
            source: "LOCAL".into(),
        }],
    });
    let decoded = ShareCode::decode(&code).map_err(|e| e.to_string())?;
    if decoded.name != "SelfTest" || QrService::generate(&code).is_none() {
        return Err("ShareCode / QR verification failed".into());
    }
    println!("[self-test] 3/8 ShareCode & QR OK");

    // 4. ThemePalette WCAG + Wrapped + SpotifyMatcher
    let colors = ThemeColors::from_accent(0xFF00_E5FF);
    if ThemePaletteMath::contrast_ratio(colors.text_primary, colors.background) < 12.0 {
        return Err("WCAG contrast check failed".into());
    }
    let wrapped = WrappedBuilder::build(&lib, 2026);
    if !wrapped.has_data() || wrapped.total_plays != 3 {
        return Err("WrappedBuilder check failed".into());
    }
    let pool = SpotifyMatcher::candidates(&lib);
    let m = SpotifyMatcher::match_row(
        &SpotifyRow {
            playlist: "P".into(),
            title: "SelfTest Song - Remastered".into(),
            artist: "Cypher".into(),
            album: String::new(),
            duration_ms: 180_000,
            isrc: None,
            uri: None,
            added_at: None,
            position: 0,
        },
        &pool,
    );
    if m.is_none() {
        return Err("SpotifyMatcher check failed".into());
    }
    println!("[self-test] 4/8 ThemePalette WCAG, Wrapped & SpotifyMatcher OK");

    // 5. Audio DSP + WAV decode
    let wav_path = data_dir.join("selftest.wav");
    write_test_wav(&wav_path)?;
    let mut eq = Equalizer10Band::new(48_000);
    eq.update(true, &Equalizer10Band::preset_gains("ROCK"), 0.4);
    let (l, r) = eq.process_stereo(0.25, -0.25);
    if !l.is_finite() || !r.is_finite() {
        return Err("EQ DSP produced non-finite output".into());
    }
    let player = AudioPlayer::new();
    player.play(test_track, 0);
    std::thread::sleep(std::time::Duration::from_millis(120));
    player.stop();
    println!("[self-test] 5/8 AudioPlayer + 10-band Biquad EQ OK");

    // 6. ConnectServer HTTP endpoint check
    let rt = tokio::runtime::Runtime::new().map_err(|e| e.to_string())?;
    rt.block_on(async {
        let state = Arc::new(AppState::new(lib.clone()));
        let srv = ConnectServer::new(state, 0);
        let addr = srv.start().await.map_err(|e| e.to_string())?;
        let url = format!("http://127.0.0.1:{}/api/status", addr.port());
        let resp = reqwest::get(&url).await.map_err(|e| e.to_string())?;
        if !resp.status().is_success() {
            return Err(format!("ConnectServer /api/status HTTP {}", resp.status()));
        }
        srv.stop();
        Ok::<(), String>(())
    })?;
    println!("[self-test] 6/8 ConnectServer (axum) OK");

    // 7. PNG Renderers (LyricCard + Wrapped 1080px)
    let lyric_png = data_dir.join("selftest-lyric-card.png");
    LyricCardRenderer::render_png(
        0xFF9D_7BB0,
        "SelfTest Song",
        "Cypher",
        &["Primera línea".into(), "Segunda línea".into()],
        &lyric_png,
    )?;
    let wrapped_png = data_dir.join("selftest-wrapped-1080.png");
    WrappedCardRenderer::render_png(0xFF9D_7BB0, &wrapped, &wrapped_png)?;
    if !lyric_png.is_file() || !wrapped_png.is_file() {
        return Err("PNG renderers did not emit output files".into());
    }
    println!("[self-test] 7/8 LyricCard & Wrapped 1080px PNG Renderers OK");

    // 8. AppState lifecycle & persistence
    let app_state = AppState::new(lib);
    app_state.set_accent(0xFF22_C55E);
    app_state.flush_if_dirty(true);
    println!("[self-test] 8/8 AppState lifecycle OK");
    println!("[self-test] ALL CHECKS PASSED (0 errors)");
    Ok(())
}

/// Generates sample PNG cards into the given output directory (`--screenshots`).
pub fn run_screenshot_tool(out_dir: &Path) -> Result<(), String> {
    std::fs::create_dir_all(out_dir).map_err(|e| e.to_string())?;
    let data = Storage::load_default();
    let summary = WrappedBuilder::build(&data, 2026);
    LyricCardRenderer::render_png(
        data.preferences.accent,
        "Cypher Desktop",
        "Rust Native",
        &["Audio nativo sin JVM".into(), "10 bandas Biquad EQ".into()],
        &out_dir.join("lyric-card.png"),
    )?;
    WrappedCardRenderer::render_png(
        data.preferences.accent,
        &summary,
        &out_dir.join("wrapped-1080.png"),
    )?;
    Ok(())
}

fn write_test_wav(path: &Path) -> Result<(), String> {
    let sr = 44_100u32;
    let samples = sr as usize / 2;
    let data_size = (samples * 2) as u32;
    let mut buf = Vec::with_capacity(44 + data_size as usize);
    buf.extend_from_slice(b"RIFF");
    buf.extend_from_slice(&(36 + data_size).to_le_bytes());
    buf.extend_from_slice(b"WAVEfmt ");
    buf.extend_from_slice(&16u32.to_le_bytes());
    buf.extend_from_slice(&1u16.to_le_bytes());
    buf.extend_from_slice(&1u16.to_le_bytes());
    buf.extend_from_slice(&sr.to_le_bytes());
    buf.extend_from_slice(&(sr * 2).to_le_bytes());
    buf.extend_from_slice(&2u16.to_le_bytes());
    buf.extend_from_slice(&16u16.to_le_bytes());
    buf.extend_from_slice(b"data");
    buf.extend_from_slice(&data_size.to_le_bytes());
    for i in 0..samples {
        let s = ((2.0 * std::f64::consts::PI * 440.0 * i as f64 / sr as f64).sin() * 6000.0) as i16;
        buf.extend_from_slice(&s.to_le_bytes());
    }
    let mut f = File::create(path).map_err(|e| e.to_string())?;
    f.write_all(&buf).map_err(|e| e.to_string())
}
