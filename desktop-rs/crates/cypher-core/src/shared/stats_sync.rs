use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ListeningRow {
    pub device: String,
    pub day: String,
    pub track_key: String,
    #[serde(default)]
    pub title: String,
    #[serde(default)]
    pub artist: String,
    #[serde(default)]
    pub album: String,
    #[serde(default)]
    pub artwork_url: Option<String>,
    #[serde(default)]
    pub listen_duration_ms: i64,
    #[serde(default)]
    pub play_count: i32,
    #[serde(default)]
    pub last_listened_at: i64,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct KnownTotals {
    pub listen_duration_ms: i64,
    pub play_count: i32,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Delta {
    pub listen_duration_ms: i64,
    pub play_count: i32,
}

impl Delta {
    pub fn is_empty(&self) -> bool {
        self.listen_duration_ms <= 0 && self.play_count <= 0
    }
}

pub struct StatsSync;

impl StatsSync {
    pub fn key(device: &str, day: &str, track_key: &str) -> String {
        format!("{device}|{day}|{track_key}")
    }

    pub fn delta_for(row: &ListeningRow, known: Option<KnownTotals>) -> Delta {
        let (k_ms, k_plays) = known
            .map(|k| (k.listen_duration_ms, k.play_count))
            .unwrap_or((0, 0));
        Delta {
            listen_duration_ms: (row.listen_duration_ms - k_ms).max(0),
            play_count: (row.play_count - k_plays).max(0),
        }
    }

    pub fn track_key(track_id: &str, title: &str, artist: &str) -> String {
        let id = track_id.trim();
        if let Some(rest) = id.strip_prefix("yt:").or_else(|| id.strip_prefix("yt_")) {
            let video = rest.trim();
            if !video.is_empty() {
                return format!("yt:{video}");
            }
        }
        format!("txt:{}|{}", Self::normalize(title), Self::normalize(artist))
    }

    pub fn normalize(value: &str) -> String {
        let mut builder = String::with_capacity(value.len());
        for ch in value.trim().to_lowercase().chars() {
            if ch.is_alphanumeric() {
                builder.push(ch);
            } else if matches!(ch, ' ' | '-' | '_' | '/') {
                builder.push(' ');
            }
        }
        builder
            .split(' ')
            .filter(|s| !s.is_empty())
            .collect::<Vec<_>>()
            .join(" ")
    }
}
