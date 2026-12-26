use crate::models::Track;
use crate::storage::Storage;
use serde::{Deserialize, Serialize};
use std::fs::{self, File};
use std::io::Write;
use std::path::{Path, PathBuf};

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SavedOnlineHit {
    pub video_id: String,
    pub title: String,
    #[serde(default)]
    pub artist: String,
    #[serde(default)]
    pub duration_ms: i64,
    #[serde(default)]
    pub thumbnail: Option<String>,
}

fn def_session_version() -> i32 {
    1
}
fn def_neg_one() -> i32 {
    -1
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SavedPlaybackSession {
    #[serde(default = "def_session_version")]
    pub version: i32,
    #[serde(default)]
    pub track: Option<Track>,
    #[serde(default)]
    pub queue: Vec<String>,
    #[serde(default = "def_neg_one")]
    pub queue_index: i32,
    #[serde(default)]
    pub online_queue: Vec<SavedOnlineHit>,
    #[serde(default = "def_neg_one")]
    pub online_index: i32,
    #[serde(default)]
    pub online_list_name: Option<String>,
    #[serde(default)]
    pub position_ms: i64,
    #[serde(default)]
    pub duration_ms: i64,
    #[serde(default)]
    pub saved_at: i64,
}

impl Default for SavedPlaybackSession {
    fn default() -> Self {
        Self {
            version: 1,
            track: None,
            queue: Vec::new(),
            queue_index: -1,
            online_queue: Vec::new(),
            online_index: -1,
            online_list_name: None,
            position_ms: 0,
            duration_ms: 0,
            saved_at: 0,
        }
    }
}

pub struct PlaybackSessionStore;

impl PlaybackSessionStore {
    pub fn default_file() -> PathBuf {
        Storage::data_dir().join("playback-session.json")
    }

    pub fn save(session: &SavedPlaybackSession, target: &Path) -> std::io::Result<()> {
        if session.track.is_none() {
            return Ok(());
        }
        if let Some(parent) = target.parent() {
            fs::create_dir_all(parent)?;
        }
        let encoded = serde_json::to_string(session)
            .map_err(|e| std::io::Error::new(std::io::ErrorKind::InvalidData, e))?;
        let name = target
            .file_name()
            .and_then(|n| n.to_str())
            .unwrap_or("playback-session.json");
        let tmp = target.with_file_name(format!("{name}.tmp"));
        {
            let mut f = File::create(&tmp)?;
            f.write_all(encoded.as_bytes())?;
            f.sync_all()?;
        }
        if fs::rename(&tmp, target).is_err() {
            let _ = fs::copy(&tmp, target)?;
            let _ = fs::remove_file(&tmp);
        }
        Ok(())
    }

    pub fn save_default(session: &SavedPlaybackSession) -> std::io::Result<()> {
        Self::save(session, &Self::default_file())
    }

    pub fn load(target: &Path) -> Option<SavedPlaybackSession> {
        if !target.is_file() {
            return None;
        }
        let text = fs::read_to_string(target).ok()?;
        if text.trim().is_empty() {
            return None;
        }
        let parsed = serde_json::from_str::<SavedPlaybackSession>(&text).ok()?;
        if parsed.track.is_none() {
            None
        } else {
            Some(parsed)
        }
    }

    pub fn load_default() -> Option<SavedPlaybackSession> {
        Self::load(&Self::default_file())
    }

    pub fn clear(target: &Path) {
        let _ = fs::remove_file(target);
    }

    pub fn clear_default() {
        Self::clear(&Self::default_file());
    }
}
