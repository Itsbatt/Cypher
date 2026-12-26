use std::path::PathBuf;

pub struct FilePicker;

impl FilePicker {
    pub fn pick_folder(title: &str) -> Option<PathBuf> {
        rfd::FileDialog::new().set_title(title).pick_folder()
    }

    pub fn pick_audio_files() -> Vec<PathBuf> {
        rfd::FileDialog::new()
            .set_title("Seleccionar archivos de audio")
            .add_filter("Audio", &["mp3", "flac", "ogg", "opus", "m4a", "aac", "wav"])
            .pick_files()
            .unwrap_or_default()
    }

    pub fn pick_image(title: &str) -> Option<PathBuf> {
        rfd::FileDialog::new()
            .set_title(title)
            .add_filter("Imágenes", &["png", "jpg", "jpeg", "webp"])
            .pick_file()
    }

    pub fn pick_backup_or_pack() -> Option<PathBuf> {
        rfd::FileDialog::new()
            .set_title("Importar paquete o respaldo de Cypher")
            .add_filter("Cypher Pack / Backup", &["cypherpack", "zip", "json", "csv"])
            .pick_file()
    }

    pub fn save_cypherpack(default_name: &str) -> Option<PathBuf> {
        rfd::FileDialog::new()
            .set_title("Exportar paquete Cypher")
            .set_file_name(default_name)
            .add_filter("Cypher Pack", &["cypherpack"])
            .save_file()
    }

    pub fn save_png(title: &str, default_name: &str) -> Option<PathBuf> {
        rfd::FileDialog::new()
            .set_title(title)
            .set_file_name(default_name)
            .add_filter("PNG", &["png"])
            .save_file()
    }
}
