use qrcode::{Color, QrCode};

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct QrMatrix {
    pub width: usize,
    pub modules: Vec<bool>,
}

impl QrMatrix {
    pub fn is_dark(&self, x: usize, y: usize) -> bool {
        if x >= self.width || y >= self.width {
            return false;
        }
        self.modules[y * self.width + x]
    }
}

pub struct QrService;

impl QrService {
    pub fn generate(content: &str) -> Option<QrMatrix> {
        let code = QrCode::new(content.as_bytes()).ok()?;
        let width = code.width();
        let modules = code
            .into_colors()
            .into_iter()
            .map(|c| matches!(c, Color::Dark))
            .collect();
        Some(QrMatrix { width, modules })
    }
}
