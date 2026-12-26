use crate::audio::{AudioPlayer, PlaybackState, QueueManager, RepeatMode};
use crate::win32::{DiscordRpc, SmtcBridge};
use crate::youtube_wv::{DownloadManager, WebViewCommand, YouTubeWebViewHost};
use chrono::Local;
use cypher_core::connect::{
    parse_remote_tracks, playback_intent, ConnectBackend, ConnectStatus, MobileHandoffPayload,
    PhoneStatus, PlaybackIntent, RemotePlaylist, RemoteQueueItem,
};
use cypher_core::importers::{
    MusicHit, OAuthTokens, YouTubeMusic, YouTubePlaylistSummary,
};
use cypher_core::lyrics::{LyricLine, Lyrics};
use cypher_core::models::{
    normalize_accent, DailyStat, LibraryData, Playlist, ThemeColors, Track,
};
use cypher_core::shared::{ListeningRow, StatsSync};
use cypher_core::storage::{
    ArtworkStore, PlaybackSessionStore, SavedOnlineHit, SavedPlaybackSession, Storage,
};
use lofty::config::WriteOptions;
use lofty::prelude::*;
use lofty::probe::Probe;
use serde_json::Value;
use std::path::Path;
use std::sync::{Arc, Mutex};
use std::time::{Instant, SystemTime, UNIX_EPOCH};
use uuid::Uuid;

