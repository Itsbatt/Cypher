use crate::models::{LibraryData, LyricDoc, Playlist, RemoteTrack, Track};
use crate::storage::Storage;
use serde::{Deserialize, Serialize};
use serde_json::{Map, Value};
use std::collections::{HashMap, HashSet};
use std::fs::{self, File};
use std::io::{Read, Write};
use std::path::{Path, PathBuf};
use std::time::{SystemTime, UNIX_EPOCH};
use thiserror::Error;
use uuid::Uuid;
use zip::write::SimpleFileOptions;
use zip::{CompressionMethod, ZipArchive, ZipWriter};

#[derive(Debug, Error)]
pub enum CypherPackError {
    #[error("El archivo .cypherpack no existe: {0}")]
    MissingFile(String),
    #[error("El archivo no es un .cypherpack válido ({0})")]
    InvalidArchive(String),
    #[error("Error de E/S: {0}")]
    Io(#[from] std::io::Error),
    #[error("Error de ZIP: {0}")]
    Zip(#[from] zip::result::ZipError),
    #[error("Error de JSON: {0}")]
    Json(#[from] serde_json::Error),
}

fn now_millis() -> i64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as i64)
        .unwrap_or(0)
}

fn def_format() -> String {
    "cypherpack".into()
}
fn def_manifest_version() -> i32 {
    1
}
fn def_app() -> String {
    "Cypher".into()
}
fn def_app_version() -> String {
    "1.7.3".into()
}
fn def_device() -> String {
    "Windows".into()
}
fn def_desc() -> String {
    "Copia de seguridad y sincronización de Cypher".into()
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct CypherPackManifest {
    #[serde(default = "def_format")]
    pub format: String,
    #[serde(default = "def_manifest_version")]
    pub version: i32,
    #[serde(default = "def_app")]
    pub app: String,
    #[serde(default = "def_app_version")]
    pub app_version: String,
    #[serde(default = "now_millis")]
    pub created_at: i64,
    #[serde(default = "def_device")]
    pub device: String,
    #[serde(default)]
    pub tracks_count: usize,
    #[serde(default)]
    pub playlists_count: usize,
    #[serde(default = "def_desc")]
    pub description: String,
}

impl Default for CypherPackManifest {
    fn default() -> Self {
        Self {
            format: def_format(),
            version: def_manifest_version(),
            app: def_app(),
            app_version: def_app_version(),
            created_at: now_millis(),
            device: def_device(),
            tracks_count: 0,
            playlists_count: 0,
            description: def_desc(),
        }
    }
}

pub struct CypherPack;

impl CypherPack {
    pub fn inspect(file: &Path) -> Option<CypherPackManifest> {
        let meta = fs::metadata(file).ok()?;
        if !meta.is_file() || meta.len() < 32 {
            return None;
        }
        let f = File::open(file).ok()?;
        let mut archive = ZipArchive::new(f).ok()?;
        let result = if let Ok(mut entry) = archive.by_name("manifest.json") {
            let mut text = String::new();
            entry.read_to_string(&mut text).ok()?;
            serde_json::from_str::<CypherPackManifest>(&text).ok()
        } else {
            Some(CypherPackManifest {
                tracks_count: 0,
                playlists_count: 0,
                description: "Paquete importado de Cypher".into(),
                ..CypherPackManifest::default()
            })
        };
        result
    }

    pub fn export<F>(
        data: &LibraryData,
        target_file: &Path,
        mut on_status: F,
    ) -> Result<PathBuf, CypherPackError>
    where
        F: FnMut(&str),
    {
        if let Some(parent) = target_file.parent() {
            fs::create_dir_all(parent)?;
        }
        let manifest = CypherPackManifest {
            tracks_count: data.tracks.len(),
            playlists_count: data.playlists.len(),
            created_at: now_millis(),
            ..CypherPackManifest::default()
        };
        let manifest_json = serde_json::to_string_pretty(&manifest)?;
        let library_json = serde_json::to_string_pretty(data)?;

        on_status("Empaquetando biblioteca...");
        let file_name = target_file
            .file_name()
            .and_then(|n| n.to_str())
            .unwrap_or("backup.cypherpack");
        let tmp = target_file.with_file_name(format!("{file_name}.tmp"));

        {
            let f = File::create(&tmp)?;
            let mut zip = ZipWriter::new(f);
            let opts = SimpleFileOptions::default().compression_method(CompressionMethod::Deflated);

            zip.start_file("manifest.json", opts)?;
            zip.write_all(manifest_json.as_bytes())?;

            zip.start_file("library.json", opts)?;
            zip.write_all(library_json.as_bytes())?;

            zip.start_file("cypher-library.json", opts)?;
            zip.write_all(library_json.as_bytes())?;

            for pl in &data.playlists {
                let safe_name: String = pl
                    .name
                    .chars()
                    .map(|c| {
                        if c.is_ascii_alphanumeric() || c == '_' || c == '-' {
                            c
                        } else {
                            '_'
                        }
                    })
                    .take(32)
                    .collect();
                let entry_name = format!("playlists/{}_{}.json", pl.id, safe_name);
                zip.start_file(entry_name, opts)?;
                zip.write_all(serde_json::to_string_pretty(pl)?.as_bytes())?;
            }

            let art_dir = Storage::data_dir().join("artwork-cache");
            if art_dir.is_dir() {
                if let Ok(entries) = fs::read_dir(&art_dir) {
                    let mut count = 0usize;
                    for entry in entries.flatten() {
                        if count >= 100 {
                            break;
                        }
                        let path = entry.path();
                        if path.is_file() {
                            if let Ok(bytes) = fs::read(&path) {
                                if !bytes.is_empty() {
                                    if let Some(name) = path.file_name().and_then(|n| n.to_str()) {
                                        zip.start_file(format!("covers/{name}"), opts)?;
                                        zip.write_all(&bytes)?;
                                        count += 1;
                                    }
                                }
                            }
                        }
                    }
                }
            }

            let file_inner = zip.finish()?;
            file_inner.sync_all()?;
        }

        if target_file.exists() {
            let _ = fs::remove_file(target_file);
        }
        if fs::rename(&tmp, target_file).is_err() {
            fs::copy(&tmp, target_file)?;
            let _ = fs::remove_file(&tmp);
        }
        on_status(&format!("Paquete creado: {file_name}"));
        Ok(target_file.to_path_buf())
    }

    pub fn import_pack<F>(
        file: &Path,
        current: &LibraryData,
        merge: bool,
        mut on_status: F,
    ) -> Result<LibraryData, CypherPackError>
    where
        F: FnMut(&str),
    {
        if !file.is_file() {
            return Err(CypherPackError::MissingFile(
                file.to_string_lossy().to_string(),
            ));
        }
        on_status("Descomprimiendo paquete Cypher...");

        let art_cache = Storage::data_dir().join("artwork-cache");
        fs::create_dir_all(&art_cache)?;
        let canonical_art_cache = fs::canonicalize(&art_cache).unwrap_or(art_cache);

        let f = File::open(file)?;
        let mut zip = ZipArchive::new(f)?;

        let lib_raw = {
            let mut raw = None;
            for candidate in ["library.json", "cypher-library.json"] {
                if let Ok(mut entry) = zip.by_name(candidate) {
                    let mut text = String::new();
                    entry.read_to_string(&mut text)?;
                    raw = Some(text);
                    break;
                }
            }
            raw.ok_or_else(|| {
                CypherPackError::InvalidArchive("falta library.json".to_string())
            })?
        };

        let mut incoming = Self::read_library(&lib_raw, current)?;

        if let Ok(mut lyrics_entry) = zip.by_name("cypher-lyrics.json") {
            let mut lyrics_raw = String::new();
            if lyrics_entry.read_to_string(&mut lyrics_raw).is_ok() {
                let extra = Self::parse_android_lyrics(&lyrics_raw);
                if !extra.is_empty() {
                    let mut seen: HashSet<String> = incoming
                        .lyrics
                        .iter()
                        .map(|l| l.track_id.clone())
                        .collect();
                    for l in extra {
                        if seen.insert(l.track_id.clone()) {
                            incoming.lyrics.push(l);
                        }
                    }
                }
            }
        }

        // Extract covers with Zip Slip protection
        for i in 0..zip.len() {
            let Ok(mut entry) = zip.by_index(i) else {
                continue;
            };
            let name = entry.name().to_string();
            if !name.starts_with("covers/") || entry.is_dir() {
                continue;
            }
            let rel = name.trim_start_matches("covers/");
            if rel.is_empty() || rel.contains("..") || rel.starts_with('/') || rel.starts_with('\\')
            {
                continue;
            }
            let dest = canonical_art_cache.join(rel);
            if !dest.starts_with(&canonical_art_cache) {
                continue;
            }
            if !dest.exists() {
                if let Some(parent) = dest.parent() {
                    let _ = fs::create_dir_all(parent);
                }
                let mut bytes = Vec::new();
                if entry.read_to_end(&mut bytes).is_ok() {
                    let _ = fs::write(&dest, bytes);
                }
            }
        }

        if merge {
            let existing_track_ids: HashSet<String> =
                current.tracks.iter().map(|t| t.id.clone()).collect();
            let mut tracks = current.tracks.clone();
            for t in incoming.tracks {
                if !existing_track_ids.contains(&t.id) {
                    tracks.push(t);
                }
            }

            let mut merged_playlists = current.playlists.clone();
            for incoming_pl in incoming.playlists {
                let idx = merged_playlists
                    .iter()
                    .position(|p| p.id == incoming_pl.id)
                    .or_else(|| {
                        merged_playlists
                            .iter()
                            .position(|p| p.name.eq_ignore_ascii_case(&incoming_pl.name))
                    });
                if let Some(i) = idx {
                    let existing = &mut merged_playlists[i];
                    let mut seen: HashSet<String> = existing.track_ids.iter().cloned().collect();
                    for tid in incoming_pl.track_ids {
                        if seen.insert(tid.clone()) {
                            existing.track_ids.push(tid);
                        }
                    }
                    if existing.description.trim().is_empty() {
                        existing.description = incoming_pl.description;
                    }
                    if existing.artwork.is_none() {
                        existing.artwork = incoming_pl.artwork;
                    }
                    existing.updated_at = now_millis();
                } else {
                    merged_playlists.push(incoming_pl);
                }
            }

            let mut fav_seen = HashSet::new();
            let mut favorites = Vec::new();
            for f in current.favorites.iter().chain(incoming.favorites.iter()) {
                if fav_seen.insert(f.clone()) {
                    favorites.push(f.clone());
                }
            }

            let mut remote_id_seen = HashSet::new();
            let mut remote_vid_seen = HashSet::new();
            let mut remote_tracks = Vec::new();
            for r in current
                .remote_tracks
                .iter()
                .chain(incoming.remote_tracks.iter())
            {
                if !remote_id_seen.insert(r.id.clone()) {
                    continue;
                }
                if !r.video_id.trim().is_empty() && !remote_vid_seen.insert(r.video_id.clone()) {
                    continue;
                }
                remote_tracks.push(r.clone());
            }

            let mut lyric_seen = HashSet::new();
            let mut lyrics = Vec::new();
            for l in current.lyrics.iter().chain(incoming.lyrics.iter()) {
                if lyric_seen.insert(l.track_id.clone()) {
                    lyrics.push(l.clone());
                }
            }

            let mut merged = current.clone();
            merged.tracks = tracks;
            merged.playlists = merged_playlists;
            merged.favorites = favorites;
            merged.remote_tracks = remote_tracks;
            merged.lyrics = lyrics;
            merged.last_scan_at = now_millis();
            Ok(merged)
        } else {
            let mut replaced = incoming;
            replaced.preferences = current.preferences.clone();
            replaced.last_scan_at = now_millis();
            Ok(replaced)
        }
    }

    fn read_library(raw: &str, current: &LibraryData) -> Result<LibraryData, CypherPackError> {
        let root_val: Option<Value> = serde_json::from_str(raw).ok();
        let android_style = root_val
            .as_ref()
            .and_then(|v| v.as_object())
            .map(|obj| {
                obj.contains_key("appName")
                    || obj
                        .get("playlists")
                        .and_then(|p| p.as_array())
                        .map(|arr| {
                            arr.iter().any(|el| {
                                el.as_object()
                                    .map(|o| o.contains_key("tracks"))
                                    .unwrap_or(false)
                            })
                        })
                        .unwrap_or(false)
            })
            .unwrap_or(false);

        if android_style {
            return Self::parse_android_backup(raw, current);
        }
        match serde_json::from_str::<LibraryData>(raw) {
            Ok(data) => Ok(data),
            Err(_) => Self::parse_android_backup(raw, current),
        }
    }

    fn parse_android_backup(
        raw: &str,
        current: &LibraryData,
    ) -> Result<LibraryData, CypherPackError> {
        let root: Value = serde_json::from_str(raw)?;
        let obj = root
            .as_object()
            .ok_or_else(|| CypherPackError::InvalidArchive("JSON raíz no es objeto".into()))?;

        let playlists_json = obj
            .get("playlists")
            .and_then(|v| v.as_array())
            .cloned()
            .unwrap_or_default();
        let favorites_json = obj
            .get("favorites")
            .and_then(|v| v.as_array())
            .cloned()
            .unwrap_or_default();

        let mut song_order: Vec<String> = Vec::new();
        let mut local_songs: HashMap<String, Track> = HashMap::new();
        let mut remote_songs: HashMap<String, RemoteTrack> = HashMap::new();
        let mut aliases: HashMap<String, String> = HashMap::new();

        fn register_song(
            song_obj: &Map<String, Value>,
            current: &LibraryData,
            song_order: &mut Vec<String>,
            local_songs: &mut HashMap<String, Track>,
            remote_songs: &mut HashMap<String, RemoteTrack>,
            aliases: &mut HashMap<String, String>,
        ) -> Option<String> {
            let raw_id = json_text(song_obj, "id")?;
            let title = json_text(song_obj, "title").unwrap_or_else(|| "Desconocido".into());
            let artist = json_text(song_obj, "artist").unwrap_or_else(|| "Desconocido".into());
            let album = json_text(song_obj, "album").unwrap_or_default();
            let duration_ms = json_i64(song_obj, "durationMs").unwrap_or(0);
            let artwork =
                json_text(song_obj, "artworkUrl").or_else(|| json_text(song_obj, "artwork"));
            let stream_url = json_text(song_obj, "streamUrl").unwrap_or_default();
            let source_type = json_text(song_obj, "sourceType").unwrap_or_default();
            let declared_vid = json_text(song_obj, "videoId").unwrap_or_default();

            let is_yt = !declared_vid.is_empty()
                || raw_id.starts_with("yt_")
                || raw_id.starts_with("yt:")
                || source_type.eq_ignore_ascii_case("YOUTUBE");

            if !is_yt {
                aliases.insert(raw_id.clone(), raw_id.clone());
                if !local_songs.contains_key(&raw_id) {
                    song_order.push(raw_id.clone());
                    local_songs.insert(
                        raw_id.clone(),
                        Track {
                            id: raw_id.clone(),
                            title,
                            artist,
                            album,
                            duration_ms,
                            path: stream_url,
                            artwork,
                            added_at: 0,
                            updated_at: 0,
                        },
                    );
                }
                return Some(raw_id);
            }

            let video_id = if !declared_vid.is_empty() {
                declared_vid
            } else if let Some(rest) = raw_id.strip_prefix("yt_") {
                rest.to_string()
            } else if let Some(rest) = raw_id.strip_prefix("yt:") {
                rest.to_string()
            } else {
                let after_v = stream_url
                    .rsplit_once("v=")
                    .map(|(_, r)| r)
                    .unwrap_or(&stream_url);
                let after_slash = after_v.rsplit_once('/').map(|(_, r)| r).unwrap_or(after_v);
                after_slash
                    .split(&['?', '&'][..])
                    .next()
                    .unwrap_or("")
                    .to_string()
            }
            .trim()
            .to_string();

            if video_id.is_empty() {
                return None;
            }

            let desktop_id = CypherPack::existing_youtube_id(current, &video_id)
                .unwrap_or_else(|| format!("yt:{video_id}"));
            aliases.insert(raw_id, desktop_id.clone());
            aliases.insert(video_id.clone(), desktop_id.clone());

            if !remote_songs.contains_key(&desktop_id) {
                song_order.push(desktop_id.clone());
                remote_songs.insert(
                    desktop_id.clone(),
                    RemoteTrack {
                        id: desktop_id.clone(),
                        video_id,
                        title,
                        artist,
                        album,
                        duration_ms,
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
            Some(desktop_id)
        }

        let mut parsed_playlists = Vec::new();
        for p_elem in playlists_json {
            let Some(p_obj) = p_elem.as_object() else {
                continue;
            };
            let name = json_text(p_obj, "name").unwrap_or_else(|| "Playlist".into());
            let mut ids_seen = HashSet::new();
            let mut ids = Vec::new();

            if let Some(arr) = p_obj.get("tracks").and_then(|v| v.as_array()) {
                for el in arr {
                    if let Some(so) = el.as_object() {
                        if let Some(sid) = register_song(
                            so,
                            current,
                            &mut song_order,
                            &mut local_songs,
                            &mut remote_songs,
                            &mut aliases,
                        ) {
                            if ids_seen.insert(sid.clone()) {
                                ids.push(sid);
                            }
                        }
                    }
                }
            }
            if let Some(arr) = p_obj.get("trackIds").and_then(|v| v.as_array()) {
                for el in arr {
                    if let Some(reference) = el.as_str().map(str::trim).filter(|s| !s.is_empty()) {
                        let resolved = aliases
                            .get(reference)
                            .cloned()
                            .unwrap_or_else(|| Self::resolve_reference(reference, current));
                        if ids_seen.insert(resolved.clone()) {
                            ids.push(resolved);
                        }
                    }
                }
            }

            parsed_playlists.push(Playlist {
                id: json_text(p_obj, "id").unwrap_or_else(|| Uuid::new_v4().to_string()),
                name,
                description: json_text(p_obj, "description").unwrap_or_default(),
                track_ids: ids,
                created_at: json_i64(p_obj, "createdAt").unwrap_or(0),
                updated_at: json_i64(p_obj, "updatedAt").unwrap_or(0),
                artwork: json_text(p_obj, "coverUri").or_else(|| json_text(p_obj, "artwork")),
                origin: "LOCAL".into(),
                source_url: None,
            });
        }

        let mut fav_seen = HashSet::new();
        let mut parsed_favorites = Vec::new();
        for elem in favorites_json {
            match elem {
                Value::Object(ref map) => {
                    if let Some(sid) = register_song(
                        map,
                        current,
                        &mut song_order,
                        &mut local_songs,
                        &mut remote_songs,
                        &mut aliases,
                    ) {
                        if fav_seen.insert(sid.clone()) {
                            parsed_favorites.push(sid);
                        }
                    }
                }
                Value::String(ref s) => {
                    let reference = s.trim();
                    if !reference.is_empty() {
                        let resolved = aliases
                            .get(reference)
                            .cloned()
                            .unwrap_or_else(|| Self::resolve_reference(reference, current));
                        if fav_seen.insert(resolved.clone()) {
                            parsed_favorites.push(resolved);
                        }
                    }
                }
                _ => {}
            }
        }

        let mut tracks = Vec::new();
        let mut remote_tracks = Vec::new();
        for id in song_order {
            if let Some(t) = local_songs.remove(&id) {
                tracks.push(t);
            }
            if let Some(r) = remote_songs.remove(&id) {
                remote_tracks.push(r);
            }
        }

        Ok(LibraryData {
            tracks,
            remote_tracks,
            playlists: parsed_playlists,
            favorites: parsed_favorites,
            preferences: current.preferences.clone(),
            ..LibraryData::default()
        })
    }

    fn existing_youtube_id(current: &LibraryData, video_id: &str) -> Option<String> {
        let underscore = format!("yt_{video_id}");
        let colon = format!("yt:{video_id}");
        if let Some(t) = current
            .tracks
            .iter()
            .find(|t| t.id == underscore || t.id == colon)
        {
            return Some(t.id.clone());
        }
        if let Some(r) = current
            .remote_tracks
            .iter()
            .find(|r| r.id == underscore || r.id == colon || r.video_id == video_id)
        {
            return Some(r.id.clone());
        }
        None
    }

    fn resolve_reference(reference: &str, current: &LibraryData) -> String {
        let video_id = if let Some(rest) = reference.strip_prefix("yt:") {
            rest
        } else if let Some(rest) = reference.strip_prefix("yt_") {
            rest
        } else {
            return reference.to_string();
        };
        Self::existing_youtube_id(current, video_id).unwrap_or_else(|| reference.to_string())
    }

    fn parse_android_lyrics(raw: &str) -> Vec<LyricDoc> {
        let Ok(Value::Object(root)) = serde_json::from_str::<Value>(raw) else {
            return Vec::new();
        };
        let Some(entries) = root.get("entries").and_then(|v| v.as_array()) else {
            return Vec::new();
        };
        let mut out = Vec::new();
        for elem in entries {
            let Some(obj) = elem.as_object() else {
                continue;
            };
            let Some(raw_id) = obj.get("trackId").and_then(|v| v.as_str()) else {
                continue;
            };
            let desktop_id = if let Some(rest) = raw_id.strip_prefix("yt_") {
                format!("yt:{rest}")
            } else {
                raw_id.to_string()
            };
            let Some(lrc) = obj.get("lrc").and_then(|v| v.as_str()) else {
                continue;
            };
            if !lrc.trim().is_empty() {
                out.push(LyricDoc {
                    track_id: desktop_id,
                    lrc: lrc.to_string(),
                    source: "IMPORTED".into(),
                    synced: lrc.contains('['),
                    language: None,
                    provider_id: None,
                    source_url: None,
                    fetched_at: 0,
                    confidence: None,
                    updated_at: 0,
                });
            }
        }
        out
    }
}

fn json_text(obj: &Map<String, Value>, key: &str) -> Option<String> {
    match obj.get(key)? {
        Value::String(s) => {
            let t = s.trim();
            (!t.is_empty()).then(|| t.to_string())
        }
        Value::Number(n) => Some(n.to_string()),
        _ => None,
    }
}

fn json_i64(obj: &Map<String, Value>, key: &str) -> Option<i64> {
    match obj.get(key)? {
        Value::Number(n) => n.as_i64(),
        Value::String(s) => s.trim().parse::<i64>().ok(),
        _ => None,
    }
}
