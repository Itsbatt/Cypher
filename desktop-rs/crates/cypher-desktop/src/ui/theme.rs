use cypher_core::models::{Preferences, ThemeColors};
use cypher_core::shared::{SharedHsvColor, ThemePaletteMath};
use iced::widget::container;
use iced::{Background, Border, Color, Shadow, Vector};

pub fn argb_to_color(argb: i64) -> Color {
    let u = argb as u64;
    let a = ((u >> 24) & 0xFF) as f32 / 255.0;
    let r = ((u >> 16) & 0xFF) as f32 / 255.0;
    let g = ((u >> 8) & 0xFF) as f32 / 255.0;
    let b = (u & 0xFF) as f32 / 255.0;
    Color::from_rgba(r, g, b, a)
}

pub fn with_alpha(c: Color, alpha: f32) -> Color {
    Color::from_rgba(c.r, c.g, c.b, alpha.clamp(0.0, 1.0))
}

#[derive(Debug, Clone, Copy)]
pub struct CypherPalette {
    pub accent: Color,
    pub connect_accent: Color,
    pub on_accent: Color,
    pub background: Color,
    pub surface: Color,
    pub card: Color,
    pub pill: Color,
    pub border: Color,
    pub separator: Color,
    pub text_primary: Color,
    pub text_secondary: Color,
    pub text_tertiary: Color,
    pub corner_radius: f32,
    pub glass_tint: f32,
    pub borders_enabled: bool,
}

impl CypherPalette {
    pub fn from_preferences(prefs: &Preferences) -> Self {
        let colors: ThemeColors = prefs.colors;
        let derived = ThemePaletteMath::derive_from_accent(prefs.accent);
        let connect = ThemePaletteMath::vivid_connect_argb(prefs.accent);
        let on_acc = ThemePaletteMath::best_on_color(derived.accent);
        Self {
            accent: argb_to_color(derived.accent),
            connect_accent: argb_to_color(connect),
            on_accent: argb_to_color(on_acc),
            background: argb_to_color(colors.background),
            surface: argb_to_color(colors.surface),
            card: argb_to_color(colors.card),
            pill: argb_to_color(colors.pill),
            border: argb_to_color(colors.border),
            separator: argb_to_color(colors.separator),
            text_primary: argb_to_color(colors.text_primary),
            text_secondary: argb_to_color(colors.text_secondary),
            text_tertiary: argb_to_color(colors.text_tertiary),
            corner_radius: prefs.corner_radius.clamp(8, 32) as f32,
            glass_tint: prefs.glass_tint.clamp(0.0, 0.35),
            borders_enabled: prefs.borders,
        }
    }
}

/// Colors extracted from the active track's artwork, driving `LiquidBackground` and `GlassSurface`.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct CoverPalette {
    pub primary: [f32; 4],
    pub secondary: [f32; 4],
    pub tertiary: [f32; 4],
}

impl CoverPalette {
    pub fn from_accent(accent_argb: i64) -> Self {
        let derived = ThemePaletteMath::derive_from_accent(accent_argb);
        let c1 = argb_to_color(derived.glass_color_1);
        let c2 = argb_to_color(derived.glass_color_2);
        let c3 = argb_to_color(derived.glass_color_3);
        Self {
            primary: [c1.r, c1.g, c1.b, 1.0],
            secondary: [c2.r, c2.g, c2.b, 1.0],
            tertiary: [c3.r, c3.g, c3.b, 1.0],
        }
    }

    pub fn from_rgba(rgba: &[u8], fallback_accent: i64) -> Self {
        if rgba.len() < 16 {
            return Self::from_accent(fallback_accent);
        }
        let mut best_score = -1.0f32;
        let mut best_argb = fallback_accent;
        for chunk in rgba.as_chunks::<4>().0.iter().step_by(17) {
            if chunk[3] < 200 {
                continue;
            }
            let argb = (0xFF_i64 << 24)
                | ((chunk[0] as i64) << 16)
                | ((chunk[1] as i64) << 8)
                | (chunk[2] as i64);
            let hsv = SharedHsvColor::from_argb(argb);
            let score = hsv.saturation * 0.7 + hsv.value * 0.3;
            if score > best_score && hsv.value > 0.18 {
                best_score = score;
                best_argb = argb;
            }
        }
        Self::from_accent(best_argb)
    }
}

/// Clean translucent glass aesthetic over `LiquidBackground` without hacking iced's internal pipeline.
pub struct GlassSurface;

impl GlassSurface {
    pub fn panel(palette: CypherPalette, cover: CoverPalette) -> container::Style {
        let tint_r = palette.surface.r * (1.0 - palette.glass_tint) + cover.primary[0] * palette.glass_tint;
        let tint_g = palette.surface.g * (1.0 - palette.glass_tint) + cover.primary[1] * palette.glass_tint;
        let tint_b = palette.surface.b * (1.0 - palette.glass_tint) + cover.primary[2] * palette.glass_tint;
        container::Style {
            background: Some(Background::Color(Color::from_rgba(
                tint_r, tint_g, tint_b, 0.78,
            ))),
            border: Border {
                color: if palette.borders_enabled {
                    with_alpha(palette.border, 0.45)
                } else {
                    Color::TRANSPARENT
                },
                width: if palette.borders_enabled { 1.0 } else { 0.0 },
                radius: palette.corner_radius.into(),
            },
            shadow: Shadow {
                color: Color::from_rgba(0.0, 0.0, 0.0, 0.32),
                offset: Vector::new(0.0, 8.0),
                blur_radius: 20.0,
            },
            text_color: Some(palette.text_primary),
        }
    }

    pub fn card(palette: CypherPalette, cover: CoverPalette) -> container::Style {
        let tint_r = palette.card.r * (1.0 - palette.glass_tint) + cover.secondary[0] * palette.glass_tint;
        let tint_g = palette.card.g * (1.0 - palette.glass_tint) + cover.secondary[1] * palette.glass_tint;
        let tint_b = palette.card.b * (1.0 - palette.glass_tint) + cover.secondary[2] * palette.glass_tint;
        container::Style {
            background: Some(Background::Color(Color::from_rgba(
                tint_r, tint_g, tint_b, 0.72,
            ))),
            border: Border {
                color: if palette.borders_enabled {
                    with_alpha(palette.border, 0.35)
                } else {
                    Color::TRANSPARENT
                },
                width: if palette.borders_enabled { 1.0 } else { 0.0 },
                radius: (palette.corner_radius * 0.75).max(8.0).into(),
            },
            shadow: Shadow {
                color: Color::from_rgba(0.0, 0.0, 0.0, 0.22),
                offset: Vector::new(0.0, 4.0),
                blur_radius: 12.0,
            },
            text_color: Some(palette.text_primary),
        }
    }
}
