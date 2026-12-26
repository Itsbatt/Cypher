use cypher_core::connect::{
    parse_remote_tracks, playback_intent, ConnectBackend, ConnectPhonePayloadBuilder,
    ConnectServer, ConnectStatus, PhoneCommand, PhoneStatus, PlaybackIntent, RemotePlaylist,
};
use cypher_core::importers::{
    MatchQuality, SpotifyCandidate, SpotifyCsv, SpotifyImportApply, SpotifyMatcher, SpotifyRow,
    SpotifyZip, YouTubeMusic, YouTubeOAuth,
};
use cypher_core::models::{LibraryData, Track};
use cypher_core::shared::ListeningRow;
use serde_json::{json, Value};
use std::sync::{Arc, Mutex};

struct DummyBackend {
    actions: Mutex<Vec<String>>,
    phone_status: Mutex<Option<PhoneStatus>>,
}

impl ConnectBackend for DummyBackend {
    fn status(&self) -> ConnectStatus {
        ConnectStatus {
            connected: true,
            title: "Test Track".into(),
            artist: "Test Artist".into(),
            playing: true,
            volume: 0.75,
            ..ConnectStatus::default()
        }
    }

    fn handle_action(&self, payload: &Value) -> bool {
        if let Some(act) = payload.get("action").and_then(|v| v.as_str()) {
            self.actions.lock().unwrap().push(act.to_string());
            true
        } else {
            false
        }
    }

    fn playlists(&self) -> Vec<RemotePlaylist> {
        vec![RemotePlaylist {
            id: "pl-1".into(),
            name: "Noche".into(),
            count: 3,
        }]
    }

    fn listening_rows(&self) -> Vec<ListeningRow> {
        Vec::new()
    }

    fn on_phone_status(&self, status: PhoneStatus) {
        *self.phone_status.lock().unwrap() = Some(status);
    }

    fn is_controlling_phone(&self) -> bool {
        true
    }
}

#[tokio::test]
async fn connect_server_serves_status_actions_playlists_and_phone_commands() {
    let backend = Arc::new(DummyBackend {
        actions: Mutex::new(Vec::new()),
        phone_status: Mutex::new(None),
    });
    let server = ConnectServer::new(backend.clone(), 0);
    let addr = server.start().await.expect("connect server binds");
    let base = format!("http://127.0.0.1:{}", addr.port());
    let client = reqwest::Client::new();

    // 1. GET /api/status
    let resp = client.get(format!("{base}/api/status")).send().await.unwrap();
    assert_eq!(resp.status().as_u16(), 200);
    let body = resp.text().await.unwrap();
    assert!(body.contains("\"connected\":true"));
    assert!(body.contains("Test Track"));

    // 2. Invalid token returns 401
    let unauth = client
        .get(format!("{base}/api/status"))
        .header("X-Cypher-Token", "wrong-token")
        .send()
        .await
        .unwrap();
    assert_eq!(unauth.status().as_u16(), 401);

    // 3. Valid token POST /api/action
    let act_resp = client
        .post(format!("{base}/api/action"))
        .header("X-Cypher-Token", &server.token)
        .json(&json!({ "action": "next" }))
        .send()
        .await
        .unwrap();
    assert_eq!(act_resp.status().as_u16(), 200);
    assert_eq!(backend.actions.lock().unwrap().as_slice(), &["next"]);

    // 4. GET /api/playlists
    let pl_resp = client
        .get(format!("{base}/api/playlists"))
        .header("X-Cypher-Token", &server.token)
        .send()
        .await
        .unwrap();
    assert_eq!(pl_resp.status().as_u16(), 200);
    assert!(pl_resp.text().await.unwrap().contains("Noche"));

    // 5. POST /api/phone/status & GET /api/phone/commands
    let ps_resp = client
        .post(format!("{base}/api/phone/status"))
        .header("X-Cypher-Token", &server.token)
        .json(&json!({ "deviceName": "Pixel", "title": "Song", "playing": true }))
        .send()
        .await
        .unwrap();
    assert_eq!(ps_resp.status().as_u16(), 200);
    assert_eq!(
        backend.phone_status.lock().unwrap().as_ref().unwrap().device_name,
        "Pixel"
    );

    server.enqueue_phone_command(PhoneCommand {
        id: 0,
        action: "pause".into(),
        value: None,
        video_id: None,
        query: None,
        title: None,
        artist: None,
        album: None,
        artwork: None,
        duration_ms: 0,
        position_ms: 0,
        tracks: Vec::new(),
        start_index: 0,
        from: None,
        to: None,
        next: false,
    });
    let cmd_resp = client
        .get(format!("{base}/api/phone/commands?after=0"))
        .header("X-Cypher-Token", &server.token)
        .send()
        .await
        .unwrap();
    assert_eq!(cmd_resp.status().as_u16(), 200);
    assert!(cmd_resp.text().await.unwrap().contains("\"action\":\"pause\""));

    server.stop();
}

