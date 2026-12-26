use cypher_core::models::Track;
use serde_json::json;
use std::fs::{File, OpenOptions};
use std::io::{Read, Write};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};
use uuid::Uuid;

const DEFAULT_CLIENT_ID: &str = "974333933670006834";
const OP_HANDSHAKE: u32 = 0;
const OP_FRAME: u32 = 1;

struct PipeState {
    pipe: Option<File>,
    connected: bool,
    last_attempt: Option<Instant>,
    custom_client_id: Option<String>,
}

/// Native Win32 Named Pipe Discord Rich Presence (`\\.\pipe\discord-ipc-0..9`).
/// Active only while playing (zero background polling when paused or stopped).
pub struct DiscordRpc {
    enabled: Arc<AtomicBool>,
    state: Arc<Mutex<PipeState>>,
}

impl Default for DiscordRpc {
    fn default() -> Self {
        Self::new()
    }
}

impl DiscordRpc {
    pub fn new() -> Self {
        Self {
            enabled: Arc::new(AtomicBool::new(true)),
            state: Arc::new(Mutex::new(PipeState {
                pipe: None,
                connected: false,
                last_attempt: None,
                custom_client_id: None,
            })),
        }
    }

    pub fn set_enabled(&self, enabled: bool) {
        self.enabled.store(enabled, Ordering::Release);
        if !enabled {
            self.disconnect();
        }
    }

    pub fn set_custom_client_id(&self, client_id: Option<String>) {
        if let Ok(mut st) = self.state.lock() {
            st.custom_client_id = client_id.filter(|s| !s.trim().is_empty());
        }
    }

    pub fn update(&self, track: Option<&Track>, playing: bool, position_ms: i64, duration_ms: i64) {
        if !self.enabled.load(Ordering::Acquire) {
            self.disconnect();
            return;
        }
        let Some(track) = track else {
            self.clear_activity();
            return;
        };
        if !playing {
            self.clear_activity();
            return;
        }

        let track_owned = track.clone();
        let state = Arc::clone(&self.state);
        std::thread::spawn(move || {
            let Ok(mut st) = state.lock() else {
                return;
            };
            ensure_connected(&mut st);
            if st.connected {
                push_activity(&mut st, &track_owned, playing, position_ms, duration_ms);
            }
        });
    }

    pub fn clear_activity(&self) {
        let Ok(mut st) = self.state.lock() else {
            return;
        };
        let Some(ref mut pipe) = st.pipe else {
            return;
        };
        let payload = json!({
            "cmd": "SET_ACTIVITY",
            "args": {
                "pid": std::process::id()
            },
            "nonce": Uuid::new_v4().to_string()
        })
        .to_string();
        if write_packet(pipe, OP_FRAME, &payload).is_err() || read_packet(pipe).is_err() {
            st.connected = false;
            st.pipe = None;
        }
    }

    pub fn disconnect(&self) {
        if let Ok(mut st) = self.state.lock() {
            st.connected = false;
            st.pipe = None;
        }
    }
}

