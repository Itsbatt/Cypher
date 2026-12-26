use crate::models::Track;
use crate::storage::Storage;
use lofty::prelude::*;
use lofty::probe::Probe;
use rayon::prelude::*;
use sha1::{Digest, Sha1};
use std::fs;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicUsize, Ordering};
use std::time::UNIX_EPOCH;
use walkdir::WalkDir;

const SUPPORTED_EXTS: &[&str] = &["mp3", "m4a", "aac", "flac", "ogg", "opus", "wav"];

pub struct Scanner;

impl Scanner {
    pub fn artwork_dir() -> PathBuf {
        let dir = Storage::data_dir().join("artwork");
        let _ = fs::create_dir_all(&dir);
        dir
    }

    pub fn scan<F>(folder: &Path, on_progress: F) -> Vec<Track>
    where
        F: Fn(usize) + Sync,
    {
        if !folder.is_dir() {
            return Vec::new();
        }
        let files: Vec<PathBuf> = WalkDir::new(folder)
            .into_iter()
            .filter_entry(|e| {
                e.depth() == 0
                    || !e
                        .file_name()
                        .to_str()
                        .map(|n| n.starts_with('.'))
                        .unwrap_or(false)
            })
            .filter_map(|e| e.ok())
            .filter(|e| e.file_type().is_file())
            .filter(|e| {
                e.path()
                    .extension()
                    .and_then(|ext| ext.to_str())
                    .map(|ext| SUPPORTED_EXTS.contains(&ext.to_lowercase().as_str()))
                    .unwrap_or(false)
            })
            .map(|e| e.into_path())
            .collect();

        if files.is_empty() {
            on_progress(0);
            return Vec::new();
        }

        let found = AtomicUsize::new(0);
        let tracks: Vec<Track> = files
            .par_iter()
            .filter_map(|file| {
                let track = Self::read(file);
                if track.is_some() {
                    let count = found.fetch_add(1, Ordering::Relaxed) + 1;
                    if count % 25 == 0 {
                        on_progress(count);
                    }
                }
                track
            })
            .collect();

        on_progress(tracks.len());
        tracks
    }

    pub fn read(file: &Path) -> Option<Track> {
        if !file.is_file() {
            return None;
        }
        let abs = fs::canonicalize(file).unwrap_or_else(|_| file.to_path_buf());
        let path_str = abs
            .to_string_lossy()
            .trim_start_matches(r"\\?\")
            .to_string();

        let fallback_title = file
            .file_stem()
            .and_then(|s| s.to_str())
            .unwrap_or("Sin título")
            .to_string();

        let modified_ms = fs::metadata(file)
            .ok()
            .and_then(|m| m.modified().ok())
            .and_then(|t| t.duration_since(UNIX_EPOCH).ok())
            .map(|d| d.as_millis() as i64)
            .unwrap_or(0);

        let probed = Probe::open(file).ok()?.read().ok();
        let (title, artist, album, duration_ms, artwork) = if let Some(tagged) = probed {
            let tag = tagged.primary_tag().or_else(|| tagged.first_tag());
            let title = tag
                .and_then(|t| t.title())
                .map(|s| s.into_owned())
                .filter(|s| !s.trim().is_empty())
                .unwrap_or(fallback_title);
            let artist = tag
                .and_then(|t| t.artist())
                .map(|s| s.into_owned())
                .filter(|s| !s.trim().is_empty())
                .unwrap_or_else(|| "Artista desconocido".to_string());
            let album = tag
                .and_then(|t| t.album())
                .map(|s| s.into_owned())
                .unwrap_or_default();
            let duration_ms = tagged.properties().duration().as_millis() as i64;
            let artwork = tag
                .and_then(|t| t.pictures().first())
                .and_then(|pic| Self::store_artwork(pic.data()));
            (title, artist, album, duration_ms, artwork)
        } else {
            (
                fallback_title,
                "Artista desconocido".to_string(),
                String::new(),
                0,
                None,
            )
        };

        Some(Track {
            id: Self::stable_id(&path_str),
            title,
            artist,
            album,
            duration_ms,
            path: path_str,
            artwork,
            added_at: modified_ms,
            updated_at: modified_ms,
        })
    }

    pub fn store_artwork(bytes: &[u8]) -> Option<String> {
        if bytes.is_empty() {
            return None;
        }
        let hash = Self::sha1_hex(bytes);
        let short = &hash[..24.min(hash.len())];
        let target = Self::artwork_dir().join(format!("{short}.img"));
        if !target.exists() {
            fs::write(&target, bytes).ok()?;
        }
        Some(target.to_string_lossy().to_string())
    }

    pub fn stable_id(seed: &str) -> String {
        let h = Self::sha1_hex(seed.as_bytes());
        h[..24.min(h.len())].to_string()
    }

    pub fn sha1_hex(bytes: &[u8]) -> String {
        let mut hasher = Sha1::new();
        hasher.update(bytes);
        hex::encode(hasher.finalize())
    }
}
