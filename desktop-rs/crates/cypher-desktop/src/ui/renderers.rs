use cypher_core::shared::ThemePaletteMath;
use cypher_core::wrapped::WrappedSummary;
use std::path::Path;
use tiny_skia::{Color, FillRule, GradientStop, LinearGradient, Paint, PathBuilder, Pixmap, Point, SpreadMode, Transform};

fn argb_to_skia(argb: i64, alpha: f32) -> Color {
    let u = argb as u64;
    let r = ((u >> 16) & 0xFF) as f32 / 255.0;
    let g = ((u >> 8) & 0xFF) as f32 / 255.0;
    let b = (u & 0xFF) as f32 / 255.0;
    Color::from_rgba(r, g, b, alpha).unwrap_or(Color::BLACK)
}

fn fill_rounded_rect(
    pixmap: &mut Pixmap,
    x: f32,
    y: f32,
    w: f32,
    h: f32,
    r: f32,
    paint: &Paint<'_>,
) {
    let mut pb = PathBuilder::new();
    let r = r.min(w * 0.5).min(h * 0.5);
    pb.move_to(x + r, y);
    pb.line_to(x + w - r, y);
    pb.quad_to(x + w, y, x + w, y + r);
    pb.line_to(x + w, y + h - r);
    pb.quad_to(x + w, y + h, x + w - r, y + h);
    pb.line_to(x + r, y + h);
    pb.quad_to(x, y + h, x, y + h - r);
    pb.line_to(x, y + r);
    pb.quad_to(x, y, x + r, y);
    pb.close();
    if let Some(path) = pb.finish() {
        pixmap.fill_path(&path, paint, FillRule::Winding, Transform::identity(), None);
    }
}

/// Renders a 1080x1080 shareable Lyric Card PNG.
pub struct LyricCardRenderer;

impl LyricCardRenderer {
    pub fn render_png(
        accent_argb: i64,
        title: &str,
        artist: &str,
        lines: &[String],
        out_path: &Path,
    ) -> Result<(), String> {
        let mut pixmap = Pixmap::new(1080, 1080).ok_or_else(|| "Pixmap error".to_string())?;
        let derived = ThemePaletteMath::derive_from_accent(accent_argb);

        // Background gradient
        let grad = LinearGradient::new(
            Point::from_xy(0.0, 0.0),
            Point::from_xy(1080.0, 1080.0),
            vec![
                GradientStop::new(0.0, argb_to_skia(derived.glass_color_2, 1.0)),
                GradientStop::new(0.55, argb_to_skia(derived.background, 1.0)),
                GradientStop::new(1.0, argb_to_skia(derived.glass_color_3, 1.0)),
            ],
            SpreadMode::Pad,
            Transform::identity(),
        )
        .ok_or_else(|| "Gradient error".to_string())?;

        let bg_paint = Paint {
            shader: grad,
            ..Default::default()
        };
        fill_rounded_rect(&mut pixmap, 0.0, 0.0, 1080.0, 1080.0, 0.0, &bg_paint);

        // Glass card surface
        let mut card_paint = Paint::default();
        card_paint.set_color(argb_to_skia(derived.card, 0.85));
        fill_rounded_rect(&mut pixmap, 72.0, 72.0, 936.0, 936.0, 44.0, &card_paint);

        // Accent pill bar at top
        let mut acc_paint = Paint::default();
        acc_paint.set_color(argb_to_skia(derived.accent, 0.95));
        fill_rounded_rect(&mut pixmap, 120.0, 128.0, 180.0, 16.0, 8.0, &acc_paint);

        // Visual lyric line bars representing each selected lyric line
        let mut line_paint = Paint::default();
        line_paint.set_color(argb_to_skia(derived.text_primary, 0.92));
        for (idx, line) in lines.iter().take(6).enumerate() {
            let w = ((line.chars().count().clamp(8, 42) as f32) * 18.0).min(800.0);
            let y = 240.0 + (idx as f32) * 86.0;
            fill_rounded_rect(&mut pixmap, 120.0, y, w, 28.0, 14.0, &line_paint);
        }

        // Footer bar representing title & artist
        let mut sub_paint = Paint::default();
        sub_paint.set_color(argb_to_skia(derived.text_secondary, 0.80));
        let title_w = ((title.chars().count().clamp(6, 36) as f32) * 16.0).min(640.0);
        let artist_w = ((artist.chars().count().clamp(4, 28) as f32) * 14.0).min(480.0);
        fill_rounded_rect(&mut pixmap, 120.0, 848.0, title_w, 24.0, 12.0, &line_paint);
        fill_rounded_rect(&mut pixmap, 120.0, 892.0, artist_w, 18.0, 9.0, &sub_paint);

        pixmap
            .save_png(out_path)
            .map_err(|e| format!("Error guardando PNG: {e}"))
    }
}

/// Renders a 1080x1920 (1080px wide) Cypher Wrapped story card PNG.
pub struct WrappedCardRenderer;

impl WrappedCardRenderer {
    pub fn render_png(
        accent_argb: i64,
        summary: &WrappedSummary,
        out_path: &Path,
    ) -> Result<(), String> {
        let mut pixmap = Pixmap::new(1080, 1920).ok_or_else(|| "Pixmap error".to_string())?;
        let derived = ThemePaletteMath::derive_from_accent(accent_argb);

        let grad = LinearGradient::new(
            Point::from_xy(0.0, 0.0),
            Point::from_xy(1080.0, 1920.0),
            vec![
                GradientStop::new(0.0, argb_to_skia(derived.glass_color_1, 0.85)),
                GradientStop::new(0.45, argb_to_skia(derived.background, 1.0)),
                GradientStop::new(1.0, argb_to_skia(derived.glass_color_3, 1.0)),
            ],
            SpreadMode::Pad,
            Transform::identity(),
        )
        .ok_or_else(|| "Gradient error".to_string())?;

        let bg_paint = Paint {
            shader: grad,
            ..Default::default()
        };
        fill_rounded_rect(&mut pixmap, 0.0, 0.0, 1080.0, 1920.0, 0.0, &bg_paint);

        let mut card_paint = Paint::default();
        card_paint.set_color(argb_to_skia(derived.card, 0.82));
        fill_rounded_rect(&mut pixmap, 72.0, 140.0, 936.0, 1640.0, 52.0, &card_paint);

        let mut acc_paint = Paint::default();
        acc_paint.set_color(argb_to_skia(derived.accent, 0.95));
        let mut bar_bg = Paint::default();
        bar_bg.set_color(argb_to_skia(derived.pill, 0.85));

        // Render top artists share bars
        for (i, artist) in summary.top_artists.iter().take(5).enumerate() {
            let y = 420.0 + (i as f32) * 180.0;
            fill_rounded_rect(&mut pixmap, 130.0, y, 820.0, 36.0, 18.0, &bar_bg);
            let w = (820.0 * artist.share.clamp(0.08, 1.0)).max(64.0);
            fill_rounded_rect(&mut pixmap, 130.0, y, w, 36.0, 18.0, &acc_paint);
        }

        pixmap
            .save_png(out_path)
            .map_err(|e| format!("Error guardando Wrapped PNG: {e}"))
    }
}
