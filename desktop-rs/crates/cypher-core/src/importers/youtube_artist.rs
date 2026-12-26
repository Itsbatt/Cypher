use crate::importers::youtube_music::MusicHit;
use once_cell::sync::Lazy;
use serde_json::{json, Value};
use std::collections::HashSet;
use std::time::Duration;

const SEARCH_URL: &str = "https://music.youtube.com/youtubei/v1/search?prettyPrint=false";
const BROWSE_URL: &str = "https://music.youtube.com/youtubei/v1/browse?prettyPrint=false";

static HTTP: Lazy<reqwest::Client> = Lazy::new(|| {
    reqwest::Client::builder()
        .connect_timeout(Duration::from_secs(10))
        .timeout(Duration::from_secs(15))
        .user_agent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36")
        .build()
        .expect("innertube http")
});

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct YouTubeArtistHit {
    pub browse_id: String,
    pub name: String,
    pub subtitle: String,
    pub thumbnail_url: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct YouTubeArtistRelease {
    pub browse_id: String,
    pub title: String,
    pub subtitle: String,
    pub thumbnail_url: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct YouTubeAlbumDetail {
    pub browse_id: String,
    pub title: String,
    pub artist: String,
    pub subtitle: String,
    pub thumbnail_url: Option<String>,
    pub tracks: Vec<MusicHit>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct YouTubeArtistProfile {
    pub browse_id: String,
    pub name: String,
    pub subscribers: Option<String>,
    pub monthly_listeners: Option<String>,
    pub description: Option<String>,
    pub thumbnail_url: Option<String>,
    pub top_songs: Vec<MusicHit>,
    pub albums: Vec<YouTubeArtistRelease>,
    pub singles: Vec<YouTubeArtistRelease>,
    pub related_artists: Vec<YouTubeArtistHit>,
}

pub struct YouTubeArtistClient;

impl YouTubeArtistClient {
    fn client_context() -> Value {
        json!({
            "client": {
                "clientName": "WEB_REMIX",
                "clientVersion": "1.20240401.01.00",
                "hl": "es",
                "gl": "ES"
            }
        })
    }

    async fn post_json(url: &str, body: Value) -> Option<Value> {
        let resp = HTTP
            .post(url)
            .header("Content-Type", "application/json")
            .header("Origin", "https://music.youtube.com")
            .header("Referer", "https://music.youtube.com/")
            .json(&body)
            .send()
            .await
            .ok()?;
        if !resp.status().is_success() {
            return None;
        }
        resp.json::<Value>().await.ok()
    }

    pub async fn search_artists(query: &str, limit: usize) -> Vec<YouTubeArtistHit> {
        let clean = query.trim();
        if clean.len() < 2 {
            return Vec::new();
        }
        let body = json!({
            "context": Self::client_context(),
            "params": "EgWKAQIgAWoSEAUQChAEEAMQCRAQEBUQDhAR",
            "query": clean
        });
        let Some(root) = Self::post_json(SEARCH_URL, body).await else {
            return Vec::new();
        };
        let mut results = Vec::new();
        collect_artist_hits(&root, &mut results);
        let mut seen = HashSet::new();
        results
            .into_iter()
            .filter(|a| seen.insert(a.browse_id.clone()))
            .take(limit)
            .collect()
    }

    pub async fn fetch_profile(
        artist_name: &str,
        browse_id_hint: Option<&str>,
    ) -> Option<YouTubeArtistProfile> {
        let resolved_id = match browse_id_hint.filter(|id| id.starts_with("UC")) {
            Some(id) => id.to_string(),
            None => Self::search_artists(artist_name, 3)
                .await
                .into_iter()
                .next()?
                .browse_id,
        };
        let body = json!({
            "context": Self::client_context(),
            "browseId": resolved_id
        });
        let root = Self::post_json(BROWSE_URL, body).await?;
        parse_artist_profile(&resolved_id, artist_name, &root)
    }

    pub async fn fetch_album(
        browse_id: &str,
        fallback_title: &str,
        fallback_artist: &str,
        fallback_thumb: Option<&str>,
    ) -> Option<YouTubeAlbumDetail> {
        if browse_id.trim().is_empty() {
            return None;
        }
        let body = json!({
            "context": Self::client_context(),
            "browseId": browse_id
        });
        let root = Self::post_json(BROWSE_URL, body).await?;
        Some(parse_album_detail(
            browse_id,
            fallback_title,
            fallback_artist,
            fallback_thumb,
            &root,
        ))
    }
}

fn runs_text(val: &Value) -> String {
    if let Some(s) = val.get("simpleText").and_then(|v| v.as_str()) {
        return s.to_string();
    }
    val.get("runs")
        .and_then(|v| v.as_array())
        .map(|arr| {
            arr.iter()
                .filter_map(|r| r.get("text").and_then(|t| t.as_str()))
                .collect::<String>()
        })
        .unwrap_or_default()
}

fn last_thumb_url(val: &Value) -> Option<String> {
    let arr = val
        .get("musicThumbnailRenderer")
        .and_then(|m| m.get("thumbnail"))
        .and_then(|t| t.get("thumbnails"))
        .or_else(|| val.get("thumbnails"))
        .and_then(|v| v.as_array())?;
    arr.last()
        .and_then(|t| t.get("url"))
        .and_then(|v| v.as_str())
        .map(String::from)
}

fn parse_duration_ms(text: &str) -> i64 {
    let parts: Vec<i64> = text
        .trim()
        .split(':')
        .filter_map(|p| p.parse::<i64>().ok())
        .collect();
    match parts.as_slice() {
        [m, s] => (m * 60 + s) * 1000,
        [h, m, s] => (h * 3600 + m * 60 + s) * 1000,
        _ => 0,
    }
}

fn collect_artist_hits(val: &Value, out: &mut Vec<YouTubeArtistHit>) {
    match val {
        Value::Object(map) => {
            if let Some(r) = map.get("musicResponsiveListItemRenderer") {
                if let Some(bid) = r
                    .get("navigationEndpoint")
                    .and_then(|n| n.get("browseEndpoint"))
                    .and_then(|b| b.get("browseId"))
                    .and_then(|v| v.as_str())
                    .filter(|id| id.starts_with("UC"))
                {
                    let cols = r.get("flexColumns").and_then(|v| v.as_array());
                    let name = cols
                        .and_then(|c| c.first())
                        .and_then(|c| c.get("musicResponsiveListItemFlexColumnRenderer"))
                        .and_then(|c| c.get("text"))
                        .map(runs_text)
                        .unwrap_or_default();
                    let subtitle = cols
                        .and_then(|c| c.get(1))
                        .and_then(|c| c.get("musicResponsiveListItemFlexColumnRenderer"))
                        .and_then(|c| c.get("text"))
                        .map(runs_text)
                        .unwrap_or_default();
                    let thumb = r.get("thumbnail").and_then(last_thumb_url);
                    if !name.trim().is_empty() {
                        out.push(YouTubeArtistHit {
                            browse_id: bid.to_string(),
                            name,
                            subtitle,
                            thumbnail_url: thumb,
                        });
                    }
                }
            }
            for v in map.values() {
                collect_artist_hits(v, out);
            }
        }
        Value::Array(arr) => {
            for item in arr {
                collect_artist_hits(item, out);
            }
        }
        _ => {}
    }
}

fn parse_artist_profile(
    browse_id: &str,
    fallback_name: &str,
    root: &Value,
) -> Option<YouTubeArtistProfile> {
    let header = root
        .get("header")
        .and_then(|h| h.get("musicImmersiveHeaderRenderer"))
        .or_else(|| {
            root.get("header")
                .and_then(|h| h.get("musicVisualHeaderRenderer"))
        });

    let name = header
        .and_then(|h| h.get("title"))
        .map(runs_text)
        .filter(|s| !s.trim().is_empty())
        .unwrap_or_else(|| fallback_name.to_string());
    let description = header
        .and_then(|h| h.get("description"))
        .map(runs_text)
        .filter(|s| !s.trim().is_empty());
    let monthly_listeners = header
        .and_then(|h| h.get("monthlyListenerCount"))
        .map(runs_text)
        .filter(|s| !s.trim().is_empty());
    let thumbnail_url = header.and_then(|h| h.get("thumbnail")).and_then(last_thumb_url);

    let mut top_songs = Vec::new();
    collect_songs(root, &name, &mut top_songs);

    Some(YouTubeArtistProfile {
        browse_id: browse_id.to_string(),
        name,
        subscribers: None,
        monthly_listeners,
        description,
        thumbnail_url,
        top_songs,
        albums: Vec::new(),
        singles: Vec::new(),
        related_artists: Vec::new(),
    })
}

fn collect_songs(val: &Value, default_artist: &str, out: &mut Vec<MusicHit>) {
    match val {
        Value::Object(map) => {
            if let Some(r) = map.get("musicResponsiveListItemRenderer") {
                let vid = r
                    .get("playlistItemData")
                    .and_then(|p| p.get("videoId"))
                    .and_then(|v| v.as_str())
                    .unwrap_or("");
                if !vid.is_empty() {
                    let cols = r.get("flexColumns").and_then(|v| v.as_array());
                    let title = cols
                        .and_then(|c| c.first())
                        .and_then(|c| c.get("musicResponsiveListItemFlexColumnRenderer"))
                        .and_then(|c| c.get("text"))
                        .map(runs_text)
                        .unwrap_or_default();
                    if !title.is_empty() && !out.iter().any(|h| h.video_id == vid) {
                        let dur = r
                            .get("fixedColumns")
                            .and_then(|v| v.as_array())
                            .and_then(|a| a.first())
                            .and_then(|c| c.get("musicResponsiveListItemFixedColumnRenderer"))
                            .and_then(|c| c.get("text"))
                            .map(runs_text)
                            .map(|t| parse_duration_ms(&t))
                            .unwrap_or(0);
                        out.push(MusicHit {
                            video_id: vid.to_string(),
                            title,
                            artist: default_artist.to_string(),
                            duration_ms: dur,
                            thumbnail: r.get("thumbnail").and_then(last_thumb_url),
                            available: true,
                        });
                    }
                }
            }
            for v in map.values() {
                collect_songs(v, default_artist, out);
            }
        }
        Value::Array(arr) => {
            for item in arr {
                collect_songs(item, default_artist, out);
            }
        }
        _ => {}
    }
}

fn parse_album_detail(
    browse_id: &str,
    fallback_title: &str,
    fallback_artist: &str,
    fallback_thumb: Option<&str>,
    root: &Value,
) -> YouTubeAlbumDetail {
    let mut tracks = Vec::new();
    collect_songs(root, fallback_artist, &mut tracks);
    YouTubeAlbumDetail {
        browse_id: browse_id.to_string(),
        title: if fallback_title.trim().is_empty() {
            "Álbum".into()
        } else {
            fallback_title.to_string()
        },
        artist: fallback_artist.to_string(),
        subtitle: String::new(),
        thumbnail_url: fallback_thumb.map(String::from),
        tracks,
    }
}
