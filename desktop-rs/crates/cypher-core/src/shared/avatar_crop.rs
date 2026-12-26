#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct SquareCropRect {
    pub left: i32,
    pub top: i32,
    pub size: i32,
}

#[derive(Debug, Clone, Copy, PartialEq)]
pub struct PanBounds {
    pub max_offset_x: f32,
    pub max_offset_y: f32,
}

pub struct AvatarCropMath;

impl AvatarCropMath {
    pub fn compute_pan_bounds(
        image_width: i32,
        image_height: i32,
        viewport_px: f32,
        zoom: f32,
    ) -> PanBounds {
        if image_width <= 0 || image_height <= 0 || viewport_px <= 0.0 {
            return PanBounds {
                max_offset_x: 0.0,
                max_offset_y: 0.0,
            };
        }
        let safe_zoom = zoom.max(1.0);
        let base_scale = (viewport_px / image_width as f32).max(viewport_px / image_height as f32);
        let total_scale = base_scale * safe_zoom;
        let scaled_w = image_width as f32 * total_scale;
        let scaled_h = image_height as f32 * total_scale;
        PanBounds {
            max_offset_x: ((scaled_w - viewport_px) / 2.0).max(0.0),
            max_offset_y: ((scaled_h - viewport_px) / 2.0).max(0.0),
        }
    }

    pub fn compute_square_crop_rect(
        image_width: i32,
        image_height: i32,
        viewport_px: f32,
        zoom: f32,
        offset_x: f32,
        offset_y: f32,
    ) -> SquareCropRect {
        if image_width <= 0 || image_height <= 0 {
            return SquareCropRect {
                left: 0,
                top: 0,
                size: 1,
            };
        }
        if viewport_px <= 0.0 {
            let side = image_width.min(image_height);
            return SquareCropRect {
                left: (image_width - side) / 2,
                top: (image_height - side) / 2,
                size: side,
            };
        }
        let safe_zoom = zoom.max(1.0);
        let base_scale = (viewport_px / image_width as f32).max(viewport_px / image_height as f32);
        let total_scale = base_scale * safe_zoom;
        let scaled_w = image_width as f32 * total_scale;
        let scaled_h = image_height as f32 * total_scale;

        let bounds = Self::compute_pan_bounds(image_width, image_height, viewport_px, safe_zoom);
        let clamped_x = offset_x.clamp(-bounds.max_offset_x, bounds.max_offset_x);
        let clamped_y = offset_y.clamp(-bounds.max_offset_y, bounds.max_offset_y);

        let img_left = (viewport_px - scaled_w) / 2.0 + clamped_x;
        let img_top = (viewport_px - scaled_h) / 2.0 + clamped_y;

        let raw_left = ((-img_left) / total_scale)
            .round()
            .clamp(0.0, (image_width - 1) as f32) as i32;
        let raw_top = ((-img_top) / total_scale)
            .round()
            .clamp(0.0, (image_height - 1) as f32) as i32;
        let desired_size = ((viewport_px / total_scale).round() as i32).max(1);
        let max_avail = (image_width - raw_left).min(image_height - raw_top).max(1);
        SquareCropRect {
            left: raw_left,
            top: raw_top,
            size: desired_size.min(max_avail),
        }
    }
}