fn ensure_connected(st: &mut PipeState) {
    if st.connected && st.pipe.is_some() {
        return;
    }
    if let Some(last) = st.last_attempt {
        if last.elapsed() < Duration::from_secs(10) {
            return;
        }
    }
    st.last_attempt = Some(Instant::now());

    let client_id = st
        .custom_client_id
        .as_deref()
        .unwrap_or(DEFAULT_CLIENT_ID)
        .to_string();

    for i in 0..10 {
        let path = format!(r"\\.\pipe\discord-ipc-{i}");
        let Ok(mut file) = OpenOptions::new().read(true).write(true).open(&path) else {
            continue;
        };
        let handshake = format!(r#"{{"v":1,"client_id":"{client_id}"}}"#);
        if write_packet(&mut file, OP_HANDSHAKE, &handshake).is_ok() {
            if let Ok((op, _)) = read_packet(&mut file) {
                if op == OP_FRAME {
                    st.pipe = Some(file);
                    st.connected = true;
                    return;
                }
            }
        }
    }
    st.connected = false;
}

fn push_activity(
    st: &mut PipeState,
    track: &Track,
    playing: bool,
    position_ms: i64,
    duration_ms: i64,
) {
    let Some(ref mut pipe) = st.pipe else {
        return;
    };
    let now = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as i64)
        .unwrap_or(0);
    let start_ts = now - position_ms.max(0);
    let end_ts = (duration_ms > 0).then_some(start_ts + duration_ms);

    let video_id = track
        .path
        .strip_prefix("embed:")
        .or_else(|| track.id.strip_prefix("yt:"))
        .or_else(|| track.id.strip_prefix("yt_"));

    let artwork = track
        .artwork
        .as_deref()
        .filter(|s| s.starts_with("http://") || s.starts_with("https://"))
        .map(String::from)
        .or_else(|| video_id.map(|id| format!("https://i.ytimg.com/vi/{id}/hqdefault.jpg")))
        .unwrap_or_else(|| {
            "https://raw.githubusercontent.com/Itsbatt/Cypher/main/desktop/packaging/cypher.ico"
                .into()
        });

    let display_album = if track.album.trim().is_empty() {
        "YouTube Music"
    } else {
        track.album.as_str()
    };

    let mut timestamps = serde_json::Map::new();
    timestamps.insert("start".into(), json!(start_ts));
    if let Some(end) = end_ts {
        if end > now {
            timestamps.insert("end".into(), json!(end));
        }
    }

    let mut activity = serde_json::Map::new();
    activity.insert("type".into(), json!(2));
    activity.insert(
        "details".into(),
        json!(track.title.chars().take(128).collect::<String>()),
    );
    activity.insert(
        "state".into(),
        json!(track.artist.chars().take(128).collect::<String>()),
    );
    activity.insert("timestamps".into(), serde_json::Value::Object(timestamps));
    activity.insert(
        "assets".into(),
        json!({
            "large_image": artwork,
            "large_text": display_album.chars().take(128).collect::<String>(),
            "small_image": if playing { "play" } else { "pause" },
            "small_text": if playing { "Reproduciendo" } else { "En pausa" }
        }),
    );
    if let Some(vid) = video_id.filter(|s| !s.trim().is_empty()) {
        activity.insert(
            "buttons".into(),
            json!([{
                "label": "Escuchar en Cypher",
                "url": format!("https://music.youtube.com/watch?v={vid}")
            }]),
        );
    }

    let payload = json!({
        "cmd": "SET_ACTIVITY",
        "args": {
            "pid": std::process::id(),
            "activity": activity
        },
        "nonce": Uuid::new_v4().to_string()
    })
    .to_string();

    if write_packet(pipe, OP_FRAME, &payload).is_err() || read_packet(pipe).is_err() {
        st.connected = false;
        st.pipe = None;
    }
}

fn write_packet(file: &mut File, op: u32, payload: &str) -> std::io::Result<()> {
    let bytes = payload.as_bytes();
    let mut header = [0u8; 8];
    header[0..4].copy_from_slice(&op.to_le_bytes());
    header[4..8].copy_from_slice(&(bytes.len() as u32).to_le_bytes());
    file.write_all(&header)?;
    file.write_all(bytes)?;
    file.flush()
}

fn read_packet(file: &mut File) -> std::io::Result<(u32, String)> {
    let mut header = [0u8; 8];
    file.read_exact(&mut header)?;
    let op = u32::from_le_bytes([header[0], header[1], header[2], header[3]]);
    let len = u32::from_le_bytes([header[4], header[5], header[6], header[7]]) as usize;
    if len > 64 * 1024 {
        return Err(std::io::Error::new(
            std::io::ErrorKind::InvalidData,
            "discord ipc frame too large",
        ));
    }
    let mut buf = vec![0u8; len];
    file.read_exact(&mut buf)?;
    let text = String::from_utf8_lossy(&buf).into_owned();
    Ok((op, text))
}
