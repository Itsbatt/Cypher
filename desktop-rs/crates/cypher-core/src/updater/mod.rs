use crate::storage::Storage;
use once_cell::sync::Lazy;
use regex::Regex;
use serde::Deserialize;
use sha2::{Digest, Sha256};
use std::cmp::Ordering;
use std::fs::{self, File};
use std::io::Write;
use std::path::PathBuf;
use std::process::Command;
use std::time::Duration;

pub const CURRENT_VERSION: &str = "1.7.3";
const GITHUB_RELEASES_API: &str = "https://api.github.com/repos/Itsbatt/Cypher/releases";
const CYPHER_MSI_UPGRADE_CODE: &str = "25A9F1C7B1F695C4B9E0F2F5F2B7A601";

static SHA256_RE: Lazy<Regex> =
    Lazy::new(|| Regex::new(r"(?i)\b([a-f0-9]{64})\b").expect("valid sha256 regex"));

static HTTP_CLIENT: Lazy<reqwest::Client> = Lazy::new(|| {
    reqwest::Client::builder()
        .connect_timeout(Duration::from_secs(10))
        .timeout(Duration::from_secs(15))
        .user_agent("CypherDesktop")
        .build()
        .expect("updater http client")
});

#[derive(Debug, Clone, Deserialize)]
pub struct GithubAsset {
    #[serde(default)]
    pub name: String,
    #[serde(rename = "browser_download_url", default)]
    pub download_url: String,
    #[serde(default)]
    pub size: u64,
}

#[derive(Debug, Clone, Deserialize)]
pub struct GithubRelease {
    #[serde(rename = "tag_name", default)]
    pub tag_name: String,
    #[serde(default)]
    pub name: String,
    #[serde(default)]
    pub body: String,
    #[serde(default)]
    pub prerelease: bool,
    #[serde(default)]
    pub assets: Vec<GithubAsset>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct AvailableUpdate {
    pub version: String,
    pub tag_name: String,
    pub release_notes: String,
    pub msi_url: String,
    pub msi_name: String,
    pub size_bytes: u64,
    pub expected_sha256: Option<String>,
}

pub struct DesktopUpdater;

impl DesktopUpdater {
    pub fn is_msi_installed() -> bool {
        if Storage::is_portable() {
            return false;
        }
        #[cfg(target_os = "windows")]
        {
            Command::new("reg.exe")
                .args([
                    "query",
                    &format!(
                        r"HKCU\Software\Microsoft\Installer\UpgradeCodes\{CYPHER_MSI_UPGRADE_CODE}"
                    ),
                ])
                .output()
                .map(|o| o.status.success())
                .unwrap_or(false)
        }
        #[cfg(not(target_os = "windows"))]
        {
            false
        }
    }

    pub async fn check_for_updates() -> Option<AvailableUpdate> {
        if !Self::is_msi_installed() {
            return None;
        }
        let resp = HTTP_CLIENT
            .get(GITHUB_RELEASES_API)
            .header("Accept", "application/vnd.github.v3+json")
            .send()
            .await
            .ok()?;
        if !resp.status().is_success() {
            return None;
        }
        let releases = resp.json::<Vec<GithubRelease>>().await.ok()?;
        let mut pc_releases: Vec<GithubRelease> = releases
            .into_iter()
            .filter(|r| {
                let lower = r.tag_name.to_lowercase();
                (lower.starts_with("pc-v") || lower.starts_with("pc-"))
                    && !r.prerelease
                    && r.assets
                        .iter()
                        .any(|a| a.name.to_lowercase().ends_with(".msi"))
            })
            .collect();

        pc_releases.sort_by(|a, b| {
            let va = strip_pc_tag(&a.tag_name);
            let vb = strip_pc_tag(&b.tag_name);
            Self::compare_versions(va, vb)
        });
        let latest = pc_releases.pop()?;
        let remote_version = strip_pc_tag(&latest.tag_name).to_string();
        if !Self::is_newer_version(CURRENT_VERSION, &remote_version) {
            return None;
        }
        let msi_asset = latest
            .assets
            .iter()
            .find(|a| a.name.to_lowercase().ends_with(".msi"))?
            .clone();
        let expected_sha = Self::fetch_expected_sha256(&latest, &msi_asset.name).await;

        Some(AvailableUpdate {
            version: remote_version,
            tag_name: latest.tag_name,
            release_notes: latest.body,
            msi_url: msi_asset.download_url,
            msi_name: msi_asset.name,
            size_bytes: msi_asset.size,
            expected_sha256: expected_sha,
        })
    }

