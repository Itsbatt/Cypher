use crate::audio::Equalizer10Band;
use crate::state::{ActiveDialog, AppState, LibraryTab, NavSection};
use crate::ui::dialogs::render_dialog;
use crate::ui::liquid_bg::{liquid_view, LiquidBackground};
use crate::ui::lucide;
use crate::ui::player_ui::{
    expanded_player_view, fullscreen_karaoke_view, lyrics_stage, player_dock,
};
use crate::ui::renderers::{LyricCardRenderer, WrappedCardRenderer};
use crate::ui::shortcuts::{map_keyboard_shortcut, ShortcutAction};
use crate::ui::theme::{CoverPalette, CypherPalette, GlassSurface};
use crate::ui::views::{
    downloads_view, home_feed_view, import_view, library_view, settings_view, wrapped_view,
    youtube_view,
};
use crate::win32::{
    classify_dropped_paths, DroppedAction, FilePicker, GlobalHotkeys, HotkeyEvent, SingleInstance,
    SmtcCommand, SystemTrayBridge, TrayCommand,
};
use crate::youtube_wv::{WebViewCommand, WebViewEvent};
use chrono::Datelike;
use cypher_core::connect::ConnectServer;
use cypher_core::importers::{
    MusicHit, SpotifyCsv, SpotifyImportApply, SpotifyMatcher, SpotifyZip, YouTubeMusic,
    YouTubeOAuth,
};
use cypher_core::lyrics::LyricsProvider;
use cypher_core::models::{Playlist, RemoteTrack};
use cypher_core::pack::{BackupImport, CypherPack, QrService, ShareCode};
use cypher_core::scanner::Scanner;
use cypher_core::storage::{ArtworkStore, Storage};
use cypher_core::updater::DesktopUpdater;
use cypher_core::wrapped::WrappedBuilder;
use iced::widget::{button, column, container, row, stack, text, text_input, Space};
use iced::{Alignment, Element, Event, Length, Subscription, Task};
use std::path::PathBuf;
use std::sync::Arc;
use std::time::Duration;

#[derive(Debug, Clone)]
pub enum Message {
    Tick,
    AppEvent(Event),
    SelectNav(NavSection),
    SelectLibraryTab(LibraryTab),
    SearchChanged(String),
    PlayTrackId(String),
    PlayQueueIndex(usize),
    PlayPlaylist(String),
    SelectPlaylist(String),
    DeletePlaylist(String),
    TogglePlayback,
    PlayNext,
    PlayPrevious,
    Seek(f32),
    SeekMs(i64),
    SetVolume(f32),
    ToggleFavorite(String),
    ToggleShuffle,
    CycleRepeat,
    ToggleLyricsPanel,
    ToggleExpandedPlayer,
    ToggleFullscreenKaraoke,
    FetchLyricsOnline,
    LyricsFetched(Vec<cypher_core::lyrics::LyricLine>),
    YouTubeQueryChanged(String),
    SearchYouTube,
    YouTubeResults(Result<Vec<MusicHit>, String>),
    PlayYouTubeHit(MusicHit),
    ToggleYouTubeFloating,
    EnqueueDownload(MusicHit),
    ClearCompletedDownloads,
    PickAndScanFolder,
    PickAndImportFile,
    ExportCypherPack,
    YouTubePlaylistUrlChanged(String),
    ImportYouTubePlaylist,
    ShareCodeChanged(String),
    ImportShareCode,
    ExportWrappedPng(i32),
    ExportLyricCardPng,
    OpenDialog(ActiveDialog),
    CloseDialog,
    ProfileNameChanged(String),
    PickAvatarImage,
    AvatarZoomChanged(f32),
    ApplyAvatarCrop(String),
    SaveProfile,
    SetAccent(i64),
    AccentHexChanged(String),
    ApplyAccentHex,
    OpenTrackMetadata(String),
    MetaTitleChanged(String),
    MetaArtistChanged(String),
    MetaAlbumChanged(String),
    SaveTrackMetadata(String),
    NewPlaylistNameChanged(String),
    ConfirmCreatePlaylist,
    ToggleReduceMotion,
    ToggleEqualizer,
    SetEqPreset(String),
    SetEqBand(usize, f32),
    SetBassBoost(f32),
    OAuthSecretChanged(String),
    SaveOAuthSecret,
    StartYouTubeOAuth,
    OAuthFinished(Result<String, String>),
    CheckUpdates,
    UpdateCheckResult(Option<String>),
}

pub struct CypherApp {
    pub app_state: AppState,
    pub connect_server: Option<Arc<ConnectServer>>,
    pub hotkeys: GlobalHotkeys,
    pub tray: SystemTrayBridge,
    pub single_instance: Option<SingleInstance>,
    pub nav: NavSection,
    pub library_tab: LibraryTab,
    pub search_query: String,
    pub selected_playlist: Option<String>,
    pub lyrics_open: bool,
    pub expanded_open: bool,
    pub fullscreen_karaoke: bool,
    pub dialog: ActiveDialog,
    pub yt_query: String,
    pub yt_floating: bool,
    pub yt_playlist_url: String,
    pub share_code_input: String,
    pub profile_name_input: String,
    pub accent_hex_input: String,
    pub meta_title: String,
    pub meta_artist: String,
    pub meta_album: String,
    pub playlist_name_input: String,
    pub oauth_secret_input: String,
    pub avatar_zoom: f32,
    pub selected_wrapped_year: i32,
    pub shader_time: f32,
    pub window_minimized: bool,
    pub text_focused: bool,
    pub status_banner: Option<String>,
    pub cover_palette: CoverPalette,
}

impl CypherApp {
    pub fn boot(single_instance: Option<SingleInstance>) -> (Self, Task<Message>) {
        let app_state = AppState::default();
        let data = app_state.snapshot_data();
        let accent = data.preferences.accent;

        let hotkeys = GlobalHotkeys::new();
        if data.preferences.global_hotkeys {
            hotkeys.start();
        }

        let icon_candidates = [
            Storage::app_dir().join("cypher.ico"),
            PathBuf::from("desktop/packaging/cypher.ico"),
            PathBuf::from("../desktop/packaging/cypher.ico"),
        ];
        let icon_path = icon_candidates.into_iter().find(|p| p.is_file());
        let tray = SystemTrayBridge::create(icon_path.as_deref());

        let connect_port = data.preferences.connect_server_port;
        let connect_server = if connect_port > 0 && connect_port <= 65535 {
            let srv = Arc::new(ConnectServer::new(
                Arc::new(app_state.clone()),
                connect_port as u16,
            ));
            let srv_start = Arc::clone(&srv);
            tokio::spawn(async move {
                let _ = srv_start.start().await;
            });
            Some(srv)
        } else {
            None
        };

        let year = chrono::Local::now().year();
        let initial_dialog = if !data.profile_setup_done {
            ActiveDialog::ProfileSetup
        } else {
            ActiveDialog::None
        };

        let app = Self {
            app_state,
            connect_server,
            hotkeys,
            tray,
            single_instance,
            nav: NavSection::Home,
            library_tab: LibraryTab::Songs,
            search_query: String::new(),
            selected_playlist: None,
            lyrics_open: false,
            expanded_open: false,
            fullscreen_karaoke: false,
            dialog: initial_dialog,
            yt_query: String::new(),
            yt_floating: false,
            yt_playlist_url: String::new(),
            share_code_input: String::new(),
            profile_name_input: data.profile.display_name.clone(),
            accent_hex_input: format!("#{:06X}", (accent as u64) & 0x00FF_FFFF),
            meta_title: String::new(),
            meta_artist: String::new(),
            meta_album: String::new(),
            playlist_name_input: String::new(),
            oauth_secret_input: String::new(),
            avatar_zoom: 1.0,
            selected_wrapped_year: year,
            shader_time: 0.0,
            window_minimized: false,
            text_focused: false,
            status_banner: None,
            cover_palette: CoverPalette::from_accent(accent),
        };
        (app, Task::none())
    }

    pub fn title(&self) -> String {
        let pb = self.app_state.playback_state();
        if let Some(track) = pb.track {
            format!("{} — {} · Cypher Desktop", track.title, track.artist)
        } else {
            "Cypher Music Desktop".to_string()
        }
    }

    pub fn subscription(&self) -> Subscription<Message> {
        let data = self.app_state.data_arc();
        let pb = self.app_state.playback_state();
        let interval = if self.window_minimized {
            Duration::from_millis(1000)
        } else if !pb.playing || data.preferences.reduce_motion {
            Duration::from_millis(500)
        } else {
            Duration::from_millis(100)
        };
        Subscription::batch([
            iced::time::every(interval).map(|_| Message::Tick),
            iced::event::listen().map(Message::AppEvent),
        ])
    }

