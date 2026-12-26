use crate::shared::{LrcLine, LrcParser};
use crate::storage::Storage;
use lru::LruCache;
use once_cell::sync::Lazy;
use serde::Deserialize;
use sha1::{Digest, Sha1};
use std::collections::HashMap;
use std::fs::{self, File};
use std::io::Write;
use std::num::NonZeroUsize;
use std::path::{Path, PathBuf};
use std::sync::Mutex;
use std::time::Duration;

pub type LyricLine = LrcLine;

static SIDECAR_CACHE: Lazy<Mutex<HashMap<String, Vec<LyricLine>>>> =
    Lazy::new(|| Mutex::new(HashMap::new()));

pub struct Lyrics;

impl Lyrics {
    pub fn for_track(path: Option<&str>) -> Vec<LyricLine> {
        let Some(p) = path.map(str::trim).filter(|s| !s.is_empty()) else {
            return Vec::new();
        };
        if p.starts_with("http://") || p.starts_with("https://") {
            return Vec::new();
        }
        if let Ok(guard) = SIDECAR_CACHE.lock() {
            if let Some(hit) = guard.get(p) {
                return hit.clone();
            }
        }
        let parsed = Self::parse_sidecar(Path::new(p));
        if let Ok(mut guard) = SIDECAR_CACHE.lock() {
            guard.insert(p.to_string(), parsed.clone());
        }
        parsed
    }

    pub fn from_text(lrc: Option<&str>) -> Vec<LyricLine> {
        LrcParser::parse(lrc)
    }

    pub fn is_synced(lrc: Option<&str>) -> bool {
        LrcParser::is_synced(lrc)
    }

    pub fn from_file(file: &Path) -> Vec<LyricLine> {
        fs::read_to_string(file)
            .map(|text| LrcParser::parse(Some(&text)))
            .unwrap_or_default()
    }

    pub fn parse_text(raw: &str) -> Vec<LyricLine> {
        LrcParser::parse(Some(raw))
    }

