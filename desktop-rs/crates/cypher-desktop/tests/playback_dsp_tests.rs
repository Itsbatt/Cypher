use cypher_core::models::Track;
use cypher_core::scanner::Scanner;
use cypher_desktop::audio::{AudioPlayer, Equalizer10Band, QueueManager, RepeatMode, SymphoniaDecoder};
use cypher_desktop::win32::{classify_dropped_paths, DroppedAction, SingleInstance};
use std::fs::{self, File};
use std::io::Write;
use std::path::Path;
use std::sync::{Arc, Mutex};
use std::thread;
use std::time::{Duration, Instant};
use tempfile::tempdir;

fn write_wav(path: &Path, seconds: f64, sample_rate: u32) {
    let samples = (sample_rate as f64 * seconds) as usize;
    let data_size = (samples * 2) as u32;
    let mut buf = Vec::with_capacity(44 + data_size as usize);
    buf.extend_from_slice(b"RIFF");
    buf.extend_from_slice(&(36 + data_size).to_le_bytes());
    buf.extend_from_slice(b"WAVE");
    buf.extend_from_slice(b"fmt ");
    buf.extend_from_slice(&16u32.to_le_bytes());
    buf.extend_from_slice(&1u16.to_le_bytes()); // PCM
    buf.extend_from_slice(&1u16.to_le_bytes()); // Mono
    buf.extend_from_slice(&sample_rate.to_le_bytes());
    buf.extend_from_slice(&(sample_rate * 2).to_le_bytes());
    buf.extend_from_slice(&2u16.to_le_bytes());
    buf.extend_from_slice(&16u16.to_le_bytes());
    buf.extend_from_slice(b"data");
    buf.extend_from_slice(&data_size.to_le_bytes());
    for i in 0..samples {
        let val = ((2.0 * std::f64::consts::PI * 440.0 * i as f64 / sample_rate as f64).sin()
            * 8000.0) as i16;
        buf.extend_from_slice(&val.to_le_bytes());
    }
    let mut f = File::create(path).unwrap();
    f.write_all(&buf).unwrap();
}

#[test]
fn scanner_and_symphonia_decode_real_wav_and_playback_advances() {
    let dir = tempdir().unwrap();
    let wav = dir.path().join("Prueba 440Hz.wav");
    write_wav(&wav, 1.5, 44_100);

    let tracks = Scanner::scan(dir.path(), |_| {});
    assert_eq!(tracks.len(), 1);
    let track = tracks[0].clone();
    assert_eq!(track.title, "Prueba 440Hz");
    assert!(track.duration_ms >= 900);

    // Direct Symphonia decode verification
    let mut dec = SymphoniaDecoder::open(&wav).unwrap();
    assert_eq!(dec.info.sample_rate, 44_100);
    let first = dec.next_stereo_chunk(48_000).unwrap();
    assert!(first.is_some());
    assert!(!first.unwrap().0.is_empty());

    // Full AudioPlayer playback verification
    let player = AudioPlayer::new();
    player.play(track, 0);
    let deadline = Instant::now() + Duration::from_secs(4);
    let mut pos = 0;
    while Instant::now() < deadline {
        thread::sleep(Duration::from_millis(50));
        pos = player.state().position_ms;
        if pos > 80 {
            break;
        }
    }
    assert!(pos > 0, "playback position must advance, was {pos}");
    player.set_volume(0.3);
    assert!((player.state().volume - 0.3).abs() < 0.001);
    player.stop();
    assert!(!player.state().playing);
    assert!(!player.has_active_engine());
}

#[test]
fn unplayable_track_triggers_error_callback() {
    let player = AudioPlayer::new();
    let failed: Arc<Mutex<Option<(String, String)>>> = Arc::new(Mutex::new(None));
    let failed_clone = Arc::clone(&failed);
    player.set_on_playback_error(Some(Arc::new(move |track, msg| {
        *failed_clone.lock().unwrap() = Some((track.id.clone(), msg.to_string()));
    })));

    let dir = tempdir().unwrap();
    let missing = Track {
        id: "missing-1".into(),
        title: "Test Song".into(),
        artist: "Test Artist".into(),
        album: String::new(),
        duration_ms: 0,
        path: dir.path().join("does-not-exist.mp3").to_string_lossy().into(),
        artwork: None,
        added_at: 0,
        updated_at: 0,
    };
    player.play(missing, 0);

    let got = failed.lock().unwrap().clone().expect("error callback must fire");
    assert_eq!(got.0, "missing-1");
    assert!(!got.1.is_empty());
}

