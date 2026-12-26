use crate::models::{LibraryData, Playlist};
use base64::engine::general_purpose::URL_SAFE_NO_PAD;
use base64::Engine;
use flate2::read::GzDecoder;
use flate2::write::GzEncoder;
use flate2::Compression;
use serde_json::{Map, Value};
use std::collections::HashSet;
use std::io::{Read, Write};
use std::time::{SystemTime, UNIX_EPOCH};
use thiserror::Error;
use uuid::Uuid;

const PREFIX: &str = "cypher://p2p?d=";

#[derive(Debug, Error)]
pub enum ShareCodeError {
    #[error("{0}")]
    Invalid(String),
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct SharedTrack {
    pub title: String,
    pub artist: String,
    pub album: String,
    pub duration_ms: i64,
    pub video_id: Option<String>,
    pub source: String,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct SharePayload {
    pub name: String,
    pub description: String,
    pub tracks: Vec<SharedTrack>,
}

pub struct ShareCode;

impl ShareCode {
    pub fn encode(payload: &SharePayload) -> String {
        let mut root = Map::new();
        root.insert("v".into(), Value::from(1));
        root.insert("name".into(), Value::String(payload.name.clone()));
        if !payload.description.trim().is_empty() {
            root.insert("desc".into(), Value::String(payload.description.clone()));
        }
        let trks: Vec<Value> = payload
            .tracks
            .iter()
            .map(|t| {
                let mut o = Map::new();
                o.insert("t".into(), Value::String(t.title.clone()));
                o.insert("a".into(), Value::String(t.artist.clone()));
                if !t.album.trim().is_empty() {
                    o.insert("al".into(), Value::String(t.album.clone()));
                }
                if t.duration_ms > 0 {
                    o.insert("d".into(), Value::from(t.duration_ms));
                }
                if let Some(vid) = t.video_id.as_deref().filter(|s| !s.trim().is_empty()) {
                    o.insert("v".into(), Value::String(vid.to_string()));
                }
                o.insert("s".into(), Value::String(t.source.clone()));
                Value::Object(o)
            })
            .collect();
        root.insert("trks".into(), Value::Array(trks));

        let json_bytes = Value::Object(root).to_string().into_bytes();
        let mut encoder = GzEncoder::new(Vec::new(), Compression::default());
        let _ = encoder.write_all(&json_bytes);
        let compressed = encoder.finish().unwrap_or_default();
        format!("{PREFIX}{}", URL_SAFE_NO_PAD.encode(compressed))
    }

    pub fn decode(code: &str) -> Result<SharePayload, ShareCodeError> {
        let cleaned = code.trim().replace(['\n', '\r', ' '], "");
        let payload = cleaned
            .strip_prefix(PREFIX)
            .or_else(|| cleaned.strip_prefix("cypher://playlist?d="))
            .unwrap_or(&cleaned);

        // Allow optional padding if pasted from another tool
        let payload_nopad = payload.trim_end_matches('=');
        let raw = URL_SAFE_NO_PAD
            .decode(payload_nopad)
            .map_err(|_| ShareCodeError::Invalid("El código no es válido".into()))?;

        let mut decoder = GzDecoder::new(&raw[..]);
        let mut decoded_str = String::new();
        decoder
            .read_to_string(&mut decoded_str)
            .map_err(|_| ShareCodeError::Invalid("El código está incompleto".into()))?;

        let val: Value = serde_json::from_str(&decoded_str)
            .map_err(|_| ShareCodeError::Invalid("El código no contiene una playlist".into()))?;
        let root = val
            .as_object()
            .ok_or_else(|| ShareCodeError::Invalid("El código no contiene una playlist".into()))?;

        let name = root
            .get("name")
            .and_then(|v| v.as_str())
            .filter(|s| !s.trim().is_empty())
            .unwrap_or("Playlist compartida")
            .to_string();

        let description = root
            .get("desc")
            .and_then(|v| v.as_str())
            .unwrap_or("")
            .to_string();

        let tracks: Vec<SharedTrack> = root
            .get("trks")
            .and_then(|v| v.as_array())
            .map(|arr| {
                arr.iter()
                    .filter_map(|el| {
                        let o = el.as_object()?;
                        let title = o
                            .get("t")
                            .and_then(|v| v.as_str())
                            .filter(|s| !s.trim().is_empty())?
                            .to_string();
                        let artist = o
                            .get("a")
                            .and_then(|v| v.as_str())
                            .unwrap_or("")
                            .to_string();
                        let album = o
                            .get("al")
                            .and_then(|v| v.as_str())
                            .unwrap_or("")
                            .to_string();
                        let duration_ms = match o.get("d") {
                            Some(Value::Number(n)) => n.as_i64().unwrap_or(0),
                            Some(Value::String(s)) => s.parse::<i64>().unwrap_or(0),
                            _ => 0,
                        };
                        let video_id = o
                            .get("v")
                            .and_then(|v| v.as_str())
                            .filter(|s| !s.trim().is_empty())
                            .map(String::from);
                        let source = o
                            .get("s")
                            .and_then(|v| v.as_str())
                            .filter(|s| !s.trim().is_empty())
                            .unwrap_or("YOUTUBE")
                            .to_string();
                        Some(SharedTrack {
                            title,
                            artist,
                            album,
                            duration_ms,
                            video_id,
                            source,
                        })
                    })
                    .collect()
            })
            .unwrap_or_default();

        Ok(SharePayload {
            name,
            description,
            tracks,
        })
    }

    pub fn to_playlist(payload: &SharePayload, library: &LibraryData, id: Option<String>) -> Playlist {
        let now = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map(|d| d.as_millis() as i64)
            .unwrap_or(0);

        let mut seen = HashSet::new();
        let mut ids = Vec::new();
        for shared in &payload.tracks {
            let clean = shared
                .video_id
                .as_deref()
                .map(|v| v.strip_prefix("yt_").unwrap_or(v));

            let matched = clean
                .and_then(|video| {
                    let yt_id = format!("yt_{video}");
                    library
                        .remote_tracks
                        .iter()
                        .find(|r| r.video_id == video || r.id == yt_id)
                        .map(|r| r.id.clone())
                        .or_else(|| {
                            library
                                .tracks
                                .iter()
                                .find(|t| t.id.contains(video))
                                .map(|t| t.id.clone())
                        })
                })
                .or_else(|| {
                    library
                        .tracks
                        .iter()
                        .find(|t| {
                            t.title.eq_ignore_ascii_case(&shared.title)
                                && t.artist.eq_ignore_ascii_case(&shared.artist)
                        })
                        .map(|t| t.id.clone())
                });

            if let Some(tid) = matched {
                if seen.insert(tid.clone()) {
                    ids.push(tid);
                }
            }
        }

        Playlist {
            id: id.unwrap_or_else(|| Uuid::new_v4().to_string()),
            name: payload.name.clone(),
            description: payload.description.clone(),
            track_ids: ids,
            created_at: now,
            updated_at: now,
            artwork: None,
            origin: "SHARED".into(),
            source_url: None,
        }
    }
}
