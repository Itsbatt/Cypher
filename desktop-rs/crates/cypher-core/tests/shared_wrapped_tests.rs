use chrono::NaiveDate;
use cypher_core::models::{DailyStat, LibraryData, ThemeColors, Track};
use cypher_core::shared::{
    AvatarCropMath, KnownTotals, ListeningRow, LrcParser, RecommendationDiversifier, StatsSync,
    ThemePaletteMath,
};
use cypher_core::wrapped::{WrappedAvailability, WrappedBuilder};

#[test]
fn theme_palette_wcag_and_vivid_connect() {
    let colors = ThemeColors::from_accent(0xFF00_E5FF);
    assert!(ThemePaletteMath::contrast_ratio(colors.text_primary, colors.background) >= 12.0);
    assert!(ThemePaletteMath::contrast_ratio(colors.text_secondary, colors.card) >= 5.5);
    assert_ne!(colors.card, colors.background);

    let vivid = ThemePaletteMath::vivid_connect_argb(0xFF9D_7BB0);
    assert_ne!(vivid, 0xFF9D_7BB0);
    assert_eq!(
        ThemePaletteMath::vivid_connect_argb(0xFF80_8080),
        ThemePaletteMath::WHITE_ARGB
    );
}

#[test]
fn lrc_parser_handles_multi_tags_and_unsynced() {
    assert!(!LrcParser::is_synced(Some("plain text only")));
    let raw = "[00:12.00][00:48.50] Estribillo\n[00:05.2] Inicio\nSin marca";
    assert!(LrcParser::is_synced(Some(raw)));
    let lines = LrcParser::parse(Some(raw));
    assert_eq!(lines.len(), 3);
    assert_eq!(lines[0].at_ms, 5_200);
    assert_eq!(lines[0].text, "Inicio");
    assert_eq!(lines[1].at_ms, 12_000);
    assert_eq!(lines[2].at_ms, 48_500);
}

#[test]
fn recommendation_diversifier_avoids_streaks_and_caps_artist() {
    let items = vec![
        ("1", "Milo J"),
        ("2", "Milo J feat. Bizarrap"),
        ("3", "Milo J"),
        ("4", "Cerati"),
        ("5", "Airbag"),
        ("6", "Cerati"),
    ];
    let res = RecommendationDiversifier::diversify_recommendations(
        items,
        |x| x.0.to_string(),
        |x| x.1.to_string(),
        Some("Milo J"),
        None,
        2,
        6,
    );
    assert_eq!(res.len(), 5);
    assert_ne!(
        RecommendationDiversifier::normalize_artist(res[0].1),
        "milo j"
    );
    for w in res.windows(2) {
        assert_ne!(
            RecommendationDiversifier::normalize_artist(w[0].1),
            RecommendationDiversifier::normalize_artist(w[1].1)
        );
    }
}

#[test]
fn stats_sync_delta_and_track_key() {
    assert_eq!(
        StatsSync::track_key("yt_abc123", "Song", "Artist"),
        "yt:abc123"
    );
    assert_eq!(
        StatsSync::track_key("local-1", "Milo  J!", "Artist - One"),
        "txt:milo j|artist one"
    );
    let row = ListeningRow {
        device: "android".into(),
        day: "2026-12-20".into(),
        track_key: "yt:abc".into(),
        title: "A".into(),
        artist: "B".into(),
        album: String::new(),
        artwork_url: None,
        listen_duration_ms: 5000,
        play_count: 3,
        last_listened_at: 100,
    };
    let delta = StatsSync::delta_for(
        &row,
        Some(KnownTotals {
            listen_duration_ms: 2000,
            play_count: 1,
        }),
    );
    assert_eq!(delta.listen_duration_ms, 3000);
    assert_eq!(delta.play_count, 2);
    assert!(!delta.is_empty());
}

