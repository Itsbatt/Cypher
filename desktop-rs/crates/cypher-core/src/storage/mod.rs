pub mod artwork_store;
pub mod playback_session;

pub use artwork_store::{ArtworkLoad, ArtworkStatus, ArtworkStore, DecodedImage};
pub use playback_session::{PlaybackSessionStore, SavedOnlineHit, SavedPlaybackSession};

use crate::models::LibraryData;
use once_cell::sync::Lazy;
use serde_json::{Map, Value};
use std::fs::{self, File};
use std::io::Write;
use std::path::{Path, PathBuf};
use std::sync::RwLock;
use std::time::{SystemTime, UNIX_EPOCH};

static ROOT_OVERRIDE: Lazy<RwLock<Option<PathBuf>>> = Lazy::new(|| RwLock::new(None));

fn now_millis() -> u128 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis())
        .unwrap_or(0)
}

pub struct Storage;

impl Storage {
    /// Sets a root directory override (for tests). Pass `None` to clear.
    pub fn set_root_override(dir: Option<PathBuf>) {
        if let Ok(mut guard) = ROOT_OVERRIDE.write() {
            *guard = dir;
        }
    }

    pub fn root_override() -> Option<PathBuf> {
        ROOT_OVERRIDE.read().ok().and_then(|g| g.clone())
    }

    pub fn app_dir() -> PathBuf {
        std::env::current_exe()
            .ok()
            .and_then(|p| p.parent().map(|d| d.to_path_buf()))
            .unwrap_or_else(|| std::env::current_dir().unwrap_or_else(|_| PathBuf::from(".")))
    }

    pub fn is_portable() -> bool {
        if std::env::var("CYPHER_PORTABLE")
            .map(|v| v.eq_ignore_ascii_case("true"))
            .unwrap_or(false)
        {
            return true;
        }
        let app = Self::app_dir();
        app.join(".portable").exists()
            || app.join("portable.lock").exists()
            || app.join("data").is_dir()
    }

    pub fn data_dir() -> PathBuf {
        if let Some(override_dir) = Self::root_override() {
            let _ = fs::create_dir_all(&override_dir);
            return override_dir;
        }
        if let Ok(env_dir) = std::env::var("CYPHER_DATA_DIR") {
            let trimmed = env_dir.trim();
            if !trimmed.is_empty() {
                let p = PathBuf::from(trimmed);
                let _ = fs::create_dir_all(&p);
                return p;
            }
        }
        if Self::is_portable() {
            let portable_dir = Self::app_dir().join("data");
            let _ = fs::create_dir_all(&portable_dir);
            return portable_dir;
        }
        let base = std::env::var("APPDATA")
            .ok()
            .filter(|v| !v.trim().is_empty())
            .map(PathBuf::from)
            .or_else(dirs::home_dir)
            .unwrap_or_else(|| PathBuf::from("."));
        let dir = base.join("Cypher Desktop");
        let _ = fs::create_dir_all(&dir);
        dir
    }

    pub fn library_file() -> PathBuf {
        Self::data_dir().join("library.json")
    }

    pub fn load(file: &Path) -> LibraryData {
        if !file.is_file() {
            return LibraryData::default();
        }
        let Ok(raw) = fs::read_to_string(file) else {
            return LibraryData::default();
        };
        let migrated = Self::migrate_to_current(&raw);
        let data = match serde_json::from_str::<LibraryData>(&migrated) {
            Ok(d) => d,
            Err(err) => {
                eprintln!(
                    "Storage::load failed to parse {}: {}",
                    file.display(),
                    err
                );
                if let Some(parent) = file.parent() {
                    let bak = parent.join(format!("library-corrupt-{}.json.bak", now_millis()));
                    let _ = fs::copy(file, bak);
                }
                return LibraryData::default();
            }
        };
        if migrated != raw {
            if let Some(parent) = file.parent() {
                let bak = parent.join(format!("library-v2-{}.json.bak", now_millis()));
                let _ = fs::write(bak, &raw);
            }
            let _ = Self::save(&data, file);
        }
        data
    }

    pub fn load_default() -> LibraryData {
        Self::load(&Self::library_file())
    }

