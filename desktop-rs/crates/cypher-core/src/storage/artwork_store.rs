use crate::storage::Storage;
use image::imageops::FilterType;
use image::GenericImageView;
use lru::LruCache;
use once_cell::sync::Lazy;
use regex::Regex;
use sha1::{Digest, Sha1};
use std::collections::HashMap;
use std::fs::{self, File};
use std::io::Write;
use std::num::NonZeroUsize;
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex};
use std::time::Duration;

const MAX_DECODE_DIM: u32 = 512;
const MAX_CACHE_BYTES: usize = 48 * 1024 * 1024;
const MAX_DOWNLOAD_BYTES: usize = 12 * 1024 * 1024;

static YT_IMG_RE: Lazy<Regex> = Lazy::new(|| {
    Regex::new(r"https?://i\.ytimg\.com/vi(?:_webp)?/([A-Za-z0-9_-]{6,})/").expect("valid yt regex")
});

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ArtworkStatus {
    Loading,
    Available,
    Missing,
    Corrupt,
    Offline,
}

#[derive(Debug, Clone)]
pub struct DecodedImage {
    pub width: u32,
    pub height: u32,
    pub rgba: Arc<Vec<u8>>,
}

impl DecodedImage {
    pub fn byte_size(&self) -> usize {
        self.rgba.len()
    }
}

#[derive(Debug, Clone)]
pub struct ArtworkLoad {
    pub image: Option<DecodedImage>,
    pub status: ArtworkStatus,
    pub source: Option<String>,
}

struct MemoryCache {
    lru: LruCache<String, ArtworkLoad>,
    bytes: usize,
    max_bytes: usize,
}

impl MemoryCache {
    fn new(max_bytes: usize) -> Self {
        Self {
            lru: LruCache::new(NonZeroUsize::new(256).expect("non-zero")),
            bytes: 0,
            max_bytes,
        }
    }

    fn get(&mut self, key: &str) -> Option<ArtworkLoad> {
        self.lru.get(key).cloned()
    }

    fn put(&mut self, key: String, load: ArtworkLoad) {
        let added = load.image.as_ref().map(|i| i.byte_size()).unwrap_or(0);
        if let Some(old) = self.lru.pop(&key) {
            self.bytes = self
                .bytes
                .saturating_sub(old.image.as_ref().map(|i| i.byte_size()).unwrap_or(0));
        }
        self.lru.put(key, load);
        self.bytes += added;
        while self.bytes > self.max_bytes && self.lru.len() > 1 {
            if let Some((_, evicted)) = self.lru.pop_lru() {
                self.bytes = self.bytes.saturating_sub(
                    evicted.image.as_ref().map(|i| i.byte_size()).unwrap_or(0),
                );
            } else {
                break;
            }
        }
    }

    fn remove(&mut self, key: &str) {
        if let Some(old) = self.lru.pop(key) {
            self.bytes = self
                .bytes
                .saturating_sub(old.image.as_ref().map(|i| i.byte_size()).unwrap_or(0));
        }
    }

    fn clear(&mut self) {
        self.lru.clear();
        self.bytes = 0;
    }
}

static MEMORY: Lazy<Mutex<MemoryCache>> = Lazy::new(|| Mutex::new(MemoryCache::new(MAX_CACHE_BYTES)));
static FOLDER_CACHE: Lazy<Mutex<HashMap<String, String>>> =
    Lazy::new(|| Mutex::new(HashMap::new()));
static HTTP_CLIENT: Lazy<reqwest::Client> = Lazy::new(|| {
    reqwest::Client::builder()
        .connect_timeout(Duration::from_secs(10))
        .timeout(Duration::from_secs(15))
        .user_agent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36")
        .build()
        .expect("http client")
});

pub struct ArtworkStore;

impl ArtworkStore {
    pub fn cache_dir() -> PathBuf {
        let dir = Storage::data_dir().join("artwork-cache");
        let _ = fs::create_dir_all(&dir);
        dir
    }

    pub fn peek(source: Option<&str>) -> Option<ArtworkLoad> {
        let src = source?.trim();
        if src.is_empty() {
            return None;
        }
        MEMORY.lock().ok()?.get(src)
    }

