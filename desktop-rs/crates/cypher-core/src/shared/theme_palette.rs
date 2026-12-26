/// Pure HSV colour model shared between Android (`:app`) and Windows (`:desktop`).
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct SharedHsvColor {
    pub hue: f32,
    pub saturation: f32,
    pub value: f32,
}

impl SharedHsvColor {
    pub fn to_argb(self, alpha: u8) -> i64 {
        let h = ((self.hue % 360.0) + 360.0) % 360.0;
        let v = self.value.clamp(0.0, 1.0);
        let s = self.saturation.clamp(0.0, 1.0);
        let c = v * s;
        let x = c * (1.0 - ((h / 60.0) % 2.0 - 1.0).abs());
        let m = v - c;
        let (r1, g1, b1) = if h < 60.0 {
            (c, x, 0.0)
        } else if h < 120.0 {
            (x, c, 0.0)
        } else if h < 180.0 {
            (0.0, c, x)
        } else if h < 240.0 {
            (0.0, x, c)
        } else if h < 300.0 {
            (x, 0.0, c)
        } else {
            (c, 0.0, x)
        };
        let r = ((r1 + m) * 255.0).round().clamp(0.0, 255.0) as i64;
        let g = ((g1 + m) * 255.0).round().clamp(0.0, 255.0) as i64;
        let b = ((b1 + m) * 255.0).round().clamp(0.0, 255.0) as i64;
        ((alpha as i64) << 24) | (r << 16) | (g << 8) | b
    }

    pub fn from_argb(argb: i64) -> Self {
        let u = argb as u64;
        let r = ((u >> 16) & 0xFF) as f32 / 255.0;
        let g = ((u >> 8) & 0xFF) as f32 / 255.0;
        let b = (u & 0xFF) as f32 / 255.0;
        let max = r.max(g).max(b);
        let min = r.min(g).min(b);
        let delta = max - min;
        let mut hue = if delta == 0.0 {
            0.0
        } else if (max - r).abs() < f32::EPSILON {
            60.0 * (((g - b) / delta) % 6.0)
        } else if (max - g).abs() < f32::EPSILON {
            60.0 * (((b - r) / delta) + 2.0)
        } else {
            60.0 * (((r - g) / delta) + 4.0)
        };
        if hue < 0.0 {
            hue += 360.0;
        }
        let saturation = if max == 0.0 { 0.0 } else { delta / max };
        Self {
            hue,
            saturation: saturation.clamp(0.0, 1.0),
            value: max.clamp(0.0, 1.0),
        }
    }
}

/// Full harmonious dark palette derived from a single accent colour.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct SharedDerivedPalette {
    pub accent: i64,
    pub background: i64,
    pub surface: i64,
    pub card: i64,
    pub pill: i64,
    pub border: i64,
    pub separator: i64,
    pub text_primary: i64,
    pub text_secondary: i64,
    pub text_tertiary: i64,
    pub glass_color_1: i64,
    pub glass_color_2: i64,
    pub glass_color_3: i64,
}

pub struct ThemePaletteMath;

impl ThemePaletteMath {
    pub const WHITE_ARGB: i64 = 0xFFFF_FFFF;
    pub const DARK_INK_ARGB: i64 = 0xFF0A_090C;

    /// WCAG 2.1 relative luminance in `[0.0, 1.0]` for an opaque ARGB colour.
    pub fn relative_luminance(argb: i64) -> f32 {
        fn linearize(channel: u8) -> f32 {
            let c = channel as f32 / 255.0;
            if c <= 0.03928 {
                c / 12.92
            } else {
                (((c + 0.055) / 1.055) as f64).powf(2.4) as f32
            }
        }
        let u = argb as u64;
        let r = linearize(((u >> 16) & 0xFF) as u8);
        let g = linearize(((u >> 8) & 0xFF) as u8);
        let b = linearize((u & 0xFF) as u8);
        (0.2126 * r + 0.7152 * g + 0.0722 * b).clamp(0.0, 1.0)
    }

    /// WCAG contrast ratio in `[1.0, 21.0]` between two opaque ARGB colours.
    pub fn contrast_ratio(fg_argb: i64, bg_argb: i64) -> f32 {
        let l1 = Self::relative_luminance(fg_argb);
        let l2 = Self::relative_luminance(bg_argb);
        let lighter = l1.max(l2);
        let darker = l1.min(l2);
        (lighter + 0.05) / (darker + 0.05)
    }

