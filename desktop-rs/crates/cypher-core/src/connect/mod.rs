use crate::importers::youtube_music::MusicHit;
use crate::models::LibraryData;
use crate::shared::ListeningRow;
use axum::extract::{Query, State};
use axum::http::{HeaderMap, StatusCode};
use axum::response::{Html, IntoResponse, Json};
use axum::routing::{get, post};
use axum::Router;
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use std::collections::{HashMap, VecDeque};
use std::net::{SocketAddr, UdpSocket};
use std::sync::atomic::{AtomicI64, Ordering};
use std::sync::{Arc, Mutex};
use std::time::{Duration, SystemTime, UNIX_EPOCH};
use tokio::net::TcpListener;
use tokio::sync::{oneshot, Notify};
use uuid::Uuid;

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct MobileHandoffPayload {
    pub handoff_id: i64,
    #[serde(default)]
    pub video_id: Option<String>,
    pub title: String,
    #[serde(default)]
    pub artist: String,
    #[serde(default = "def_cypher")]
    pub album: String,
    #[serde(default)]
    pub artwork: Option<String>,
    #[serde(default)]
    pub duration_ms: i64,
    #[serde(default)]
    pub position_ms: i64,
}

fn def_cypher() -> String {
    "Cypher".into()
}
fn def_mobile() -> String {
    "Cypher Móvil".into()
}
fn def_vol() -> f32 {
    0.8
}
fn def_neg_one() -> i32 {
    -1
}
fn def_off() -> String {
    "OFF".into()
}
fn def_true() -> bool {
    true
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct RemoteQueueItem {
    pub id: String,
    #[serde(default)]
    pub title: String,
    #[serde(default)]
    pub artist: String,
    #[serde(default)]
    pub artwork: Option<String>,
    #[serde(default)]
    pub duration_ms: i64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct RemotePlaylist {
    pub id: String,
    pub name: String,
    pub count: usize,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PhoneStatus {
    #[serde(default)]
    pub device_id: String,
    #[serde(default = "def_mobile")]
    pub device_name: String,
    #[serde(default)]
    pub video_id: Option<String>,
    #[serde(default)]
    pub title: String,
    #[serde(default)]
    pub artist: String,
    #[serde(default)]
    pub album: String,
    #[serde(default)]
    pub artwork: Option<String>,
    #[serde(default)]
    pub playing: bool,
    #[serde(default)]
    pub position_ms: i64,
    #[serde(default)]
    pub duration_ms: i64,
    #[serde(default = "def_vol")]
    pub volume: f32,
    #[serde(default)]
    pub queue: Vec<RemoteQueueItem>,
    #[serde(default = "def_neg_one")]
    pub queue_index: i32,
    #[serde(default)]
    pub shuffle: bool,
    #[serde(default = "def_off")]
    pub repeat: String,
    #[serde(default)]
    pub is_controlling_pc: bool,
    #[serde(default)]
    pub updated_at: i64,
}

impl Default for PhoneStatus {
    fn default() -> Self {
        Self {
            device_id: String::new(),
            device_name: def_mobile(),
            video_id: None,
            title: String::new(),
            artist: String::new(),
            album: String::new(),
            artwork: None,
            playing: false,
            position_ms: 0,
            duration_ms: 0,
            volume: 0.8,
            queue: Vec::new(),
            queue_index: -1,
            shuffle: false,
            repeat: "OFF".into(),
            is_controlling_pc: false,
            updated_at: 0,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PhoneTrackPayload {
    #[serde(default)]
    pub video_id: String,
    #[serde(default)]
    pub query: String,
    #[serde(default)]
    pub title: String,
    #[serde(default)]
    pub artist: String,
    #[serde(default = "def_cypher")]
    pub album: String,
    #[serde(default)]
    pub artwork: Option<String>,
    #[serde(default)]
    pub duration_ms: i64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PhoneCommand {
    pub id: i64,
    pub action: String,
    #[serde(default)]
    pub value: Option<String>,
    #[serde(default)]
    pub video_id: Option<String>,
    #[serde(default)]
    pub query: Option<String>,
    #[serde(default)]
    pub title: Option<String>,
    #[serde(default)]
    pub artist: Option<String>,
    #[serde(default)]
    pub album: Option<String>,
    #[serde(default)]
    pub artwork: Option<String>,
    #[serde(default)]
    pub duration_ms: i64,
    #[serde(default)]
    pub position_ms: i64,
    #[serde(default)]
    pub tracks: Vec<PhoneTrackPayload>,
    #[serde(default)]
    pub start_index: i32,
    #[serde(default)]
    pub from: Option<i32>,
    #[serde(default)]
    pub to: Option<i32>,
    #[serde(default)]
    pub next: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PhoneCommandBatch {
    pub latest_id: i64,
    pub commands: Vec<PhoneCommand>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum PlaybackIntent {
    Play,
    Pause,
    Toggle,
}

pub fn playback_intent(action: &str) -> Option<PlaybackIntent> {
    match action {
        "play" => Some(PlaybackIntent::Play),
        "pause" => Some(PlaybackIntent::Pause),
        "toggle" => Some(PlaybackIntent::Toggle),
        _ => None,
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct RemoteTrackRequest {
    pub video_id: String,
    pub query: String,
    pub title: String,
    pub artist: String,
    pub duration_ms: i64,
    pub artwork: Option<String>,
}

impl RemoteTrackRequest {
    pub fn is_resolved(&self) -> bool {
        !self.video_id.trim().is_empty()
    }
}

pub fn parse_remote_tracks(array: Option<&Vec<Value>>) -> Vec<RemoteTrackRequest> {
    let Some(arr) = array else {
        return Vec::new();
    };
    arr.iter()
        .filter_map(|row| {
            let obj = row.as_object()?;
            let video_id = obj
                .get("videoId")
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .trim()
                .to_string();
            let title = obj
                .get("title")
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .trim()
                .to_string();
            let artist = obj
                .get("artist")
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .trim()
                .to_string();
            let explicit_query = obj
                .get("query")
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .trim()
                .to_string();
            let query = if !explicit_query.is_empty() {
                explicit_query
            } else {
                [artist.as_str(), title.as_str()]
                    .into_iter()
                    .filter(|s| !s.is_empty())
                    .collect::<Vec<_>>()
                    .join(" ")
            };
            if video_id.is_empty() && query.is_empty() {
                return None;
            }
            let duration_ms = match obj.get("durationMs") {
                Some(Value::Number(n)) => n.as_i64().unwrap_or(0),
                Some(Value::String(s)) => s.parse::<i64>().unwrap_or(0),
                _ => 0,
            };
            let artwork = obj
                .get("artwork")
                .and_then(|v| v.as_str())
                .map(str::trim)
                .filter(|s| !s.is_empty())
                .map(String::from);
            Some(RemoteTrackRequest {
                video_id,
                query,
                title: if title.is_empty() {
                    "Cypher Remote".into()
                } else {
                    title
                },
                artist: if artist.is_empty() {
                    "YouTube Music".into()
                } else {
                    artist
                },
                duration_ms,
                artwork,
            })
        })
        .collect()
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ConnectStatus {
    #[serde(default = "def_true")]
    pub connected: bool,
    #[serde(default)]
    pub video_id: Option<String>,
    #[serde(default)]
    pub title: String,
    #[serde(default)]
    pub artist: String,
    #[serde(default)]
    pub album: String,
    #[serde(default)]
    pub artwork: Option<String>,
    #[serde(default)]
    pub playing: bool,
    #[serde(default)]
    pub position_ms: i64,
    #[serde(default)]
    pub duration_ms: i64,
    #[serde(default = "def_vol")]
    pub volume: f32,
    #[serde(default)]
    pub queue: Vec<RemoteQueueItem>,
    #[serde(default = "def_neg_one")]
    pub queue_index: i32,
    #[serde(default)]
    pub shuffle: bool,
    #[serde(default = "def_off")]
    pub repeat: String,
    #[serde(default)]
    pub handoff: Option<MobileHandoffPayload>,
}

impl Default for ConnectStatus {
    fn default() -> Self {
        Self {
            connected: true,
            video_id: None,
            title: "Sin reproducción".into(),
            artist: String::new(),
            album: String::new(),
            artwork: None,
            playing: false,
            position_ms: 0,
            duration_ms: 0,
            volume: 0.8,
            queue: Vec::new(),
            queue_index: -1,
            shuffle: false,
            repeat: "OFF".into(),
            handoff: None,
        }
    }
}

/// Abstract backend implemented by `AppState` (and test doubles) for Cypher Connect.
pub trait ConnectBackend: Send + Sync + 'static {
    fn status(&self) -> ConnectStatus;
    fn handle_action(&self, payload: &Value) -> bool;
    fn playlists(&self) -> Vec<RemotePlaylist>;
    fn listening_rows(&self) -> Vec<ListeningRow>;
    fn on_phone_status(&self, status: PhoneStatus);
    fn is_controlling_phone(&self) -> bool;
}

pub struct ConnectPhonePayloadBuilder;

impl ConnectPhonePayloadBuilder {
    pub fn extract_video_id(id: &str) -> String {
        if let Some(rest) = id.strip_prefix("yt:").or_else(|| id.strip_prefix("yt_")) {
            rest.split(':').next().unwrap_or("").to_string()
        } else {
            String::new()
        }
    }

    pub fn payload_for_track_id(data: &LibraryData, track_id: &str) -> Option<PhoneTrackPayload> {
        if let Some(local) = data.track(track_id) {
            let vid = Self::extract_video_id(&local.id);
            let query = [local.artist.as_str(), local.title.as_str()]
                .into_iter()
                .filter(|s| !s.trim().is_empty())
                .collect::<Vec<_>>()
                .join(" ");
            return Some(PhoneTrackPayload {
                video_id: vid,
                query,
                title: local.title.clone(),
                artist: local.artist.clone(),
                album: local.album.clone(),
                artwork: local
                    .artwork
                    .as_deref()
                    .filter(|s| s.starts_with("http"))
                    .map(String::from),
                duration_ms: local.duration_ms,
            });
        }
        if let Some(remote) = data.remote_track(track_id) {
            let vid = if !remote.video_id.is_empty() {
                remote.video_id.clone()
            } else {
                Self::extract_video_id(&remote.id)
            };
            let query = [remote.artist.as_str(), remote.title.as_str()]
                .into_iter()
                .filter(|s| !s.trim().is_empty())
                .collect::<Vec<_>>()
                .join(" ");
            return Some(PhoneTrackPayload {
                video_id: vid,
                query,
                title: remote.title.clone(),
                artist: remote.artist.clone(),
                album: remote.album.clone(),
                artwork: remote.artwork_url.clone(),
                duration_ms: remote.duration_ms,
            });
        }
        None
    }

    pub fn payloads_for_hits(hits: &[MusicHit]) -> Vec<PhoneTrackPayload> {
        hits.iter()
            .take(100)
            .map(|hit| {
                let query = [hit.artist.as_str(), hit.title.as_str()]
                    .into_iter()
                    .filter(|s| !s.trim().is_empty())
                    .collect::<Vec<_>>()
                    .join(" ");
                PhoneTrackPayload {
                    video_id: hit.video_id.clone(),
                    query,
                    title: hit.title.clone(),
                    artist: hit.artist.clone(),
                    album: "YouTube Music".into(),
                    artwork: hit.thumbnail.clone().or_else(|| {
                        Some(format!(
                            "https://i.ytimg.com/vi/{}/hqdefault.jpg",
                            hit.video_id
                        ))
                    }),
                    duration_ms: hit.duration_ms,
                }
            })
            .collect()
    }
}

struct ServerShared {
    backend: Arc<dyn ConnectBackend>,
    token: String,
    phone_cmd_seq: AtomicI64,
    phone_commands: Mutex<VecDeque<PhoneCommand>>,
    phone_notify: Notify,
}

pub struct ConnectServer {
    pub port: u16,
    pub token: String,
    pub active_ip: String,
    shared: Arc<ServerShared>,
    shutdown_tx: Mutex<Option<oneshot::Sender<()>>>,
}

impl ConnectServer {
    pub fn new(backend: Arc<dyn ConnectBackend>, port: u16) -> Self {
        let token: String = Uuid::new_v4().to_string().chars().take(8).collect();
        let active_ip = Self::find_lan_ip();
        let shared = Arc::new(ServerShared {
            backend,
            token: token.clone(),
            phone_cmd_seq: AtomicI64::new(0),
            phone_commands: Mutex::new(VecDeque::new()),
            phone_notify: Notify::new(),
        });
        Self {
            port,
            token,
            active_ip,
            shared,
            shutdown_tx: Mutex::new(None),
        }
    }

    pub fn connect_url(&self) -> String {
        format!("http://{}:{}?token={}", self.active_ip, self.port, self.token)
    }

    pub async fn start(&self) -> Result<SocketAddr, std::io::Error> {
        let addr = SocketAddr::from(([0, 0, 0, 0], self.port));
        let listener = TcpListener::bind(addr).await?;
        let local_addr = listener.local_addr()?;

        let app = Router::new()
            .route("/", get(handle_web_remote))
            .route("/index.html", get(handle_web_remote))
            .route("/api/status", get(handle_status))
            .route("/api/action", post(handle_action))
            .route("/api/stats", get(handle_stats))
            .route("/api/playlists", get(handle_playlists))
            .route("/api/phone/status", post(handle_phone_status))
            .route("/api/phone/commands", get(handle_phone_commands))
            .with_state(Arc::clone(&self.shared));

        let (tx, rx) = oneshot::channel::<()>();
        if let Ok(mut guard) = self.shutdown_tx.lock() {
            *guard = Some(tx);
        }

        tokio::spawn(async move {
            let _ = axum::serve(listener, app)
                .with_graceful_shutdown(async move {
                    let _ = rx.await;
                })
                .await;
        });

        Ok(local_addr)
    }

    pub fn stop(&self) {
        if let Ok(mut guard) = self.shutdown_tx.lock() {
            if let Some(tx) = guard.take() {
                let _ = tx.send(());
            }
        }
        self.shared.phone_notify.notify_waiters();
    }

    pub fn enqueue_phone_command(&self, mut cmd: PhoneCommand) -> PhoneCommand {
        let id = self.shared.phone_cmd_seq.fetch_add(1, Ordering::AcqRel) + 1;
        cmd.id = id;
        if let Ok(mut q) = self.shared.phone_commands.lock() {
            q.push_back(cmd.clone());
            while q.len() > 48 {
                q.pop_front();
            }
        }
        self.shared.phone_notify.notify_waiters();
        cmd
    }

    pub fn find_lan_ip() -> String {
        if let Ok(sock) = UdpSocket::bind("0.0.0.0:0") {
            if sock.connect("1.1.1.1:80").is_ok() {
                if let Ok(local) = sock.local_addr() {
                    let ip = local.ip().to_string();
                    if !ip.starts_with("127.")
                        && ip != "0.0.0.0"
                        && !ip.starts_with("192.168.56.")
                    {
                        return ip;
                    }
                }
            }
        }
        if let Ok(ifaces) = local_ip_address::list_afinet_netifas() {
            let mut fallback = "127.0.0.1".to_string();
            for (name, ip) in ifaces {
                let lower = name.to_lowercase();
                if lower.contains("vbox")
                    || lower.contains("virtual")
                    || lower.contains("vmware")
                    || lower.contains("wsl")
                    || lower.contains("docker")
                    || lower.contains("loopback")
                    || lower.contains("bluetooth")
                {
                    continue;
                }
                if let std::net::IpAddr::V4(v4) = ip {
                    let s = v4.to_string();
                    if v4.is_loopback() || s.starts_with("192.168.56.") {
                        continue;
                    }
                    if s.starts_with("192.168.") || s.starts_with("10.") || s.starts_with("172.") {
                        return s;
                    }
                    fallback = s;
                }
            }
            return fallback;
        }
        "127.0.0.1".to_string()
    }

    pub fn find_all_lan_ips() -> Vec<String> {
        let mut out = Vec::new();
        let primary = Self::find_lan_ip();
        if primary != "127.0.0.1" {
            out.push(primary);
        }
        if let Ok(ifaces) = local_ip_address::list_afinet_netifas() {
            for (name, ip) in ifaces {
                let lower = name.to_lowercase();
                if lower.contains("vbox")
                    || lower.contains("virtual")
                    || lower.contains("vmware")
                    || lower.contains("wsl")
                    || lower.contains("docker")
                    || lower.contains("bluetooth")
                {
                    continue;
                }
                if let std::net::IpAddr::V4(v4) = ip {
                    let s = v4.to_string();
                    if v4.is_loopback() || s.starts_with("192.168.56.") {
                        continue;
                    }
                    if !out.contains(&s) {
                        out.push(s);
                    }
                }
            }
        }
        if out.is_empty() {
            out.push("127.0.0.1".to_string());
        }
        out
    }
}

impl Drop for ConnectServer {
    fn drop(&mut self) {
        self.stop();
    }
}

fn token_valid_if_present(
    headers: &HeaderMap,
    query: &HashMap<String, String>,
    expected: &str,
) -> bool {
    let header_tok = headers
        .get("X-Cypher-Token")
        .and_then(|v| v.to_str().ok())
        .map(str::trim)
        .filter(|s| !s.is_empty());
    let query_tok = query.get("token").map(|s| s.trim()).filter(|s| !s.is_empty());
    match header_tok.or(query_tok) {
        Some(supplied) => supplied == expected,
        None => true,
    }
}

async fn handle_status(
    State(state): State<Arc<ServerShared>>,
    headers: HeaderMap,
    Query(query): Query<HashMap<String, String>>,
) -> impl IntoResponse {
    if !token_valid_if_present(&headers, &query, &state.token) {
        return StatusCode::UNAUTHORIZED.into_response();
    }
    Json(state.backend.status()).into_response()
}

async fn handle_action(
    State(state): State<Arc<ServerShared>>,
    headers: HeaderMap,
    Query(query): Query<HashMap<String, String>>,
    Json(payload): Json<Value>,
) -> impl IntoResponse {
    if !token_valid_if_present(&headers, &query, &state.token) {
        return StatusCode::UNAUTHORIZED.into_response();
    }
    let accepted = state.backend.handle_action(&payload);
    Json(json!({ "success": accepted })).into_response()
}

async fn handle_playlists(
    State(state): State<Arc<ServerShared>>,
    headers: HeaderMap,
    Query(query): Query<HashMap<String, String>>,
) -> impl IntoResponse {
    if !token_valid_if_present(&headers, &query, &state.token) {
        return StatusCode::UNAUTHORIZED.into_response();
    }
    Json(state.backend.playlists()).into_response()
}

async fn handle_stats(
    State(state): State<Arc<ServerShared>>,
    headers: HeaderMap,
    Query(query): Query<HashMap<String, String>>,
) -> impl IntoResponse {
    if !token_valid_if_present(&headers, &query, &state.token) {
        return StatusCode::UNAUTHORIZED.into_response();
    }
    Json(state.backend.listening_rows()).into_response()
}

async fn handle_phone_status(
    State(state): State<Arc<ServerShared>>,
    headers: HeaderMap,
    Query(query): Query<HashMap<String, String>>,
    Json(mut phone): Json<PhoneStatus>,
) -> impl IntoResponse {
    if !token_valid_if_present(&headers, &query, &state.token) {
        return StatusCode::UNAUTHORIZED.into_response();
    }
    phone.updated_at = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as i64)
        .unwrap_or(0);
    state.backend.on_phone_status(phone);
    let controlling = state.backend.is_controlling_phone();
    Json(json!({ "ok": true, "pcControllingPhone": controlling })).into_response()
}

async fn handle_phone_commands(
    State(state): State<Arc<ServerShared>>,
    headers: HeaderMap,
    Query(query): Query<HashMap<String, String>>,
) -> impl IntoResponse {
    if !token_valid_if_present(&headers, &query, &state.token) {
        return StatusCode::UNAUTHORIZED.into_response();
    }
    let after = query
        .get("after")
        .and_then(|s| s.parse::<i64>().ok())
        .unwrap_or(-1);

    if after < 0 {
        let batch = PhoneCommandBatch {
            latest_id: state.phone_cmd_seq.load(Ordering::Acquire),
            commands: Vec::new(),
        };
        return Json(batch).into_response();
    }

    let collect_pending = || -> Vec<PhoneCommand> {
        state
            .phone_commands
            .lock()
            .map(|q| q.iter().filter(|c| c.id > after).cloned().collect())
            .unwrap_or_default()
    };

    let mut pending = collect_pending();
    if pending.is_empty() {
        let _ = tokio::time::timeout(
            Duration::from_secs(12),
            state.phone_notify.notified(),
        )
        .await;
        pending = collect_pending();
    }

    let latest_id = pending
        .last()
        .map(|c| c.id)
        .unwrap_or_else(|| state.phone_cmd_seq.load(Ordering::Acquire));
    Json(PhoneCommandBatch {
        latest_id,
        commands: pending,
    })
    .into_response()
}

async fn handle_web_remote(State(state): State<Arc<ServerShared>>) -> Html<String> {
    let token = &state.token;
    Html(format!(
        r#"<!DOCTYPE html>
<html lang="es">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0, user-scalable=no">
<title>Cypher Remote</title>
<style>
*{{box-sizing:border-box;margin:0;padding:0;font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,sans-serif}}
body{{background:#0E0A14;color:#FFF;min-height:100vh;display:flex;align-items:center;justify-content:center;padding:20px}}
.card{{width:100%;max-width:380px;background:rgba(30,22,42,.85);border:1px solid rgba(255,255,255,.1);border-radius:28px;padding:24px;text-align:center}}
.artwork{{width:220px;height:220px;border-radius:20px;object-fit:cover;margin:0 auto 20px;display:none}}
.title{{font-size:20px;font-weight:700;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;margin-bottom:6px}}
.artist{{font-size:14px;color:#B3A5C7;margin-bottom:24px}}
.controls{{display:flex;align-items:center;justify-content:center;gap:20px;margin-bottom:24px}}
.btn{{background:rgba(255,255,255,.08);border:1px solid rgba(255,255,255,.15);color:#FFF;width:56px;height:56px;border-radius:50%;font-size:22px;cursor:pointer}}
.btn-main{{width:72px;height:72px;background:#C084FC;color:#0E0A14;border:none;font-size:28px}}
.slider{{width:100%;accent-color:#C084FC}}
.badge{{display:inline-block;font-size:11px;font-weight:700;letter-spacing:1px;color:#C084FC;background:rgba(192,132,252,.15);padding:4px 12px;border-radius:12px;margin-bottom:18px}}
</style>
</head>
<body>
<div class="card">
<span class="badge">CYPHER CONNECT</span>
<img id="art" class="artwork" src="" alt="Album Art">
<div id="title" class="title">Conectando...</div>
<div id="artist" class="artist">Cypher PC</div>
<div class="controls">
<button class="btn" onclick="sendAction('previous')">⏮</button>
<button id="playBtn" class="btn btn-main" onclick="sendAction('toggle')">▶</button>
<button class="btn" onclick="sendAction('next')">⏭</button>
</div>
<input type="range" id="vol" class="slider" min="0" max="100" value="80" oninput="sendAction('volume',(this.value/100).toString())">
</div>
<script>
const AUTH_TOKEN="{token}";
async function fetchStatus(){{try{{const r=await fetch('/api/status',{{headers:{{'X-Cypher-Token':AUTH_TOKEN}}}});const d=await r.json();document.getElementById('title').textContent=d.title||"Sin reproducción";document.getElementById('artist').textContent=d.artist||"Cypher PC";document.getElementById('playBtn').textContent=d.playing?"⏸":"▶";const a=document.getElementById('art');if(d.artwork){{a.src=d.artwork;a.style.display='block'}}else{{a.style.display='none'}}document.getElementById('vol').value=Math.round((d.volume||0.8)*100)}}catch(e){{}}}}
async function sendAction(act,val){{await fetch('/api/action',{{method:'POST',headers:{{'Content-Type':'application/json','X-Cypher-Token':AUTH_TOKEN}},body:JSON.stringify({{action:act,value:val}})}});fetchStatus()}}
setInterval(fetchStatus,1500);fetchStatus();
</script>
</body>
</html>"#
    ))
}