    pub fn update(&mut self, msg: Message) -> Task<Message> {
        match msg {
            Message::Tick => {
                let data = self.app_state.data_arc();
                let pb = self.app_state.playback_state();
                if !self.window_minimized && pb.playing && !data.preferences.reduce_motion {
                    self.shader_time += 0.1;
                }
                self.app_state.tick_listening_stats();
                self.app_state.flush_if_dirty(false);

                // Poll SMTC commands
                while let Some(cmd) = self.app_state.smtc.poll_command() {
                    match cmd {
                        SmtcCommand::Play => self.app_state.set_playing(true),
                        SmtcCommand::Pause => self.app_state.set_playing(false),
                        SmtcCommand::Next => self.app_state.play_next(),
                        SmtcCommand::Previous => self.app_state.play_previous(),
                        SmtcCommand::Stop => self.app_state.player.stop(),
                    }
                }

                // Poll Global Hotkeys
                while let Some(hk) = self.hotkeys.poll_event() {
                    match hk {
                        HotkeyEvent::PlayPause => self.app_state.toggle_playback(),
                        HotkeyEvent::Next => self.app_state.play_next(),
                        HotkeyEvent::Previous => self.app_state.play_previous(),
                        HotkeyEvent::VolumeUp => {
                            let v = self.app_state.playback_state().volume;
                            self.app_state.set_volume(v + 0.05);
                        }
                        HotkeyEvent::VolumeDown => {
                            let v = self.app_state.playback_state().volume;
                            self.app_state.set_volume(v - 0.05);
                        }
                    }
                }

                // Poll Tray commands
                while let Some(tc) = self.tray.poll_command() {
                    match tc {
                        TrayCommand::ToggleWindow => {
                            self.window_minimized = !self.window_minimized;
                            if self.window_minimized {
                                ArtworkStore::clear_memory();
                            }
                        }
                        TrayCommand::PlayPause => self.app_state.toggle_playback(),
                        TrayCommand::Next => self.app_state.play_next(),
                        TrayCommand::Previous => self.app_state.play_previous(),
                        TrayCommand::Quit => {
                            self.app_state.save_playback_session();
                            self.app_state.flush_if_dirty(true);
                            return iced::exit();
                        }
                    }
                }

                // Poll WebView2 IPC events
                while let Some(ev) = self.app_state.youtube_wv.poll_event() {
                    match ev {
                        WebViewEvent::Progress {
                            position_ms,
                            duration_ms,
                            playing,
                        } => {
                            self.app_state
                                .player
                                .external(position_ms, duration_ms, playing);
                        }
                        WebViewEvent::Ended => self.app_state.play_next(),
                        WebViewEvent::Error { message, .. } => {
                            self.status_banner = Some(message);
                        }
                        WebViewEvent::Ready | WebViewEvent::Closed => {}
                    }
                }

                // Poll SingleInstance notifications
                let mut dropped_from_si = Vec::new();
                if let Some(ref si) = self.single_instance {
                    while let Some(open_path) = si.poll_restore_request() {
                        self.window_minimized = false;
                        if let Some(p) = open_path {
                            dropped_from_si.push(PathBuf::from(p));
                        }
                    }
                }
                if !dropped_from_si.is_empty() {
                    self.handle_dropped_paths(&dropped_from_si);
                }
            }
            Message::AppEvent(ev) => match ev {
                Event::Window(iced::window::Event::FileDropped(path)) => {
                    self.handle_dropped_paths(&[path]);
                }
                Event::Window(iced::window::Event::Unfocused) => {
                    self.text_focused = false;
                }
                Event::Window(iced::window::Event::CloseRequested) => {
                    self.app_state.save_playback_session();
                    self.app_state.flush_if_dirty(true);
                    return iced::exit();
                }
                Event::Keyboard(iced::keyboard::Event::KeyPressed { key, modifiers, .. }) => {
                    if let Some(action) = map_keyboard_shortcut(&key, modifiers, self.text_focused)
                    {
                        match action {
                            ShortcutAction::PlayPause => self.app_state.toggle_playback(),
                            ShortcutAction::NextTrack => self.app_state.play_next(),
                            ShortcutAction::PreviousTrack => self.app_state.play_previous(),
                            ShortcutAction::VolumeUp => {
                                let v = self.app_state.playback_state().volume;
                                self.app_state.set_volume(v + 0.05);
                            }
                            ShortcutAction::VolumeDown => {
                                let v = self.app_state.playback_state().volume;
                                self.app_state.set_volume(v - 0.05);
                            }
                            ShortcutAction::FocusSearch => {
                                self.nav = NavSection::Library;
                            }
                            ShortcutAction::ToggleLyrics => {
                                self.lyrics_open = !self.lyrics_open;
                            }
                            ShortcutAction::ToggleFullscreenKaraoke => {
                                self.fullscreen_karaoke = !self.fullscreen_karaoke;
                            }
                            ShortcutAction::CloseOverlay => {
                                self.fullscreen_karaoke = false;
                                self.dialog = ActiveDialog::None;
                                self.expanded_open = false;
                            }
                        }
                    }
                }
                _ => {}
            },
            Message::SelectNav(n) => self.nav = n,
            Message::SelectLibraryTab(t) => self.library_tab = t,
            Message::SearchChanged(s) => {
                self.text_focused = true;
                self.search_query = s;
            }
            Message::PlayTrackId(id) => {
                let ids: Vec<String> = self
                    .app_state
                    .snapshot_data()
                    .tracks
                    .iter()
                    .map(|t| t.id.clone())
                    .collect();
                if let Some(pos) = ids.iter().position(|x| x == &id) {
                    self.app_state.play_queue(ids, pos);
                } else {
                    self.app_state.play_by_id(&id);
                }
            }
            Message::PlayQueueIndex(idx) => {
                let q = self
                    .app_state
                    .inner
                    .lock()
                    .map(|g| g.queue.queue.clone())
                    .unwrap_or_default();
                if idx < q.len() {
                    self.app_state.play_queue(q, idx);
                }
            }
            Message::PlayPlaylist(pl_id) => {
                let ids = self
                    .app_state
                    .snapshot_data()
                    .playlist(&pl_id)
                    .map(|p| p.track_ids.clone())
                    .unwrap_or_default();
                if !ids.is_empty() {
                    self.app_state.play_queue(ids, 0);
                }
            }
            Message::SelectPlaylist(id) => self.selected_playlist = Some(id),
            Message::DeletePlaylist(id) => self.app_state.delete_playlist(&id),
            Message::TogglePlayback => self.app_state.toggle_playback(),
            Message::PlayNext => self.app_state.play_next(),
            Message::PlayPrevious => self.app_state.play_previous(),
            Message::Seek(frac) => self.app_state.seek(frac),
            Message::SeekMs(ms) => self.app_state.player.seek_ms(ms),
            Message::SetVolume(v) => self.app_state.set_volume(v),
            Message::ToggleFavorite(id) => self.app_state.toggle_favorite(&id),
            Message::ToggleShuffle => self.app_state.toggle_shuffle(),
            Message::CycleRepeat => self.app_state.cycle_repeat(),
            Message::ToggleLyricsPanel => self.lyrics_open = !self.lyrics_open,
            Message::ToggleExpandedPlayer => self.expanded_open = !self.expanded_open,
            Message::ToggleFullscreenKaraoke => self.fullscreen_karaoke = !self.fullscreen_karaoke,
            Message::FetchLyricsOnline => {
                if let Some(track) = self.app_state.playback_state().track {
                    return Task::perform(
                        async move {
                            let res = LyricsProvider::load(
                                Some(&track.title),
                                Some(&track.artist),
                                Some(&track.album),
                                track.duration_ms,
                            )
                            .await;
                            res.lines
                        },
                        Message::LyricsFetched,
                    );
                }
            }
            Message::LyricsFetched(lines) => {
                if let Ok(mut g) = self.app_state.inner.lock() {
                    g.active_lyrics = lines;
                }
            }
            Message::YouTubeQueryChanged(q) => {
                self.text_focused = true;
                self.yt_query = q;
            }
            Message::SearchYouTube => {
                let query = self.yt_query.clone();
                let ytdlp = self.app_state.snapshot_data().preferences.yt_dlp_path;
                return Task::perform(
                    async move {
                        tokio::task::spawn_blocking(move || {
                            YouTubeMusic::search(&query, 15, ytdlp.as_deref())
                                .map_err(|e| e.to_string())
                        })
                        .await
                        .unwrap_or_else(|e| Err(e.to_string()))
                    },
                    Message::YouTubeResults,
                );
            }
            Message::YouTubeResults(res) => match res {
                Ok(hits) => {
                    if let Ok(mut g) = self.app_state.inner.lock() {
                        g.yt_search_results = hits;
                    }
                }
                Err(e) => self.status_banner = Some(e),
            },
            Message::PlayYouTubeHit(hit) => self.app_state.play_youtube_hit(hit),
            Message::ToggleYouTubeFloating => {
                self.yt_floating = !self.yt_floating;
                self.app_state
                    .youtube_wv
                    .send(WebViewCommand::ShowFloating(self.yt_floating));
            }
            Message::EnqueueDownload(hit) => {
                let data = self.app_state.snapshot_data();
                let dest = data
                    .downloads_folder
                    .map(PathBuf::from)
                    .unwrap_or_else(|| Storage::data_dir().join("downloads"));
                self.app_state.downloads.enqueue(
                    hit.video_id,
                    hit.title,
                    hit.artist,
                    dest,
                    data.preferences.yt_dlp_path,
                );
                self.nav = NavSection::Downloads;
            }
            Message::ClearCompletedDownloads => self.app_state.downloads.clear_completed(),
            Message::PickAndScanFolder => {
                if let Some(folder) = FilePicker::pick_folder("Elegir carpeta de música") {
                    let tracks = Scanner::scan(&folder, |_| {});
                    let count = tracks.len();
                    if let Ok(mut g) = self.app_state.inner.lock() {
                        let d = Arc::make_mut(&mut g.data);
                        d.library_folder = Some(folder.to_string_lossy().to_string());
                        for t in tracks {
                            if !d.tracks.iter().any(|ex| ex.id == t.id) {
                                d.tracks.push(t);
                            }
                        }
                        g.dirty = true;
                    }
                    self.app_state.flush_if_dirty(true);
                    self.status_banner = Some(format!("Escaneadas {count} pistas locales."));
                }
            }
            Message::PickAndImportFile => {
                if let Some(path) = FilePicker::pick_backup_or_pack() {
                    self.handle_dropped_paths(&[path]);
                }
            }
            Message::ExportCypherPack => {
                if let Some(target) = FilePicker::save_cypherpack("cypher-backup.cypherpack") {
                    let data = self.app_state.snapshot_data();
                    match CypherPack::export(&data, &target, |_| {}) {
                        Ok(_) => {
                            self.status_banner =
                                Some(format!("Paquete exportado: {}", target.display()));
                        }
                        Err(e) => self.status_banner = Some(e.to_string()),
                    }
                }
            }
            Message::YouTubePlaylistUrlChanged(u) => {
                self.text_focused = true;
                self.yt_playlist_url = u;
            }
            Message::ImportYouTubePlaylist => {
                let url = self.yt_playlist_url.clone();
                let ytdlp = self.app_state.snapshot_data().preferences.yt_dlp_path;
                match YouTubeMusic::playlist(&url, ytdlp.as_deref()) {
                    Ok(list) => {
                        if let Ok(mut g) = self.app_state.inner.lock() {
                            let d = Arc::make_mut(&mut g.data);
                            let mut track_ids = Vec::new();
                            for h in &list.hits {
                                let rid = format!("yt_{}", h.video_id);
                                if d.remote_track(&rid).is_none() {
                                    d.remote_tracks.push(RemoteTrack {
                                        id: rid.clone(),
                                        video_id: h.video_id.clone(),
                                        title: h.title.clone(),
                                        artist: h.artist.clone(),
                                        album: String::new(),
                                        duration_ms: h.duration_ms,
                                        artwork_url: h.thumbnail.clone(),
                                        source: "YOUTUBE".into(),
                                        available: h.available,
                                        isrc: None,
                                        confidence: None,
                                        matched_track_id: None,
                                        updated_at: 0,
                                    });
                                }
                                track_ids.push(rid);
                            }
                            d.playlists.push(Playlist {
                                id: uuid::Uuid::new_v4().to_string(),
                                name: list.title.clone(),
                                description: list.description,
                                track_ids,
                                created_at: 0,
                                updated_at: 0,
                                artwork: list.cover,
                                origin: "YOUTUBE".into(),
                                source_url: list.source_key,
                            });
                            g.dirty = true;
                        }
                        self.app_state.flush_if_dirty(true);
                        self.status_banner = Some(format!("Playlist '{}' importada.", list.title));
                    }
                    Err(e) => self.status_banner = Some(e.to_string()),
                }
            }
            Message::ShareCodeChanged(c) => {
                self.text_focused = true;
                self.share_code_input = c;
            }
            Message::ImportShareCode => match ShareCode::decode(&self.share_code_input) {
                Ok(payload) => {
                    let data = self.app_state.snapshot_data();
                    let pl = ShareCode::to_playlist(&payload, &data, None);
                    let name = pl.name.clone();
                    if let Ok(mut g) = self.app_state.inner.lock() {
                        Arc::make_mut(&mut g.data).playlists.push(pl);
                        g.dirty = true;
                    }
                    self.app_state.flush_if_dirty(true);
                    self.status_banner = Some(format!("Playlist '{name}' importada desde código."));
                }
                Err(e) => self.status_banner = Some(e.to_string()),
            },
            Message::ExportWrappedPng(year) => {
                if let Some(target) =
                    FilePicker::save_png("Exportar Wrapped PNG", &format!("cypher-wrapped-{year}.png"))
                {
                    let data = self.app_state.snapshot_data();
                    let summary = WrappedBuilder::build(&data, year);
                    match WrappedCardRenderer::render_png(data.preferences.accent, &summary, &target)
                    {
                        Ok(()) => {
                            self.status_banner =
                                Some(format!("Wrapped PNG guardado en {}", target.display()));
                        }
                        Err(e) => self.status_banner = Some(e),
                    }
                }
            }
            Message::ExportLyricCardPng => {
                if let Some(target) = FilePicker::save_png("Exportar Tarjeta de Letras", "cypher-lyric-card.png") {
                    let data = self.app_state.snapshot_data();
                    let pb = self.app_state.playback_state();
                    let (title, artist) = pb
                        .track
                        .as_ref()
                        .map(|t| (t.title.clone(), t.artist.clone()))
                        .unwrap_or_else(|| ("Cypher".into(), "Desktop".into()));
                    let lines: Vec<String> = self
                        .app_state
                        .inner
                        .lock()
                        .map(|g| g.active_lyrics.iter().take(4).map(|l| l.text.clone()).collect())
                        .unwrap_or_default();
                    match LyricCardRenderer::render_png(
                        data.preferences.accent,
                        &title,
                        &artist,
                        &lines,
                        &target,
                    ) {
                        Ok(()) => {
                            self.dialog = ActiveDialog::None;
                            self.status_banner =
                                Some(format!("Tarjeta PNG guardada en {}", target.display()));
                        }
                        Err(e) => self.status_banner = Some(e),
                    }
                }
            }
            Message::OpenDialog(d) => self.dialog = d,
            Message::CloseDialog => {
                if matches!(self.dialog, ActiveDialog::ProfileSetup) {
                    if let Ok(mut g) = self.app_state.inner.lock() {
                        Arc::make_mut(&mut g.data).profile_setup_done = true;
                        g.dirty = true;
                    }
                }
                self.dialog = ActiveDialog::None;
            }
            Message::ProfileNameChanged(n) => {
                self.text_focused = true;
                self.profile_name_input = n;
            }
            Message::PickAvatarImage => {
                if let Some(p) = FilePicker::pick_image("Elegir Avatar") {
                    self.dialog = ActiveDialog::AvatarCrop(p.to_string_lossy().to_string());
                }
            }
            Message::AvatarZoomChanged(z) => self.avatar_zoom = z,
            Message::ApplyAvatarCrop(path) => {
                if let Ok(mut g) = self.app_state.inner.lock() {
                    Arc::make_mut(&mut g.data).profile.avatar_path = Some(path);
                    g.dirty = true;
                }
                self.dialog = ActiveDialog::ProfileSetup;
            }
            Message::SaveProfile => {
                if let Ok(mut g) = self.app_state.inner.lock() {
                    let d = Arc::make_mut(&mut g.data);
                    let clean = self.profile_name_input.trim();
                    if !clean.is_empty() {
                        d.profile.display_name = clean.to_string();
                    }
                    d.profile_setup_done = true;
                    g.dirty = true;
                }
                self.app_state.flush_if_dirty(true);
                self.dialog = ActiveDialog::None;
            }
            Message::SetAccent(argb) => {
                self.app_state.set_accent(argb);
                self.cover_palette = CoverPalette::from_accent(argb);
                self.accent_hex_input = format!("#{:06X}", (argb as u64) & 0x00FF_FFFF);
            }
            Message::AccentHexChanged(h) => {
                self.text_focused = true;
                self.accent_hex_input = h;
            }
            Message::ApplyAccentHex => {
                let hex = self.accent_hex_input.trim().trim_start_matches('#');
                if let Ok(rgb) = u32::from_str_radix(hex, 16) {
                    let argb = (0xFF00_0000_u64 | (rgb as u64)) as i64;
                    self.app_state.set_accent(argb);
                    self.cover_palette = CoverPalette::from_accent(argb);
                }
            }
            Message::OpenTrackMetadata(id) => {
                let data = self.app_state.snapshot_data();
                if let Some(t) = data.track(&id) {
                    self.meta_title = t.title.clone();
                    self.meta_artist = t.artist.clone();
                    self.meta_album = t.album.clone();
                    self.dialog = ActiveDialog::TrackMetadata(id);
                }
            }
            Message::MetaTitleChanged(v) => {
                self.text_focused = true;
                self.meta_title = v;
            }
            Message::MetaArtistChanged(v) => {
                self.text_focused = true;
                self.meta_artist = v;
            }
            Message::MetaAlbumChanged(v) => {
                self.text_focused = true;
                self.meta_album = v;
            }
            Message::SaveTrackMetadata(id) => {
                match self.app_state.update_track_metadata(
                    &id,
                    &self.meta_title,
                    &self.meta_artist,
                    &self.meta_album,
                ) {
                    Ok(()) => {
                        self.dialog = ActiveDialog::None;
                        self.status_banner = Some("Metadatos actualizados.".into());
                    }
                    Err(e) => self.status_banner = Some(e),
                }
            }
            Message::NewPlaylistNameChanged(n) => {
                self.text_focused = true;
                self.playlist_name_input = n;
            }
            Message::ConfirmCreatePlaylist => {
                if !self.playlist_name_input.trim().is_empty() {
                    self.app_state
                        .create_playlist(&self.playlist_name_input, "");
                    self.playlist_name_input.clear();
                    self.dialog = ActiveDialog::None;
                }
            }
            Message::ToggleReduceMotion => {
                if let Ok(mut g) = self.app_state.inner.lock() {
                    let d = Arc::make_mut(&mut g.data);
                    d.preferences.reduce_motion = !d.preferences.reduce_motion;
                    g.dirty = true;
                }
            }
            Message::ToggleEqualizer => {
                let prefs = self.app_state.snapshot_data().preferences;
                self.app_state.set_equalizer(
                    !prefs.equalizer_enabled,
                    prefs.equalizer_preset,
                    prefs.equalizer_gains,
                    prefs.bass_boost,
                );
            }
            Message::SetEqPreset(preset) => {
                let prefs = self.app_state.snapshot_data().preferences;
                let gains = Equalizer10Band::preset_gains(&preset).to_vec();
                self.app_state
                    .set_equalizer(true, preset, gains, prefs.bass_boost);
            }
            Message::SetEqBand(band, val) => {
                let mut prefs = self.app_state.snapshot_data().preferences;
                if prefs.equalizer_gains.len() < 10 {
                    prefs.equalizer_gains.resize(10, 0.0);
                }
                if band < 10 {
                    prefs.equalizer_gains[band] = val;
                }
                self.app_state.set_equalizer(
                    true,
                    "CUSTOM".into(),
                    prefs.equalizer_gains,
                    prefs.bass_boost,
                );
            }
            Message::SetBassBoost(val) => {
                let prefs = self.app_state.snapshot_data().preferences;
                self.app_state.set_equalizer(
                    prefs.equalizer_enabled,
                    prefs.equalizer_preset,
                    prefs.equalizer_gains,
                    val,
                );
            }
            Message::OAuthSecretChanged(s) => {
                self.text_focused = true;
                self.oauth_secret_input = s;
            }
            Message::SaveOAuthSecret => {
                if YouTubeOAuth::save_desktop_client_secret(&self.oauth_secret_input) {
                    self.oauth_secret_input.clear();
                    self.status_banner = Some("Client secret OAuth guardado en dataDir.".into());
                }
            }
            Message::StartYouTubeOAuth => {
                let state = self.app_state.clone();
                return Task::perform(
                    async move {
                        let oauth = YouTubeOAuth::new();
                        let tokens = oauth
                            .sign_in(Duration::from_secs(180), |url| {
                                #[cfg(windows)]
                                {
                                    std::process::Command::new("cmd")
                                        .args(["/C", "start", "", url])
                                        .spawn()
                                        .map(|_| ())
                                        .map_err(|e| e.to_string())
                                }
                                #[cfg(not(windows))]
                                {
                                    let _ = url;
                                    Ok(())
                                }
                            })
                            .await?;
                        let email = tokens
                            .email
                            .clone()
                            .unwrap_or_else(|| "Cuenta Google".into());
                        if let Ok(mut g) = state.inner.lock() {
                            g.oauth_tokens = Some(tokens);
                        }
                        Ok(email)
                    },
                    Message::OAuthFinished,
                );
            }
            Message::OAuthFinished(res) => match res {
                Ok(email) => self.status_banner = Some(format!("YouTube conectado: {email}")),
                Err(e) => self.status_banner = Some(e),
            },
            Message::CheckUpdates => {
                return Task::perform(
                    async {
                        DesktopUpdater::check_for_updates()
                            .await
                            .map(|u| format!("Nueva versión disponible: v{}", u.version))
                    },
                    Message::UpdateCheckResult,
                );
            }
            Message::UpdateCheckResult(res) => {
                self.status_banner = Some(
                    res.unwrap_or_else(|| "Estás en la última versión (o modo Portable).".into()),
                );
            }
        }
        Task::none()
    }

