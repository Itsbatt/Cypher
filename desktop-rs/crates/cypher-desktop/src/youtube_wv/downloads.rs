use cypher_core::importers::youtube_music::YouTubeMusic;
use std::path::PathBuf;
use std::sync::{Arc, Mutex};

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum DownloadStatus {
    Queued,
    Downloading,
    Completed(PathBuf),
    Failed(String),
}

#[derive(Debug, Clone)]
pub struct DownloadItem {
    pub video_id: String,
    pub title: String,
    pub artist: String,
    pub status: DownloadStatus,
}

#[derive(Clone, Default)]
pub struct DownloadManager {
    items: Arc<Mutex<Vec<DownloadItem>>>,
}

impl DownloadManager {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn snapshot(&self) -> Vec<DownloadItem> {
        self.items.lock().map(|g| g.clone()).unwrap_or_default()
    }

    pub fn enqueue(
        &self,
        video_id: String,
        title: String,
        artist: String,
        dest_folder: PathBuf,
        ytdlp_path: Option<String>,
    ) {
        if let Ok(mut list) = self.items.lock() {
            if list.iter().any(|i| i.video_id == video_id) {
                return;
            }
            list.push(DownloadItem {
                video_id: video_id.clone(),
                title,
                artist,
                status: DownloadStatus::Queued,
            });
        }

        let items = Arc::clone(&self.items);
        std::thread::spawn(move || {
            if let Ok(mut list) = items.lock() {
                if let Some(item) = list.iter_mut().find(|i| i.video_id == video_id) {
                    item.status = DownloadStatus::Downloading;
                }
            }
            let result = YouTubeMusic::download_to_folder(
                &video_id,
                &dest_folder,
                ytdlp_path.as_deref(),
            );
            if let Ok(mut list) = items.lock() {
                if let Some(item) = list.iter_mut().find(|i| i.video_id == video_id) {
                    item.status = match result {
                        Ok(path) => DownloadStatus::Completed(path),
                        Err(e) => DownloadStatus::Failed(e.to_string()),
                    };
                }
            }
        });
    }

    pub fn clear_completed(&self) {
        if let Ok(mut list) = self.items.lock() {
            list.retain(|i| !matches!(i.status, DownloadStatus::Completed(_)));
        }
    }
}