    pub fn clear_memory() {
        if let Ok(mut mem) = MEMORY.lock() {
            mem.clear();
        }
        if let Ok(mut fc) = FOLDER_CACHE.lock() {
            fc.clear();
        }
    }

    pub fn invalidate(source: Option<&str>) {
        let Some(src) = source.map(str::trim).filter(|s| !s.is_empty()) else {
            return;
        };
        if let Ok(mut mem) = MEMORY.lock() {
            mem.remove(src);
        }
        let _ = fs::remove_file(Self::cache_file(src));
    }

    pub fn folder_artwork_for(path: Option<&str>) -> Option<String> {
        let p = path?.trim();
        if p.is_empty() {
            return None;
        }
        let folder = Path::new(p).parent()?;
        let key = folder.to_string_lossy().to_string();
        if let Ok(guard) = FOLDER_CACHE.lock() {
            if let Some(found) = guard.get(&key) {
                return Some(found.clone());
            }
        }
        let bases = ["cover", "folder", "front", "albumart", "Cover", "Folder", "Front"];
        let exts = ["jpg", "jpeg", "png", "webp"];
        for base in bases {
            for ext in exts {
                let candidate = folder.join(format!("{base}.{ext}"));
                if candidate.is_file() {
                    let s = candidate.to_string_lossy().to_string();
                    if let Ok(mut guard) = FOLDER_CACHE.lock() {
                        guard.insert(key, s.clone());
                    }
                    return Some(s);
                }
            }
        }
        None
    }

    pub fn cached_file(source: Option<&str>) -> Option<String> {
        let src = source?.trim();
        if src.is_empty() {
            return None;
        }
        if !src.starts_with("http://") && !src.starts_with("https://") {
            return Path::new(src).is_file().then(|| src.to_string());
        }
        let f = Self::cache_file(src);
        f.is_file().then(|| f.to_string_lossy().to_string())
    }

    pub fn candidate_urls(source: &str) -> Vec<String> {
        let mut out = vec![source.to_string()];
        if let Some(cap) = YT_IMG_RE.captures(source) {
            if let Some(vid) = cap.get(1) {
                let video_id = vid.as_str();
                for quality in ["sddefault.jpg", "hqdefault.jpg", "mqdefault.jpg", "default.jpg"] {
                    let fallback = format!("https://i.ytimg.com/vi/{video_id}/{quality}");
                    if fallback != source {
                        out.push(fallback);
                    }
                }
            }
        } else if source.contains("googleusercontent.com") || source.contains("ggpht.com") {
            let base = source.split('=').next().unwrap_or("").trim_end();
            if !base.is_empty() && base != source {
                let medium = format!("{base}=w544-h544-l90-rj");
                if medium != source {
                    out.push(medium);
                }
                out.push(base.to_string());
            }
        }
        out
    }

    pub async fn ensure_cached_file(source: Option<&str>) -> Option<String> {
        let src = source?.trim();
        if src.is_empty() {
            return None;
        }
        if let Some(local) = Self::cached_file(Some(src)) {
            return Some(local);
        }
        if !src.starts_with("http://") && !src.starts_with("https://") {
            return None;
        }
        let bytes = Self::download_with_fallback(src).await?;
        if bytes.is_empty() {
            return None;
        }
        let target = Self::cache_file(src);
        Self::store_atomic(&target, &bytes);
        target.is_file().then(|| target.to_string_lossy().to_string())
    }

    pub async fn load(source: Option<&str>) -> ArtworkLoad {
        let Some(src) = source.map(str::trim).filter(|s| !s.is_empty()) else {
            return ArtworkLoad {
                image: None,
                status: ArtworkStatus::Missing,
                source: None,
            };
        };
        if let Some(hit) = Self::peek(Some(src)) {
            if hit.status != ArtworkStatus::Loading {
                return hit;
            }
        }

        let result = Self::resolve(src).await;
        if let Ok(mut mem) = MEMORY.lock() {
            mem.put(src.to_string(), result.clone());
        }
        result
    }

