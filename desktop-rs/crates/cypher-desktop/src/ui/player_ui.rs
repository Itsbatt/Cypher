use crate::audio::PlaybackState;
use crate::ui::app::Message;
use crate::ui::lucide;
use crate::ui::theme::{CoverPalette, CypherPalette, GlassSurface};
use cypher_core::lyrics::LyricLine;
use iced::widget::{button, column, container, row, scrollable, slider, text, Space};
use iced::{Alignment, Element, Length};

pub fn format_ms(ms: i64) -> String {
    let total_secs = (ms.max(0) / 1000) as u64;
    let mins = total_secs / 60;
    let secs = total_secs % 60;
    format!("{mins}:{secs:02}")
}

#[allow(clippy::too_many_arguments)]
pub fn player_dock<'a>(
    pb: &'a PlaybackState,
    palette: CypherPalette,
    cover: CoverPalette,
    is_favorite: bool,
    shuffle: bool,
    repeat: &'a str,
    lyrics_open: bool,
    expanded_open: bool,
) -> Element<'a, Message> {
    let title = pb
        .track
        .as_ref()
        .map(|t| t.title.as_str())
        .unwrap_or("Sin reproducción");
    let artist = pb.track.as_ref().map(|t| t.artist.as_str()).unwrap_or("Cypher");
    let track_id = pb.track.as_ref().map(|t| t.id.clone());

    let fav_btn = if let Some(id) = track_id {
        button(lucide::icon(
            lucide::HEART,
            16.0,
            if is_favorite {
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

    let play_icon = if pb.playing { lucide::PAUSE } else { lucide::PLAY };
    let progress_frac = if pb.duration_ms > 0 {
        (pb.position_ms as f32 / pb.duration_ms as f32).clamp(0.0, 1.0)
    } else {
        0.0
    };

    let controls = row![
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
    .align_y(Alignment::Center);

    let timeline = row![
        text(format_ms(pb.position_ms))
            .size(11)
            .color(palette.text_secondary),
        slider(0.0..=1.0, progress_frac, Message::Seek)
            .step(0.002_f32)
            .width(Length::Fill),
        text(format_ms(pb.duration_ms))
            .size(11)
            .color(palette.text_secondary),
    ]
    .spacing(8)
    .align_y(Alignment::Center);

    let center = column![controls, timeline]
        .spacing(4)
        .align_x(Alignment::Center)
        .width(Length::Fill);

    let right = row![
        button(lucide::icon(
            lucide::MIC,
            15.0,
            if lyrics_open {
                palette.accent
            } else {
                palette.text_secondary
            },
        ))
        .on_press(Message::ToggleLyricsPanel)
        .padding(6),
        button(text(if expanded_open { "Min" } else { "Cola" }).size(11))
            .on_press(Message::ToggleExpandedPlayer)
            .padding([6, 10]),
        button(text("Karaoke").size(11))
            .on_press(Message::ToggleFullscreenKaraoke)
            .padding([6, 10]),
        slider(0.0..=1.0, pb.volume, Message::SetVolume)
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

pub fn lyrics_stage<'a>(
    lines: &'a [LyricLine],
    position_ms: i64,
    palette: CypherPalette,
    cover: CoverPalette,
) -> Element<'a, Message> {
    let active_idx = lines
        .iter()
        .enumerate()
        .rev()
        .find(|(_, l)| l.at_ms >= 0 && l.at_ms <= position_ms)
        .map(|(i, _)| i);

    let header = row![
        text("Letras").size(16).color(palette.text_primary),
        Space::with_width(Length::Fill),
        button(text("Buscar LRCLIB").size(11))
            .on_press(Message::FetchLyricsOnline)
            .padding([4, 10]),
        button(text("Tarjeta PNG").size(11))
            .on_press(Message::OpenDialog(crate::state::ActiveDialog::LyricCard))
            .padding([4, 10]),
    ]
    .spacing(6)
    .align_y(Alignment::Center);

    let body: Element<'a, Message> = if lines.is_empty() {
        container(
            text("No hay letras cargadas para esta canción.")
                .size(13)
                .color(palette.text_secondary),
        )
        .padding(16)
        .into()
    } else {
        let mut col = column![].spacing(8);
        for (idx, line) in lines.iter().enumerate() {
            let is_active = active_idx == Some(idx);
            let color = if is_active {
                palette.accent
            } else {
                palette.text_secondary
            };
            let size = if is_active { 17 } else { 14 };
            let txt = text(&line.text).size(size).color(color);
            if line.at_ms >= 0 {
                col = col.push(
                    button(txt)
                        .on_press(Message::SeekMs(line.at_ms))
                        .padding([4, 6]),
                );
            } else {
                col = col.push(txt);
            }
        }
        scrollable(col).height(Length::Fill).into()
    };

    container(column![header, body].spacing(12))
        .padding(14)
        .width(Length::Fixed(320.0))
        .height(Length::Fill)
        .style(move |_| GlassSurface::panel(palette, cover))
        .into()
}

pub fn fullscreen_karaoke_view(
    pb: &PlaybackState,
    lines: &[LyricLine],
    palette: CypherPalette,
    cover: CoverPalette,
) -> Element<'static, Message> {
    let title = pb
        .track
        .as_ref()
        .map(|t| t.title.clone())
        .unwrap_or_else(|| "Karaoke".into());
    let artist = pb
        .track
        .as_ref()
        .map(|t| t.artist.clone())
        .unwrap_or_default();

    let active_idx = lines
        .iter()
        .enumerate()
        .rev()
        .find(|(_, l)| l.at_ms >= 0 && l.at_ms <= pb.position_ms)
        .map(|(i, _)| i);

    let top = row![
        column![
            text(title).size(24).color(palette.text_primary),
            text(artist).size(15).color(palette.text_secondary),
        ]
        .spacing(2),
        Space::with_width(Length::Fill),
        button(text("Salir de Karaoke (Esc)").size(12))
            .on_press(Message::ToggleFullscreenKaraoke)
            .padding([8, 14]),
    ]
    .align_y(Alignment::Center);

    let mut lyrics_col = column![].spacing(16).align_x(Alignment::Center);
    if lines.is_empty() {
        lyrics_col = lyrics_col.push(
            text("Sin letras sincronizadas disponibles.")
                .size(22)
                .color(palette.text_secondary),
        );
    } else {
        for (idx, line) in lines.iter().enumerate() {
            let active = active_idx == Some(idx);
            lyrics_col = lyrics_col.push(
                text(line.text.clone())
                    .size(if active { 34 } else { 22 })
                    .color(if active {
                        palette.accent
                    } else {
                        palette.text_secondary
                    }),
            );
        }
    }

    container(
        column![
            top,
            scrollable(
                container(lyrics_col)
                    .width(Length::Fill)
                    .center_x(Length::Fill)
            )
            .height(Length::Fill),
        ]
        .spacing(24),
    )
    .padding(32)
    .width(Length::Fill)
    .height(Length::Fill)
    .style(move |_| GlassSurface::panel(palette, cover))
    .into()
}

pub fn expanded_player_view(
    pb: &PlaybackState,
    queue_titles: Vec<(usize, String, String)>,
    current_idx: Option<usize>,
    palette: CypherPalette,
    cover: CoverPalette,
) -> Element<'static, Message> {
    let title = pb
        .track
        .as_ref()
        .map(|t| t.title.clone())
        .unwrap_or_else(|| "Sin reproducción".into());
    let artist = pb
        .track
        .as_ref()
        .map(|t| t.artist.clone())
        .unwrap_or_default();
    let album = pb
        .track
        .as_ref()
        .map(|t| t.album.clone())
        .unwrap_or_default();

    let mut q_col = column![].spacing(6);
    for (idx, t, a) in queue_titles {
        let active = current_idx == Some(idx);
        q_col = q_col.push(
            button(
                row![
                    text(format!("{}. {}", idx + 1, t))
                        .size(13)
                        .color(if active {
                            palette.accent
                        } else {
                            palette.text_primary
                        }),
                    Space::with_width(Length::Fill),
                    text(a).size(12).color(palette.text_secondary),
                ]
                .align_y(Alignment::Center),
            )
            .width(Length::Fill)
            .on_press(Message::PlayQueueIndex(idx))
            .padding([6, 10]),
        );
    }

    container(
        column![
            row![
                text("Reproductor Expandido & Cola")
                    .size(18)
                    .color(palette.text_primary),
                Space::with_width(Length::Fill),
                button(text("Cerrar").size(12))
                    .on_press(Message::ToggleExpandedPlayer)
                    .padding([6, 12]),
            ],
            text(format!("{title} — {artist} ({album})"))
                .size(15)
                .color(palette.accent),
            scrollable(q_col).height(Length::Fill),
        ]
        .spacing(12),
    )
    .padding(20)
    .width(Length::Fill)
    .height(Length::Fill)
    .style(move |_| GlassSurface::panel(palette, cover))
    .into()
}