#[test]
fn preview_and_stop_retire_previous_engine() {
    let dir = tempdir().unwrap();
    let wav_a = dir.path().join("Damelo.wav");
    write_wav(&wav_a, 2.0, 44_100);

    let player = AudioPlayer::new();
    let track_a = Track {
        id: "t-a".into(),
        title: "Dámelo".into(),
        artist: "Kaze".into(),
        album: String::new(),
        duration_ms: 2000,
        path: wav_a.to_string_lossy().into(),
        artwork: None,
        added_at: 0,
        updated_at: 0,
    };
    let track_b = Track {
        id: "t-b".into(),
        title: "Doma".into(),
        artist: "Otro".into(),
        album: String::new(),
        duration_ms: 2000,
        path: "stream:fake1234567".into(),
        artwork: None,
        added_at: 0,
        updated_at: 0,
    };

    player.play(track_a, 0);
    assert!(player.has_active_engine());

    player.preview(track_b, 0, 2000);
    assert_eq!(player.state().track.as_ref().unwrap().id, "t-b");
    assert!(!player.has_active_engine());

    player.stop();
    assert!(!player.state().playing);
    player.toggle();
    assert!(!player.state().playing);
    assert_eq!(player.state().track.as_ref().unwrap().id, "t-b");
}

#[test]
fn equalizer_10_band_dsp_processes_and_boosts_bass() {
    let mut eq = Equalizer10Band::new(48_000);
    // Disabled = exact passthrough
    let (l, r) = eq.process_stereo(0.25, -0.5);
    assert!((l - 0.25).abs() < 1e-6);
    assert!((r + 0.5).abs() < 1e-6);

    // Enable bass boost preset and feed a 64Hz sine wave
    let gains = Equalizer10Band::preset_gains("BASS_BOOST");
    eq.update(true, &gains, 0.5);

    let mut in_energy = 0.0f64;
    let mut out_energy = 0.0f64;
    for i in 0..4800 {
        let s = (2.0 * std::f64::consts::PI * 64.0 * i as f64 / 48_000.0).sin() as f32 * 0.2;
        let (ol, _) = eq.process_stereo(s, s);
        if i > 1000 {
            in_energy += (s as f64) * (s as f64);
            out_energy += (ol as f64) * (ol as f64);
        }
    }
    assert!(
        out_energy > in_energy * 2.0,
        "bass boost should amplify 64Hz signal: in={in_energy} out={out_energy}"
    );
}

#[test]
fn queue_manager_repeat_and_shuffle() {
    let mut q = QueueManager::default();
    q.set_queue(vec!["a".into(), "b".into(), "c".into()], 0);
    assert_eq!(q.current(), Some("a"));
    assert_eq!(q.next_track().as_deref(), Some("b"));
    assert_eq!(q.next_track().as_deref(), Some("c"));
    assert_eq!(q.next_track(), None);

    q.repeat = RepeatMode::All;
    assert_eq!(q.next_track().as_deref(), Some("a"));

    q.repeat = RepeatMode::One;
    assert_eq!(q.next_track().as_deref(), Some("a"));

    q.repeat = RepeatMode::Off;
    q.set_shuffle(true);
    assert_eq!(q.current(), Some("a"));
}

#[test]
fn single_instance_notifies_primary_with_open_path() {
    let dir = tempdir().unwrap();
    let primary = SingleInstance::acquire_or_notify(dir.path(), None).expect("primary lock");
    let secondary = SingleInstance::acquire_or_notify(dir.path(), Some("C:/test/pack.cypherpack"));
    assert!(secondary.is_none(), "second instance must not acquire lock");

    let deadline = Instant::now() + Duration::from_secs(2);
    let mut received = None;
    while Instant::now() < deadline {
        if let Some(msg) = primary.poll_restore_request() {
            received = Some(msg);
            break;
        }
        thread::sleep(Duration::from_millis(25));
    }
    assert_eq!(
        received,
        Some(Some("C:/test/pack.cypherpack".to_string()))
    );
}

#[test]
fn drag_drop_classifier_categorizes_all_types() {
    let dir = tempdir().unwrap();
    let sub = dir.path().join("music");
    fs::create_dir_all(&sub).unwrap();
    let paths = vec![
        sub.clone(),
        dir.path().join("backup.cypherpack"),
        dir.path().join("android.zip"),
        dir.path().join("spotify.csv"),
        dir.path().join("song.lrc"),
        dir.path().join("track1.flac"),
        dir.path().join("track2.mp3"),
    ];
    let actions = classify_dropped_paths(&paths);
    assert!(actions.contains(&DroppedAction::ScanFolder(sub)));
    assert!(actions.contains(&DroppedAction::ImportCypherPack(
        dir.path().join("backup.cypherpack")
    )));
    assert!(actions.contains(&DroppedAction::ImportBackup(
        dir.path().join("android.zip")
    )));
    assert!(actions.contains(&DroppedAction::ImportSpotifyCsv(
        dir.path().join("spotify.csv")
    )));
    assert!(actions.contains(&DroppedAction::ImportLyricsFile(
        dir.path().join("song.lrc")
    )));
    assert!(actions.iter().any(|a| matches!(a, DroppedAction::ImportAudioFiles(v) if v.len() == 2)));
}