    async fn resolve(source: &str) -> ArtworkLoad {
        if !source.starts_with("http://") && !source.starts_with("https://") {
            let p = Path::new(source);
            if !p.is_file() {
                return ArtworkLoad {
                    image: None,
                    status: ArtworkStatus::Missing,
                    source: Some(source.to_string()),
                };
            }
            return match fs::read(p) {
                Ok(bytes) => Self::decode(&bytes, source),
                Err(_) => ArtworkLoad {
                    image: None,
                    status: ArtworkStatus::Corrupt,
                    source: Some(source.to_string()),
                },
            };
        }

        let cached = Self::cache_file(source);
        if cached.is_file() {
            if let Ok(bytes) = fs::read(&cached) {
                let load = Self::decode(&bytes, source);
                if load.status == ArtworkStatus::Available {
                    return load;
                }
            }
            let _ = fs::remove_file(&cached);
        }

        let Some(bytes) = Self::download_with_fallback(source).await else {
            return ArtworkLoad {
                image: None,
                status: ArtworkStatus::Offline,
                source: Some(source.to_string()),
            };
        };
        let load = Self::decode(&bytes, source);
        if load.status == ArtworkStatus::Available {
            Self::store_atomic(&cached, &bytes);
        }
        load
    }

    async fn download_with_fallback(source: &str) -> Option<Vec<u8>> {
        for candidate in Self::candidate_urls(source) {
            if let Ok(resp) = HTTP_CLIENT
                .get(&candidate)
                .header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
                .send()
                .await
            {
                if resp.status().is_success() {
                    if let Ok(bytes) = resp.bytes().await {
                        if !bytes.is_empty()
                            && bytes.len() <= MAX_DOWNLOAD_BYTES
                            && image::load_from_memory(&bytes).is_ok()
                        {
                            return Some(bytes.to_vec());
                        }
                    }
                }
            }
        }
        None
    }

    pub fn decode(bytes: &[u8], source: &str) -> ArtworkLoad {
        if bytes.is_empty() {
            return ArtworkLoad {
                image: None,
                status: ArtworkStatus::Corrupt,
                source: Some(source.to_string()),
            };
        }
        let Ok(img) = image::load_from_memory(bytes) else {
            return ArtworkLoad {
                image: None,
                status: ArtworkStatus::Corrupt,
                source: Some(source.to_string()),
            };
        };
        let (w, h) = img.dimensions();
        if w == 0 || h == 0 {
            return ArtworkLoad {
                image: None,
                status: ArtworkStatus::Corrupt,
                source: Some(source.to_string()),
            };
        }
        let resized = if w > MAX_DECODE_DIM || h > MAX_DECODE_DIM {
            img.resize(MAX_DECODE_DIM, MAX_DECODE_DIM, FilterType::Triangle)
        } else {
            img
        };
        let rgba = resized.to_rgba8();
        let (rw, rh) = rgba.dimensions();
        ArtworkLoad {
            image: Some(DecodedImage {
                width: rw,
                height: rh,
                rgba: Arc::new(rgba.into_raw()),
            }),
            status: ArtworkStatus::Available,
            source: Some(source.to_string()),
        }
    }

    fn store_atomic(target: &Path, bytes: &[u8]) {
        if let Some(parent) = target.parent() {
            let _ = fs::create_dir_all(parent);
        }
        let name = target
            .file_name()
            .and_then(|n| n.to_str())
            .unwrap_or("art.img");
        let tmp = target.with_file_name(format!("{name}.tmp"));
        if let Ok(mut f) = File::create(&tmp) {
            if f.write_all(bytes).is_ok() && f.sync_all().is_ok() && fs::rename(&tmp, target).is_err()
            {
                let _ = fs::copy(&tmp, target);
                let _ = fs::remove_file(&tmp);
            }
        }
    }

    pub fn cache_file(source: &str) -> PathBuf {
        let mut hasher = Sha1::new();
        hasher.update(source.as_bytes());
        let name = hex::encode(hasher.finalize());
        Self::cache_dir().join(format!("{name}.img"))
    }
}