    /// Picks crisp white or dark ink so text/icons on `bg_argb` always have maximum contrast.
    pub fn best_on_color(bg_argb: i64) -> i64 {
        let white_contrast = Self::contrast_ratio(Self::WHITE_ARGB, bg_argb);
        let dark_contrast = Self::contrast_ratio(Self::DARK_INK_ARGB, bg_argb);
        if white_contrast >= dark_contrast {
            Self::WHITE_ARGB
        } else {
            Self::DARK_INK_ARGB
        }
    }

    /// Produces a brighter, more saturated variation of `accent_argb` for active Cypher Connect indicators.
    pub fn vivid_connect_argb(accent_argb: i64) -> i64 {
        let opaque = 0xFF00_0000_i64 | (accent_argb & 0x00FF_FFFF_i64);
        let hsv = SharedHsvColor::from_argb(opaque);
        if hsv.saturation < 0.08 {
            return Self::WHITE_ARGB;
        }
        let vivid_sat = (hsv.saturation + 0.30).clamp(0.55, 0.88);
        let vivid_val = hsv.value.max(0.96).clamp(0.92, 1.0);
        SharedHsvColor {
            hue: hsv.hue,
            saturation: vivid_sat,
            value: vivid_val,
        }
        .to_argb(255)
    }

    /// Finds an HSV colour with exact `hue` and `saturation` whose WCAG relative luminance matches `target_luminance`.
    pub fn color_at_luminance(hue: f32, saturation: f32, target_luminance: f32) -> i64 {
        let max_at_sat = SharedHsvColor {
            hue,
            saturation,
            value: 1.0,
        }
        .to_argb(255);
        if Self::relative_luminance(max_at_sat) < target_luminance {
            let mut lo_s = 0.0f32;
            let mut hi_s = saturation;
            let mut best = max_at_sat;
            for _ in 0..12 {
                let mid_s = (lo_s + hi_s) * 0.5;
                let candidate = SharedHsvColor {
                    hue,
                    saturation: mid_s,
                    value: 1.0,
                }
                .to_argb(255);
                best = candidate;
                if Self::relative_luminance(candidate) < target_luminance {
                    hi_s = mid_s;
                } else {
                    lo_s = mid_s;
                }
            }
            return best;
        }
        let mut lo = 0.0f32;
        let mut hi = 1.0f32;
        let mut best = SharedHsvColor {
            hue,
            saturation,
            value: target_luminance.clamp(0.0, 1.0),
        }
        .to_argb(255);
        for _ in 0..12 {
            let mid = (lo + hi) * 0.5;
            let candidate = SharedHsvColor {
                hue,
                saturation,
                value: mid,
            }
            .to_argb(255);
            best = candidate;
            if Self::relative_luminance(candidate) < target_luminance {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        best
    }

    pub fn derive_from_accent(accent_argb: i64) -> SharedDerivedPalette {
        let opaque_accent = 0xFF00_0000_i64 | (accent_argb & 0x00FF_FFFF_i64);
        let hsv = SharedHsvColor::from_argb(opaque_accent);
        let hue = hsv.hue;
        let base_sat = hsv.saturation;

        let sat = |scale: f32, max_sat: f32| -> f32 {
            if base_sat < 0.05 {
                0.0
            } else {
                (base_sat * scale).clamp(0.0, max_sat)
            }
        };

        let raw_lum = Self::relative_luminance(opaque_accent);
        let calibrated_accent = if raw_lum < 0.16 {
            let lifted_sat = if base_sat < 0.05 {
                0.0
            } else {
                base_sat.clamp(0.35, 0.78)
            };
            Self::color_at_luminance(hue, lifted_sat, 0.22)
        } else {
            opaque_accent
        };

        SharedDerivedPalette {
            accent: calibrated_accent,
            background: Self::color_at_luminance(hue, sat(0.85, 0.34), 0.009),
            surface: Self::color_at_luminance(hue, sat(0.85, 0.34), 0.014),
            card: Self::color_at_luminance(hue, sat(0.78, 0.30), 0.022),
            pill: Self::color_at_luminance(hue, sat(0.72, 0.28), 0.038),
            border: Self::color_at_luminance(hue, sat(0.65, 0.28), 0.085),
            separator: Self::color_at_luminance(hue, sat(0.65, 0.28), 0.050),
            text_primary: Self::color_at_luminance(hue, sat(0.10, 0.05), 0.91),
            text_secondary: Self::color_at_luminance(hue, sat(0.24, 0.14), 0.50),
            text_tertiary: Self::color_at_luminance(hue, sat(0.30, 0.18), 0.32),
            glass_color_1: calibrated_accent,
            glass_color_2: Self::color_at_luminance(hue, sat(0.80, 0.65), 0.12),
            glass_color_3: Self::color_at_luminance(hue, sat(0.85, 0.45), 0.025),
        }
    }
}
