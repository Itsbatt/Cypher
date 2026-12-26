use std::path::PathBuf;

const AUDIO_EXTS: &[&str] = &["mp3", "flac", "ogg", "opus", "m4a", "aac", "wav"];

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum DroppedAction {
    ImportCypherPack(PathBuf),
    ImportBackup(PathBuf),
    ImportSpotifyCsv(PathBuf),
    ScanFolder(PathBuf),
    ImportAudioFiles(Vec<PathBuf>),
    ImportLyricsFile(PathBuf),
}

pub fn classify_dropped_paths(paths: &[PathBuf]) -> Vec<DroppedAction> {
    let mut actions = Vec::new();
    let mut audio_files = Vec::new();

    for path in paths {
        if path.is_dir() {
            actions.push(DroppedAction::ScanFolder(path.clone()));
            continue;
        }
        let ext = path
            .extension()
            .and_then(|e| e.to_str())
            .map(|e| e.to_lowercase())
            .unwrap_or_default();
        match ext.as_str() {
            "cypherpack" => actions.push(DroppedAction::ImportCypherPack(path.clone())),
            "zip" | "json" => actions.push(DroppedAction::ImportBackup(path.clone())),
            "csv" => actions.push(DroppedAction::ImportSpotifyCsv(path.clone())),
            "lrc" => actions.push(DroppedAction::ImportLyricsFile(path.clone())),
            e if AUDIO_EXTS.contains(&e) => audio_files.push(path.clone()),
            _ => {}
        }
    }

    if !audio_files.is_empty() {
        actions.push(DroppedAction::ImportAudioFiles(audio_files));
    }
    actions
}