    pub fn save(data: &LibraryData, file: &Path) -> std::io::Result<()> {
        if let Some(parent) = file.parent() {
            fs::create_dir_all(parent)?;
        }
        let encoded = serde_json::to_string_pretty(data)
            .map_err(|e| std::io::Error::new(std::io::ErrorKind::InvalidData, e))?;

        if file.is_file() {
            let prev_size = fs::metadata(file).map(|m| m.len()).unwrap_or(0);
            if prev_size > 10_000 && (encoded.len() as u64) < prev_size / 4 {
                if let Some(parent) = file.parent() {
                    let _ = fs::copy(file, parent.join("library-prev.json.bak"));
                }
            }
        }

        let file_name = file
            .file_name()
            .and_then(|n| n.to_str())
            .unwrap_or("library.json");
        let tmp = file.with_file_name(format!("{file_name}.tmp"));
        {
            let mut f = File::create(&tmp)?;
            f.write_all(encoded.as_bytes())?;
            f.sync_all()?;
        }
        if fs::rename(&tmp, file).is_err() {
            // On Windows, rename fails if target exists in some environments; replace safely.
            let _ = fs::copy(&tmp, file)?;
            let _ = fs::remove_file(&tmp);
        }
        Ok(())
    }

    pub fn save_default(data: &LibraryData) -> std::io::Result<()> {
        Self::save(data, &Self::library_file())
    }

    pub fn backup(tag: &str) -> Option<PathBuf> {
        let src = Self::library_file();
        if !src.is_file() {
            return None;
        }
        let target = Self::data_dir().join(format!("library-{tag}-{}.json.bak", now_millis()));
        fs::copy(src, &target).ok()?;
        Some(target)
    }

    /// v2 → v3 migration matching `Storage.kt::migrateToCurrent`.
    pub fn migrate_to_current(raw: &str) -> String {
        let Ok(Value::Object(mut root)) = serde_json::from_str::<Value>(raw) else {
            return raw.to_string();
        };
        let version = root
            .get("version")
            .and_then(|v| v.as_i64())
            .unwrap_or(2);
        if version >= 3 {
            return raw.to_string();
        }

        let cloud = root
            .get("cloudTracks")
            .and_then(|v| v.as_array())
            .cloned()
            .unwrap_or_default();
        let mut remote = root
            .get("remoteTracks")
            .and_then(|v| v.as_array())
            .cloned()
            .unwrap_or_default();

        for element in cloud {
            let Some(item) = element.as_object() else {
                continue;
            };
            let Some(id) = item.get("id").and_then(|v| v.as_str()) else {
                continue;
            };
            let source_type = item
                .get("sourceType")
                .and_then(|v| v.as_str())
                .unwrap_or("YOUTUBE");
            let from_id = id.strip_prefix("yt_").unwrap_or(id);
            let from_url = item
                .get("streamUrl")
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .split_once("v=")
                .map(|(_, after)| after.chars().take(11).collect::<String>())
                .unwrap_or_default();
            let video_id = if from_id.len() == 11 {
                from_id.to_string()
            } else if from_url.len() == 11 {
                from_url
            } else {
                String::new()
            };
            if source_type != "YOUTUBE" || video_id.len() != 11 {
                continue;
            }
            let already = remote.iter().any(|r| {
                r.as_object()
                    .and_then(|o| o.get("id"))
                    .and_then(|v| v.as_str())
                    == Some(id)
            });
            if already {
                continue;
            }
            let mut obj = Map::new();
            obj.insert("id".into(), Value::String(id.to_string()));
            obj.insert("videoId".into(), Value::String(video_id));
            obj.insert(
                "title".into(),
                Value::String(
                    item.get("title")
                        .and_then(|v| v.as_str())
                        .unwrap_or("")
                        .to_string(),
                ),
            );
            obj.insert(
                "artist".into(),
                Value::String(
                    item.get("artist")
                        .and_then(|v| v.as_str())
                        .unwrap_or("")
                        .to_string(),
                ),
            );
            obj.insert(
                "album".into(),
                Value::String(
                    item.get("album")
                        .and_then(|v| v.as_str())
                        .unwrap_or("")
                        .to_string(),
                ),
            );
            obj.insert(
                "durationMs".into(),
                Value::from(item.get("durationMs").and_then(|v| v.as_i64()).unwrap_or(0)),
            );
            if let Some(art) = item
                .get("artworkUrl")
                .and_then(|v| v.as_str())
                .filter(|s| !s.trim().is_empty())
            {
                obj.insert("artworkUrl".into(), Value::String(art.to_string()));
            }
            obj.insert("source".into(), Value::String("YOUTUBE".into()));
            obj.insert("available".into(), Value::Bool(true));
            obj.insert(
                "updatedAt".into(),
                Value::from(item.get("updatedAt").and_then(|v| v.as_i64()).unwrap_or(0)),
            );
            remote.push(Value::Object(obj));
        }

        root.remove("cloudTracks");
        root.remove("outbox");
        root.remove("sync");
        root.remove("remoteThemeJson");
        root.insert("remoteTracks".into(), Value::Array(remote));
        root.insert("version".into(), Value::from(3));
        serde_json::to_string(&Value::Object(root)).unwrap_or_else(|_| raw.to_string())
    }
}
