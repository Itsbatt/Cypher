use cypher_core::storage::Storage;
use std::fs;
use tempfile::tempdir;

const V2_DOC: &str = r#"{
  "version": 2,
  "tracks": [
    {
      "id": "a1", "title": "Uno", "artist": "Artista B", "album": "Álbum Uno",
      "durationMs": 1000, "path": "C:/música/uno.flac", "artwork": "C:/arte/uno.jpg",
      "addedAt": 100, "updatedAt": 300
    },
    {
      "id": "a2", "title": "Dos", "artist": "Artista A", "album": "Álbum Uno",
      "durationMs": 2000, "path": "C:/música/dos.flac", "artwork": null,
      "addedAt": 101, "updatedAt": 301
    }
  ],
  "playlists": [
    {
      "id": "p1", "name": "Noche", "description": "para dormir",
      "trackIds": ["a1", "a2"], "createdAt": 100, "updatedAt": 200,
      "artwork": "C:/arte/p1.jpg", "origin": "LOCAL"
    }
  ],
  "favorites": ["a1", "yt_dQw4w9WgXcQ"],
  "recent": ["a2", "a1"],
  "stats": [
    {
      "day": "2026-11-14", "trackId": "a1", "listenDurationMs": 4000,
      "playCount": 2, "title": "Uno", "artist": "Artista B",
      "album": "Álbum Uno", "lastListenedAt": 600
    }
  ],
  "cloudTracks": [
    {
      "id": "yt_dQw4w9WgXcQ", "title": "Remota", "artist": "Otro",
      "album": "Single", "durationMs": 200,
      "artworkUrl": "https://i.ytimg.com/vi/dQw4w9WgXcQ/hq.jpg",
      "streamUrl": "https://music.youtube.com/watch?v=dQw4w9WgXcQ",
      "sourceType": "YOUTUBE", "updatedAt": 500
    },
    {
      "id": "cloud-local-only", "title": "Sin identidad", "artist": "",
      "durationMs": 0, "sourceType": "LOCAL", "updatedAt": 501
    }
  ],
  "sync": { "cursor": "c-1", "lastSyncedAt": 1234 },
  "outbox": [ { "entityKey": "PLAYLIST:p1", "kind": "PLAYLIST" } ],
  "remoteThemeJson": { "accent": 123 },
  "profile": { "displayName": "Noche" },
  "libraryFolder": "C:/música"
}"#;

#[test]
fn migrating_keeps_every_piece_of_local_data() {
    let dir = tempdir().unwrap();
    let file = dir.path().join("library.json");
    fs::write(&file, V2_DOC).unwrap();

    let data = Storage::load(&file);
    assert_eq!(data.version, 3);
    assert_eq!(data.tracks.len(), 2);
    let titles: Vec<&str> = data.tracks.iter().map(|t| t.title.as_str()).collect();
    assert_eq!(titles, vec!["Uno", "Dos"]);
    assert_eq!(data.track("a1").unwrap().path, "C:/música/uno.flac");
    assert_eq!(
        data.track("a1").unwrap().artwork.as_deref(),
        Some("C:/arte/uno.jpg")
    );
    assert_eq!(
        data.playlist("p1").unwrap().artwork.as_deref(),
        Some("C:/arte/p1.jpg")
    );
    assert_eq!(data.playlist("p1").unwrap().track_ids, vec!["a1", "a2"]);
    assert_eq!(data.playlist("p1").unwrap().description, "para dormir");
    assert_eq!(data.favorites, vec!["a1", "yt_dQw4w9WgXcQ"]);
    assert!(data.is_favorite("yt_dQw4w9WgXcQ"));
    assert_eq!(data.stats.len(), 1);
    assert_eq!(data.stats[0].listen_duration_ms, 4000);
    assert_eq!(data.stats[0].play_count, 2);
    assert_eq!(data.recent, vec!["a2", "a1"]);
    assert_eq!(data.profile.display_name, "Noche");
    assert_eq!(data.library_folder.as_deref(), Some("C:/música"));
}

#[test]
fn cloud_tracks_become_service_references() {
    let dir = tempdir().unwrap();
    let file = dir.path().join("library.json");
    fs::write(&file, V2_DOC).unwrap();

    let data = Storage::load(&file);
    let remote = data
        .remote_track("yt_dQw4w9WgXcQ")
        .expect("remote track preserved");
    assert_eq!(remote.video_id, "dQw4w9WgXcQ");
    assert_eq!(remote.title, "Remota");
    assert_eq!(remote.artist, "Otro");
    assert_eq!(
        remote.artwork_url.as_deref(),
        Some("https://i.ytimg.com/vi/dQw4w9WgXcQ/hq.jpg")
    );
    assert_eq!(remote.source, "YOUTUBE");
    assert!(remote.available);

    assert!(data.remote_track("cloud-local-only").is_none());
    assert_eq!(data.remote_tracks.len(), 1);
}

#[test]
fn migrated_document_drops_account_keys_and_creates_exact_backup() {
    let dir = tempdir().unwrap();
    let file = dir.path().join("library.json");
    fs::write(&file, V2_DOC).unwrap();

    Storage::load(&file);
    let written = fs::read_to_string(&file).unwrap();
    assert!(!written.contains("\"cloudTracks\""));
    assert!(!written.contains("\"sync\""));
    assert!(!written.contains("\"outbox\""));
    assert!(!written.contains("\"remoteThemeJson\""));
    assert!(written.contains("\"version\": 3"));
    assert!(written.contains("\"remoteTracks\""));

    let backups: Vec<_> = fs::read_dir(dir.path())
        .unwrap()
        .flatten()
        .filter(|e| {
            let n = e.file_name().to_string_lossy().to_string();
            n.starts_with("library-v2-") && n.ends_with(".json.bak")
        })
        .collect();
    assert_eq!(backups.len(), 1);
    assert_eq!(fs::read_to_string(backups[0].path()).unwrap(), V2_DOC);

    // Loading twice is idempotent and leaves a single backup
    let migrated_before = fs::read_to_string(&file).unwrap();
    Storage::load(&file);
    assert_eq!(migrated_before, fs::read_to_string(&file).unwrap());
    let backups_after: Vec<_> = fs::read_dir(dir.path())
        .unwrap()
        .flatten()
        .filter(|e| e.file_name().to_string_lossy().ends_with(".json.bak"))
        .collect();
    assert_eq!(backups_after.len(), 1);
}