#[test]
fn avatar_crop_math_bounds_and_rect() {
    let bounds = AvatarCropMath::compute_pan_bounds(1000, 500, 200.0, 1.0);
    assert!((bounds.max_offset_x - 100.0).abs() < 0.01);
    assert!((bounds.max_offset_y - 0.0).abs() < 0.01);

    let rect = AvatarCropMath::compute_square_crop_rect(1000, 500, 200.0, 1.0, 0.0, 0.0);
    assert_eq!(rect.left, 250);
    assert_eq!(rect.top, 0);
    assert_eq!(rect.size, 500);
}

#[test]
fn wrapped_stats_and_availability_window() {
    let stat = |day: &str, id: &str, artist: &str, plays: i32, ms: i64, title: &str| DailyStat {
        day: day.into(),
        track_id: id.into(),
        listen_duration_ms: ms,
        play_count: plays,
        title: title.into(),
        artist: artist.into(),
        album: String::new(),
        artwork_url: None,
        last_listened_at: 0,
    };
    let data = LibraryData {
        tracks: vec![Track {
            id: "t1".into(),
            title: "Uno".into(),
            artist: "A".into(),
            album: String::new(),
            duration_ms: 0,
            path: "C:/m/1.mp3".into(),
            artwork: None,
            added_at: 0,
            updated_at: 0,
        }],
        stats: vec![
            stat("2026-01-02", "t1", "Milo J", 4, 600_000, "Tt1"),
            stat("2026-03-10", "t2", "Milo J", 2, 300_000, "Tt2"),
            stat("2026-03-10", "t3", "Cerati", 5, 900_000, "Tt3"),
            stat("2025-12-31", "t4", "Viejo", 9, 9_000_000, "Tt4"),
        ],
        ..LibraryData::default()
    };

    let summary = WrappedBuilder::build(&data, 2026);
    assert_eq!(summary.total_listening_ms, 1_800_000);
    assert_eq!(summary.total_plays, 11);
    assert_eq!(summary.unique_tracks, 3);
    assert!(summary.has_data());

    assert_eq!(summary.top_artist().unwrap().name, "Milo J");
    assert_eq!(summary.top_artist().unwrap().rank, 1);
    assert!((summary.top_artist().unwrap().share - 0.5).abs() < 0.001);

    let top_ids: Vec<&str> = summary.top_tracks.iter().map(|t| t.track_id.as_str()).collect();
    assert_eq!(top_ids, vec!["t3", "t1", "t2"]);
    assert_eq!(summary.most_repeated.as_ref().unwrap().track_id, "t3");
    assert_eq!(summary.peak_day.as_ref().unwrap().day, "2026-03-10");
    assert_eq!(summary.peak_day.as_ref().unwrap().total_time_ms, 1_200_000);

    // Fallback to library metadata when stat title is blank
    let mut with_blank = data.clone();
    with_blank.stats = vec![stat("2026-05-05", "t1", "A", 1, 1000, "")];
    let s2 = WrappedBuilder::build(&with_blank, 2026);
    assert_eq!(s2.top_tracks[0].title, "Uno");

    // Empty year
    let empty = WrappedBuilder::build(&data, 2024);
    assert!(!empty.has_data());

    assert_eq!(WrappedBuilder::available_years(&data.stats), vec![2026, 2025]);

    // Availability window: first Wednesday of Dec to first Wednesday of Jan
    assert_eq!(
        WrappedAvailability::active_year(NaiveDate::from_ymd_opt(2026, 12, 1).unwrap()),
        None
    );
    assert_eq!(
        WrappedAvailability::active_year(NaiveDate::from_ymd_opt(2026, 12, 2).unwrap()),
        Some(2026)
    );
    assert_eq!(
        WrappedAvailability::active_year(NaiveDate::from_ymd_opt(2027, 1, 6).unwrap()),
        Some(2026)
    );
    assert_eq!(
        WrappedAvailability::active_year(NaiveDate::from_ymd_opt(2027, 1, 7).unwrap()),
        None
    );
}
