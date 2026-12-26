use crate::state::ActiveDialog;
use crate::ui::app::Message;
use crate::ui::theme::{CoverPalette, CypherPalette, GlassSurface};
use cypher_core::connect::PhoneStatus;
use cypher_core::models::LibraryData;
use cypher_core::pack::QrMatrix;
use iced::widget::{button, canvas, column, container, row, slider, text, text_input, Space};
use iced::{Alignment, Color, Element, Length, Rectangle, Renderer, Theme};

pub struct QrCanvas {
    pub matrix: QrMatrix,
}

impl<M> canvas::Program<M> for QrCanvas {
    type State = ();

    fn draw(
        &self,
        _state: &Self::State,
        renderer: &Renderer,
        _theme: &Theme,
        bounds: Rectangle,
        _cursor: iced::mouse::Cursor,
    ) -> Vec<canvas::Geometry> {
        let mut frame = canvas::Frame::new(renderer, bounds.size());
        frame.fill_rectangle(
            iced::Point::ORIGIN,
            bounds.size(),
            Color::WHITE,
        );
        let n = self.matrix.width.max(1);
        let cell = (bounds.width.min(bounds.height) / (n as f32 + 4.0)).max(1.0);
        let offset = cell * 2.0;
        for y in 0..n {
            for x in 0..n {
                if self.matrix.is_dark(x, y) {
                    frame.fill_rectangle(
                        iced::Point::new(offset + x as f32 * cell, offset + y as f32 * cell),
                        iced::Size::new(cell, cell),
                        Color::BLACK,
                    );
                }
            }
        }
        vec![frame.into_geometry()]
    }
}

#[allow(clippy::too_many_arguments)]
pub fn render_dialog<'a>(
    dialog: &'a ActiveDialog,
    data: &'a LibraryData,
    palette: CypherPalette,
    cover: CoverPalette,
    profile_name_input: &'a str,
    accent_hex_input: &'a str,
    meta_title: &'a str,
    meta_artist: &'a str,
    meta_album: &'a str,
    playlist_name_input: &'a str,
    avatar_zoom: f32,
    connect_url: Option<&'a str>,
    connect_qr: Option<QrMatrix>,
    phone_status: Option<&'a PhoneStatus>,
) -> Option<Element<'a, Message>> {
    let content: Element<'a, Message> = match dialog {
        ActiveDialog::None => return None,
        ActiveDialog::ProfileSetup => column![
            text("Configuración de Perfil")
                .size(20)
                .color(palette.text_primary),
            text("Elige tu nombre visible en Cypher Desktop.")
                .size(13)
                .color(palette.text_secondary),
            text_input("Tu nombre...", profile_name_input)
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
            text(path).size(12).color(palette.text_secondary),
            row![
                text(format!("Zoom: {:.1}x", avatar_zoom))
                    .size(13)
                    .color(palette.text_primary),
                slider(1.0..=3.0, avatar_zoom, Message::AvatarZoomChanged).step(0.1_f32),
            ]
            .spacing(10)
            .align_y(Alignment::Center),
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
        ActiveDialog::ThemeEditor => {
            let presets = [
                ("Cypher Morado", 0xFF9D_7BB0_i64),
                ("Cian Neón", 0xFF00_E5FF_i64),
                ("Esmeralda", 0xFF22_C55E_i64),
                ("Ámbar Solar", 0xFFF5_9E0B_i64),
                ("Carmesí", 0xFFEF_4444_i64),
            ];
            let mut preset_row = row![].spacing(8);
            for (label, argb) in presets {
                preset_row = preset_row.push(
                    button(text(label).size(12))
                        .on_press(Message::SetAccent(argb))
                        .padding([6, 10]),
                );
            }
            column![
                text("Editor de Tema & Acento")
                    .size(20)
                    .color(palette.text_primary),
                preset_row,
                row![
                    text_input("#RRGGBB", accent_hex_input)
                        .on_input(Message::AccentHexChanged)
                        .padding(8),
                    button(text("Aplicar Hex"))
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
            .into()
        }
        ActiveDialog::TrackMetadata(track_id) => column![
            text("Editar Metadatos (lofty)")
                .size(18)
                .color(palette.text_primary),
            text_input("Título", meta_title)
                .on_input(Message::MetaTitleChanged)
                .padding(8),
            text_input("Artista", meta_artist)
                .on_input(Message::MetaArtistChanged)
                .padding(8),
            text_input("Álbum", meta_album)
                .on_input(Message::MetaAlbumChanged)
                .padding(8),
            row![
                Space::with_width(Length::Fill),
                button(text("Cancelar"))
                    .on_press(Message::CloseDialog)
                    .padding([8, 14]),
                button(text("Guardar Etiquetas"))
                    .on_press(Message::SaveTrackMetadata(track_id.clone()))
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
                    connect_url
                        .unwrap_or("Servidor desactivado (puerto 0 en Ajustes)")
                )
                .size(13)
                .color(palette.connect_accent),
            ]
            .spacing(10);

            if let Some(matrix) = connect_qr {
                col = col.push(
                    container(
                        canvas(QrCanvas { matrix })
                            .width(Length::Fixed(180.0))
                            .height(Length::Fixed(180.0)),
                    )
                    .padding(6),
                );
            }

            if let Some(ps) = phone_status {
                col = col.push(
                    text(format!(
                        "Móvil conectado: {} — {} ({})",
                        ps.device_name,
                        ps.title,
                        if ps.playing { "Reproduciendo" } else { "Pausado" }
                    ))
                    .size(13)
                    .color(palette.text_primary),
                );
            } else {
                col = col.push(
                    text("Escanea el QR con Cypher Android para vincular en la misma red Wi-Fi.")
                        .size(12)
                        .color(palette.text_secondary),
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
            text("Exportar Tarjeta de Letras (PNG 1080×1080)")
                .size(18)
                .color(palette.text_primary),
            text("Genera una tarjeta PNG lista para compartir con los colores de tu carátula.")
                .size(13)
                .color(palette.text_secondary),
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
            text_input("Nombre de la playlist...", playlist_name_input)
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
    };

    Some(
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
        .into(),
    )
}