    fn handle_dropped_paths(&mut self, paths: &[PathBuf]) {
        for action in classify_dropped_paths(paths) {
            match action {
                DroppedAction::ScanFolder(folder) => {
                    let tracks = Scanner::scan(&folder, |_| {});
                    let count = tracks.len();
                    if let Ok(mut g) = self.app_state.inner.lock() {
                        let d = Arc::make_mut(&mut g.data);
                        for t in tracks {
                            if !d.tracks.iter().any(|ex| ex.id == t.id) {
                                d.tracks.push(t);
                            }
                        }
                        g.dirty = true;
                    }
                    self.status_banner = Some(format!("Importadas {count} pistas de carpeta."));
                }
                DroppedAction::ImportCypherPack(file) => {
                    let current = self.app_state.snapshot_data();
                    match CypherPack::import_pack(&file, &current, true, |_| {}) {
                        Ok(merged) => {
                            if let Ok(mut g) = self.app_state.inner.lock() {
                                g.data = Arc::new(merged);
                                g.dirty = true;
                            }
                            self.status_banner = Some("Paquete .cypherpack importado.".into());
                        }
                        Err(e) => self.status_banner = Some(e.to_string()),
                    }
                }
                DroppedAction::ImportBackup(file) => {
                    let current = self.app_state.snapshot_data();
                    if file
                        .extension()
                        .and_then(|e| e.to_str())
                        .map(|e| e.eq_ignore_ascii_case("zip"))
                        .unwrap_or(false)
                    {
                        if let Ok(bytes) = std::fs::read(&file) {
                            let insp = SpotifyZip::inspect(&bytes);
                            if !insp.csvs.is_empty() {
                                let mut rows = Vec::new();
                                for csv in insp.csvs {
                                    if let Ok(r) = SpotifyCsv::parse_file(&csv.name, &csv.bytes) {
                                        rows.extend(r);
                                    }
                                }
                                let plan = SpotifyMatcher::plan(rows, &current, Vec::new(), Vec::new());
                                let applied = SpotifyImportApply::apply(&current, &plan, true, None);
                                if let Ok(mut g) = self.app_state.inner.lock() {
                                    g.data = Arc::new(applied.data);
                                    g.dirty = true;
                                }
                                self.status_banner = Some(format!(
                                    "Spotify ZIP importado: {} playlists.",
                                    applied.created.len() + applied.updated.len()
                                ));
                                continue;
                            }
                        }
                    }
                    match BackupImport::import(&file, &current) {
                        Ok((merged, sum)) => {
                            if let Ok(mut g) = self.app_state.inner.lock() {
                                g.data = Arc::new(merged);
                                g.dirty = true;
                            }
                            self.status_banner = Some(format!(
                                "Respaldo importado: {} playlists, {} pistas.",
                                sum.playlists, sum.tracks
                            ));
                        }
                        Err(e) => self.status_banner = Some(e.to_string()),
                    }
                }
                DroppedAction::ImportSpotifyCsv(file) => {
                    let current = self.app_state.snapshot_data();
                    if let Ok(bytes) = std::fs::read(&file) {
                        let name = file
                            .file_name()
                            .and_then(|n| n.to_str())
                            .unwrap_or("spotify.csv");
                        if let Ok(rows) = SpotifyCsv::parse_file(name, &bytes) {
                            let plan = SpotifyMatcher::plan(rows, &current, Vec::new(), Vec::new());
                            let applied = SpotifyImportApply::apply(&current, &plan, true, None);
                            if let Ok(mut g) = self.app_state.inner.lock() {
                                g.data = Arc::new(applied.data);
                                g.dirty = true;
                            }
                            self.status_banner = Some(format!(
                                "Spotify CSV importado ({} playlists).",
                                applied.created.len() + applied.updated.len()
                            ));
                        }
                    }
                }
                DroppedAction::ImportAudioFiles(files) => {
                    let mut added = 0usize;
                    if let Ok(mut g) = self.app_state.inner.lock() {
                        let d = Arc::make_mut(&mut g.data);
                        for f in files {
                            if let Some(t) = Scanner::read(&f) {
                                if !d.tracks.iter().any(|ex| ex.id == t.id) {
                                    d.tracks.push(t);
                                    added += 1;
                                }
                            }
                        }
                        if added > 0 {
                            g.dirty = true;
                        }
                    }
                    self.status_banner = Some(format!("Añadidas {added} pistas."));
                }
                DroppedAction::ImportLyricsFile(file) => {
                    let lines = cypher_core::lyrics::Lyrics::from_file(&file);
                    if let Ok(mut g) = self.app_state.inner.lock() {
                        g.active_lyrics = lines;
                    }
                    self.lyrics_open = true;
                }
            }
        }
        self.app_state.flush_if_dirty(true);
    }

