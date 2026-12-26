use crate::storage::Storage;
use once_cell::sync::Lazy;
use regex::Regex;
use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::collections::HashSet;
use std::fs;
use std::path::{Path, PathBuf};
use std::process::Command;
use thiserror::Error;
use url::Url;

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct MusicHit {
    pub video_id: String,
    pub title: String,
    pub artist: String,
    pub duration_ms: i64,
    pub thumbnail: Option<String>,
    pub available: bool,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct MusicList {
    pub title: String,
    pub hits: Vec<MusicHit>,
    pub description: String,
    pub cover: Option<String>,
    pub source_key: Option<String>,
}

#[derive(Debug, Error)]
pub enum YouTubeMusicError {
    #[error("{0}")]
    Message(String),
}

static PLAYLIST_ID_RE: Lazy<Regex> =
    Lazy::new(|| Regex::new(r"^[A-Za-z0-9_-]{12,64}$").expect("playlist id re"));

const PLAYABLE_EXTS: &[&str] = &["m4a", "mp3", "aac", "wav", "mp4", "opus", "ogg", "flac"];

pub struct YouTubeMusic;

impl YouTubeMusic {
    pub const DOWNLOAD_URL: &'static str =
        "https://github.com/yt-dlp/yt-dlp/releases/latest/download/yt-dlp.exe";

    pub fn watch_url(video_id: &str) -> String {
        format!("https://www.youtube.com/watch?v={video_id}")
    }

    pub fn binary(configured: Option<&str>) -> Option<PathBuf> {
        let mut candidates: Vec<PathBuf> = Vec::new();
        if let Some(cfg) = configured.map(str::trim).filter(|s| !s.is_empty()) {
            candidates.push(PathBuf::from(cfg));
        }
        if let Ok(env_path) = std::env::var("CYPHER_YTDLP") {
            let trimmed = env_path.trim();
            if !trimmed.is_empty() {
                candidates.push(PathBuf::from(trimmed));
            }
        }
        candidates.push(Storage::data_dir().join("yt-dlp.exe"));
        candidates.push(Storage::app_dir().join("yt-dlp.exe"));
        candidates.push(Storage::app_dir().join("tools").join("yt-dlp.exe"));
        candidates.push(PathBuf::from("tools").join("yt-dlp.exe"));
        // Also check repository resource location when running in workspace dev mode
        candidates.push(
            PathBuf::from("..")
                .join("desktop")
                .join("src")
                .join("main")
                .join("resources")
                .join("native")
                .join("yt-dlp.exe"),
        );
        candidates.push(
            PathBuf::from("desktop")
                .join("src")
                .join("main")
                .join("resources")
                .join("native")
                .join("yt-dlp.exe"),
        );

        for cand in candidates {
            if cand.is_file() && fs::metadata(&cand).map(|m| m.len() > 0).unwrap_or(false) {
                return Some(cand);
            }
        }

        if let Ok(path_env) = std::env::var("PATH") {
            for dir in std::env::split_paths(&path_env) {
                for name in ["yt-dlp.exe", "yt-dlp"] {
                    let p = dir.join(name);
                    if p.is_file() {
                        return Some(p);
                    }
                }
            }
        }
        None
    }

    pub fn playlist_id(raw: &str) -> Option<String> {
        let clean = raw.trim();
        if clean.is_empty() {
            return None;
        }
        if PLAYLIST_ID_RE.is_match(clean) {
            return Some(clean.to_string());
        }
        let url = Url::parse(clean).ok()?;
        let host = url.host_str()?.to_lowercase();
        let allowed = host.ends_with("youtube.com")
            || host == "youtu.be"
            || host.ends_with("youtube-nocookie.com");
        if !allowed {
            return None;
        }
        for (k, v) in url.query_pairs() {
            if k == "list" && PLAYLIST_ID_RE.is_match(&v) {
                return Some(v.into_owned());
            }
        }
        None
    }

    pub fn search(
        query: &str,
        limit: usize,
        configured: Option<&str>,
    ) -> Result<Vec<MusicHit>, YouTubeMusicError> {
        let clean = query.trim();
        if clean.is_empty() {
            return Ok(Vec::new());
        }
        let bin = Self::require_binary(configured)?;
        let arg = format!("ytsearch{limit}:{clean}");
        let out = Self::run_ytdlp(&bin, &["--flat-playlist", "--no-warnings", "-J", &arg])?;
        Ok(Self::rank(Self::parse_entries(&out, false), clean))
    }

    pub fn radio(
        video_id: &str,
        limit: usize,
        configured: Option<&str>,
    ) -> Result<Vec<MusicHit>, YouTubeMusicError> {
        let clean_id = video_id.trim();
        if clean_id.is_empty() {
            return Ok(Vec::new());
        }
        let bin = Self::require_binary(configured)?;
        let url = format!("https://www.youtube.com/watch?v={clean_id}&list=RD{clean_id}");
        let out = Self::run_ytdlp(&bin, &["--flat-playlist", "--no-warnings", "-J", &url])?;
        Ok(Self::parse_entries(&out, false)
            .into_iter()
            .filter(|h| !h.video_id.is_empty() && h.video_id != clean_id)
            .take(limit)
            .collect())
    }

    pub fn playlist(url_or_id: &str, configured: Option<&str>) -> Result<MusicList, YouTubeMusicError> {
        let clean = url_or_id.trim();
        if clean.is_empty() {
            return Err(YouTubeMusicError::Message(
                "Escribe el enlace de una playlist.".into(),
            ));
        }
        let Some(id) = Self::playlist_id(clean) else {
            return Err(YouTubeMusicError::Message(
                "Ese enlace no parece una playlist válida de YouTube Music.".into(),
            ));
        };
        let bin = Self::require_binary(configured)?;
        let target = format!("https://music.youtube.com/playlist?list={id}");
        let out = Self::run_ytdlp(&bin, &["--flat-playlist", "--no-warnings", "-J", &target])?;
        let root: Value = serde_json::from_str(&out).map_err(|_| {
            YouTubeMusicError::Message("YouTube no devolvió datos para esa lista.".into())
        })?;
        let title = root
            .get("title")
            .and_then(|v| v.as_str())
            .filter(|s| !s.trim().is_empty())
            .unwrap_or("Playlist de YouTube Music")
            .to_string();
        let description = root
            .get("description")
            .and_then(|v| v.as_str())
            .unwrap_or("")
            .to_string();
        let hits = Self::parse_entries(&out, true);
        if hits.is_empty() {
            return Err(YouTubeMusicError::Message(
                "Esa lista no tiene canciones.".into(),
            ));
        }
        let cover = hits.iter().find_map(|h| h.thumbnail.clone());
        Ok(MusicList {
            title,
            hits,
            description,
            cover,
            source_key: Some(format!("yt:{id}")),
        })
    }

    pub fn cached_audio(
        video_id: &str,
        configured: Option<&str>,
    ) -> Result<PathBuf, YouTubeMusicError> {
        let dir = Storage::data_dir().join("stream-cache");
        let _ = fs::create_dir_all(&dir);
        if let Some(existing) = Self::find_cached_file(&dir, video_id) {
            return Ok(existing);
        }
        let bin = Self::require_binary(configured)?;
        let template = dir.join("%(id)s.%(ext)s").to_string_lossy().to_string();
        let url = Self::watch_url(video_id);
        Self::run_ytdlp(
            &bin,
            &[
                "--no-warnings",
                "--no-playlist",
                "--no-progress",
                "-f",
                "140/bestaudio[ext=m4a]/bestaudio[ext=mp3]/bestaudio/best",
                "-o",
                &template,
                &url,
            ],
        )?;
        let file = Self::find_cached_file(&dir, video_id).ok_or_else(|| {
            YouTubeMusicError::Message("YouTube no entregó audio para este vídeo.".into())
        })?;
        Self::prune_cache(&dir, 25, 700 * 1024 * 1024);
        Ok(file)
    }

    pub fn download_to_folder(
        video_id: &str,
        dest_folder: &Path,
        configured: Option<&str>,
    ) -> Result<PathBuf, YouTubeMusicError> {
        let _ = fs::create_dir_all(dest_folder);
        let bin = Self::require_binary(configured)?;
        let template = dest_folder
            .join("%(title)s [%(id)s].%(ext)s")
            .to_string_lossy()
            .to_string();
        let url = Self::watch_url(video_id);
        Self::run_ytdlp(
            &bin,
            &[
                "--no-warnings",
                "--no-playlist",
                "--no-progress",
                "-f",
                "140/bestaudio[ext=m4a]/bestaudio[ext=mp3]/bestaudio/best",
                "-o",
                &template,
                &url,
            ],
        )?;
        let needle = format!("[{video_id}]");
        if let Ok(entries) = fs::read_dir(dest_folder) {
            for e in entries.flatten() {
                let p = e.path();
                if p.is_file()
                    && p.file_name()
                        .and_then(|n| n.to_str())
                        .map(|n| n.contains(&needle) && !n.ends_with(".part"))
                        .unwrap_or(false)
                {
                    return Ok(p);
                }
            }
        }
        Err(YouTubeMusicError::Message(
            "Descarga completada pero no se encontró el archivo resultante.".into(),
        ))
    }

    pub fn rank(hits: Vec<MusicHit>, query: &str) -> Vec<MusicHit> {
        const NOISE: &[&str] = &[
            "roblox",
            "gameplay",
            "minecraft",
            "fortnite",
            "reaction",
            "reaccion",
            "compilation",
            "recopilatorio",
            "full album",
            "1 hour",
            "loop",
        ];
        let words: Vec<String> = query
            .to_lowercase()
            .split_whitespace()
            .filter(|w| w.len() > 2)
            .map(String::from)
            .collect();
        let mut seen = HashSet::new();
        let mut filtered: Vec<MusicHit> = hits
            .into_iter()
            .filter(|h| h.duration_ms == 0 || (45_000..=15 * 60_000).contains(&h.duration_ms))
            .filter(|h| seen.insert(h.video_id.clone()))
            .collect();

        filtered.sort_by_key(|hit| {
            let title = hit.title.to_lowercase();
            let artist = hit.artist.to_lowercase();
            let mut score = 0i32;
            if !NOISE.iter().any(|n| title.contains(n)) {
                score += 2;
            }
            if words
                .iter()
                .any(|w| title.contains(w) || artist.contains(w))
            {
                score += 2;
            }
            -score
        });
        filtered
    }

    pub fn parse_entries(raw: &str, include_unavailable: bool) -> Vec<MusicHit> {
        let Ok(root) = serde_json::from_str::<Value>(raw) else {
            return Vec::new();
        };
        let Some(entries) = root.get("entries").and_then(|v| v.as_array()) else {
            return Vec::new();
        };
        entries
            .iter()
            .filter_map(|el| {
                let o = el.as_object()?;
                let video_id = o
                    .get("id")
                    .and_then(|v| v.as_str())
                    .unwrap_or("")
                    .trim()
                    .to_string();
                if video_id.is_empty() {
                    return None;
                }
                let title = o
                    .get("title")
                    .and_then(|v| v.as_str())
                    .unwrap_or("")
                    .trim()
                    .to_string();
                let unavailable = title.eq_ignore_ascii_case("[Deleted video]")
                    || title.eq_ignore_ascii_case("[Private video]")
                    || title.is_empty();
                if unavailable && !include_unavailable {
                    return None;
                }
                let artist = o
                    .get("channel")
                    .or_else(|| o.get("uploader"))
                    .or_else(|| o.get("artist"))
                    .and_then(|v| v.as_str())
                    .unwrap_or("YouTube Music")
                    .trim()
                    .to_string();
                let duration_ms = o
                    .get("duration")
                    .and_then(|v| v.as_f64())
                    .map(|s| (s * 1000.0) as i64)
                    .unwrap_or(0);
                let thumbnail = o
                    .get("thumbnail")
                    .and_then(|v| v.as_str())
                    .map(String::from)
                    .or_else(|| {
                        o.get("thumbnails")
                            .and_then(|v| v.as_array())
                            .and_then(|arr| arr.last())
                            .and_then(|t| t.get("url"))
                            .and_then(|v| v.as_str())
                            .map(String::from)
                    })
                    .or_else(|| Some(format!("https://i.ytimg.com/vi/{video_id}/hqdefault.jpg")));
                Some(MusicHit {
                    video_id,
                    title: if title.is_empty() {
                        "Vídeo no disponible".into()
                    } else {
                        title
                    },
                    artist,
                    duration_ms,
                    thumbnail,
                    available: !unavailable,
                })
            })
            .collect()
    }

    fn require_binary(configured: Option<&str>) -> Result<PathBuf, YouTubeMusicError> {
        Self::binary(configured).ok_or_else(|| {
            YouTubeMusicError::Message(
                "No se encontró yt-dlp.exe. Configura su ruta en Ajustes o colócalo junto a la aplicación.".into(),
            )
        })
    }

    fn run_ytdlp(bin: &Path, args: &[&str]) -> Result<String, YouTubeMusicError> {
        let mut cmd = Command::new(bin);
        cmd.args(args);
        #[cfg(windows)]
        {
            use std::os::windows::process::CommandExt;
            const CREATE_NO_WINDOW: u32 = 0x0800_0000;
            cmd.creation_flags(CREATE_NO_WINDOW);
        }
        let output = cmd.output().map_err(|e| {
            YouTubeMusicError::Message(format!("No se pudo ejecutar yt-dlp: {e}"))
        })?;
        if !output.status.success() {
            let err = String::from_utf8_lossy(&output.stderr);
            return Err(YouTubeMusicError::Message(format!(
                "yt-dlp falló: {}",
                err.lines().next().unwrap_or("error desconocido")
            )));
        }
        Ok(String::from_utf8_lossy(&output.stdout).into_owned())
    }

    fn find_cached_file(dir: &Path, video_id: &str) -> Option<PathBuf> {
        let prefix = format!("{video_id}.");
        fs::read_dir(dir)
            .ok()?
            .flatten()
            .map(|e| e.path())
            .filter(|p| {
                p.is_file()
                    && fs::metadata(p).map(|m| m.len() > 0).unwrap_or(false)
                    && p.file_name()
                        .and_then(|n| n.to_str())
                        .map(|n| n.starts_with(&prefix) && !n.ends_with(".part"))
                        .unwrap_or(false)
                    && p.extension()
                        .and_then(|e| e.to_str())
                        .map(|e| PLAYABLE_EXTS.contains(&e.to_lowercase().as_str()))
                        .unwrap_or(false)
            })
            .max_by_key(|p| fs::metadata(p).and_then(|m| m.modified()).ok())
    }

    fn prune_cache(dir: &Path, max_files: usize, max_bytes: u64) {
        let Ok(entries) = fs::read_dir(dir) else {
            return;
        };
        let mut files: Vec<(PathBuf, u64, std::time::SystemTime)> = entries
            .flatten()
            .filter_map(|e| {
                let p = e.path();
                if !p.is_file() {
                    return None;
                }
                let meta = fs::metadata(&p).ok()?;
                let modified = meta.modified().unwrap_or(std::time::SystemTime::UNIX_EPOCH);
                Some((p, meta.len(), modified))
            })
            .collect();
        files.sort_by_key(|a| std::cmp::Reverse(a.2));
        let mut total_bytes = 0u64;
        for (idx, (path, size, _)) in files.into_iter().enumerate() {
            total_bytes += size;
            if idx >= max_files || total_bytes > max_bytes {
                let _ = fs::remove_file(path);
            }
        }
    }
}
