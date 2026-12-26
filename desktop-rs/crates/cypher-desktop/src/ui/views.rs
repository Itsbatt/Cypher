use crate::audio::EQ_BAND_FREQUENCIES;
use crate::state::{ActiveDialog, LibraryTab};
use crate::ui::app::Message;
use crate::ui::theme::{CoverPalette, CypherPalette, GlassSurface};
use crate::youtube_wv::{DownloadItem, DownloadStatus};
use cypher_core::importers::{MusicHit, YouTubePlaylistSummary};
use cypher_core::models::LibraryData;
use cypher_core::shared::RecommendationDiversifier;
use cypher_core::wrapped::{WrappedAvailability, WrappedBuilder};
use iced::widget::{button, column, container, row, scrollable, slider, text, text_input, Space};
use iced::{Alignment, Element, Length};

pub fn home_feed_view<'a>(
    data: &'a LibraryData,
    palette: CypherPalette,
    cover: CoverPalette,
) -> Element<'a, Message> {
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

    let recs = RecommendationDiversifier::diversify_recommendations(
        data.tracks.clone(),
        |t| t.id.clone(),
        |t| t.artist.clone(),
        None,
        None,
        2,
        12,
    );

    let mut rec_col = column![text("Recomendado para ti").size(17).color(palette.text_primary)]
        .spacing(8);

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

    scrollable(column![greeting, stats_line, rec_col].spacing(16))
        .height(Length::Fill)
        .into()
}