    fn parse_sidecar(audio: &Path) -> Vec<LyricLine> {
        let Some(parent) = audio.parent() else {
            return Vec::new();
        };
        let Some(stem) = audio.file_stem().and_then(|s| s.to_str()) else {
            return Vec::new();
        };
        for ext in ["lrc", "LRC"] {
            let candidate = parent.join(format!("{stem}.{ext}"));
            if candidate.is_file() {
                return Self::from_file(&candidate);
            }
        }
        Vec::new()
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum LyricsStatus {
    Loading,
    Found,
    NotFound,
    Offline,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct LyricsResult {
    pub lines: Vec<LyricLine>,
    pub status: LyricsStatus,
}

static LYRICS_MEM_CACHE: Lazy<Mutex<LruCache<String, LyricsResult>>> =
    Lazy::new(|| Mutex::new(LruCache::new(NonZeroUsize::new(128).expect("non-zero"))));

static LYRICS_HTTP: Lazy<reqwest::Client> = Lazy::new(|| {
    reqwest::Client::builder()
        .connect_timeout(Duration::from_secs(6))
        .timeout(Duration::from_secs(10))
        .user_agent("CypherDesktop/1.7.3 (https://cypher.local)")
        .build()
        .expect("lyrics http client")
});

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
struct LrcLibRecord {
    synced_lyrics: Option<String>,
    plain_lyrics: Option<String>,
}

#[derive(Debug, Deserialize)]
struct LyricsOvhRecord {
    lyrics: Option<String>,
}

pub struct LyricsProvider;

impl LyricsProvider {
    pub fn cache_dir() -> PathBuf {
        let dir = Storage::data_dir().join("lyrics-cache");
        let _ = fs::create_dir_all(&dir);
        dir
    }

    fn key(title: &str, artist: &str) -> String {
        format!("{}\0{}", title.trim().to_lowercase(), artist.trim().to_lowercase())
    }

    fn cache_file(title: &str, artist: &str) -> PathBuf {
        let mut hasher = Sha1::new();
        hasher.update(Self::key(title, artist).as_bytes());
        let name = hex::encode(hasher.finalize());
        Self::cache_dir().join(format!("{name}.lrc"))
    }

    pub fn cached(title: Option<&str>, artist: Option<&str>) -> Option<Vec<LyricLine>> {
        let title = title.map(str::trim).filter(|s| !s.is_empty())?;
        let path = Self::cache_file(title, artist.unwrap_or(""));
        if !path.is_file() {
            return None;
        }
        let text = fs::read_to_string(path).ok()?;
        Self::to_lines(&text)
    }

    pub fn to_lines(text: &str) -> Option<Vec<LyricLine>> {
        if text.trim().is_empty() {
            return None;
        }
        let synced = Lyrics::from_text(Some(text));
        if !synced.is_empty() {
            return Some(synced);
        }
        let plain: Vec<LyricLine> = text
            .lines()
            .map(str::trim)
            .filter(|l| !l.is_empty())
            .map(|l| LyricLine {
                at_ms: -1,
                text: l.to_string(),
            })
            .collect();
        if plain.is_empty() {
            None
        } else {
            Some(plain)
        }
    }

    pub async fn load(
        title: Option<&str>,
        artist: Option<&str>,
        album: Option<&str>,
        duration_ms: i64,
    ) -> LyricsResult {
        let Some(title) = title.map(str::trim).filter(|s| !s.is_empty()) else {
            return LyricsResult {
                lines: Vec::new(),
                status: LyricsStatus::NotFound,
            };
        };
        let artist_str = artist.unwrap_or("");
        let cache_key = Self::key(title, artist_str);

        if let Ok(mut guard) = LYRICS_MEM_CACHE.lock() {
            if let Some(hit) = guard.get(&cache_key) {
                return hit.clone();
            }
        }

        if let Some(lines) = Self::cached(Some(title), Some(artist_str)) {
            let res = LyricsResult {
                lines,
                status: LyricsStatus::Found,
            };
            if let Ok(mut guard) = LYRICS_MEM_CACHE.lock() {
                guard.put(cache_key, res.clone());
            }
            return res;
        }

        let res = Self::fetch_remote(title, artist_str, album, duration_ms).await;
        if matches!(res.status, LyricsStatus::Found | LyricsStatus::NotFound) {
            if let Ok(mut guard) = LYRICS_MEM_CACHE.lock() {
                guard.put(cache_key, res.clone());
            }
        }
        res
    }

    async fn fetch_remote(
        title: &str,
        artist: &str,
        album: Option<&str>,
        duration_ms: i64,
    ) -> LyricsResult {
        let mut offline = false;

        let attempts = [
            Self::get_url(title, artist, album, duration_ms),
            Self::get_url(title, artist, album, 0),
            Self::search_url(title, artist),
        ];

        for (idx, url) in attempts.iter().enumerate() {
            match LYRICS_HTTP
                .get(url)
                .header("Accept", "application/json")
                .send()
                .await
            {
                Ok(resp) => {
                    if resp.status().as_u16() == 404 {
                        continue;
                    }
                    if !resp.status().is_success() {
                        offline = true;
                        continue;
                    }
                    let Ok(body) = resp.text().await else {
                        continue;
                    };
                    let text = if idx == 2 {
                        serde_json::from_str::<Vec<LrcLibRecord>>(&body)
                            .ok()
                            .and_then(|mut v| v.drain(..).find_map(Self::pick_lyrics))
                    } else {
                        serde_json::from_str::<LrcLibRecord>(&body)
                            .ok()
                            .and_then(Self::pick_lyrics)
                    };
                    if let Some(raw_text) = text {
                        if let Some(lines) = Self::to_lines(&raw_text) {
                            Self::store_atomic(title, artist, &raw_text);
                            return LyricsResult {
                                lines,
                                status: LyricsStatus::Found,
                            };
                        }
                    }
                }
                Err(_) => {
                    offline = true;
                }
            }
        }

        // Fallback to lyrics.ovh if LRCLIB had no match and artist is known
        if !artist.trim().is_empty() {
            let ovh_url = format!(
                "https://api.lyrics.ovh/v1/{}/{}",
                urlencoding::encode(artist.trim()),
                urlencoding::encode(title.trim())
            );
            if let Ok(resp) = LYRICS_HTTP.get(&ovh_url).send().await {
                if resp.status().is_success() {
                    if let Ok(rec) = resp.json::<LyricsOvhRecord>().await {
                        if let Some(raw_text) = rec.lyrics.filter(|s| !s.trim().is_empty()) {
                            if let Some(lines) = Self::to_lines(&raw_text) {
                                Self::store_atomic(title, artist, &raw_text);
                                return LyricsResult {
                                    lines,
                                    status: LyricsStatus::Found,
                                };
                            }
                        }
                    }
                }
            }
        }

        LyricsResult {
            lines: Vec::new(),
            status: if offline {
                LyricsStatus::Offline
            } else {
                LyricsStatus::NotFound
            },
        }
    }

    fn pick_lyrics(rec: LrcLibRecord) -> Option<String> {
        rec.synced_lyrics
            .filter(|s| !s.trim().is_empty())
            .or_else(|| rec.plain_lyrics.filter(|s| !s.trim().is_empty()))
    }

    fn get_url(title: &str, artist: &str, album: Option<&str>, duration_ms: i64) -> String {
        let mut params = vec![
            format!("track_name={}", urlencoding::encode(title)),
            format!("artist_name={}", urlencoding::encode(artist)),
        ];
        if let Some(alb) = album.map(str::trim).filter(|s| !s.is_empty()) {
            params.push(format!("album_name={}", urlencoding::encode(alb)));
        }
        if duration_ms > 0 {
            params.push(format!("duration={}", duration_ms / 1000));
        }
        format!("https://lrclib.net/api/get?{}", params.join("&"))
    }

    fn search_url(title: &str, artist: &str) -> String {
        let q = format!("{title} {artist}");
        format!("https://lrclib.net/api/search?q={}", urlencoding::encode(&q))
    }

    fn store_atomic(title: &str, artist: &str, text: &str) {
        let target = Self::cache_file(title, artist);
        if let Some(parent) = target.parent() {
            let _ = fs::create_dir_all(parent);
        }
        let name = target
            .file_name()
            .and_then(|n| n.to_str())
            .unwrap_or("lyrics.lrc");
        let tmp = target.with_file_name(format!("{name}.tmp"));
        if let Ok(mut f) = File::create(&tmp) {
            if f.write_all(text.as_bytes()).is_ok()
                && f.sync_all().is_ok()
                && fs::rename(&tmp, &target).is_err()
            {
                let _ = fs::copy(&tmp, &target);
                let _ = fs::remove_file(&tmp);
            }
        }
    }
}
