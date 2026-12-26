use crate::shared::ThemePaletteMath;
use serde::{Deserialize, Serialize};
use std::collections::{HashMap, HashSet};

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Track {
    pub id: String,
    pub title: String,
    pub artist: String,
    #[serde(default)]
    pub album: String,
    #[serde(default)]
    pub duration_ms: i64,
    pub path: String,
    #[serde(default)]
    pub artwork: Option<String>,
    #[serde(default)]
    pub added_at: i64,
    #[serde(default)]
    pub updated_at: i64,
}

fn default_origin_local() -> String {
    "LOCAL".to_string()
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Playlist {
    pub id: String,
    pub name: String,
    #[serde(default)]
    pub description: String,
    #[serde(default)]
    pub track_ids: Vec<String>,
    #[serde(default)]
    pub created_at: i64,
    #[serde(default)]
    pub updated_at: i64,
    #[serde(default)]
    pub artwork: Option<String>,
    #[serde(default = "default_origin_local")]
    pub origin: String,
    #[serde(default)]
    pub source_url: Option<String>,
}

fn default_source_youtube() -> String {
    "YOUTUBE".to_string()
}

fn default_true() -> bool {
    true
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct RemoteTrack {
    pub id: String,
    #[serde(default)]
    pub video_id: String,
    #[serde(default)]
    pub title: String,
    #[serde(default)]
    pub artist: String,
    #[serde(default)]
    pub album: String,
    #[serde(default)]
    pub duration_ms: i64,
    #[serde(default)]
    pub artwork_url: Option<String>,
    #[serde(default = "default_source_youtube")]
    pub source: String,
    #[serde(default = "default_true")]
    pub available: bool,
    #[serde(default)]
    pub isrc: Option<String>,
    #[serde(default)]
    pub confidence: Option<String>,
    #[serde(default)]
    pub matched_track_id: Option<String>,
    #[serde(default)]
    pub updated_at: i64,
}

impl RemoteTrack {
    pub fn video_key(&self) -> String {
        if !self.video_id.is_empty() {
            return self.video_id.clone();
        }
        let stripped = self
            .id
            .strip_prefix("yt_")
            .or_else(|| self.id.strip_prefix("yt:"))
            .unwrap_or(&self.id);
        if let Some((_, after)) = stripped.split_once("yt_") {
            after.to_string()
        } else {
            stripped.to_string()
        }
    }
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct LyricDoc {
    pub track_id: String,
    pub lrc: String,
    #[serde(default = "default_origin_local")]
    pub source: String,
    #[serde(default)]
    pub synced: bool,
    #[serde(default)]
    pub language: Option<String>,
    #[serde(default)]
    pub provider_id: Option<String>,
    #[serde(default)]
    pub source_url: Option<String>,
    #[serde(default)]
    pub fetched_at: i64,
    #[serde(default)]
    pub confidence: Option<f64>,
    #[serde(default)]
    pub updated_at: i64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct DailyStat {
    pub day: String,
    pub track_id: String,
    #[serde(default)]
    pub listen_duration_ms: i64,
    #[serde(default)]
    pub play_count: i32,
    #[serde(default)]
    pub title: String,
    #[serde(default)]
    pub artist: String,
    #[serde(default)]
    pub album: String,
    #[serde(default)]
    pub artwork_url: Option<String>,
    #[serde(default)]
    pub last_listened_at: i64,
}

fn default_display_name() -> String {
    "Cypher".to_string()
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Profile {
    #[serde(default = "default_display_name")]
    pub display_name: String,
    #[serde(default)]
    pub avatar_color: i64,
    #[serde(default)]
    pub avatar_path: Option<String>,
}

impl Default for Profile {
    fn default() -> Self {
        Self {
            display_name: default_display_name(),
            avatar_color: 0,
            avatar_path: None,
        }
    }
}

/// An accent is always opaque.
pub fn normalize_accent(value: i64) -> i64 {
    let mut color = (value as u64) & 0xFFFF_FFFF;
    if ((color >> 24) & 0xFF) == 0 {
        color |= 0xFF00_0000;
    }
    color as i64
}

fn def_bg() -> i64 {
    0xFF26_1B26
}
fn def_surface() -> i64 {
    0xFF32_2332
}
fn def_card() -> i64 {
    0xFF41_3041
}
fn def_pill() -> i64 {
    0xFF4B_3A4B
}
fn def_border() -> i64 {
    0xFF5D_4A5E
}
fn def_sep() -> i64 {
    0xFF3A_2C3A
}
fn def_text_p() -> i64 {
    0xFFED_E7ED
}
fn def_text_s() -> i64 {
    0xFFB8_A9B8
}
fn def_text_t() -> i64 {
    0xFF9E_8B9C
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ThemeColors {
    #[serde(default = "def_bg")]
    pub background: i64,
    #[serde(default = "def_surface")]
    pub surface: i64,
    #[serde(default = "def_card")]
    pub card: i64,
    #[serde(default = "def_pill")]
    pub pill: i64,
    #[serde(default = "def_border")]
    pub border: i64,
    #[serde(default = "def_sep")]
    pub separator: i64,
    #[serde(default = "def_text_p")]
    pub text_primary: i64,
    #[serde(default = "def_text_s")]
    pub text_secondary: i64,
    #[serde(default = "def_text_t")]
    pub text_tertiary: i64,
}

impl Default for ThemeColors {
    fn default() -> Self {
        Self {
            background: def_bg(),
            surface: def_surface(),
            card: def_card(),
            pill: def_pill(),
            border: def_border(),
            separator: def_sep(),
            text_primary: def_text_p(),
            text_secondary: def_text_s(),
            text_tertiary: def_text_t(),
        }
    }
}

impl ThemeColors {
    pub fn from_accent(accent_argb: i64) -> Self {
        let derived = ThemePaletteMath::derive_from_accent(accent_argb);
        Self {
            background: derived.background,
            surface: derived.surface,
            card: derived.card,
            pill: derived.pill,
            border: derived.border,
            separator: derived.separator,
            text_primary: derived.text_primary,
            text_secondary: derived.text_secondary,
            text_tertiary: derived.text_tertiary,
        }
    }
}

fn def_accent() -> i64 {
    0xFF9D_7BB0
}
fn def_volume() -> f32 {
    0.8
}
fn def_library_start() -> String {
    "CANCIONES".to_string()
}
fn def_repeat() -> String {
    "OFF".to_string()
}
fn def_bg_mode() -> String {
    "ORIGINAL".to_string()
}
fn def_bg_blur() -> i32 {
    18
}
fn def_bg_dim() -> f32 {
    0.42
}
fn def_bg_opacity() -> f32 {
    0.9
}
fn def_bg_fit() -> String {
    "CROP".to_string()
}
fn def_surface_style() -> String {
    "OLED".to_string()
}
fn def_corner_radius() -> i32 {
    20
}
fn def_ambient_glow() -> f32 {
    0.85
}
fn def_glass_tint() -> f32 {
    0.05
}
fn def_card_style() -> String {
    "ELEVATED".to_string()
}
fn def_density() -> String {
    "COMFORTABLE".to_string()
}
fn def_player_style() -> String {
    "FLOATING".to_string()
}
fn def_lyrics_size() -> String {
    "M".to_string()
}
fn def_lyrics_align() -> String {
    "START".to_string()
}
fn def_lyrics_inactive() -> f32 {
    0.45
}
fn def_lyrics_color() -> String {
    "ARTWORK".to_string()
}
fn def_lyrics_color_custom() -> i64 {
    0xFFD8_BEE0
}
fn def_lyrics_animation() -> String {
    "KARAOKE".to_string()
}
fn def_lyrics_shader() -> String {
    "AURORA".to_string()
}
fn def_lyrics_spacing() -> String {
    "NORMAL".to_string()
}
fn def_crossfade() -> i32 {
    3
}
fn def_eq_preset() -> String {
    "FLAT".to_string()
}
fn def_eq_gains() -> Vec<f32> {
    vec![0.0; 10]
}
fn def_connect_port() -> i32 {
    8484
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Preferences {
    #[serde(default = "def_accent")]
    pub accent: i64,
    #[serde(default)]
    pub colors: ThemeColors,
    #[serde(default)]
    pub reduce_motion: bool,
    #[serde(default = "def_volume")]
    pub volume: f32,
    #[serde(default = "def_library_start")]
    pub library_start: String,
    #[serde(default)]
    pub shuffle: bool,
    #[serde(default = "def_repeat")]
    pub repeat: String,
    #[serde(default)]
    pub yt_dlp_path: Option<String>,
    #[serde(default = "def_bg_mode")]
    pub background_mode: String,
    #[serde(default)]
    pub background_image: Option<String>,
    #[serde(default = "def_bg_blur")]
    pub background_blur: i32,
    #[serde(default = "def_bg_dim")]
    pub background_dim: f32,
    #[serde(default = "def_bg_opacity")]
    pub background_opacity: f32,
    #[serde(default = "def_bg_fit")]
    pub background_fit: String,
    #[serde(default = "def_surface_style")]
    pub surface_style: String,
    #[serde(default = "default_true")]
    pub borders: bool,
    #[serde(default = "def_corner_radius")]
    pub corner_radius: i32,
    #[serde(default = "def_ambient_glow")]
    pub ambient_glow: f32,
    #[serde(default = "def_glass_tint")]
    pub glass_tint: f32,
    #[serde(default = "def_card_style")]
    pub card_style: String,
    #[serde(default = "def_density")]
    pub density: String,
    #[serde(default = "default_true")]
    pub show_right_panel: bool,
    #[serde(default = "default_true")]
    pub show_library_rail: bool,
    #[serde(default = "def_player_style")]
    pub player_style: String,
    #[serde(default = "default_true")]
    pub animations: bool,
    #[serde(default = "def_lyrics_size")]
    pub lyrics_size: String,
    #[serde(default = "def_lyrics_align")]
    pub lyrics_align: String,
    #[serde(default = "def_lyrics_inactive")]
    pub lyrics_inactive_opacity: f32,
    #[serde(default = "def_lyrics_color")]
    pub lyrics_color: String,
    #[serde(default = "def_lyrics_color_custom")]
    pub lyrics_color_custom: i64,
    #[serde(default = "default_true")]
    pub lyrics_auto_fetch: bool,
    #[serde(default = "def_lyrics_animation")]
    pub lyrics_animation: String,
    #[serde(default = "def_lyrics_shader")]
    pub lyrics_shader: String,
    #[serde(default = "def_lyrics_spacing")]
    pub lyrics_line_spacing: String,
    #[serde(default = "default_true")]
    pub discord_rpc: bool,
    #[serde(default)]
    pub discord_client_id: Option<String>,
    #[serde(default = "default_true")]
    pub minimize_to_tray: bool,
    #[serde(default = "default_true")]
    pub global_hotkeys: bool,
    #[serde(default = "default_true")]
    pub normalize_volume: bool,
    #[serde(default = "def_crossfade")]
    pub crossfade_seconds: i32,
    #[serde(default = "default_true")]
    pub replay_gain: bool,
    #[serde(default)]
    pub equalizer_enabled: bool,
    #[serde(default = "def_eq_preset")]
    pub equalizer_preset: String,
    #[serde(default = "def_eq_gains")]
    pub equalizer_gains: Vec<f32>,
    #[serde(default)]
    pub bass_boost: f32,
    #[serde(default = "default_true")]
    pub tray_volume_scroll: bool,
    #[serde(default = "def_connect_port")]
    pub connect_server_port: i32,
    #[serde(default = "default_true")]
    pub autoplay: bool,
}

impl Default for Preferences {
    fn default() -> Self {
        Self {
            accent: def_accent(),
            colors: ThemeColors::default(),
            reduce_motion: false,
            volume: def_volume(),
            library_start: def_library_start(),
            shuffle: false,
            repeat: def_repeat(),
            yt_dlp_path: None,
            background_mode: def_bg_mode(),
            background_image: None,
            background_blur: def_bg_blur(),
            background_dim: def_bg_dim(),
            background_opacity: def_bg_opacity(),
            background_fit: def_bg_fit(),
            surface_style: def_surface_style(),
            borders: true,
            corner_radius: def_corner_radius(),
            ambient_glow: def_ambient_glow(),
            glass_tint: def_glass_tint(),
            card_style: def_card_style(),
            density: def_density(),
            show_right_panel: true,
            show_library_rail: true,
            player_style: def_player_style(),
            animations: true,
            lyrics_size: def_lyrics_size(),
            lyrics_align: def_lyrics_align(),
            lyrics_inactive_opacity: def_lyrics_inactive(),
            lyrics_color: def_lyrics_color(),
            lyrics_color_custom: def_lyrics_color_custom(),
            lyrics_auto_fetch: true,
            lyrics_animation: def_lyrics_animation(),
            lyrics_shader: def_lyrics_shader(),
            lyrics_line_spacing: def_lyrics_spacing(),
            discord_rpc: true,
            discord_client_id: None,
            minimize_to_tray: true,
            global_hotkeys: true,
            normalize_volume: true,
            crossfade_seconds: def_crossfade(),
            replay_gain: true,
            equalizer_enabled: false,
            equalizer_preset: def_eq_preset(),
            equalizer_gains: def_eq_gains(),
            bass_boost: 0.0,
            tray_volume_scroll: true,
            connect_server_port: def_connect_port(),
            autoplay: true,
        }
    }
}

fn def_kind_query() -> String {
    "QUERY".to_string()
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct RecentSearch {
    pub key: String,
    #[serde(default)]
    pub query: String,
    pub title: String,
    #[serde(default)]
    pub subtitle: String,
    #[serde(default = "def_kind_query")]
    pub kind: String,
    #[serde(default)]
    pub target_id: Option<String>,
    #[serde(default)]
    pub artwork: Option<String>,
    #[serde(default)]
    pub at: i64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct HomeSectionPref {
    pub id: String,
    #[serde(default = "default_true")]
    pub enabled: bool,
}

pub fn default_home_sections() -> Vec<HomeSectionPref> {
    vec![
        HomeSectionPref { id: "CONTINUE".into(), enabled: true },
        HomeSectionPref { id: "RECENT_PLAYLISTS".into(), enabled: true },
        HomeSectionPref { id: "FAVORITES".into(), enabled: true },
        HomeSectionPref { id: "RECOMMENDATIONS".into(), enabled: true },
        HomeSectionPref { id: "ARTISTS".into(), enabled: true },
        HomeSectionPref { id: "RECENT".into(), enabled: true },
    ]
}

fn def_version() -> i32 {
    3
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct LibraryData {
    #[serde(default = "def_version")]
    pub version: i32,
    #[serde(default)]
    pub tracks: Vec<Track>,
    #[serde(default)]
    pub playlists: Vec<Playlist>,
    #[serde(default)]
    pub favorites: Vec<String>,
    #[serde(default)]
    pub stats: Vec<DailyStat>,
    #[serde(default)]
    pub profile: Profile,
    #[serde(default)]
    pub profile_updated_at: i64,
    #[serde(default)]
    pub profile_setup_done: bool,
    #[serde(default)]
    pub preferences: Preferences,
    #[serde(default)]
    pub theme_updated_at: i64,
    #[serde(default)]
    pub recent: Vec<String>,
    #[serde(default)]
    pub recent_searches: Vec<RecentSearch>,
    #[serde(default = "default_home_sections")]
    pub home_sections: Vec<HomeSectionPref>,
    #[serde(default)]
    pub library_folder: Option<String>,
    #[serde(default)]
    pub downloads_folder: Option<String>,
    #[serde(default)]
    pub remote_tracks: Vec<RemoteTrack>,
    #[serde(default)]
    pub lyrics: Vec<LyricDoc>,
    #[serde(default)]
    pub last_scan_at: i64,
}

impl Default for LibraryData {
    fn default() -> Self {
        Self {
            version: def_version(),
            tracks: Vec::new(),
            playlists: Vec::new(),
            favorites: Vec::new(),
            stats: Vec::new(),
            profile: Profile::default(),
            profile_updated_at: 0,
            profile_setup_done: false,
            preferences: Preferences::default(),
            theme_updated_at: 0,
            recent: Vec::new(),
            recent_searches: Vec::new(),
            home_sections: default_home_sections(),
            library_folder: None,
            downloads_folder: None,
            remote_tracks: Vec::new(),
            lyrics: Vec::new(),
            last_scan_at: 0,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct AlbumGroup {
    pub name: String,
    pub artist: String,
    pub tracks: Vec<Track>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ArtistGroup {
    pub name: String,
    pub tracks: Vec<Track>,
}

/// Fast O(1) in-memory index built from a `LibraryData` snapshot.
#[derive(Debug, Default, Clone)]
pub struct LibraryIndex {
    pub track_by_id: HashMap<String, usize>,
    pub playlist_by_id: HashMap<String, usize>,
    pub favorite_set: HashSet<String>,
    pub remote_by_id: HashMap<String, usize>,
    pub lyric_by_track_id: HashMap<String, usize>,
}

impl LibraryIndex {
    pub fn build(data: &LibraryData) -> Self {
        Self {
            track_by_id: data
                .tracks
                .iter()
                .enumerate()
                .map(|(i, t)| (t.id.clone(), i))
                .collect(),
            playlist_by_id: data
                .playlists
                .iter()
                .enumerate()
                .map(|(i, p)| (p.id.clone(), i))
                .collect(),
            favorite_set: data.favorites.iter().cloned().collect(),
            remote_by_id: data
                .remote_tracks
                .iter()
                .enumerate()
                .map(|(i, r)| (r.id.clone(), i))
                .collect(),
            lyric_by_track_id: data
                .lyrics
                .iter()
                .enumerate()
                .map(|(i, l)| (l.track_id.clone(), i))
                .collect(),
        }
    }
}

impl LibraryData {
    pub fn build_index(&self) -> LibraryIndex {
        LibraryIndex::build(self)
    }

    pub fn track(&self, id: &str) -> Option<&Track> {
        self.tracks.iter().find(|t| t.id == id)
    }

    pub fn playlist(&self, id: &str) -> Option<&Playlist> {
        self.playlists.iter().find(|p| p.id == id)
    }

    pub fn is_favorite(&self, id: &str) -> bool {
        self.favorites.iter().any(|f| f == id)
    }

    pub fn remote_track(&self, id: &str) -> Option<&RemoteTrack> {
        self.remote_tracks.iter().find(|r| r.id == id)
    }

    pub fn lyric(&self, id: &str) -> Option<&LyricDoc> {
        self.lyrics.iter().find(|l| l.track_id == id)
    }

    pub fn title_of(&self, id: &str) -> String {
        if let Some(t) = self.track(id) {
            return t.title.clone();
        }
        if let Some(r) = self.remote_track(id) {
            return r.title.clone();
        }
        "Pista desconocida".to_string()
    }

    pub fn artist_of(&self, id: &str) -> String {
        if let Some(t) = self.track(id) {
            return t.artist.clone();
        }
        if let Some(r) = self.remote_track(id) {
            return r.artist.clone();
        }
        String::new()
    }

    pub fn albums(&self) -> Vec<AlbumGroup> {
        let mut grouped: HashMap<String, Vec<Track>> = HashMap::new();
        for t in &self.tracks {
            let key = if t.album.trim().is_empty() {
                "Sin álbum".to_string()
            } else {
                t.album.clone()
            };
            grouped.entry(key).or_default().push(t.clone());
        }
        let mut out: Vec<AlbumGroup> = grouped
            .into_iter()
            .map(|(name, list)| {
                let artist = list.first().map(|t| t.artist.clone()).unwrap_or_default();
                AlbumGroup {
                    name,
                    artist,
                    tracks: list,
                }
            })
            .collect();
        out.sort_by_key(|a| a.name.to_lowercase());
        out
    }

    pub fn artists(&self) -> Vec<ArtistGroup> {
        let mut grouped: HashMap<String, Vec<Track>> = HashMap::new();
        for t in &self.tracks {
            let key = if t.artist.trim().is_empty() {
                "Artista desconocido".to_string()
            } else {
                t.artist.clone()
            };
            grouped.entry(key).or_default().push(t.clone());
        }
        let mut out: Vec<ArtistGroup> = grouped
            .into_iter()
            .map(|(name, list)| ArtistGroup { name, tracks: list })
            .collect();
        out.sort_by_key(|a| a.name.to_lowercase());
        out
    }

    pub fn search(&self, query: &str) -> Vec<&Track> {
        let q = query.trim().to_lowercase();
        if q.is_empty() {
            return self.tracks.iter().collect();
        }
        self.tracks
            .iter()
            .filter(|t| {
                t.title.to_lowercase().contains(&q)
                    || t.artist.to_lowercase().contains(&q)
                    || t.album.to_lowercase().contains(&q)
            })
            .collect()
    }
}