pub fn library_view<'a>(
    data: &'a LibraryData,
    tab: LibraryTab,
    search_query: &'a str,
    selected_playlist: Option<&'a str>,
    palette: CypherPalette,
    cover: CoverPalette,
) -> Element<'a, Message> {
    let tabs = row![
        tab_btn("Canciones", LibraryTab::Songs, tab),
        tab_btn("Álbumes", LibraryTab::Albums, tab),
        tab_btn("Artistas", LibraryTab::Artists, tab),
        tab_btn("Playlists", LibraryTab::Playlists, tab),
        tab_btn("Favoritas", LibraryTab::Favorites, tab),
        Space::with_width(Length::Fill),
        button(text("+ Nueva Playlist").size(12))
            .on_press(Message::OpenDialog(ActiveDialog::CreatePlaylist))
            .padding([6, 12]),
    ]
    .spacing(6)
    .align_y(Alignment::Center);

    let body: Element<'a, Message> = match tab {
        LibraryTab::Songs => {
            let filtered = data.search(search_query);
            let mut col = column![].spacing(6);
            for track in filtered.into_iter().take(250) {
                let id = track.id.clone();
                let id_edit = track.id.clone();
                let id_fav = track.id.clone();
                let is_fav = data.is_favorite(&track.id);
                col = col.push(
                    container(
                        row![
                            column![
                                text(&track.title).size(14).color(palette.text_primary),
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
            scrollable(col).height(Length::Fill).into()
        }
        LibraryTab::Albums => {
            let mut col = column![].spacing(8);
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
                col = col.push(
                    container(r)
                        .padding(10)
                        .style(move |_| GlassSurface::card(palette, cover)),
                );
            }
            scrollable(col).height(Length::Fill).into()
        }
        LibraryTab::Artists => {
            let mut col = column![].spacing(8);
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
                col = col.push(
                    container(r)
                        .padding(10)
                        .style(move |_| GlassSurface::card(palette, cover)),
                );
            }
            scrollable(col).height(Length::Fill).into()
        }
        LibraryTab::Playlists => {
            let mut col = column![].spacing(8);
            for pl in &data.playlists {
                let id_play = pl.id.clone();
                let id_sel = pl.id.clone();
                let id_del = pl.id.clone();
                let is_sel = selected_playlist == Some(pl.id.as_str());
                col = col.push(
                    container(
                        row![
                            column![
                                text(&pl.name).size(15).color(if is_sel {
                                    palette.accent
                                } else {
                                    palette.text_primary
                                }),
                                text(format!("{} pistas · {}", pl.track_ids.len(), pl.origin))
                                    .size(12)
                                    .color(palette.text_secondary),
                            ]
                            .spacing(2),
                            Space::with_width(Length::Fill),
                            button(text("Ver").size(11))
                                .on_press(Message::SelectPlaylist(id_sel))
                                .padding([4, 8]),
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
            scrollable(col).height(Length::Fill).into()
        }
        LibraryTab::Favorites => {
            let mut col = column![].spacing(6);
            for fav_id in &data.favorites {
                let id = fav_id.clone();
                col = col.push(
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
            scrollable(col).height(Length::Fill).into()
        }
    };

    column![tabs, body].spacing(12).height(Length::Fill).into()
}

fn tab_btn<'a>(label: &'a str, target: LibraryTab, current: LibraryTab) -> Element<'a, Message> {
    let txt = if target == current {
        format!("[{label}]")
    } else {
        label.to_string()
    };
    button(text(txt).size(12))
        .on_press(Message::SelectLibraryTab(target))
        .padding([6, 12])
        .into()
}

pub fn youtube_view<'a>(
    yt_query: &'a str,
    hits: &'a [MusicHit],
    wv_open: bool,
    palette: CypherPalette,
    cover: CoverPalette,
) -> Element<'a, Message> {
    let search_bar = row![
        text_input("Buscar en YouTube Music...", yt_query)
            .on_input(Message::YouTubeQueryChanged)
            .on_submit(Message::SearchYouTube)
            .padding(10),
        button(text("Buscar").size(13))
            .on_press(Message::SearchYouTube)
            .padding([10, 16]),
        button(text(if wv_open { "Mostrar Ventana YT" } else { "YT Inactivo" }).size(12))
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
                        text(&hit.title).size(14).color(palette.text_primary),
                        text(&hit.artist).size(12).color(palette.text_secondary),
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

    column![search_bar, scrollable(list).height(Length::Fill)]
        .spacing(12)
        .height(Length::Fill)
        .into()
}

pub fn downloads_view<'a>(
    items: &'a [DownloadItem],
    palette: CypherPalette,
    cover: CoverPalette,
) -> Element<'a, Message> {
    let header = row![
        text("Descargas (yt-dlp)").size(20).color(palette.text_primary),
        Space::with_width(Length::Fill),
        button(text("Limpiar completadas").size(12))
            .on_press(Message::ClearCompletedDownloads)
            .padding([6, 12]),
    ]
    .align_y(Alignment::Center);

    let mut col = column![].spacing(8);
    if items.is_empty() {
        col = col.push(
            text("No hay descargas en cola.")
                .size(13)
                .color(palette.text_secondary),
        );
    } else {
        for item in items {
            let st = match &item.status {
                DownloadStatus::Queued => "En cola".to_string(),
                DownloadStatus::Downloading => "Descargando...".to_string(),
                DownloadStatus::Completed(p) => format!("Completado: {}", p.display()),
                DownloadStatus::Failed(e) => format!("Error: {e}"),
            };
            col = col.push(
                container(
                    column![
                        text(&item.title).size(14).color(palette.text_primary),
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
    }

    column![header, scrollable(col).height(Length::Fill)]
        .spacing(12)
        .height(Length::Fill)
        .into()
}

pub fn import_view<'a>(
    yt_playlist_input: &'a str,
    share_code_input: &'a str,
    palette: CypherPalette,
    cover: CoverPalette,
) -> Element<'a, Message> {
    let cards = column![
        text("Importar & Sincronizar")
            .size(22)
            .color(palette.text_primary),
        container(
            row![
                text("Carpeta de música local (MP3, FLAC, OGG, Opus, M4A, WAV)")
                    .size(14)
                    .color(palette.text_primary),
                Space::with_width(Length::Fill),
                button(text("Escanear Carpeta"))
                    .on_press(Message::PickAndScanFolder)
                    .padding([8, 14]),
            ]
            .align_y(Alignment::Center),
        )
        .padding(14)
        .style(move |_| GlassSurface::card(palette, cover)),
        container(
            row![
                text("Paquete .cypherpack, Backup ZIP de Android o CSV de Spotify")
                    .size(14)
                    .color(palette.text_primary),
                Space::with_width(Length::Fill),
                button(text("Importar Archivo"))
                    .on_press(Message::PickAndImportFile)
                    .padding([8, 14]),
                button(text("Exportar .cypherpack"))
                    .on_press(Message::ExportCypherPack)
                    .padding([8, 14]),
            ]
            .spacing(8)
            .align_y(Alignment::Center),
        )
        .padding(14)
        .style(move |_| GlassSurface::card(palette, cover)),
        container(
            row![
                text_input("URL o ID de playlist de YouTube Music...", yt_playlist_input)
                    .on_input(Message::YouTubePlaylistUrlChanged)
                    .padding(8),
                button(text("Importar YT"))
                    .on_press(Message::ImportYouTubePlaylist)
                    .padding([8, 14]),
            ]
            .spacing(8)
            .align_y(Alignment::Center),
        )
        .padding(14)
        .style(move |_| GlassSurface::card(palette, cover)),
        container(
            row![
                text_input("Código cypher://p2p?d=...", share_code_input)
                    .on_input(Message::ShareCodeChanged)
                    .padding(8),
                button(text("Importar Código"))
                    .on_press(Message::ImportShareCode)
                    .padding([8, 14]),
            ]
            .spacing(8)
            .align_y(Alignment::Center),
        )
        .padding(14)
        .style(move |_| GlassSurface::card(palette, cover)),
    ]
    .spacing(12);

    scrollable(cards).height(Length::Fill).into()
}

pub fn wrapped_view<'a>(
    data: &'a LibraryData,
    selected_year: i32,
    palette: CypherPalette,
    cover: CoverPalette,
) -> Element<'a, Message> {
    let summary = WrappedBuilder::build(data, selected_year);
    let window_label = WrappedAvailability::window_label(selected_year);

    let mut col = column![
        row![
            text(format!("Cypher Wrapped {}", summary.year))
                .size(24)
                .color(palette.text_primary),
            Space::with_width(Length::Fill),
            button(text("Exportar Tarjeta 1080px PNG"))
                .on_press(Message::ExportWrappedPng(selected_year))
                .padding([8, 14]),
        ]
        .align_y(Alignment::Center),
        text(format!(
            "Ventana oficial: {window_label} · {} horas · {} reproducciones · {} canciones únicas",
            summary.total_hours(),
            summary.total_plays,
            summary.unique_tracks
        ))
        .size(13)
        .color(palette.text_secondary),
    ]
    .spacing(12);

    if !summary.has_data() {
        col = col.push(
            text("Aún no hay estadísticas registradas para este año.")
                .size(14)
                .color(palette.text_secondary),
        );
    } else {
        col = col.push(text("Top Canciones").size(17).color(palette.accent));
        for t in &summary.top_tracks {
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
        col = col.push(text("Top Artistas").size(17).color(palette.accent));
        for a in &summary.top_artists {
            col = col.push(
                container(
                    row![
                        text(format!("#{} {}", a.rank, a.name))
                            .size(14)
                            .color(palette.text_primary),
                        Space::with_width(Length::Fill),
                        text(format!("{:.0}%", a.share * 100.0))
                            .size(12)
                            .color(palette.text_secondary),
                    ]
                    .align_y(Alignment::Center),
                )
                .padding(8)
                .style(move |_| GlassSurface::card(palette, cover)),
            );
        }
    }

    scrollable(col).height(Length::Fill).into()
}

pub fn settings_view<'a>(
    data: &'a LibraryData,
    oauth_email: Option<&'a str>,
    oauth_playlists: &'a [YouTubePlaylistSummary],
    oauth_secret_input: &'a str,
    palette: CypherPalette,
    cover: CoverPalette,
) -> Element<'a, Message> {
    let prefs = &data.preferences;

    let mut eq_sliders = row![].spacing(6);
    for (i, &freq) in EQ_BAND_FREQUENCIES.iter().enumerate() {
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
                slider(-12.0..=12.0, gain, move |v| Message::SetEqBand(i, v))
                    .step(0.5_f32)
                    .width(Length::Fixed(52.0)),
                text(label).size(10).color(palette.text_tertiary),
            ]
            .spacing(4)
            .align_x(Alignment::Center),
        );
    }

    let presets = ["FLAT", "ROCK", "POP", "BASS_BOOST", "VOCAL", "ELECTRONIC"];
    let mut preset_row = row![].spacing(6);
    for p in presets {
        preset_row = preset_row.push(
            button(text(p).size(11))
                .on_press(Message::SetEqPreset(p.to_string()))
                .padding([4, 8]),
        );
    }

    let col = column![
        text("Ajustes & Cuenta").size(22).color(palette.text_primary),
        // Appearance & Profile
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
        // Equalizer 10-band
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
                preset_row,
                eq_sliders,
                row![
                    text(format!("Bass Boost: {:.0}%", prefs.bass_boost * 100.0))
                        .size(12)
                        .color(palette.text_secondary),
                    slider(0.0..=1.0, prefs.bass_boost, Message::SetBassBoost)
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
        // YouTube OAuth
        container(
            column![
                text("YouTube Music OAuth (Loopback 127.0.0.1)")
                    .size(15)
                    .color(palette.text_primary),
                text(match oauth_email {
                    Some(email) => format!("Conectado como {email} ({} playlists)", oauth_playlists.len()),
                    None => "Sin sesión OAuth activa (solo en memoria).".into(),
                })
                .size(12)
                .color(palette.text_secondary),
                row![
                    text_input("Client Secret opcional...", oauth_secret_input)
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
        // Updates & Backup
        container(
            row![
                text(format!("Cypher Music Desktop v{} (Rust Nativo)", cypher_core::updater::CURRENT_VERSION))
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

    scrollable(col).height(Length::Fill).into()
}
