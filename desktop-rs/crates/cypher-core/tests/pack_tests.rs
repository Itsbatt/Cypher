use cypher_core::models::{LibraryData, Playlist, RemoteTrack, Track};
use cypher_core::pack::{BackupImport, CypherPack, QrService, ShareCode, SharePayload, SharedTrack};
use cypher_core::storage::Storage;
use std::fs::{self, File};
use std::io::{Read, Write};
use std::path::PathBuf;
use tempfile::tempdir;
use zip::write::SimpleFileOptions;
use zip::{ZipArchive, ZipWriter};

const ANDROID_LIBRARY: &str = r#"{
  "version": 4,
  "appName": "Cypher",
  "timestamp": 1700000000000,
  "playlists": [
    {
      "id": "pl-movil-1",
      "name": "Camino al trabajo",
      "description": "",
      "coverUri": "",
      "createdAt": 1700000000000,
      "updatedAt": 1700000000000,
      "tracks": [
        {
          "id": "yt_aaa111bbb22",
          "title": "Una bala",
          "artist": "Milo J",
          "album": "111",
          "durationMs": 321000,
          "artworkUrl": "https://img/1.jpg",
          "streamUrl": "https://music.youtube.com/watch?v=aaa111bbb22",
          "sourceType": "YOUTUBE"
        },
        {
          "id": "yt_ccc333ddd44",
          "title": "Cae el Sol",
          "artist": "Airbag",
          "album": "",
          "durationMs": 172000,
          "artworkUrl": "",
          "streamUrl": "https://music.youtube.com/watch?v=ccc333ddd44",
          "sourceType": "YOUTUBE"
        }
      ]
    }
  ],
  "favorites": [
    {
      "id": "yt_aaa111bbb22",
      "title": "Una bala",
      "artist": "Milo J",
      "album": "111",
      "durationMs": 321000,
      "artworkUrl": "",
      "streamUrl": "https://music.youtube.com/watch?v=aaa111bbb22",
      "sourceType": "YOUTUBE"
    }
  ]
}"#;