#[test]
fn connect_helpers_playback_intent_and_remote_tracks() {
    assert_eq!(playback_intent("play"), Some(PlaybackIntent::Play));
    assert_eq!(playback_intent("pause"), Some(PlaybackIntent::Pause));
    assert_eq!(playback_intent("toggle"), Some(PlaybackIntent::Toggle));
    assert_eq!(playback_intent("unknown"), None);

    let arr = vec![
        json!({ "videoId": "abc123", "title": "A", "artist": "X" }),
        json!({ "title": "Local Only", "artist": "Y" }),
    ];
    let parsed = parse_remote_tracks(Some(&arr));
    assert_eq!(parsed.len(), 2);
    assert!(parsed[0].is_resolved());
    assert!(!parsed[1].is_resolved());
    assert_eq!(parsed[1].query, "Y Local Only");

    assert_eq!(
        ConnectPhonePayloadBuilder::extract_video_id("yt:dQw4w9WgXcQ"),
        "dQw4w9WgXcQ"
    );
    assert_eq!(
        ConnectPhonePayloadBuilder::extract_video_id("yt_dQw4w9WgXcQ"),
        "dQw4w9WgXcQ"
    );
}

#[test]
fn spotify_matcher_parity_suite() {
    let mk_track = |id: &str, title: &str, artist: &str, dur: i64| Track {
        id: id.into(),
        title: title.into(),
        artist: artist.into(),
        album: String::new(),
        duration_ms: dur,
        path: format!("C:\\music\\{id}.m4a"),
        artwork: None,
        added_at: 0,
        updated_at: 0,
    };
    let mk_row = |title: &str, artist: &str, dur: i64, pos: usize| SpotifyRow {
        playlist: "Lista".into(),
        title: title.into(),
        artist: artist.into(),
        album: String::new(),
        duration_ms: dur,
        isrc: None,
        uri: None,
        added_at: None,
        position: pos,
    };

    // Remastered matches plain
    let pool = SpotifyMatcher::candidates(&LibraryData {
        tracks: vec![mk_track("t1", "Blinding Lights", "The Weeknd", 200_000)],
        ..LibraryData::default()
    });
    let m = SpotifyMatcher::match_row(&mk_row("Blinding Lights - Remastered 2011", "The Weeknd", 200_000, 0), &pool);
    assert_eq!(m.unwrap().0.id, "t1");

    // Feat credit matches
    let pool2 = SpotifyMatcher::candidates(&LibraryData {
        tracks: vec![
            mk_track("t1", "Starboy", "The Weeknd", 200_000),
            mk_track("t2", "Levitating", "Dua Lipa", 200_000),
        ],
        ..LibraryData::default()
    });
    assert_eq!(
        SpotifyMatcher::match_row(&mk_row("Levitating (feat. DaBaby)", "Dua Lipa", 200_000, 0), &pool2)
            .unwrap()
            .0
            .id,
        "t2"
    );
    assert_eq!(
        SpotifyMatcher::match_row(&mk_row("Starboy feat. Daft Punk", "The Weeknd", 200_000, 0), &pool2)
            .unwrap()
            .0
            .id,
        "t1"
    );

    // Live recording never swapped for studio
    let pool3 = SpotifyMatcher::candidates(&LibraryData {
        tracks: vec![mk_track("t1", "Yellow", "Coldplay", 200_000)],
        ..LibraryData::default()
    });
    assert!(SpotifyMatcher::match_row(&mk_row("Yellow (Live)", "Coldplay", 200_000, 0), &pool3).is_none());
    assert!(SpotifyMatcher::match_row(&mk_row("Yellow - Live at Wembley", "Coldplay", 200_000, 0), &pool3).is_none());

    // 150-song playlist matching
    let mut lib_tracks = Vec::new();
    let mut rows = Vec::new();
    for i in 1..=150usize {
        let title = format!("Canción número {i}");
        let artist = format!("Artista {}", i % 12);
        let dur = 180_000 + i as i64;
        lib_tracks.push(mk_track(&format!("t{i}"), &title, &artist, dur));
        let decorated = if i % 2 == 0 {
            format!("{title} - Remastered 2011")
        } else {
            format!("{title} (feat. Otro)")
        };
        rows.push(mk_row(&decorated, &artist, dur, i));
    }
    let plan = SpotifyMatcher::plan(
        rows,
        &LibraryData {
            tracks: lib_tracks,
            ..LibraryData::default()
        },
        Vec::new(),
        Vec::new(),
    );
    assert_eq!(plan.songs(), 150);
    assert!(plan.recognized() >= 145);

    // YouTube pick refuses live take
    let hits = vec![
        SpotifyCandidate {
            id: "yt_live".into(),
            title: "Love Me Like You Do (Live)".into(),
            artist: "Ellie Goulding".into(),
            duration_ms: 252_000,
            isrc: None,
        },
        SpotifyCandidate {
            id: "yt_ok".into(),
            title: "Love Me Like You Do".into(),
            artist: "Ellie Goulding".into(),
            duration_ms: 254_000,
            isrc: None,
        },
    ];
    let picked = SpotifyMatcher::pick(&mk_row("Love Me Like You Do", "Ellie Goulding", 252_000, 0), &hits)
        .expect("must pick studio take");
    assert_eq!(picked.0.id, "yt_ok");
    assert_eq!(picked.1, MatchQuality::Medium);

    // Unmatched row gets sp_ prefix and applies cleanly
    let unmatched_plan = SpotifyMatcher::plan(
        vec![mk_row("Bohemian Rhapsody", "Queen", 355_000, 0)],
        &LibraryData::default(),
        Vec::new(),
        Vec::new(),
    );
    assert!(unmatched_plan.playlists[0].entries[0]
        .target_id
        .starts_with("sp_"));
    let applied = SpotifyImportApply::apply(&LibraryData::default(), &unmatched_plan, true, None);
    assert_eq!(applied.created.len(), 1);
    assert_eq!(applied.remote_added, 1);
}

#[test]
fn spotify_csv_zip_and_youtube_helpers() {
    let csv = b"Track Name,Artist Name(s),Album Name,Duration (ms)\n\"Song, One\",Artist A,Album 1,180000\n";
    let rows = SpotifyCsv::parse_file("Liked Songs.csv", csv).unwrap();
    assert_eq!(rows.len(), 1);
    assert_eq!(rows[0].title, "Song, One");
    assert_eq!(rows[0].playlist, "Canciones que te gustan");
    assert_eq!(rows[0].duration_ms, 180_000);

    assert!(SpotifyZip::unsafe_name("../evil.csv"));
    assert!(SpotifyZip::unsafe_name("C:/windows/system.csv"));
    assert!(!SpotifyZip::unsafe_name("playlists/chill.csv"));

    assert_eq!(
        YouTubeMusic::playlist_id("https://music.youtube.com/playlist?list=PL1234567890abcd"),
        Some("PL1234567890abcd".into())
    );
    assert_eq!(YouTubeMusic::playlist_id("https://example.com/list=abc"), None);

    let msg = YouTubeOAuth::oauth_failure_message(400, r#"{"error":"invalid_grant"}"#);
    assert!(msg.contains("caducó"));
}