    pub fn view(&self) -> Element<'_, Message> {
        let data = self.app_state.data_arc();
        let pb = self.app_state.playback_state();
        let palette = CypherPalette::from_preferences(&data.preferences);
        let cover = self.cover_palette;

        let use_gpu_shader = std::env::var("ICED_BACKEND")
            .map(|v| v.eq_ignore_ascii_case("wgpu"))
            .unwrap_or(false);
        let bg: Element<'_, Message> = if use_gpu_shader {
            liquid_view(LiquidBackground {
                time: self.shader_time,
                glow: data.preferences.ambient_glow,
                cover,
            })
        } else {
            let c1 = iced::Color::from_rgb(cover.tertiary[0], cover.tertiary[1], cover.tertiary[2]);
            let c2 = iced::Color::from_rgb(cover.secondary[0] * 0.7, cover.secondary[1] * 0.7, cover.secondary[2] * 0.7);
            container(Space::new(Length::Fill, Length::Fill))
                .width(Length::Fill)
                .height(Length::Fill)
                .style(move |_| iced::widget::container::Style {
                    background: Some(iced::Background::Gradient(iced::Gradient::Linear(
                        iced::gradient::Linear::new(iced::Radians(0.75))
                            .add_stop(0.0, c1)
                            .add_stop(1.0, c2),
                    ))),
                    ..Default::default()
                })
                .into()
        };

        let (active_lyrics, yt_hits, oauth_email, oauth_playlists, phone_status, queue_titles, q_idx) =
            if let Ok(g) = self.app_state.inner.lock() {
                let qt: Vec<(usize, String, String)> = g
                    .queue
                    .queue
                    .iter()
                    .enumerate()
                    .map(|(i, id)| (i, g.data.title_of(id), g.data.artist_of(id)))
                    .collect();
                (
                    g.active_lyrics.clone(),
                    g.yt_search_results.clone(),
                    g.oauth_tokens.as_ref().and_then(|t| t.email.clone()),
                    g.oauth_playlists.clone(),
                    g.phone_status.clone(),
                    qt,
                    g.queue.index,
                )
            } else {
                (Vec::new(), Vec::new(), None, Vec::new(), None, Vec::new(), None)
            };

        if self.fullscreen_karaoke {
            let karaoke = container(fullscreen_karaoke_view(&pb, &active_lyrics, palette, cover))
                .width(Length::Fill)
                .height(Length::Fill);
            return stack![bg, karaoke].into();
        }

        // Sidebar navigation
        let nav_btn = |label: &'static str, svg_ic: &'static str, target: NavSection| {
            let active = self.nav == target;
            button(
                row![
                    lucide::icon(
                        svg_ic,
                        16.0,
                        if active {
                            palette.accent
                        } else {
                            palette.text_secondary
                        }
                    ),
                    text(label).size(13).color(if active {
                        palette.accent
                    } else {
                        palette.text_primary
                    }),
                ]
                .spacing(10)
                .align_y(Alignment::Center),
            )
            .width(Length::Fill)
            .on_press(Message::SelectNav(target))
            .padding([8, 12])
        };

        let sidebar = container(
            column![
                text("CYPHER").size(20).color(palette.accent),
                nav_btn("Inicio", lucide::HOME, NavSection::Home),
                nav_btn("Biblioteca", lucide::LIBRARY, NavSection::Library),
                nav_btn("YouTube Music", lucide::YOUTUBE, NavSection::YouTube),
                nav_btn("Descargas", lucide::DOWNLOAD, NavSection::Downloads),
                nav_btn("Importar", lucide::IMPORT, NavSection::Import),
                nav_btn("Wrapped", lucide::SPARKLES, NavSection::Wrapped),
                nav_btn("Ajustes", lucide::SETTINGS, NavSection::Settings),
                Space::with_height(Length::Fill),
                button(
                    row![
                        lucide::icon(lucide::SMARTPHONE, 15.0, palette.connect_accent),
                        text("Cypher Connect").size(12).color(palette.connect_accent),
                    ]
                    .spacing(8)
                    .align_y(Alignment::Center),
                )
                .width(Length::Fill)
                .on_press(Message::OpenDialog(ActiveDialog::ConnectServer))
                .padding([8, 12]),
            ]
            .spacing(6),
        )
        .padding(14)
        .width(Length::Fixed(210.0))
        .height(Length::Fill)
        .style(move |_| GlassSurface::panel(palette, cover));

        // Top search bar
        let mut top_bar = row![
            text_input("Buscar canciones, artistas, álbumes...", &self.search_query)
                .on_input(Message::SearchChanged)
                .padding(8)
                .width(Length::Fixed(340.0)),
            Space::with_width(Length::Fill),
        ]
        .spacing(10)
        .align_y(Alignment::Center);

        if let Some(ref banner) = self.status_banner {
            top_bar = top_bar.push(text(banner).size(12).color(palette.accent));
        }

        // Owned-data view rendering using temporary borrowed snapshots inside helper
        let downloads_snap = self.app_state.downloads.snapshot();
        let main_view: Element<'_, Message> = if self.expanded_open {
            expanded_player_view(
                &pb,
                queue_titles,
                q_idx,
                palette,
                cover,
            )
            .map(|m| m)
        } else {
            match self.nav {
                NavSection::Home => {
                    let view = home_feed_view(&data, palette, cover);
                    // Re-box into owned-safe layout via column wrapper
                    let _ = view;
                    self.render_home_owned(&data, palette, cover)
                }
                NavSection::Library => self.render_library_owned(&data, palette, cover),
                NavSection::YouTube => self.render_youtube_owned(&yt_hits, palette, cover),
                NavSection::Downloads => self.render_downloads_owned(&downloads_snap, palette, cover),
                NavSection::Import => import_view(
                    &self.yt_playlist_url,
                    &self.share_code_input,
                    palette,
                    cover,
                ),
                NavSection::Wrapped => self.render_wrapped_owned(&data, palette, cover),
                NavSection::Settings => self.render_settings_owned(
                    &data,
                    oauth_email.as_deref(),
                    &oauth_playlists,
                    palette,
                    cover,
                ),
            }
        };

        let center_pane = container(column![top_bar, main_view].spacing(12))
            .padding(16)
            .width(Length::Fill)
            .height(Length::Fill)
            .style(move |_| GlassSurface::panel(palette, cover));

        let mut body_row = row![sidebar, center_pane].spacing(12).height(Length::Fill);
        if self.lyrics_open {
            body_row = body_row.push(self.render_lyrics_owned(&active_lyrics, pb.position_ms, palette, cover));
        }

        let is_fav = pb
            .track
            .as_ref()
            .map(|t| data.is_favorite(&t.id))
            .unwrap_or(false);
        let dock = self.render_dock_owned(
            &pb,
            palette,
            cover,
            is_fav,
            data.preferences.shuffle,
            &data.preferences.repeat,
        );

        let shell = container(column![body_row, dock].spacing(12))
            .padding(12)
            .width(Length::Fill)
            .height(Length::Fill);

        let connect_url = self.connect_server.as_ref().map(|s| s.connect_url());
        let connect_qr = connect_url.as_deref().and_then(QrService::generate);

        let _ = render_dialog;
        if !matches!(self.dialog, ActiveDialog::None) {
            let owned_dlg = self.render_dialog_owned(
                &data,
                palette,
                cover,
                connect_url,
                connect_qr,
                phone_status,
            );
            stack![bg, shell, owned_dlg].into()
        } else {
            stack![bg, shell].into()
        }
    }

    fn render_home_owned(
        &self,
        data: &cypher_core::models::LibraryData,
        palette: CypherPalette,
        cover: CoverPalette,
    ) -> Element<'_, Message> {
        let _ = home_feed_view;
        let greeting = text(format!("Hola, {}", data.profile.display_name))
            .size(26)
            .color(palette.text_primary);
        let stats_line = text(format!(
            "{} canciones · {} playlists · {} favoritas",
            data.tracks.len(),
            data.playlists.len(),
            data.favorites.len()
        ))
        .size(13)
        .color(palette.text_secondary);

        let recs = cypher_core::shared::RecommendationDiversifier::diversify_recommendations(
            data.tracks.clone(),
            |t| t.id.clone(),
            |t| t.artist.clone(),
            None,
            None,
            2,
            12,
        );
        let mut rec_col =
            column![text("Recomendado para ti").size(17).color(palette.text_primary)].spacing(8);
        if recs.is_empty() {
            rec_col = rec_col.push(
                text("Escanea una carpeta de música o importa desde YouTube / Spotify para empezar.")
                    .size(13)
                    .color(palette.text_secondary),
            );
        } else {
            for t in recs {
                let id = t.id.clone();
                rec_col = rec_col.push(
                    container(
                        row![
                            column![
                                text(t.title).size(14).color(palette.text_primary),
                                text(t.artist).size(12).color(palette.text_secondary),
                            ]
                            .spacing(2),
                            Space::with_width(Length::Fill),
                            button(text("Reproducir").size(12))
                                .on_press(Message::PlayTrackId(id))
                                .padding([6, 12]),
                        ]
                        .align_y(Alignment::Center),
                    )
                    .padding(10)
                    .style(move |_| GlassSurface::card(palette, cover)),
                );
            }
        }
        iced::widget::scrollable(column![greeting, stats_line, rec_col].spacing(16))
            .height(Length::Fill)
            .into()
    }

    fn render_library_owned(
        &self,
        data: &cypher_core::models::LibraryData,
        palette: CypherPalette,
        cover: CoverPalette,
    ) -> Element<'_, Message> {
        let _ = library_view;
        let tab_btn = |label: &'static str, target: LibraryTab| {
            let txt = if target == self.library_tab {
                format!("[{label}]")
            } else {
                label.to_string()
            };
            button(text(txt).size(12))
                .on_press(Message::SelectLibraryTab(target))
                .padding([6, 12])
        };
        let tabs = row![
            tab_btn("Canciones", LibraryTab::Songs),
            tab_btn("Álbumes", LibraryTab::Albums),
            tab_btn("Artistas", LibraryTab::Artists),
            tab_btn("Playlists", LibraryTab::Playlists),
            tab_btn("Favoritas", LibraryTab::Favorites),
            Space::with_width(Length::Fill),
            button(text("+ Nueva Playlist").size(12))
                .on_press(Message::OpenDialog(ActiveDialog::CreatePlaylist))
                .padding([6, 12]),
        ]
        .spacing(6)
        .align_y(Alignment::Center);

        let mut list = column![].spacing(6);
        match self.library_tab {
            LibraryTab::Songs => {
                for track in data.search(&self.search_query).into_iter().take(250) {
                    let id = track.id.clone();
                    let id_edit = track.id.clone();
                    let id_fav = track.id.clone();
                    let is_fav = data.is_favorite(&track.id);
                    list = list.push(
                        container(
                            row![
                                column![
                                    text(track.title.clone()).size(14).color(palette.text_primary),
                                    text(format!("{} · {}", track.artist, track.album))
                                        .size(12)
                                        .color(palette.text_secondary),
                                ]
                                .spacing(2),
                                Space::with_width(Length::Fill),
                                button(text(if is_fav { "♥" } else { "♡" }).size(12))
                                    .on_press(Message::ToggleFavorite(id_fav))
                                    .padding([4, 8]),
                                button(text("Editar").size(11))
                                    .on_press(Message::OpenTrackMetadata(id_edit))
                                    .padding([4, 8]),
                                button(text("Play").size(11))
                                    .on_press(Message::PlayTrackId(id))
                                    .padding([4, 10]),
                            ]
                            .spacing(6)
                            .align_y(Alignment::Center),
                        )
                        .padding(10)
                        .style(move |_| GlassSurface::card(palette, cover)),
                    );
                }
            }
            LibraryTab::Albums => {
                for album in data.albums() {
                    let first_id = album.tracks.first().map(|t| t.id.clone());
                    let mut r = row![
                        column![
                            text(album.name).size(15).color(palette.text_primary),
                            text(format!("{} · {} pistas", album.artist, album.tracks.len()))
                                .size(12)
                                .color(palette.text_secondary),
                        ]
                        .spacing(2),
                        Space::with_width(Length::Fill),
                    ]
                    .align_y(Alignment::Center);
                    if let Some(id) = first_id {
                        r = r.push(
                            button(text("Reproducir").size(12))
                                .on_press(Message::PlayTrackId(id))
                                .padding([6, 10]),
                        );
                    }
                    list = list.push(
                        container(r)
                            .padding(10)
                            .style(move |_| GlassSurface::card(palette, cover)),
                    );
                }
            }
            LibraryTab::Artists => {
                for artist in data.artists() {
                    let first_id = artist.tracks.first().map(|t| t.id.clone());
                    let mut r = row![
                        column![
                            text(artist.name).size(15).color(palette.text_primary),
                            text(format!("{} canciones", artist.tracks.len()))
                                .size(12)
                                .color(palette.text_secondary),
                        ]
                        .spacing(2),
                        Space::with_width(Length::Fill),
                    ]
                    .align_y(Alignment::Center);
                    if let Some(id) = first_id {
                        r = r.push(
                            button(text("Reproducir").size(12))
                                .on_press(Message::PlayTrackId(id))
                                .padding([6, 10]),
                        );
                    }
                    list = list.push(
                        container(r)
                            .padding(10)
                            .style(move |_| GlassSurface::card(palette, cover)),
                    );
                }
            }
            LibraryTab::Playlists => {
                for pl in &data.playlists {
                    let id_play = pl.id.clone();
                    let id_del = pl.id.clone();
                    list = list.push(
                        container(
                            row![
                                column![
                                    text(pl.name.clone()).size(15).color(palette.text_primary),
                                    text(format!("{} pistas · {}", pl.track_ids.len(), pl.origin))
                                        .size(12)
                                        .color(palette.text_secondary),
                                ]
                                .spacing(2),
                                Space::with_width(Length::Fill),
                                button(text("Play").size(11))
                                    .on_press(Message::PlayPlaylist(id_play))
                                    .padding([4, 10]),
                                button(text("Borrar").size(11))
                                    .on_press(Message::DeletePlaylist(id_del))
                                    .padding([4, 8]),
                            ]
                            .spacing(6)
                            .align_y(Alignment::Center),
                        )
                        .padding(10)
                        .style(move |_| GlassSurface::card(palette, cover)),
                    );
                }
            }
            LibraryTab::Favorites => {
                for fav_id in &data.favorites {
                    let id = fav_id.clone();
                    list = list.push(
                        container(
                            row![
                                column![
                                    text(data.title_of(fav_id))
                                        .size(14)
                                        .color(palette.text_primary),
                                    text(data.artist_of(fav_id))
                                        .size(12)
                                        .color(palette.text_secondary),
                                ]
                                .spacing(2),
                                Space::with_width(Length::Fill),
                                button(text("Play").size(12))
                                    .on_press(Message::PlayTrackId(id))
                                    .padding([6, 10]),
                            ]
                            .align_y(Alignment::Center),
                        )
                        .padding(10)
                        .style(move |_| GlassSurface::card(palette, cover)),
                    );
                }
            }
        }
        column![tabs, iced::widget::scrollable(list).height(Length::Fill)]
            .spacing(12)
            .height(Length::Fill)
            .into()
    }

    fn render_youtube_owned(
        &self,
        hits: &[MusicHit],
        palette: CypherPalette,
        cover: CoverPalette,
    ) -> Element<'_, Message> {
        let _ = youtube_view;
        let wv_open = self.app_state.youtube_wv.is_open();
        let search_bar = row![
            text_input("Buscar en YouTube Music...", &self.yt_query)
                .on_input(Message::YouTubeQueryChanged)
                .on_submit(Message::SearchYouTube)
                .padding(10),
            button(text("Buscar").size(13))
                .on_press(Message::SearchYouTube)
                .padding([10, 16]),
            button(text(if wv_open { "Ventana YT" } else { "YT Inactivo" }).size(12))
                .on_press(Message::ToggleYouTubeFloating)
                .padding([10, 12]),
        ]
        .spacing(8)
        .align_y(Alignment::Center);

        let mut list = column![].spacing(8);
        for hit in hits {
            let h_play = hit.clone();
            let h_dl = hit.clone();
            list = list.push(
                container(
                    row![
                        column![
                            text(hit.title.clone()).size(14).color(palette.text_primary),
                            text(hit.artist.clone()).size(12).color(palette.text_secondary),
                        ]
                        .spacing(2),
                        Space::with_width(Length::Fill),
                        button(text("Descargar").size(12))
                            .on_press(Message::EnqueueDownload(h_dl))
                            .padding([6, 10]),
                        button(text("Reproducir").size(12))
                            .on_press(Message::PlayYouTubeHit(h_play))
                            .padding([6, 12]),
                    ]
                    .spacing(8)
                    .align_y(Alignment::Center),
                )
                .padding(10)
                .style(move |_| GlassSurface::card(palette, cover)),
            );
        }
        column![search_bar, iced::widget::scrollable(list).height(Length::Fill)]
            .spacing(12)
            .height(Length::Fill)
            .into()
    }

    fn render_downloads_owned(
        &self,
        items: &[crate::youtube_wv::DownloadItem],
        palette: CypherPalette,
        cover: CoverPalette,
    ) -> Element<'_, Message> {
        let _ = downloads_view;
        let header = row![
            text("Descargas (yt-dlp)").size(20).color(palette.text_primary),
            Space::with_width(Length::Fill),
            button(text("Limpiar completadas").size(12))
                .on_press(Message::ClearCompletedDownloads)
                .padding([6, 12]),
        ]
        .align_y(Alignment::Center);

        let mut col = column![].spacing(8);
        for item in items {
            let st = match &item.status {
                crate::youtube_wv::DownloadStatus::Queued => "En cola".to_string(),
                crate::youtube_wv::DownloadStatus::Downloading => "Descargando...".to_string(),
                crate::youtube_wv::DownloadStatus::Completed(p) => {
                    format!("Completado: {}", p.display())
                }
                crate::youtube_wv::DownloadStatus::Failed(e) => format!("Error: {e}"),
            };
            col = col.push(
                container(
                    column![
                        text(item.title.clone()).size(14).color(palette.text_primary),
                        text(format!("{} · {}", item.artist, st))
                            .size(12)
                            .color(palette.text_secondary),
                    ]
                    .spacing(3),
                )
                .padding(10)
                .width(Length::Fill)
                .style(move |_| GlassSurface::card(palette, cover)),
            );
        }
        column![header, iced::widget::scrollable(col).height(Length::Fill)]
            .spacing(12)
            .height(Length::Fill)
            .into()
    }

    fn render_wrapped_owned(
        &self,
        data: &cypher_core::models::LibraryData,
        palette: CypherPalette,
        cover: CoverPalette,
    ) -> Element<'_, Message> {
        let _ = wrapped_view;
        let summary = WrappedBuilder::build(data, self.selected_wrapped_year);
        let window_label = cypher_core::wrapped::WrappedAvailability::window_label(self.selected_wrapped_year);
        let mut col = column![
            row![
                text(format!("Cypher Wrapped {}", summary.year))
                    .size(24)
                    .color(palette.text_primary),
                Space::with_width(Length::Fill),
                button(text("Exportar Tarjeta 1080px PNG"))
                    .on_press(Message::ExportWrappedPng(self.selected_wrapped_year))
                    .padding([8, 14]),
            ]
            .align_y(Alignment::Center),
            text(format!(
                "Ventana oficial: {window_label} · {} horas · {} plays · {} canciones",
                summary.total_hours(),
                summary.total_plays,
                summary.unique_tracks
            ))
            .size(13)
            .color(palette.text_secondary),
        ]
        .spacing(12);

        for t in summary.top_tracks {
            col = col.push(
                container(
                    row![
                        text(format!("#{} {} — {}", t.rank, t.title, t.artist))
                            .size(14)
                            .color(palette.text_primary),
                        Space::with_width(Length::Fill),
                        text(format!("{} plays", t.play_count))
                            .size(12)
                            .color(palette.text_secondary),
                    ]
                    .align_y(Alignment::Center),
                )
                .padding(8)
                .style(move |_| GlassSurface::card(palette, cover)),
            );
        }
        iced::widget::scrollable(col).height(Length::Fill).into()
    }

    fn render_settings_owned(
        &self,
        data: &cypher_core::models::LibraryData,
        oauth_email: Option<&str>,
        oauth_playlists: &[cypher_core::importers::YouTubePlaylistSummary],
        palette: CypherPalette,
        cover: CoverPalette,
    ) -> Element<'_, Message> {
        let _ = settings_view;
        let prefs = &data.preferences;
        let mut eq_sliders = row![].spacing(6);
        for (i, &freq) in crate::audio::EQ_BAND_FREQUENCIES.iter().enumerate() {
            let gain = prefs.equalizer_gains.get(i).copied().unwrap_or(0.0);
            let label = if freq >= 1000.0 {
                format!("{}k", (freq / 1000.0) as u32)
            } else {
                format!("{}", freq as u32)
            };
            eq_sliders = eq_sliders.push(
                column![
                    text(format!("{:+.0}", gain))
                        .size(10)
                        .color(palette.text_secondary),
                    iced::widget::slider(-12.0..=12.0, gain, move |v| Message::SetEqBand(i, v))
                        .step(0.5_f32)
                        .width(Length::Fixed(52.0)),
                    text(label).size(10).color(palette.text_tertiary),
                ]
                .spacing(4)
                .align_x(Alignment::Center),
            );
        }

        let oauth_text = match oauth_email {
            Some(e) => format!("Conectado como {e} ({} playlists)", oauth_playlists.len()),
            None => "Sin sesión OAuth activa (solo en memoria).".to_string(),
        };

        let col = column![
            text("Ajustes & Cuenta").size(22).color(palette.text_primary),
            container(
                row![
                    button(text("Editar Perfil"))
                        .on_press(Message::OpenDialog(ActiveDialog::ProfileSetup))
                        .padding([8, 12]),
                    button(text("Editor de Tema"))
                        .on_press(Message::OpenDialog(ActiveDialog::ThemeEditor))
                        .padding([8, 12]),
                    button(text(if prefs.reduce_motion {
                        "Movimiento Reducido: ON"
                    } else {
                        "Movimiento Reducido: OFF"
                    }))
                    .on_press(Message::ToggleReduceMotion)
                    .padding([8, 12]),
                    button(text("Cypher Connect QR"))
                        .on_press(Message::OpenDialog(ActiveDialog::ConnectServer))
                        .padding([8, 12]),
                ]
                .spacing(8),
            )
            .padding(14)
            .style(move |_| GlassSurface::card(palette, cover)),
            container(
                column![
                    row![
                        text("Ecualizador 10 Bandas (Biquad Nativo)")
                            .size(15)
                            .color(palette.text_primary),
                        Space::with_width(Length::Fill),
                        button(text(if prefs.equalizer_enabled {
                            "EQ Activo"
                        } else {
                            "EQ Desactivado"
                        }))
                        .on_press(Message::ToggleEqualizer)
                        .padding([6, 12]),
                    ]
                    .align_y(Alignment::Center),
                    eq_sliders,
                    row![
                        text(format!("Bass Boost: {:.0}%", prefs.bass_boost * 100.0))
                            .size(12)
                            .color(palette.text_secondary),
                        iced::widget::slider(0.0..=1.0, prefs.bass_boost, Message::SetBassBoost)
                            .step(0.05_f32)
                            .width(Length::Fixed(180.0)),
                    ]
                    .spacing(10)
                    .align_y(Alignment::Center),
                ]
                .spacing(10),
            )
            .padding(14)
            .style(move |_| GlassSurface::card(palette, cover)),
            container(
                column![
                    text("YouTube Music OAuth (Loopback 127.0.0.1)")
                        .size(15)
                        .color(palette.text_primary),
                    text(oauth_text).size(12).color(palette.text_secondary),
                    row![
                        text_input("Client Secret opcional...", &self.oauth_secret_input)
                            .on_input(Message::OAuthSecretChanged)
                            .padding(8),
                        button(text("Guardar Secreto"))
                            .on_press(Message::SaveOAuthSecret)
                            .padding([8, 12]),
                        button(text("Conectar Google"))
                            .on_press(Message::StartYouTubeOAuth)
                            .padding([8, 12]),
                    ]
                    .spacing(8),
                ]
                .spacing(8),
            )
            .padding(14)
            .style(move |_| GlassSurface::card(palette, cover)),
            container(
                row![
                    text(format!(
                        "Cypher Music Desktop v{} (Rust Nativo)",
                        cypher_core::updater::CURRENT_VERSION
                    ))
                    .size(13)
                    .color(palette.text_secondary),
                    Space::with_width(Length::Fill),
                    button(text("Buscar Actualizaciones"))
                        .on_press(Message::CheckUpdates)
                        .padding([8, 12]),
                ]
                .align_y(Alignment::Center),
            )
            .padding(14)
            .style(move |_| GlassSurface::card(palette, cover)),
        ]
        .spacing(12);
        iced::widget::scrollable(col).height(Length::Fill).into()
    }

    fn render_lyrics_owned(
        &self,
        lines: &[cypher_core::lyrics::LyricLine],
        position_ms: i64,
        palette: CypherPalette,
        cover: CoverPalette,
    ) -> Element<'_, Message> {
        let _ = lyrics_stage;
        let active_idx = lines
            .iter()
            .enumerate()
            .rev()
            .find(|(_, l)| l.at_ms >= 0 && l.at_ms <= position_ms)
            .map(|(i, _)| i);
        let header = row![
            text("Letras").size(16).color(palette.text_primary),
            Space::with_width(Length::Fill),
            button(text("LRCLIB").size(11))
                .on_press(Message::FetchLyricsOnline)
                .padding([4, 8]),
            button(text("PNG").size(11))
                .on_press(Message::OpenDialog(ActiveDialog::LyricCard))
                .padding([4, 8]),
        ]
        .spacing(6)
        .align_y(Alignment::Center);

        let mut col = column![].spacing(8);
        if lines.is_empty() {
            col = col.push(
                text("No hay letras cargadas para esta canción.")
                    .size(13)
                    .color(palette.text_secondary),
            );
        } else {
            for (idx, line) in lines.iter().enumerate() {
                let active = active_idx == Some(idx);
                let txt = text(line.text.clone())
                    .size(if active { 17 } else { 14 })
                    .color(if active {
                        palette.accent
                    } else {
                        palette.text_secondary
                    });
                if line.at_ms >= 0 {
                    col = col.push(button(txt).on_press(Message::SeekMs(line.at_ms)).padding([4, 6]));
                } else {
                    col = col.push(txt);
                }
            }
        }
        container(column![header, iced::widget::scrollable(col).height(Length::Fill)].spacing(12))
            .padding(14)
            .width(Length::Fixed(320.0))
            .height(Length::Fill)
            .style(move |_| GlassSurface::panel(palette, cover))
            .into()
    }

    fn render_dock_owned(
        &self,
        pb: &crate::audio::PlaybackState,
        palette: CypherPalette,
        cover: CoverPalette,
        is_fav: bool,
        shuffle: bool,
        repeat: &str,
    ) -> Element<'_, Message> {
        let _ = player_dock;
        let title = pb
            .track
            .as_ref()
            .map(|t| t.title.clone())
            .unwrap_or_else(|| "Sin reproducción".into());
        let artist = pb
            .track
            .as_ref()
            .map(|t| t.artist.clone())
            .unwrap_or_else(|| "Cypher".into());
        let track_id = pb.track.as_ref().map(|t| t.id.clone());

        let fav_btn = if let Some(id) = track_id {
            button(lucide::icon(
                lucide::HEART,
                16.0,
                if is_fav {
                    palette.accent
                } else {
                    palette.text_secondary
                },
            ))
            .on_press(Message::ToggleFavorite(id))
            .padding(6)
        } else {
            button(lucide::icon(lucide::HEART, 16.0, palette.text_tertiary)).padding(6)
        };

        let play_icon = if pb.playing { lucide::PAUSE } else { lucide::PLAY };
        let progress = if pb.duration_ms > 0 {
            (pb.position_ms as f32 / pb.duration_ms as f32).clamp(0.0, 1.0)
        } else {
            0.0
        };

        let left = row![
            column![
                text(title).size(14).color(palette.text_primary),
                text(artist).size(12).color(palette.text_secondary),
            ]
            .spacing(2)
            .width(Length::Fixed(210.0)),
            fav_btn,
        ]
        .spacing(8)
        .align_y(Alignment::Center);

        let center = column![
            row![
                button(text(if shuffle { "SHF*" } else { "SHF" }).size(11))
                    .on_press(Message::ToggleShuffle)
                    .padding([4, 8]),
                button(lucide::icon(lucide::SKIP_BACK, 16.0, palette.text_primary))
                    .on_press(Message::PlayPrevious)
                    .padding(6),
                button(lucide::icon(play_icon, 18.0, palette.on_accent))
                    .on_press(Message::TogglePlayback)
                    .padding(10),
                button(lucide::icon(lucide::SKIP_FORWARD, 16.0, palette.text_primary))
                    .on_press(Message::PlayNext)
                    .padding(6),
                button(text(format!("RPT:{repeat}")).size(11))
                    .on_press(Message::CycleRepeat)
                    .padding([4, 8]),
            ]
            .spacing(8)
            .align_y(Alignment::Center),
            row![
                text(crate::ui::player_ui::format_ms(pb.position_ms))
                    .size(11)
                    .color(palette.text_secondary),
                iced::widget::slider(0.0..=1.0, progress, Message::Seek)
                    .step(0.002_f32)
                    .width(Length::Fill),
                text(crate::ui::player_ui::format_ms(pb.duration_ms))
                    .size(11)
                    .color(palette.text_secondary),
            ]
            .spacing(8)
            .align_y(Alignment::Center),
        ]
        .spacing(4)
        .align_x(Alignment::Center)
        .width(Length::Fill);

        let right = row![
            button(lucide::icon(
                lucide::MIC,
                15.0,
                if self.lyrics_open {
                    palette.accent
                } else {
                    palette.text_secondary
                },
            ))
            .on_press(Message::ToggleLyricsPanel)
            .padding(6),
            button(text(if self.expanded_open { "Min" } else { "Cola" }).size(11))
                .on_press(Message::ToggleExpandedPlayer)
                .padding([6, 10]),
            button(text("Karaoke").size(11))
                .on_press(Message::ToggleFullscreenKaraoke)
                .padding([6, 10]),
            iced::widget::slider(0.0..=1.0, pb.volume, Message::SetVolume)
                .step(0.01_f32)
                .width(Length::Fixed(96.0)),
        ]
        .spacing(6)
        .align_y(Alignment::Center);

        container(
            row![left, center, right]
                .spacing(16)
                .align_y(Alignment::Center),
        )
        .padding([10, 16])
        .width(Length::Fill)
        .style(move |_| GlassSurface::panel(palette, cover))
        .into()
    }

    fn render_dialog_owned(
        &self,
        data: &cypher_core::models::LibraryData,
        palette: CypherPalette,
        cover: CoverPalette,
        connect_url: Option<String>,
        connect_qr: Option<cypher_core::pack::QrMatrix>,
        phone_status: Option<cypher_core::connect::PhoneStatus>,
    ) -> Element<'_, Message> {
        let content: Element<'_, Message> = match &self.dialog {
            ActiveDialog::ProfileSetup => column![
                text("Configuración de Perfil")
                    .size(20)
                    .color(palette.text_primary),
                text_input("Tu nombre...", &self.profile_name_input)
                    .on_input(Message::ProfileNameChanged)
                    .padding(10),
                row![
                    button(text("Elegir Avatar"))
                        .on_press(Message::PickAvatarImage)
                        .padding([8, 14]),
                    Space::with_width(Length::Fill),
                    button(text("Ahora no"))
                        .on_press(Message::CloseDialog)
                        .padding([8, 14]),
                    button(text("Guardar"))
                        .on_press(Message::SaveProfile)
                        .padding([8, 14]),
                ]
                .spacing(8),
            ]
            .spacing(12)
            .into(),
            ActiveDialog::AvatarCrop(path) => column![
                text("Recortar Avatar (1:1)")
                    .size(18)
                    .color(palette.text_primary),
                text(path.clone()).size(12).color(palette.text_secondary),
                iced::widget::slider(1.0..=3.0, self.avatar_zoom, Message::AvatarZoomChanged)
                    .step(0.1_f32),
                row![
                    Space::with_width(Length::Fill),
                    button(text("Cancelar"))
                        .on_press(Message::CloseDialog)
                        .padding([8, 14]),
                    button(text("Aplicar Avatar"))
                        .on_press(Message::ApplyAvatarCrop(path.clone()))
                        .padding([8, 14]),
                ]
                .spacing(8),
            ]
            .spacing(12)
            .into(),
            ActiveDialog::ThemeEditor => column![
                text("Editor de Tema & Acento")
                    .size(20)
                    .color(palette.text_primary),
                row![
                    button(text("Morado").size(12))
                        .on_press(Message::SetAccent(0xFF9D_7BB0))
                        .padding([6, 10]),
                    button(text("Cian").size(12))
                        .on_press(Message::SetAccent(0xFF00_E5FF))
                        .padding([6, 10]),
                    button(text("Verde").size(12))
                        .on_press(Message::SetAccent(0xFF22_C55E))
                        .padding([6, 10]),
                    button(text("Ámbar").size(12))
                        .on_press(Message::SetAccent(0xFFF5_9E0B))
                        .padding([6, 10]),
                ]
                .spacing(8),
                row![
                    text_input("#RRGGBB", &self.accent_hex_input)
                        .on_input(Message::AccentHexChanged)
                        .padding(8),
                    button(text("Aplicar"))
                        .on_press(Message::ApplyAccentHex)
                        .padding([8, 12]),
                ]
                .spacing(8),
                row![
                    Space::with_width(Length::Fill),
                    button(text("Cerrar"))
                        .on_press(Message::CloseDialog)
                        .padding([8, 14]),
                ],
            ]
            .spacing(12)
            .into(),
            ActiveDialog::TrackMetadata(id) => column![
                text("Editar Metadatos (lofty)")
                    .size(18)
                    .color(palette.text_primary),
                text_input("Título", &self.meta_title)
                    .on_input(Message::MetaTitleChanged)
                    .padding(8),
                text_input("Artista", &self.meta_artist)
                    .on_input(Message::MetaArtistChanged)
                    .padding(8),
                text_input("Álbum", &self.meta_album)
                    .on_input(Message::MetaAlbumChanged)
                    .padding(8),
                row![
                    Space::with_width(Length::Fill),
                    button(text("Cancelar"))
                        .on_press(Message::CloseDialog)
                        .padding([8, 14]),
                    button(text("Guardar"))
                        .on_press(Message::SaveTrackMetadata(id.clone()))
                        .padding([8, 14]),
                ]
                .spacing(8),
            ]
            .spacing(10)
            .into(),
            ActiveDialog::ConnectServer => {
                let mut col = column![
                    text("Cypher Connect (LAN)")
                        .size(20)
                        .color(palette.text_primary),
                    text(
                        connect_url.unwrap_or_else(|| {
                            "Servidor desactivado (puerto 0 en Ajustes)".into()
                        })
                    )
                    .size(13)
                    .color(palette.connect_accent),
                ]
                .spacing(10);
                if let Some(matrix) = connect_qr {
                    col = col.push(
                        iced::widget::canvas(crate::ui::dialogs::QrCanvas { matrix })
                            .width(Length::Fixed(180.0))
                            .height(Length::Fixed(180.0)),
                    );
                }
                if let Some(ps) = phone_status {
                    col = col.push(
                        text(format!("Móvil: {} — {}", ps.device_name, ps.title))
                            .size(13)
                            .color(palette.text_primary),
                    );
                }
                col = col.push(row![
                    Space::with_width(Length::Fill),
                    button(text("Cerrar"))
                        .on_press(Message::CloseDialog)
                        .padding([8, 14]),
                ]);
                col.into()
            }
            ActiveDialog::LyricCard => column![
                text("Exportar Tarjeta de Letras (PNG)")
                    .size(18)
                    .color(palette.text_primary),
                row![
                    Space::with_width(Length::Fill),
                    button(text("Cancelar"))
                        .on_press(Message::CloseDialog)
                        .padding([8, 14]),
                    button(text("Exportar PNG"))
                        .on_press(Message::ExportLyricCardPng)
                        .padding([8, 14]),
                ]
                .spacing(8),
            ]
            .spacing(12)
            .into(),
            ActiveDialog::CreatePlaylist => column![
                text("Nueva Playlist")
                    .size(18)
                    .color(palette.text_primary),
                text_input("Nombre de la playlist...", &self.playlist_name_input)
                    .on_input(Message::NewPlaylistNameChanged)
                    .padding(8),
                text(format!("Playlists actuales: {}", data.playlists.len()))
                    .size(12)
                    .color(palette.text_secondary),
                row![
                    Space::with_width(Length::Fill),
                    button(text("Cancelar"))
                        .on_press(Message::CloseDialog)
                        .padding([8, 14]),
                    button(text("Crear"))
                        .on_press(Message::ConfirmCreatePlaylist)
                        .padding([8, 14]),
                ]
                .spacing(8),
            ]
            .spacing(12)
            .into(),
            ActiveDialog::None => Space::with_width(0).into(),
        };

        container(
            container(content)
                .padding(24)
                .width(Length::Fixed(480.0))
                .style(move |_| GlassSurface::panel(palette, cover)),
        )
        .width(Length::Fill)
        .height(Length::Fill)
        .center_x(Length::Fill)
        .center_y(Length::Fill)
        .into()
    }
}

pub fn run_gui(single_instance: Option<SingleInstance>) -> iced::Result {
    let si_cell = std::sync::Mutex::new(single_instance);
    iced::application(CypherApp::title, CypherApp::update, CypherApp::view)
        .subscription(CypherApp::subscription)
        .window_size((1280.0, 820.0))
        .run_with(move || {
            let si = si_cell.lock().ok().and_then(|mut g| g.take());
            CypherApp::boot(si)
        })
}
