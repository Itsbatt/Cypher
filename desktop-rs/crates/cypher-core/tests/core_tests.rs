use cypher_core::lyrics::{Lyrics, LyricsProvider};
use cypher_core::models::{LibraryData, Playlist, Track};
use cypher_core::scanner::Scanner;
use cypher_core::storage::{
    ArtworkStatus, ArtworkStore, PlaybackSessionStore, SavedOnlineHit, SavedPlaybackSession,
    Storage,
};
use cypher_core::updater::{DesktopUpdater, CURRENT_VERSION};
use std::fs;
use tempfile::tempdir;

#[test]
fn library_survives_save_and_reload() {
    let dir = tempdir().unwrap();
    let file = dir.path().join("library.json");
    let data = LibraryData {
        tracks: vec![Track {
            id: "t1".into(),
            title: "Canción".into(),
            artist: "Artista".into(),
            album: "Álbum".into(),
            duration_ms: 180_000,
            path: "C:/m/1.mp3".into(),
            artwork: None,
            added_at: 0,
            updated_at: 0,
        }],
        playlists: vec![Playlist {
            id: "p1".into(),
            name: "Noche".into(),
            description: String::new(),
            track_ids: vec!["t1".into()],
            created_at: 1,
            updated_at: 2,
            artwork: None,
            origin: "LOCAL".into(),
            source_url: None,
        }],
        favorites: vec!["t1".into()],
        library_folder: Some("C:/m".into()),
        ..LibraryData::default()
    };
    Storage::save(&data, &file).unwrap();
    assert!(file.exists());
    assert_eq!(data, Storage::load(&file));
    assert!(
        !dir.path().join("library.json.tmp").exists(),
        "el temporal no debe quedar"
    );
}

#[test]
fn missing_file_yields_empty_library() {
    let dir = tempdir().unwrap();
    let file = dir.path().join("nope.json");
    assert_eq!(LibraryData::default(), Storage::load(&file));
}

#[test]
fn corrupt_file_does_not_crash_and_creates_backup() {
    let dir = tempdir().unwrap();
    let file = dir.path().join("library.json");
    fs::write(&file, "{ esto no es json").unwrap();
    assert_eq!(LibraryData::default(), Storage::load(&file));
    let has_bak = fs::read_dir(dir.path())
        .unwrap()
        .flatten()
        .any(|e| e.file_name().to_string_lossy().starts_with("library-corrupt-"));
    assert!(has_bak, "corrupt library must be backed up");
}

#[test]
fn playback_session_save_load_clear() {
    let dir = tempdir().unwrap();
    let file = dir.path().join("playback-session.json");
    let track = Track {
        id: "yt:abc123".into(),
        title: "Nightcall".into(),
        artist: "Kavinsky".into(),
        album: "OutRun".into(),
        duration_ms: 258_000,
        path: "C:/Music/nightcall.m4a".into(),
        artwork: None,
        added_at: 0,
        updated_at: 0,
    };
    let session = SavedPlaybackSession {
        version: 1,
        track: Some(track),
        queue: vec!["yt:abc123".into(), "t2".into(), "t3".into()],
        queue_index: 0,
        online_queue: vec![SavedOnlineHit {
            video_id: "abc123".into(),
            title: "Nightcall".into(),
            artist: "Kavinsky".into(),
            duration_ms: 258_000,
            thumbnail: None,
        }],
        online_index: 0,
        online_list_name: Some("Synthwave".into()),
        position_ms: 94_500,
        duration_ms: 258_000,
        saved_at: 123_456_789,
    };

    PlaybackSessionStore::save(&session, &file).unwrap();
    let loaded = PlaybackSessionStore::load(&file).expect("session must load");
    assert_eq!(loaded.track.as_ref().unwrap().title, "Nightcall");
    assert_eq!(loaded.queue, vec!["yt:abc123", "t2", "t3"]);
    assert_eq!(loaded.queue_index, 0);
    assert_eq!(loaded.position_ms, 94_500);
    assert_eq!(loaded.online_list_name.as_deref(), Some("Synthwave"));

    PlaybackSessionStore::clear(&file);
    assert!(PlaybackSessionStore::load(&file).is_none());
}

#[test]
fn updater_compares_versions_and_detects_jump() {
    assert!(!DesktopUpdater::is_newer_version("1.1.1", "1.1.1"));
    assert!(!DesktopUpdater::is_newer_version("1.0.0", "1.0.0"));
    assert!(!DesktopUpdater::is_newer_version("1.1.1", "1.1.0"));
    assert!(!DesktopUpdater::is_newer_version("1.1.1", "1.0.9"));
    assert!(!DesktopUpdater::is_newer_version("2.0.0", "1.9.9"));

    assert!(DesktopUpdater::is_newer_version("1.1.1", "1.1.2"));
    assert!(DesktopUpdater::is_newer_version("1.1.1", "1.2.0"));
    assert!(DesktopUpdater::is_newer_version("1.1.1", "2.0.0"));
    assert!(DesktopUpdater::is_newer_version("1.0.0", "1.0.1"));
    assert!(DesktopUpdater::is_newer_version("1.1", "1.1.1"));

    assert!(DesktopUpdater::is_newer_version("1.5.5", "1.6.0"));
    assert!(!DesktopUpdater::is_newer_version("1.6.0", "1.5.5"));
    assert!(DesktopUpdater::is_newer_version("1.5.5", CURRENT_VERSION));
    assert!(!DesktopUpdater::is_newer_version(CURRENT_VERSION, "1.6.0"));
}

#[test]
fn scanner_stable_id_and_empty_dir() {
    let dir = tempdir().unwrap();
    let id1 = Scanner::stable_id("C:/Music/song.mp3");
    let id2 = Scanner::stable_id("C:/Music/song.mp3");
    assert_eq!(id1, id2);
    assert_eq!(id1.len(), 24);
    let tracks = Scanner::scan(dir.path(), |_| {});
    assert!(tracks.is_empty());
}

#[test]
fn lyrics_sidecar_and_plain_fallback() {
    let dir = tempdir().unwrap();
    let audio = dir.path().join("track.mp3");
    let lrc = dir.path().join("track.lrc");
    fs::write(&audio, b"fake").unwrap();
    fs::write(&lrc, "[00:01.50] Primera línea\n[00:05.00] Segunda línea\n").unwrap();

    let lines = Lyrics::for_track(Some(audio.to_str().unwrap()));
    assert_eq!(lines.len(), 2);
    assert_eq!(lines[0].at_ms, 1500);
    assert_eq!(lines[0].text, "Primera línea");
    assert_eq!(lines[1].at_ms, 5000);

    let plain = LyricsProvider::to_lines("Linea uno\n\nLinea dos").unwrap();
    assert_eq!(plain.len(), 2);
    assert_eq!(plain[0].at_ms, -1);
}

#[test]
fn artwork_store_candidate_urls_and_corrupt_decode() {
    let yt = ArtworkStore::candidate_urls("https://i.ytimg.com/vi/dQw4w9WgXcQ/maxresdefault.jpg");
    assert!(yt.len() >= 4);
    assert!(yt.iter().any(|u| u.ends_with("/hqdefault.jpg")));

    let gg = ArtworkStore::candidate_urls("https://lh3.googleusercontent.com/abc=w1080-h1080");
    assert!(gg.iter().any(|u| u.contains("=w544-h544-l90-rj")));

    let load = ArtworkStore::decode(b"not an image", "local.png");
    assert_eq!(load.status, ArtworkStatus::Corrupt);
}