fn make_pack(dir: &std::path::Path, name: &str, library_json: &str) -> PathBuf {
    let path = dir.join(name);
    let f = File::create(&path).unwrap();
    let mut zip = ZipWriter::new(f);
    let opts = SimpleFileOptions::default();
    zip.start_file("manifest.json", opts).unwrap();
    zip.write_all(br#"{"format":"cypherpack","version":1,"app":"Cypher"}"#)
        .unwrap();
    zip.start_file("library.json", opts).unwrap();
    zip.write_all(library_json.as_bytes()).unwrap();
    zip.finish().unwrap();
    path
}

fn make_backup_zip(dir: &std::path::Path, name: &str, library_json: &str) -> PathBuf {
    let path = dir.join(name);
    let f = File::create(&path).unwrap();
    let mut zip = ZipWriter::new(f);
    let opts = SimpleFileOptions::default();
    zip.start_file("cypher-library.json", opts).unwrap();
    zip.write_all(library_json.as_bytes()).unwrap();
    zip.finish().unwrap();
    path
}

#[test]
fn cypherpack_mobile_import_and_fill_empty_playlist() {
    let dir = tempdir().unwrap();
    Storage::set_root_override(Some(dir.path().to_path_buf()));

    let pack_file = make_pack(dir.path(), "mobile.cypherpack", ANDROID_LIBRARY);
    let imported = CypherPack::import_pack(&pack_file, &LibraryData::default(), true, |_| {}).unwrap();

    assert_eq!(imported.playlists.len(), 1);
    let pl = &imported.playlists[0];
    assert_eq!(pl.name, "Camino al trabajo");
    assert_eq!(pl.track_ids.len(), 2);
    assert_eq!(imported.remote_tracks.len(), 2);
    assert_eq!(imported.favorites.len(), 1);
    for id in &pl.track_ids {
        assert!(imported.remote_track(id).is_some());
    }

    // Fill already existing empty playlist without duplicating
    let broken = LibraryData {
        playlists: vec![Playlist {
            id: "pl-movil-1".into(),
            name: "Camino al trabajo".into(),
            description: String::new(),
            track_ids: Vec::new(),
            created_at: 0,
            updated_at: 0,
            artwork: None,
            origin: "LOCAL".into(),
            source_url: None,
        }],
        ..LibraryData::default()
    };
    let fixed = CypherPack::import_pack(&pack_file, &broken, true, |_| {}).unwrap();
    assert_eq!(fixed.playlists.len(), 1);
    assert_eq!(fixed.playlists[0].track_ids.len(), 2);
    assert_eq!(fixed.remote_tracks.len(), 2);

    Storage::set_root_override(None);
}

#[test]
fn cypherpack_pc_roundtrip_and_android_fields() {
    let dir = tempdir().unwrap();
    Storage::set_root_override(Some(dir.path().to_path_buf()));

    let library = LibraryData {
        tracks: vec![Track {
            id: "local-1".into(),
            title: "Archivo local".into(),
            artist: "Banda".into(),
            album: "Disco".into(),
            duration_ms: 200_000,
            path: "C:/Musica/archivo.flac".into(),
            artwork: None,
            added_at: 0,
            updated_at: 0,
        }],
        remote_tracks: vec![RemoteTrack {
            id: "yt:zzz999yyy88".into(),
            video_id: "zzz999yyy88".into(),
            title: "Canción de YouTube".into(),
            artist: "Artista".into(),
            album: "Álbum".into(),
            duration_ms: 180_000,
            artwork_url: None,
            source: "YOUTUBE".into(),
            available: true,
            isrc: None,
            confidence: None,
            matched_track_id: None,
            updated_at: 0,
        }],
        playlists: vec![Playlist {
            id: "pl-pc-1".into(),
            name: "Mezcla".into(),
            description: "Local y YouTube".into(),
            track_ids: vec!["local-1".into(), "yt:zzz999yyy88".into()],
            created_at: 0,
            updated_at: 0,
            artwork: None,
            origin: "LOCAL".into(),
            source_url: None,
        }],
        favorites: vec!["yt:zzz999yyy88".into()],
        ..LibraryData::default()
    };

    let exported = CypherPack::export(&library, &dir.path().join("salida.cypherpack"), |_| {}).unwrap();
    let manifest = CypherPack::inspect(&exported).expect("manifest readable");
    assert_eq!(manifest.tracks_count, 1);
    assert_eq!(manifest.playlists_count, 1);

    let imported = CypherPack::import_pack(&exported, &LibraryData::default(), true, |_| {}).unwrap();
    assert_eq!(imported.playlists.len(), 1);
    assert_eq!(imported.playlists[0].track_ids.len(), 2);
    assert_eq!(imported.tracks.len(), 1);
    assert_eq!(imported.remote_tracks.len(), 1);
    assert_eq!(imported.favorites, vec!["yt:zzz999yyy88"]);

    // Idempotent second import
    let again = CypherPack::import_pack(&exported, &imported, true, |_| {}).unwrap();
    assert_eq!(again.playlists.len(), 1);
    assert_eq!(again.playlists[0].track_ids.len(), 2);

    // Verify phone-expected fields exist inside library.json
    let mut zip = ZipArchive::new(File::open(&exported).unwrap()).unwrap();
    let mut raw = String::new();
    zip.by_name("library.json")
        .unwrap()
        .read_to_string(&mut raw)
        .unwrap();
    assert!(raw.contains("\"remoteTracks\""));
    assert!(raw.contains("\"trackIds\""));
    assert!(raw.contains("yt:zzz999yyy88"));

    Storage::set_root_override(None);
}

#[test]
fn backup_import_zip_bare_json_and_roundtrip() {
    let dir = tempdir().unwrap();
    let sample = r#"{
      "version": 4,
      "appName": "Cypher",
      "timestamp": 1700000000000,
      "playlists": [
        {
          "id": "pl-1",
          "name": "Noche en casa",
          "description": "Para dormir",
          "coverUri": "",
          "createdAt": 1700000000000,
          "updatedAt": 1700000000000,
          "tracks": [
            {
              "id": "t-1",
              "title": "Una bala",
              "artist": "Milo J",
              "album": "111",
              "durationMs": 321000,
              "artworkUrl": "",
              "streamUrl": "https://music.youtube.com/watch?v=abc123",
              "sourceType": "YOUTUBE"
            }
          ]
        }
      ],
      "favorites": ["t-1"]
    }"#;

    let zip_path = make_backup_zip(dir.path(), "backup.zip", sample);
    let (merged, summary) = BackupImport::import(&zip_path, &LibraryData::default()).unwrap();
    assert_eq!(summary.playlists, 1);
    assert_eq!(summary.tracks, 1);
    assert_eq!(summary.favorites, 1);
    assert_eq!(merged.playlists[0].name, "Noche en casa");
    assert!(merged.remote_track("t-1").is_some());

    // Importing twice adds nothing
    let (twice, second) = BackupImport::import(&zip_path, &merged).unwrap();
    assert_eq!(second.playlists, 0);
    assert_eq!(second.tracks, 0);
    assert_eq!(twice.playlists.len(), 1);
    assert_eq!(twice.remote_tracks.len(), 1);

    // Bare JSON works
    let json_path = dir.path().join("backup.json");
    fs::write(&json_path, sample).unwrap();
    let (bare, bare_sum) = BackupImport::import(&json_path, &LibraryData::default()).unwrap();
    assert_eq!(bare_sum.playlists, 1);
    assert_eq!(bare.playlists.len(), 1);

    // Round trip through export_json
    let exported = BackupImport::export_json(&merged);
    let round_path = dir.path().join("round.json");
    fs::write(&round_path, exported).unwrap();
    let (again, sum) = BackupImport::import(&round_path, &LibraryData::default()).unwrap();
    assert_eq!(sum.playlists, 1);
    assert_eq!(again.playlists[0].track_ids.len(), 1);
}