    pub async fn download_and_prepare_msi<F>(
        update: &AvailableUpdate,
        mut on_progress: F,
    ) -> Result<PathBuf, String>
    where
        F: FnMut(f32),
    {
        let base_name = update
            .msi_name
            .rsplit(['/', '\\'])
            .next()
            .unwrap_or("CypherMusic.msi");
        let safe_name: String = base_name
            .chars()
            .map(|c| {
                if c.is_ascii_alphanumeric() || matches!(c, '.' | '_' | '-') {
                    c
                } else {
                    '_'
                }
            })
            .collect();
        if !safe_name.to_lowercase().ends_with(".msi") {
            return Err("El recurso del release no es un instalador MSI válido.".into());
        }

        let updates_dir = Storage::data_dir().join("updates");
        fs::create_dir_all(&updates_dir).map_err(|e| e.to_string())?;
        let target_msi = updates_dir.join(&safe_name);
        let temp_msi = updates_dir.join(format!("{safe_name}.tmp"));

        let resp = HTTP_CLIENT
            .get(&update.msi_url)
            .timeout(Duration::from_secs(600))
            .send()
            .await
            .map_err(|e| e.to_string())?;
        if !resp.status().is_success() {
            return Err(format!(
                "Error al descargar la actualización: HTTP {}",
                resp.status().as_u16()
            ));
        }

        let content_length = resp.content_length().unwrap_or(update.size_bytes);
        let bytes = resp.bytes().await.map_err(|e| e.to_string())?;
        let mut hasher = Sha256::new();
        hasher.update(&bytes);

        {
            let mut f = File::create(&temp_msi).map_err(|e| e.to_string())?;
            f.write_all(&bytes).map_err(|e| e.to_string())?;
            f.sync_all().map_err(|e| e.to_string())?;
        }
        if content_length > 0 {
            on_progress((bytes.len() as f32 / content_length as f32).clamp(0.0, 1.0));
        } else {
            on_progress(1.0);
        }

        if let Some(expected) = update
            .expected_sha256
            .as_deref()
            .filter(|s| !s.trim().is_empty())
        {
            let actual = hex::encode(hasher.finalize());
            if !actual.eq_ignore_ascii_case(expected) {
                let _ = fs::remove_file(&temp_msi);
                return Err("La verificación SHA-256 del instalador MSI falló.".into());
            }
        }

        if fs::rename(&temp_msi, &target_msi).is_err() {
            fs::copy(&temp_msi, &target_msi).map_err(|e| e.to_string())?;
            let _ = fs::remove_file(&temp_msi);
        }
        Ok(target_msi)
    }

    pub fn launch_msi_installer(msi_path: &std::path::Path) -> std::io::Result<()> {
        Command::new("msiexec.exe")
            .args(["/i", &msi_path.to_string_lossy()])
            .spawn()?;
        Ok(())
    }

    async fn fetch_expected_sha256(release: &GithubRelease, msi_name: &str) -> Option<String> {
        let asset = release.assets.iter().find(|a| {
            let l = a.name.to_lowercase();
            l.ends_with(".sha256") || l.contains("sha256sum") || l.contains("checksum")
        })?;
        let resp = HTTP_CLIENT.get(&asset.download_url).send().await.ok()?;
        if !resp.status().is_success() {
            return None;
        }
        let text = resp.text().await.ok()?;
        let lower_name = msi_name.to_lowercase();
        for line in text.lines() {
            if line.to_lowercase().contains(&lower_name) {
                if let Some(cap) = SHA256_RE.captures(line) {
                    return cap.get(1).map(|m| m.as_str().to_string());
                }
            }
        }
        None
    }

    pub fn compare_versions(a: &str, b: &str) -> Ordering {
        let a_parts: Vec<u32> = a.split('.').filter_map(|p| p.parse::<u32>().ok()).collect();
        let b_parts: Vec<u32> = b.split('.').filter_map(|p| p.parse::<u32>().ok()).collect();
        let max_len = a_parts.len().max(b_parts.len());
        for i in 0..max_len {
            let pa = *a_parts.get(i).unwrap_or(&0);
            let pb = *b_parts.get(i).unwrap_or(&0);
            if pa != pb {
                return pa.cmp(&pb);
            }
        }
        Ordering::Equal
    }

    pub fn is_newer_version(current: &str, remote: &str) -> bool {
        Self::compare_versions(remote, current) == Ordering::Greater
    }
}

fn strip_pc_tag(tag: &str) -> &str {
    tag.strip_prefix("pc-v")
        .or_else(|| tag.strip_prefix("PC-v"))
        .or_else(|| tag.strip_prefix("pc-"))
        .or_else(|| tag.strip_prefix("PC-"))
        .unwrap_or(tag)
}