fn now_millis() -> i64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as i64)
        .unwrap_or(0)
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum NavSection {
    Home,
    Library,
    YouTube,
    Downloads,
    Import,
    Wrapped,
    Settings,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum LibraryTab {
    Songs,
    Albums,
    Artists,
    Playlists,
    Favorites,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum ActiveDialog {
    None,
    ProfileSetup,
    AvatarCrop(String),
    ThemeEditor,
    TrackMetadata(String),
    ConnectServer,
    LyricCard,
    CreatePlaylist,
}

pub struct AppStateInner {
    pub data: Arc<LibraryData>,
    pub queue: QueueManager,
    pub online_queue: Vec<MusicHit>,
    pub online_index: Option<usize>,
    pub online_list_name: Option<String>,
    pub active_lyrics: Vec<LyricLine>,
    pub phone_status: Option<PhoneStatus>,
    pub controlling_phone: bool,
    pub mobile_handoff: Option<MobileHandoffPayload>,
    pub oauth_tokens: Option<OAuthTokens>,
    pub oauth_playlists: Vec<YouTubePlaylistSummary>,
    pub yt_search_results: Vec<MusicHit>,
    pub status_message: Option<String>,
    pub dirty: bool,
    pub last_dirty_at: Option<Instant>,
    pub last_stat_tick_at: Option<Instant>,
}

/// Central reactive orchestrator shared between `iced` UI, `ConnectServer`, `SmtcBridge` and audio callbacks.
#[derive(Clone)]
pub struct AppState {
    pub inner: Arc<Mutex<AppStateInner>>,
    pub player: Arc<AudioPlayer>,
    pub smtc: Arc<SmtcBridge>,
    pub discord: Arc<DiscordRpc>,
    pub youtube_wv: Arc<YouTubeWebViewHost>,
    pub downloads: DownloadManager,
}

impl Default for AppState {
    fn default() -> Self {
        Self::new(Storage::load_default())
    }
}

impl AppState {
    pub fn new(data: LibraryData) -> Self {
        let player = Arc::new(AudioPlayer::new());
        player.set_volume(data.preferences.volume);
        player.set_crossfade_seconds(data.preferences.crossfade_seconds as i64);
        player.set_normalize_volume(data.preferences.normalize_volume);
        player.set_replay_gain(data.preferences.replay_gain);
        player.set_equalizer(
            data.preferences.equalizer_enabled,
            &data.preferences.equalizer_gains,
            data.preferences.bass_boost,
        );

        let discord = Arc::new(DiscordRpc::new());
        discord.set_enabled(data.preferences.discord_rpc);
        discord.set_custom_client_id(data.preferences.discord_client_id.clone());

        let mut queue = QueueManager::default();
        queue.set_shuffle(data.preferences.shuffle);
        queue.repeat = RepeatMode::from_str_mode(&data.preferences.repeat);

        let inner = Arc::new(Mutex::new(AppStateInner {
            data: Arc::new(data),
            queue,
            online_queue: Vec::new(),
            online_index: None,
            online_list_name: None,
            active_lyrics: Vec::new(),
            phone_status: None,
            controlling_phone: false,
            mobile_handoff: None,
            oauth_tokens: None,
            oauth_playlists: Vec::new(),
            yt_search_results: Vec::new(),
            status_message: None,
            dirty: false,
            last_dirty_at: None,
            last_stat_tick_at: None,
        }));

        let state = Self {
            inner,
            player,
            smtc: Arc::new(SmtcBridge::new()),
            discord,
            youtube_wv: Arc::new(YouTubeWebViewHost::new()),
            downloads: DownloadManager::new(),
        };

        // Wire local play callback to close auxiliary WebView2 when switching back to local
        let wv = Arc::clone(&state.youtube_wv);
        state.player.set_on_local_play(Some(Arc::new(move || {
            if wv.is_open() {
                wv.close();
            }
        })));

        // Wire end-of-track callback to advance queue automatically
        let state_for_finish = state.clone();
        state.player.set_on_finished(Some(Arc::new(move || {
            state_for_finish.play_next();
        })));

        // Restore last playback session in paused state
        if let Some(session) = PlaybackSessionStore::load_default() {
            if let Some(track) = session.track {
                state
                    .player
                    .restore_preview(track, session.position_ms, session.duration_ms);
                if let Ok(mut g) = state.inner.lock() {
                    if !session.queue.is_empty() {
                        g.queue
                            .set_queue(session.queue, session.queue_index.max(0) as usize);
                    }
                    g.online_queue = session
                        .online_queue
                        .into_iter()
                        .map(|h| MusicHit {
                            video_id: h.video_id,
                            title: h.title,
                            artist: h.artist,
                            duration_ms: h.duration_ms,
                            thumbnail: h.thumbnail,
                            available: true,
                        })
                        .collect();
                    g.online_index = (session.online_index >= 0).then_some(session.online_index as usize);
                    g.online_list_name = session.online_list_name;
                }
            }
        }

        state
    }

    pub fn data_arc(&self) -> Arc<LibraryData> {
        self.inner
            .lock()
            .map(|g| Arc::clone(&g.data))
            .unwrap_or_else(|_| Arc::new(LibraryData::default()))
    }

    pub fn snapshot_data(&self) -> LibraryData {
        (*self.data_arc()).clone()
    }

    pub fn playback_state(&self) -> PlaybackState {
        self.player.state()
    }

    pub fn mark_dirty(&self) {
        if let Ok(mut g) = self.inner.lock() {
            g.dirty = true;
            g.last_dirty_at = Some(Instant::now());
        }
    }

    pub fn flush_if_dirty(&self, force: bool) {
        let should_save = {
            let Ok(mut g) = self.inner.lock() else {
                return;
            };
            if !g.dirty {
                false
            } else if force
                || g.last_dirty_at
                    .map(|t| t.elapsed().as_millis() >= 600)
                    .unwrap_or(true)
            {
                g.dirty = false;
                true
            } else {
                false
            }
        };
        if should_save {
            let data = self.data_arc();
            let _ = Storage::save_default(&data);
        }
    }

    pub fn save_playback_session(&self) {
        let pb = self.player.state();
        let Some(track) = pb.track else {
            return;
        };
        let session = if let Ok(g) = self.inner.lock() {
            SavedPlaybackSession {
                version: 1,
                track: Some(track),
                queue: g.queue.queue.clone(),
                queue_index: g.queue.index.map(|i| i as i32).unwrap_or(-1),
                online_queue: g
                    .online_queue
                    .iter()
                    .map(|h| SavedOnlineHit {
                        video_id: h.video_id.clone(),
                        title: h.title.clone(),
                        artist: h.artist.clone(),
                        duration_ms: h.duration_ms,
                        thumbnail: h.thumbnail.clone(),
                    })
                    .collect(),
                online_index: g.online_index.map(|i| i as i32).unwrap_or(-1),
                online_list_name: g.online_list_name.clone(),
                position_ms: pb.position_ms,
                duration_ms: pb.duration_ms,
                saved_at: now_millis(),
            }
        } else {
            return;
        };
        let _ = PlaybackSessionStore::save_default(&session);
    }

    pub fn set_accent(&self, accent_argb: i64) {
        let norm = normalize_accent(accent_argb);
        if let Ok(mut g) = self.inner.lock() {
            let d = Arc::make_mut(&mut g.data);
            d.preferences.accent = norm;
            d.preferences.colors = ThemeColors::from_accent(norm);
            d.theme_updated_at = now_millis();
            g.dirty = true;
            g.last_dirty_at = Some(Instant::now());
        }
    }

    pub fn set_volume(&self, vol: f32) {
        let clamped = vol.clamp(0.0, 1.0);
        self.player.set_volume(clamped);
        if self.youtube_wv.is_open() {
            self.youtube_wv
                .send(WebViewCommand::SetVolume((clamped * 100.0).round() as u8));
        }
        if let Ok(mut g) = self.inner.lock() {
            Arc::make_mut(&mut g.data).preferences.volume = clamped;
            g.dirty = true;
            g.last_dirty_at = Some(Instant::now());
        }
    }

    pub fn set_equalizer(&self, enabled: bool, preset: String, gains: Vec<f32>, bass_boost: f32) {
        self.player.set_equalizer(enabled, &gains, bass_boost);
        if let Ok(mut g) = self.inner.lock() {
            let d = Arc::make_mut(&mut g.data);
            d.preferences.equalizer_enabled = enabled;
            d.preferences.equalizer_preset = preset;
            d.preferences.equalizer_gains = gains;
            d.preferences.bass_boost = bass_boost.clamp(0.0, 1.0);
            g.dirty = true;
            g.last_dirty_at = Some(Instant::now());
        }
    }

    pub fn toggle_shuffle(&self) {
        if let Ok(mut g) = self.inner.lock() {
            let next = !g.data.preferences.shuffle;
            Arc::make_mut(&mut g.data).preferences.shuffle = next;
            g.queue.set_shuffle(next);
            g.dirty = true;
            g.last_dirty_at = Some(Instant::now());
        }
    }

    pub fn cycle_repeat(&self) {
        if let Ok(mut g) = self.inner.lock() {
            let next = RepeatMode::from_str_mode(&g.data.preferences.repeat).next();
            Arc::make_mut(&mut g.data).preferences.repeat = next.as_str().to_string();
            g.queue.repeat = next;
            g.dirty = true;
            g.last_dirty_at = Some(Instant::now());
        }
    }

    pub fn toggle_favorite(&self, track_id: &str) {
        if let Ok(mut g) = self.inner.lock() {
            let d = Arc::make_mut(&mut g.data);
            if let Some(pos) = d.favorites.iter().position(|id| id == track_id) {
                d.favorites.remove(pos);
            } else {
                d.favorites.push(track_id.to_string());
            }
            g.dirty = true;
            g.last_dirty_at = Some(Instant::now());
        }
    }

    pub fn create_playlist(&self, name: &str, description: &str) -> Playlist {
        let now = now_millis();
        let pl = Playlist {
            id: Uuid::new_v4().to_string(),
            name: name.trim().to_string(),
            description: description.trim().to_string(),
            track_ids: Vec::new(),
            created_at: now,
            updated_at: now,
            artwork: None,
            origin: "LOCAL".into(),
            source_url: None,
        };
        if let Ok(mut g) = self.inner.lock() {
            Arc::make_mut(&mut g.data).playlists.push(pl.clone());
            g.dirty = true;
            g.last_dirty_at = Some(Instant::now());
        }
        pl
    }

    pub fn delete_playlist(&self, playlist_id: &str) {
        if let Ok(mut g) = self.inner.lock() {
            Arc::make_mut(&mut g.data)
                .playlists
                .retain(|p| p.id != playlist_id);
            g.dirty = true;
            g.last_dirty_at = Some(Instant::now());
        }
    }

    pub fn add_track_to_playlist(&self, playlist_id: &str, track_id: &str) {
        if let Ok(mut g) = self.inner.lock() {
            let d = Arc::make_mut(&mut g.data);
            if let Some(pl) = d.playlists.iter_mut().find(|p| p.id == playlist_id) {
                if !pl.track_ids.iter().any(|id| id == track_id) {
                    pl.track_ids.push(track_id.to_string());
                    pl.updated_at = now_millis();
                    g.dirty = true;
                    g.last_dirty_at = Some(Instant::now());
                }
            }
        }
    }

    pub fn play_queue(&self, track_ids: Vec<String>, start_index: usize) {
        let target_id = {
            let Ok(mut g) = self.inner.lock() else {
                return;
            };
            g.online_queue.clear();
            g.online_index = None;
            g.queue.set_queue(track_ids, start_index);
            g.queue.current().map(String::from)
        };
        if let Some(id) = target_id {
            self.play_by_id(&id);
        }
    }

    pub fn play_by_id(&self, id: &str) {
        let (local, remote, stored_lrc) = {
            let Ok(mut g) = self.inner.lock() else {
                return;
            };
            // Record in recent
            {
                let d = Arc::make_mut(&mut g.data);
                d.recent.retain(|r| r != id);
                d.recent.insert(0, id.to_string());
                d.recent.truncate(50);
            }
            g.dirty = true;
            g.last_dirty_at = Some(Instant::now());

            let local = g.data.track(id).cloned();
            let remote = g.data.remote_track(id).cloned();
            let stored_lrc = g.data.lyric(id).map(|l| l.lrc.clone());
            (local, remote, stored_lrc)
        };

        if let Some(track) = local {
            let lyrics = stored_lrc
                .as_deref()
                .map(|l| Lyrics::from_text(Some(l)))
                .filter(|v| !v.is_empty())
                .unwrap_or_else(|| Lyrics::for_track(Some(&track.path)));
            if let Ok(mut g) = self.inner.lock() {
                g.active_lyrics = lyrics;
            }
            self.record_play_start(&track);
            self.player.play(track.clone(), 0);
            let art = ArtworkStore::cached_file(track.artwork.as_deref());
            self.smtc.update(Some(&track), true, art.as_deref());
            self.discord.update(Some(&track), true, 0, track.duration_ms);
        } else if let Some(rem) = remote {
            let vid = rem.video_key();
            if !vid.is_empty() {
                self.play_youtube_hit(MusicHit {
                    video_id: vid,
                    title: rem.title,
                    artist: rem.artist,
                    duration_ms: rem.duration_ms,
                    thumbnail: rem.artwork_url,
                    available: rem.available,
                });
            }
        }
    }

    pub fn play_youtube_hit(&self, hit: MusicHit) {
        let track = Track {
            id: format!("yt:{}", hit.video_id),
            title: hit.title.clone(),
            artist: hit.artist.clone(),
            album: "YouTube Music".into(),
            duration_ms: hit.duration_ms,
            path: format!("embed:{}", hit.video_id),
            artwork: hit.thumbnail.clone(),
            added_at: now_millis(),
            updated_at: now_millis(),
        };
        self.record_play_start(&track);
        self.player.preview(track.clone(), 0, hit.duration_ms);
        self.youtube_wv.open_and_play(&hit.video_id, &hit.title);
        self.smtc.update(Some(&track), true, None);
        self.discord.update(Some(&track), true, 0, hit.duration_ms);
    }

    pub fn fallback_to_youtube(&self, track: &Track) {
        let query = format!("{} {}", track.artist, track.title);
        let ytdlp = self.snapshot_data().preferences.yt_dlp_path;
        let state = self.clone();
        std::thread::spawn(move || {
            if let Ok(hits) = YouTubeMusic::search(&query, 3, ytdlp.as_deref()) {
                if let Some(first) = hits.into_iter().next() {
                    state.play_youtube_hit(first);
                }
            }
        });
    }

    pub fn toggle_playback(&self) {
        if self.youtube_wv.is_open() {
            let playing = self.player.state().playing;
            if playing {
                self.youtube_wv.send(WebViewCommand::Pause);
                self.player.pause();
            } else {
                self.youtube_wv.send(WebViewCommand::Play);
                let pb = self.player.state();
                self.player.external(pb.position_ms, pb.duration_ms, true);
            }
        } else {
            self.player.toggle();
        }
        let pb = self.player.state();
        let art = pb
            .track
            .as_ref()
            .and_then(|t| ArtworkStore::cached_file(t.artwork.as_deref()));
        self.smtc
            .update(pb.track.as_ref(), pb.playing, art.as_deref());
        self.discord
            .update(pb.track.as_ref(), pb.playing, pb.position_ms, pb.duration_ms);
    }

    pub fn set_playing(&self, want_play: bool) {
        let currently_playing = self.player.state().playing;
        if want_play != currently_playing {
            self.toggle_playback();
        }
    }

    pub fn seek(&self, fraction: f32) {
        let clamped = fraction.clamp(0.0, 1.0);
        if self.youtube_wv.is_open() {
            let dur = self.player.state().duration_ms;
            if dur > 0 {
                let secs = (dur as f64 / 1000.0) * clamped as f64;
                self.youtube_wv.send(WebViewCommand::Seek(secs));
            }
        } else {
            self.player.seek(clamped);
        }
    }

    pub fn play_next(&self) {
        let next_online = {
            let Ok(mut g) = self.inner.lock() else {
                return;
            };
            if g.queue.queue.is_empty() && !g.online_queue.is_empty() {
                let cur = g.online_index.unwrap_or(0);
                if cur + 1 < g.online_queue.len() {
                    g.online_index = Some(cur + 1);
                    g.online_queue.get(cur + 1).cloned()
                } else {
                    None
                }
            } else {
                None
            }
        };
        if let Some(hit) = next_online {
            self.play_youtube_hit(hit);
            return;
        }
        let next_local = self.inner.lock().ok().and_then(|mut g| g.queue.next_track());
        if let Some(id) = next_local {
            self.play_by_id(&id);
        }
    }

    pub fn play_previous(&self) {
        let prev_local = self.inner.lock().ok().and_then(|mut g| g.queue.prev_track());
        if let Some(id) = prev_local {
            self.play_by_id(&id);
        }
    }

    pub fn update_track_metadata(
        &self,
        track_id: &str,
        new_title: &str,
        new_artist: &str,
        new_album: &str,
    ) -> Result<(), String> {
        let path_opt = {
            let Ok(mut g) = self.inner.lock() else {
                return Err("Estado bloqueado".into());
            };
            let d = Arc::make_mut(&mut g.data);
            let Some(track) = d.tracks.iter_mut().find(|t| t.id == track_id) else {
                return Err("Pista no encontrada".into());
            };
            track.title = new_title.trim().to_string();
            track.artist = new_artist.trim().to_string();
            track.album = new_album.trim().to_string();
            track.updated_at = now_millis();
            let path_clone = track.path.clone();
            g.dirty = true;
            g.last_dirty_at = Some(Instant::now());
            Some(path_clone)
        };

        if let Some(path_str) = path_opt {
            let path = Path::new(&path_str);
            if path.is_file() {
                if let Ok(mut tagged) = Probe::open(path).and_then(|p| p.read()) {
                    let updated = if let Some(tag) = tagged.primary_tag_mut() {
                        tag.set_title(new_title.trim().to_string());
                        tag.set_artist(new_artist.trim().to_string());
                        tag.set_album(new_album.trim().to_string());
                        true
                    } else if let Some(tag) = tagged.first_tag_mut() {
                        tag.set_title(new_title.trim().to_string());
                        tag.set_artist(new_artist.trim().to_string());
                        tag.set_album(new_album.trim().to_string());
                        true
                    } else {
                        false
                    };
                    if updated {
                        let _ = tagged.save_to_path(path, WriteOptions::default());
                    }
                }
            }
        }
        Ok(())
    }

    pub fn tick_listening_stats(&self) {
        let pb = self.player.state();
        if !pb.playing {
            if let Ok(mut g) = self.inner.lock() {
                g.last_stat_tick_at = None;
            }
            return;
        }
        let Some(track) = pb.track else {
            return;
        };
        if let Ok(mut g) = self.inner.lock() {
            let now = Instant::now();
            if let Some(prev) = g.last_stat_tick_at {
                let delta_ms = prev.elapsed().as_millis() as i64;
                if delta_ms >= 5_000 {
                    g.last_stat_tick_at = Some(now);
                    let day = Local::now().format("%Y-%m-%d").to_string();
                    let d = Arc::make_mut(&mut g.data);
                    if let Some(existing) = d
                        .stats
                        .iter_mut()
                        .find(|s| s.day == day && s.track_id == track.id)
                    {
                        existing.listen_duration_ms += delta_ms;
                        existing.last_listened_at = now_millis();
                    } else {
                        d.stats.push(DailyStat {
                            day,
                            track_id: track.id,
                            listen_duration_ms: delta_ms,
                            play_count: 1,
                            title: track.title,
                            artist: track.artist,
                            album: track.album,
                            artwork_url: track.artwork,
                            last_listened_at: now_millis(),
                        });
                    }
                    g.dirty = true;
                    g.last_dirty_at = Some(now);
                }
            } else {
                g.last_stat_tick_at = Some(now);
            }
        }
    }

    fn record_play_start(&self, track: &Track) {
        let day = Local::now().format("%Y-%m-%d").to_string();
        if let Ok(mut g) = self.inner.lock() {
            let d = Arc::make_mut(&mut g.data);
            if let Some(existing) = d
                .stats
                .iter_mut()
                .find(|s| s.day == day && s.track_id == track.id)
            {
                existing.play_count += 1;
                existing.last_listened_at = now_millis();
            } else {
                d.stats.push(DailyStat {
                    day,
                    track_id: track.id.clone(),
                    listen_duration_ms: 0,
                    play_count: 1,
                    title: track.title.clone(),
                    artist: track.artist.clone(),
                    album: track.album.clone(),
                    artwork_url: track.artwork.clone(),
                    last_listened_at: now_millis(),
                });
            }
            g.dirty = true;
            g.last_dirty_at = Some(Instant::now());
        }
    }

    pub fn export_listening_rows(&self) -> Vec<ListeningRow> {
        let data = self.data_arc();
        data.stats
            .iter()
            .map(|s| ListeningRow {
                device: "desktop".into(),
                day: s.day.clone(),
                track_key: StatsSync::track_key(&s.track_id, &s.title, &s.artist),
                title: s.title.clone(),
                artist: s.artist.clone(),
                album: s.album.clone(),
                artwork_url: s.artwork_url.clone(),
                listen_duration_ms: s.listen_duration_ms,
                play_count: s.play_count,
                last_listened_at: s.last_listened_at,
            })
            .collect()
    }
}

impl ConnectBackend for AppState {
    fn status(&self) -> ConnectStatus {
        let pb = self.player.state();
        let Ok(g) = self.inner.lock() else {
            return ConnectStatus::default();
        };
        let playing_online = g.queue.queue.is_empty() && !g.online_queue.is_empty();
        let queue_items: Vec<RemoteQueueItem> = if playing_online {
            g.online_queue
                .iter()
                .take(400)
                .map(|h| RemoteQueueItem {
                    id: format!("yt:{}", h.video_id),
                    title: h.title.clone(),
                    artist: h.artist.clone(),
                    artwork: h.thumbnail.clone(),
                    duration_ms: h.duration_ms,
                })
                .collect()
        } else {
            g.queue
                .queue
                .iter()
                .take(400)
                .map(|id| {
                    let local = g.data.track(id);
                    let remote = g.data.remote_track(id);
                    RemoteQueueItem {
                        id: id.clone(),
                        title: local
                            .map(|t| t.title.clone())
                            .or_else(|| remote.map(|r| r.title.clone()))
                            .unwrap_or_else(|| "Pista desconocida".into()),
                        artist: local
                            .map(|t| t.artist.clone())
                            .or_else(|| remote.map(|r| r.artist.clone()))
                            .unwrap_or_default(),
                        artwork: local
                            .and_then(|t| t.artwork.clone())
                            .or_else(|| remote.and_then(|r| r.artwork_url.clone())),
                        duration_ms: local
                            .map(|t| t.duration_ms)
                            .or_else(|| remote.map(|r| r.duration_ms))
                            .unwrap_or(0),
                    }
                })
                .collect()
        };

        let track = pb.track.as_ref();
        let video_id = track.and_then(|t| {
            t.id.strip_prefix("yt:")
                .or_else(|| t.id.strip_prefix("yt_"))
                .map(|v| v.split(':').next().unwrap_or("").to_string())
        });

        ConnectStatus {
            connected: true,
            video_id,
            title: track
                .map(|t| t.title.clone())
                .unwrap_or_else(|| "Sin reproducción".into()),
            artist: track.map(|t| t.artist.clone()).unwrap_or_default(),
            album: track.map(|t| t.album.clone()).unwrap_or_default(),
            artwork: track.and_then(|t| t.artwork.clone()),
            playing: pb.playing,
            position_ms: pb.position_ms,
            duration_ms: pb.duration_ms,
            volume: g.data.preferences.volume,
            queue: queue_items,
            queue_index: if playing_online {
                g.online_index.map(|i| i as i32).unwrap_or(-1)
            } else {
                g.queue.index.map(|i| i as i32).unwrap_or(-1)
            },
            shuffle: g.data.preferences.shuffle,
            repeat: g.data.preferences.repeat.clone(),
            handoff: g.mobile_handoff.clone(),
        }
    }

    fn handle_action(&self, payload: &Value) -> bool {
        let Some(action) = payload.get("action").and_then(|v| v.as_str()) else {
            return false;
        };
        let value = payload.get("value").and_then(|v| v.as_str());
        match action {
            "play" | "pause" | "toggle" => match playback_intent(action) {
                Some(PlaybackIntent::Play) => {
                    self.set_playing(true);
                    true
                }
                Some(PlaybackIntent::Pause) => {
                    self.set_playing(false);
                    true
                }
                Some(PlaybackIntent::Toggle) => {
                    self.toggle_playback();
                    true
                }
                None => false,
            },
            "next" => {
                self.play_next();
                true
            }
            "previous" => {
                self.play_previous();
                true
            }
            "volume" => {
                if let Some(v) = value.and_then(|s| s.parse::<f32>().ok()) {
                    self.set_volume(v);
                    true
                } else {
                    false
                }
            }
            "seek" => {
                if let Some(f) = value.and_then(|s| s.parse::<f32>().ok()) {
                    self.seek(f);
                    true
                } else {
                    false
                }
            }
            "shuffle" => {
                self.toggle_shuffle();
                true
            }
            "repeat" => {
                self.cycle_repeat();
                true
            }
            "play_track" => {
                let vid = payload
                    .get("videoId")
                    .and_then(|v| v.as_str())
                    .or(value)
                    .unwrap_or("")
                    .trim();
                if !vid.is_empty() {
                    let hit = MusicHit {
                        video_id: vid.to_string(),
                        title: payload
                            .get("title")
                            .and_then(|v| v.as_str())
                            .unwrap_or("Cypher Remote")
                            .to_string(),
                        artist: payload
                            .get("artist")
                            .and_then(|v| v.as_str())
                            .unwrap_or("YouTube Music")
                            .to_string(),
                        duration_ms: payload
                            .get("durationMs")
                            .and_then(|v| v.as_i64())
                            .unwrap_or(0),
                        thumbnail: payload
                            .get("artwork")
                            .and_then(|v| v.as_str())
                            .map(String::from),
                        available: true,
                    };
                    self.play_youtube_hit(hit);
                    true
                } else {
                    false
                }
            }
            "play_tracks" => {
                let reqs = parse_remote_tracks(payload.get("tracks").and_then(|v| v.as_array()));
                if reqs.is_empty() {
                    return false;
                }
                let start = payload
                    .get("startIndex")
                    .and_then(|v| v.as_u64())
                    .unwrap_or(0) as usize;
                let hits: Vec<MusicHit> = reqs
                    .into_iter()
                    .filter(|r| r.is_resolved())
                    .map(|r| MusicHit {
                        video_id: r.video_id,
                        title: r.title,
                        artist: r.artist,
                        duration_ms: r.duration_ms,
                        thumbnail: r.artwork,
                        available: true,
                    })
                    .collect();
                if let Some(first) = hits.get(start.min(hits.len().saturating_sub(1))).cloned() {
                    if let Ok(mut g) = self.inner.lock() {
                        g.online_queue = hits;
                        g.online_index = Some(start);
                        g.queue.queue.clear();
                        g.queue.index = None;
                    }
                    self.play_youtube_hit(first);
                    true
                } else {
                    false
                }
            }
            "play_playlist" => {
                if let Some(pl_id) = value {
                    let track_ids = self
                        .snapshot_data()
                        .playlist(pl_id)
                        .map(|p| p.track_ids.clone())
                        .unwrap_or_default();
                    if !track_ids.is_empty() {
                        self.play_queue(track_ids, 0);
                        return true;
                    }
                }
                false
            }
            "ack_handoff" => {
                if let Some(id) = value.and_then(|s| s.parse::<i64>().ok()) {
                    if let Ok(mut g) = self.inner.lock() {
                        if g.mobile_handoff.as_ref().map(|h| h.handoff_id) == Some(id) {
                            g.mobile_handoff = None;
                        }
                    }
                    true
                } else {
                    false
                }
            }
            _ => false,
        }
    }

    fn playlists(&self) -> Vec<RemotePlaylist> {
        self.snapshot_data()
            .playlists
            .into_iter()
            .map(|p| RemotePlaylist {
                id: p.id,
                name: p.name,
                count: p.track_ids.len(),
            })
            .collect()
    }

    fn listening_rows(&self) -> Vec<ListeningRow> {
        self.export_listening_rows()
    }

    fn on_phone_status(&self, status: PhoneStatus) {
        if let Ok(mut g) = self.inner.lock() {
            g.phone_status = Some(status);
        }
    }

    fn is_controlling_phone(&self) -> bool {
        self.inner
            .lock()
            .map(|g| g.controlling_phone)
            .unwrap_or(false)
    }
}