#[test]
fn share_code_roundtrip_qr_and_error() {
    let payload = SharePayload {
        name: "Noche en casa".into(),
        description: "Para escuchar sin prisa".into(),
        tracks: vec![
            SharedTrack {
                title: "Sincera Te".into(),
                artist: "Milo J".into(),
                album: "Album Uno".into(),
                duration_ms: 150_000,
                video_id: Some("yt_abc123".into()),
                source: "LOCAL".into(),
            },
            SharedTrack {
                title: "Cae el Sol".into(),
                artist: "Airbag".into(),
                album: String::new(),
                duration_ms: 172_000,
                video_id: Some("yt_def456".into()),
                source: "YOUTUBE".into(),
            },
        ],
    };

    let code = ShareCode::encode(&payload);
    assert!(code.starts_with("cypher://p2p?d="));
    let decoded = ShareCode::decode(&code).unwrap();
    assert_eq!(decoded.name, payload.name);
    assert_eq!(decoded.description, payload.description);
    assert_eq!(decoded.tracks.len(), 2);
    assert_eq!(decoded.tracks[0].video_id.as_deref(), Some("yt_abc123"));

    let bare = code.trim_start_matches("cypher://p2p?d=");
    assert_eq!(ShareCode::decode(bare).unwrap().name, "Noche en casa");

    let library = LibraryData {
        remote_tracks: vec![RemoteTrack {
            id: "yt_def456".into(),
            video_id: "def456".into(),
            title: "Cae el Sol".into(),
            artist: "Airbag".into(),
            album: String::new(),
            duration_ms: 0,
            artwork_url: None,
            source: "YOUTUBE".into(),
            available: true,
            isrc: None,
            confidence: None,
            matched_track_id: None,
            updated_at: 0,
        }],
        ..LibraryData::default()
    };
    let pl = ShareCode::to_playlist(&payload, &library, None);
    assert_eq!(pl.track_ids, vec!["yt_def456"]);
    assert_eq!(pl.origin, "SHARED");

    assert!(ShareCode::decode("cypher://p2p?d=no-es-un-codigo").is_err());

    let qr = QrService::generate(&code).expect("qr generated");
    assert!(qr.width > 20);
}
