use crate::models::{LibraryData, LyricDoc, Playlist, RemoteTrack, Track};
use serde_json::{json, Map, Value};
use std::collections::{HashMap, HashSet};
use std::fs::{self, File};
use std::io::Read;
use std::path::Path;
use std::time::{SystemTime, UNIX_EPOCH};
use thiserror::Error;
use zip::ZipArchive;

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ImportSummary {
    pub playlists: usize,
    pub tracks: usize,
    pub favorites: usize,
    pub lyrics: usize,
    pub source: String,
}

impl ImportSummary {
    pub fn is_empty(&self) -> bool {
        self.playlists == 0 && self.tracks == 0 && self.favorites == 0
    }
}

#[derive(Debug, Error)]
pub enum BackupImportError {
    #[error("{0}")]
    Message(String),
    #[error("Error de E/S: {0}")]
    Io(#[from] std::io::Error),
    #[error("Error de ZIP: {0}")]
    Zip(#[from] zip::result::ZipError),
}

pub struct BackupImport;

impl BackupImport {
    pub fn import(
        file: &Path,
        current: &LibraryData,
    ) -> Result<(LibraryData, ImportSummary), BackupImportError> {
        if !file.is_file() {
            return Err(BackupImportError::Message("El archivo no existe".into()));
        }
        let is_zip = file
            .extension()
            .and_then(|e| e.to_str())
            .map(|e| e.eq_ignore_ascii_case("zip"))
            .unwrap_or(false);

        let (raw, mut lyrics_raw) = if is_zip {
            Self::read_from_zip(file)?
        } else {
            (fs::read_to_string(file)?, None)
        };

        if raw.trim().is_empty() {
            return Err(BackupImportError::Message("El archivo está vacío".into()));
        }

        let root_val: Value = serde_json::from_str(&raw)
            .map_err(|_| BackupImportError::Message("No es un respaldo de Cypher".into()))?;
        let root = root_val
            .as_object()
            .ok_or_else(|| BackupImportError::Message("No es un respaldo de Cypher".into()))?;

        let playlists_json = root
            .get("playlists")
            .and_then(|v| v.as_array())
            .cloned()
            .unwrap_or_default();
        let favorite_ids: Vec<String> = root
            .get("favorites")
            .and_then(|v| v.as_array())
            .map(|arr| {
                arr.iter()
                    .filter_map(|e| e.as_str().map(String::from))
                    .collect()
            })
            .unwrap_or_default();

        if lyrics_raw.is_none() {
            if let Some(arr) = root.get("lyrics").and_then(|v| v.as_array()) {
                lyrics_raw = Some(Value::Array(arr.clone()).to_string());
            }
        }

        let mut new_tracks_order = Vec::new();
        let mut new_tracks: HashMap<String, Track> = HashMap::new();
        let mut new_remote_order = Vec::new();
        let mut new_remote: HashMap<String, RemoteTrack> = HashMap::new();
        let mut new_playlists_order = Vec::new();
        let mut new_playlists: HashMap<String, Playlist> = HashMap::new();

        for element in playlists_json {
            let Some(pl) = element.as_object() else {
                continue;
            };
            let Some(id) = str_field(pl, "id") else {
                continue;
            };
            let Some(name) = str_field(pl, "name").filter(|s| !s.trim().is_empty()) else {
                continue;
            };
            let mut ids = Vec::new();

            if let Some(tracks_arr) = pl.get("tracks").and_then(|v| v.as_array()) {
                for t_el in tracks_arr {
                    let Some(song) = t_el.as_object() else {
                        continue;
                    };
                    let Some(track_id) = str_field(song, "id") else {
                        continue;
                    };
                    let Some(title) = str_field(song, "title").filter(|s| !s.trim().is_empty())
                    else {
                        continue;
                    };
                    let artist = str_field(song, "artist").unwrap_or_default();
                    let album = str_field(song, "album").unwrap_or_default();
                    let duration = i64_field(song, "durationMs").unwrap_or(0);
                    let artwork = str_field(song, "artworkUrl").filter(|s| !s.trim().is_empty());
                    let stream = str_field(song, "streamUrl").unwrap_or_default();
                    let source_type = str_field(song, "sourceType")
                        .unwrap_or_default()
                        .to_uppercase();

                    let exists =
                        current.track(&track_id).is_some() || current.remote_track(&track_id).is_some();
                    if !exists {
                        if source_type.contains("YOUTUBE") || stream.starts_with("http") {
                            if !new_remote.contains_key(&track_id) {
                                new_remote_order.push(track_id.clone());
                                new_remote.insert(
                                    track_id.clone(),
                                    RemoteTrack {
                                        id: track_id.clone(),
                                        video_id: str_field(song, "videoId").unwrap_or_default(),
                                        title,
                                        artist,
                                        album,
                                        duration_ms: duration,
                                        artwork_url: artwork,
                                        source: "YOUTUBE".into(),
                                        available: true,
                                        isrc: None,
                                        confidence: None,
                                        matched_track_id: None,
                                        updated_at: 0,
                                    },
                                );
                            }
                        } else if !new_tracks.contains_key(&track_id) {
                            new_tracks_order.push(track_id.clone());
                            new_tracks.insert(
                                track_id.clone(),
                                Track {
                                    id: track_id.clone(),
                                    title,
                                    artist,
                                    album,
                                    duration_ms: duration,
                                    path: stream,
                                    artwork,
                                    added_at: i64_field(pl, "createdAt").unwrap_or(0),
                                    updated_at: 0,
                                },
                            );
                        }
                    }
                    ids.push(track_id);
                }
            }

            let existing = current
                .playlists
                .iter()
                .find(|p| p.id == id)
                .or_else(|| {
                    current
                        .playlists
                        .iter()
                        .find(|p| p.name.eq_ignore_ascii_case(&name))
                });

            let playlist_obj = if let Some(ex) = existing {
                let mut seen = HashSet::new();
                let mut combined = Vec::new();
                for tid in ex.track_ids.iter().chain(ids.iter()) {
                    if seen.insert(tid.clone()) {
                        combined.push(tid.clone());
                    }
                }
                let mut copy = ex.clone();
                copy.track_ids = combined;
                copy
            } else {
                let mut seen = HashSet::new();
                let dedup_ids: Vec<String> = ids
                    .into_iter()
                    .filter(|tid| seen.insert(tid.clone()))
                    .collect();
                Playlist {
                    id: id.clone(),
                    name,
                    description: str_field(pl, "description").unwrap_or_default(),
                    track_ids: dedup_ids,
                    created_at: i64_field(pl, "createdAt").unwrap_or(0),
                    updated_at: i64_field(pl, "updatedAt").unwrap_or(0),
                    artwork: str_field(pl, "coverUri").filter(|s| !s.trim().is_empty()),
                    origin: "YOUTUBE".into(),
                    source_url: None,
                }
            };

            if !new_playlists.contains_key(&id) {
                new_playlists_order.push(id.clone());
            }
            new_playlists.insert(id, playlist_obj);
        }

        let mut merged_playlists: Vec<Playlist> = current
            .playlists
            .iter()
            .filter(|ex| !new_playlists.contains_key(&ex.id))
            .cloned()
            .collect();
        let added_playlists_count = new_playlists
            .keys()
            .filter(|k| current.playlists.iter().all(|p| &p.id != *k))
            .count();
        for id in new_playlists_order {
            if let Some(pl) = new_playlists.remove(&id) {
                merged_playlists.push(pl);
            }
        }

        let incoming_lyrics: Vec<LyricDoc> = lyrics_raw
            .as_deref()
            .and_then(|s| serde_json::from_str::<Value>(s).ok())
            .and_then(|v| v.as_array().cloned())
            .map(|arr| {
                arr.into_iter()
                    .filter_map(|el| {
                        let doc = el.as_object()?;
                        let track_id = str_field(doc, "trackId")?;
                        let lrc = str_field(doc, "lrc").filter(|s| !s.trim().is_empty())?;
                        let synced = lrc.contains('[') && lrc.contains(']');
                        Some(LyricDoc {
                            track_id,
                            lrc,
                            source: "IMPORTED".into(),
                            synced,
                            language: None,
                            provider_id: None,
                            source_url: None,
                            fetched_at: 0,
                            confidence: None,
                            updated_at: 0,
                        })
                    })
                    .collect()
            })
            .unwrap_or_default();

        let added_lyrics_count = incoming_lyrics
            .iter()
            .filter(|cand| current.lyrics.iter().all(|l| l.track_id != cand.track_id))
            .count();

        let mut merged_lyrics = current.lyrics.clone();
        for cand in incoming_lyrics {
            if merged_lyrics.iter().all(|l| l.track_id != cand.track_id) {
                merged_lyrics.push(cand);
            }
        }

        let mut merged_tracks = current.tracks.clone();
        let added_tracks_count = new_tracks.len() + new_remote.len();
        for tid in new_tracks_order {
            if let Some(t) = new_tracks.remove(&tid) {
                if merged_tracks.iter().all(|ex| ex.id != t.id) {
                    merged_tracks.push(t);
                }
            }
        }

        let mut merged_remote = current.remote_tracks.clone();
        for rid in new_remote_order {
            if let Some(r) = new_remote.remove(&rid) {
                if merged_remote.iter().all(|ex| ex.id != r.id) {
                    merged_remote.push(r);
                }
            }
        }

        let added_favorites_count = favorite_ids
            .iter()
            .filter(|f| !current.favorites.contains(*f))
            .count();
        let mut fav_seen = HashSet::new();
        let mut merged_favorites = Vec::new();
        for f in current.favorites.iter().chain(favorite_ids.iter()) {
            if fav_seen.insert(f.clone()) {
                merged_favorites.push(f.clone());
            }
        }

        let mut merged = current.clone();
        merged.tracks = merged_tracks;
        merged.remote_tracks = merged_remote;
        merged.playlists = merged_playlists;
        merged.favorites = merged_favorites;
        merged.lyrics = merged_lyrics;

        let summary = ImportSummary {
            playlists: added_playlists_count,
            tracks: added_tracks_count,
            favorites: added_favorites_count,
            lyrics: added_lyrics_count,
            source: file
                .file_name()
                .and_then(|n| n.to_str())
                .unwrap_or_default()
                .to_string(),
        };
        Ok((merged, summary))
    }

    fn read_from_zip(file: &Path) -> Result<(String, Option<String>), BackupImportError> {
        let f = File::open(file)?;
        let mut zip = ZipArchive::new(f)?;
        let mut library: Option<String> = None;
        let mut lyrics: Option<String> = None;
        for i in 0..zip.len() {
            let mut entry = zip.by_index(i)?;
            if entry.is_dir() || !entry.name().to_lowercase().ends_with(".json") {
                continue;
            }
            let name_lower = entry.name().to_lowercase();
            let mut text = String::new();
            entry.read_to_string(&mut text)?;
            if name_lower.contains("lyrics") {
                lyrics = Some(text);
            } else if name_lower.contains("library") || library.is_none() {
                library = Some(text);
            }
        }
        let lib = library.ok_or_else(|| {
            BackupImportError::Message("El ZIP no contiene ningún respaldo de Cypher".into())
        })?;
        Ok((lib, lyrics))
    }

    pub fn export_json(data: &LibraryData) -> String {
        let now = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map(|d| d.as_millis() as i64)
            .unwrap_or(0);

        let playlists: Vec<Value> = data
            .playlists
            .iter()
            .map(|pl| {
                let tracks: Vec<Value> = pl
                    .track_ids
                    .iter()
                    .filter_map(|id| {
                        if let Some(track) = data.track(id) {
                            Some(json!({
                                "id": track.id,
                                "title": track.title,
                                "artist": track.artist,
                                "album": track.album,
                                "durationMs": track.duration_ms,
                                "artworkUrl": track.artwork.as_deref().unwrap_or(""),
                                "streamUrl": track.path,
                                "sourceType": "LOCAL"
                            }))
                        } else {
                            data.remote_track(id).map(|remote| {
                                json!({
                                    "id": remote.id,
                                    "title": remote.title,
                                    "artist": remote.artist,
                                    "album": remote.album,
                                    "durationMs": remote.duration_ms,
                                    "artworkUrl": remote.artwork_url.as_deref().unwrap_or(""),
                                    "streamUrl": "",
                                    "sourceType": "YOUTUBE"
                                })
                            })
                        }
                    })
                    .collect();

                json!({
                    "id": pl.id,
                    "name": pl.name,
                    "description": pl.description,
                    "coverUri": pl.artwork.as_deref().unwrap_or(""),
                    "createdAt": pl.created_at,
                    "updatedAt": pl.updated_at,
                    "tracks": tracks
                })
            })
            .collect();

        json!({
            "version": 4,
            "appName": "Cypher",
            "timestamp": now,
            "playlists": playlists,
            "favorites": data.favorites
        })
        .to_string()
    }
}

fn str_field(obj: &Map<String, Value>, key: &str) -> Option<String> {
    obj.get(key)?.as_str().map(String::from)
}

fn i64_field(obj: &Map<String, Value>, key: &str) -> Option<i64> {
    match obj.get(key)? {
        Value::Number(n) => n.as_i64(),
        Value::String(s) => s.trim().parse::<i64>().ok(),
        _ => None,
    }
}
