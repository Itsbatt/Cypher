use crate::models::{LibraryData, Playlist, RemoteTrack};
use once_cell::sync::Lazy;
use regex::Regex;
use sha1::{Digest, Sha1};
use std::collections::{HashMap, HashSet};
use std::io::{Cursor, Read};
use std::time::{SystemTime, UNIX_EPOCH};
use unicode_normalization::UnicodeNormalization;
use uuid::Uuid;
use zip::ZipArchive;

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct SpotifyRow {
    pub playlist: String,
    pub title: String,
    pub artist: String,
    pub album: String,
    pub duration_ms: i64,
    pub isrc: Option<String>,
    pub uri: Option<String>,
    pub added_at: Option<String>,
    pub position: usize,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct CsvTable {
    pub name: String,
    pub header: Vec<String>,
    pub rows: Vec<Vec<String>>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ParseIssue {
    pub file: String,
    pub message: String,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct NamedCsv {
    pub name: String,
    pub bytes: Vec<u8>,
}

#[derive(Debug, Clone, Default)]
pub struct ZipInspection {
    pub csvs: Vec<NamedCsv>,
    pub issues: Vec<ParseIssue>,
    pub ignored: Vec<String>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord)]
pub enum MatchQuality {
    High,
    Medium,
    Low,
    None,
}

impl MatchQuality {
    pub fn as_str(&self) -> &'static str {
        match self {
            Self::High => "HIGH",
            Self::Medium => "MEDIUM",
            Self::Low => "LOW",
            Self::None => "NONE",
        }
    }
}

#[derive(Debug, Clone)]
pub struct ImportedEntry {
    pub row: SpotifyRow,
    pub target_id: String,
    pub quality: MatchQuality,
    pub reason: String,
    pub key: String,
    pub remote: Option<RemoteTrack>,
}

#[derive(Debug, Clone)]
pub struct PlaylistPlan {
    pub name: String,
    pub source_key: String,
    pub entries: Vec<ImportedEntry>,
    pub duplicates: usize,
}

impl PlaylistPlan {
    pub fn total(&self) -> usize {
        self.entries.len()
    }
    pub fn recognized(&self) -> usize {
        self.entries
            .iter()
            .filter(|e| e.quality != MatchQuality::None)
            .count()
    }
    pub fn doubtful(&self) -> usize {
        self.entries
            .iter()
            .filter(|e| e.quality == MatchQuality::Low)
            .count()
    }
    pub fn unmatched(&self) -> usize {
        self.entries
            .iter()
            .filter(|e| e.quality == MatchQuality::None)
            .count()
    }

    pub fn repoint(
        &mut self,
        key: &str,
        target_id: String,
        quality: MatchQuality,
        remote: Option<RemoteTrack>,
        reason: String,
    ) {
        for entry in &mut self.entries {
            if entry.key == key {
                entry.target_id = target_id.clone();
                entry.quality = quality;
                entry.remote = remote.clone();
                entry.reason = reason.clone();
            }
        }
    }
}

#[derive(Debug, Clone, Default)]
pub struct ImportPlan {
    pub playlists: Vec<PlaylistPlan>,
    pub issues: Vec<ParseIssue>,
    pub files: Vec<String>,
}

impl ImportPlan {
    pub fn songs(&self) -> usize {
        self.playlists.iter().map(|p| p.total()).sum()
    }
    pub fn recognized(&self) -> usize {
        self.playlists.iter().map(|p| p.recognized()).sum()
    }
    pub fn doubtful(&self) -> usize {
        self.playlists.iter().map(|p| p.doubtful()).sum()
    }
    pub fn unmatched(&self) -> usize {
        self.playlists.iter().map(|p| p.unmatched()).sum()
    }
    pub fn pending_youtube(&self) -> Vec<ImportedEntry> {
        self.playlists
            .iter()
            .flat_map(|p| {
                p.entries
                    .iter()
                    .filter(|e| e.quality == MatchQuality::None && e.remote.is_none())
                    .cloned()
            })
            .collect()
    }
}

pub struct SpotifyCsv;

impl SpotifyCsv {
    pub fn decode(bytes: &[u8]) -> String {
        let body = if bytes.len() >= 3 && bytes[0] == 0xEF && bytes[1] == 0xBB && bytes[2] == 0xBF {
            &bytes[3..]
        } else {
            bytes
        };
        if let Ok(s) = std::str::from_utf8(body) {
            return s.to_string();
        }
        // Fallback: Latin-1 / Windows-1252 single-byte mapping
        body.iter().map(|&b| b as char).collect()
    }

    pub fn detect_delimiter(header_line: &str) -> char {
        let mut outside = String::new();
        let mut quoted = false;
        for ch in header_line.chars() {
            if ch == '"' {
                quoted = !quoted;
            }
            if !quoted {
                outside.push(ch);
            }
        }
        [',', ';', '\t', '|']
            .into_iter()
            .max_by_key(|&c| outside.chars().filter(|&x| x == c).count())
            .unwrap_or(',')
    }

    pub fn split_records(text: &str, delimiter: char) -> Vec<Vec<String>> {
        let mut records = Vec::new();
        let mut field = String::new();
        let mut record = Vec::new();
        let mut quoted = false;
        let chars: Vec<char> = text.chars().collect();
        let mut idx = 0;
        while idx < chars.len() {
            let ch = chars[idx];
            if quoted && ch == '"' && idx + 1 < chars.len() && chars[idx + 1] == '"' {
                field.push('"');
                idx += 2;
                continue;
            } else if ch == '"' {
                quoted = !quoted;
            } else if !quoted && ch == delimiter {
                record.push(std::mem::take(&mut field));
            } else if !quoted && (ch == '\n' || ch == '\r') {
                if ch == '\r' && idx + 1 < chars.len() && chars[idx + 1] == '\n' {
                    idx += 1;
                }
                record.push(std::mem::take(&mut field));
                if record.iter().any(|c| !c.trim().is_empty()) {
                    records.push(std::mem::take(&mut record));
                } else {
                    record.clear();
                }
            } else {
                field.push(ch);
            }
            idx += 1;
        }
        if !field.is_empty() || !record.is_empty() {
            record.push(field);
            if record.iter().any(|c| !c.trim().is_empty()) {
                records.push(record);
            }
        }
        records
    }

    pub fn table(name: &str, bytes: &[u8]) -> Option<CsvTable> {
        let text = Self::decode(bytes);
        let text = text.trim_start_matches('\u{FEFF}');
        if text.trim().is_empty() {
            return None;
        }
        let first_line = text.lines().next().unwrap_or("");
        let delim = Self::detect_delimiter(first_line);
        let records = Self::split_records(text, delim);
        if records.len() < 2 {
            return None;
        }
        let header: Vec<String> = records[0].iter().map(|s| s.trim().to_string()).collect();
        let rows: Vec<Vec<String>> = records
            .into_iter()
            .skip(1)
            .filter(|r| r.iter().any(|c| !c.trim().is_empty()))
            .collect();
        Some(CsvTable {
            name: name.to_string(),
            header,
            rows,
        })
    }

    fn normalize_header(raw: &str) -> String {
        static PAREN_RE: Lazy<Regex> = Lazy::new(|| Regex::new(r"\(.*?\)").expect("paren"));
        static NON_ALNUM: Lazy<Regex> = Lazy::new(|| Regex::new(r"[^a-z0-9]+").expect("alnum"));
        let lowered = raw
            .to_lowercase()
            .replace(['á', 'à', 'ä'], "a")
            .replace(['é', 'è', 'ë'], "e")
            .replace(['í', 'ì', 'ï'], "i")
            .replace(['ó', 'ò', 'ö'], "o")
            .replace(['ú', 'ù', 'ü'], "u")
            .replace('ñ', "n");
        let no_paren = PAREN_RE.replace_all(&lowered, " ");
        NON_ALNUM.replace_all(&no_paren, " ").trim().to_string()
    }

    fn index_of(header: &[String], keys: &[&str]) -> Option<usize> {
        let normalized: Vec<String> = header.iter().map(|h| Self::normalize_header(h)).collect();
        for key in keys {
            if let Some(pos) = normalized.iter().position(|h| h == key) {
                return Some(pos);
            }
        }
        for key in keys {
            let prefix = format!("{key} ");
            if let Some(pos) = normalized
                .iter()
                .position(|h| h == key || h.starts_with(&prefix))
            {
                return Some(pos);
            }
        }
        None
    }

    pub fn rows_of(table: &CsvTable, fallback_playlist: &str) -> Vec<SpotifyRow> {
        let title_idx = Self::index_of(
            &table.header,
            &[
                "track name",
                "song",
                "title",
                "track",
                "nombre de la cancion",
                "cancion",
                "name",
            ],
        );
        let Some(title_i) = title_idx else {
            return Vec::new();
        };
        let artist_i = Self::index_of(
            &table.header,
            &[
                "artist name s",
                "artist names",
                "artist name",
                "artists",
                "artist",
                "artista",
                "interpretes",
            ],
        );
        let album_i = Self::index_of(&table.header, &["album name", "album", "album title", "disco"]);
        let playlist_i = Self::index_of(
            &table.header,
            &[
                "playlist name",
                "playlist",
                "playlist title",
                "lista",
                "nombre de la lista",
            ],
        );
        let dur_i = Self::index_of(
            &table.header,
            &[
                "duration ms",
                "track duration ms",
                "duration",
                "duracion",
                "length ms",
                "duration milliseconds",
            ],
        );
        let isrc_i = Self::index_of(&table.header, &["isrc", "isrc code", "isrcs"]);
        let uri_i = Self::index_of(
            &table.header,
            &[
                "track uri",
                "uri",
                "spotify uri",
                "spotify track id",
                "track id",
                "spotify id",
                "url",
            ],
        );
        let added_i = Self::index_of(
            &table.header,
            &[
                "added at",
                "added date",
                "added",
                "fecha de anadido",
                "fecha agregada",
            ],
        );
        let pos_i = Self::index_of(
            &table.header,
            &["position", "index", "track number", "no", "number", "pos"],
        );

        let mut counters: HashMap<String, usize> = HashMap::new();
        let mut out = Vec::new();
        for row in &table.rows {
            let cell = |idx: Option<usize>| -> String {
                idx.and_then(|i| row.get(i))
                    .map(|s| s.trim().to_string())
                    .unwrap_or_default()
            };
            let title = cell(Some(title_i));
            if title.is_empty() {
                continue;
            }
            let pl = {
                let raw = cell(playlist_i);
                if raw.is_empty() {
                    fallback_playlist.to_string()
                } else {
                    raw
                }
            };
            let order = *counters.entry(pl.clone()).or_insert(0);
            *counters.get_mut(&pl).unwrap() += 1;
            let pos = cell(pos_i).parse::<usize>().unwrap_or(order);

            out.push(SpotifyRow {
                playlist: pl,
                title,
                artist: cell(artist_i),
                album: cell(album_i),
                duration_ms: Self::parse_duration(&cell(dur_i)),
                isrc: {
                    let v = cell(isrc_i);
                    (!v.is_empty()).then_some(v)
                },
                uri: {
                    let v = cell(uri_i);
                    (!v.is_empty()).then_some(v)
                },
                added_at: {
                    let v = cell(added_i);
                    (!v.is_empty()).then_some(v)
                },
                position: pos,
            });
        }
        out
    }

    pub fn parse_duration(raw: &str) -> i64 {
        let clean = raw.trim().replace(' ', "");
        if clean.is_empty() {
            return 0;
        }
        if let Ok(ms) = clean.parse::<i64>() {
            return if (1..=86_400_000).contains(&ms) { ms } else { 0 };
        }
        let parts: Vec<&str> = clean.split(':').collect();
        if parts.len() == 2 || parts.len() == 3 {
            let nums: Vec<f64> = parts.iter().filter_map(|p| p.parse::<f64>().ok()).collect();
            if nums.len() == parts.len() {
                let total = if nums.len() == 2 {
                    nums[0] * 60.0 + nums[1]
                } else {
                    nums[0] * 3600.0 + nums[1] * 60.0 + nums[2]
                };
                return (total * 1000.0) as i64;
            }
        }
        clean
            .parse::<f64>()
            .map(|s| (s * 1000.0) as i64)
            .unwrap_or(0)
    }

    pub fn parse_file(name: &str, bytes: &[u8]) -> Result<Vec<SpotifyRow>, String> {
        let Some(table) = Self::table(name, bytes) else {
            return Err("No parece un CSV de Spotify.".into());
        };
        let rows = Self::rows_of(&table, &Self::fallback_name(name));
        if rows.is_empty() {
            Err("No se encontró una columna con el nombre de la canción.".into())
        } else {
            Ok(rows)
        }
    }

    pub fn fallback_name(file_name: &str) -> String {
        let base = file_name.rsplit(['/', '\\']).next().unwrap_or(file_name);
        let without_ext = base
            .strip_suffix(".csv")
            .or_else(|| base.strip_suffix(".CSV"))
            .unwrap_or(base)
            .trim();
        let cleaned = without_ext.replace(['_', '-'], " ").trim().to_string();
        if cleaned.is_empty() {
            "Spotify".into()
        } else if cleaned.eq_ignore_ascii_case("your library") {
            "Biblioteca de Spotify".into()
        } else if cleaned.eq_ignore_ascii_case("liked songs") {
            "Canciones que te gustan".into()
        } else if cleaned.eq_ignore_ascii_case("saved songs") {
            "Canciones guardadas".into()
        } else {
            cleaned
        }
    }
}

pub struct SpotifyZip;

impl SpotifyZip {
    pub const MAX_ENTRIES: usize = 200;
    pub const MAX_UNCOMPRESSED_BYTES: usize = 40 * 1024 * 1024;
    pub const MAX_ENTRY_BYTES: usize = 8 * 1024 * 1024;

    pub fn inspect(zip_bytes: &[u8]) -> ZipInspection {
        let is_zip = zip_bytes.len() >= 4
            && zip_bytes[0] == b'P'
            && zip_bytes[1] == b'K'
            && zip_bytes[2] == 3
            && zip_bytes[3] == 4;
        if !is_zip {
            return ZipInspection {
                issues: vec![ParseIssue {
                    file: "zip".into(),
                    message: "El archivo no es un ZIP válido.".into(),
                }],
                ..Default::default()
            };
        }

        let mut res = ZipInspection::default();
        let Ok(mut archive) = ZipArchive::new(Cursor::new(zip_bytes)) else {
            res.issues.push(ParseIssue {
                file: "zip".into(),
                message: "El archivo no es un ZIP válido.".into(),
            });
            return res;
        };

        let mut total = 0usize;
        for i in 0..archive.len() {
            if i >= Self::MAX_ENTRIES {
                res.issues.push(ParseIssue {
                    file: "zip".into(),
                    message: format!(
                        "El ZIP tiene más de {} archivos; no se abrió.",
                        Self::MAX_ENTRIES
                    ),
                });
                break;
            }
            let Ok(mut entry) = archive.by_index(i) else {
                continue;
            };
            if entry.is_dir() {
                continue;
            }
            let raw_name = entry.name().replace('\\', "/");
            if Self::unsafe_name(&raw_name) {
                res.issues.push(ParseIssue {
                    file: raw_name,
                    message: "Ruta no permitida dentro del ZIP (Zip Slip).".into(),
                });
                continue;
            }
            let leaf = raw_name.rsplit('/').next().unwrap_or(&raw_name);
            if raw_name.starts_with("__MACOSX/") || leaf.starts_with('.') {
                res.ignored.push(raw_name);
                continue;
            }
            if !raw_name.to_lowercase().ends_with(".csv") {
                res.ignored.push(raw_name);
                continue;
            }
            let mut buf = Vec::new();
            let mut chunk = [0u8; 16 * 1024];
            let mut entry_bytes = 0usize;
            loop {
                match entry.read(&mut chunk) {
                    Ok(0) => break,
                    Ok(n) => {
                        entry_bytes += n;
                        total += n;
                        if entry_bytes > Self::MAX_ENTRY_BYTES
                            || total > Self::MAX_UNCOMPRESSED_BYTES
                        {
                            res.issues.push(ParseIssue {
                                file: raw_name,
                                message: "El ZIP supera el límite de 40 MB descomprimidos.".into(),
                            });
                            return res;
                        }
                        buf.extend_from_slice(&chunk[..n]);
                    }
                    Err(_) => break,
                }
            }
            res.csvs.push(NamedCsv {
                name: leaf.to_string(),
                bytes: buf,
            });
        }
        res
    }

    pub fn unsafe_name(name: &str) -> bool {
        if name.starts_with('/') {
            return true;
        }
        let bytes = name.as_bytes();
        if bytes.len() >= 2 && bytes[0].is_ascii_alphabetic() && bytes[1] == b':' {
            return true;
        }
        name.split('/').any(|p| p == "..")
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct SpotifyCandidate {
    pub id: String,
    pub title: String,
    pub artist: String,
    pub duration_ms: i64,
    pub isrc: Option<String>,
}

static BRACKET_RE: Lazy<Regex> =
    Lazy::new(|| Regex::new(r"\([^)]*\)|\[[^\]]*]").expect("bracket"));
static TRAILING_DEC_RE: Lazy<Regex> = Lazy::new(|| {
    Regex::new(
        r"(?i)\s*[-–—]\s*(remaster(ed|izado)?.*|live.*|radio edit.*|album version.*|single version.*|deluxe.*|bonus track.*|mono.*|stereo.*|remix.*|feat\..*|ft\..*|with .*|from .*)$",
    )
    .expect("trailing")
});
static FEAT_TAIL_RE: Lazy<Regex> =
    Lazy::new(|| Regex::new(r"(?i)\b(feat|ft|featuring)\b.*$").expect("feat"));
static DECORATIONS_RE: Lazy<Regex> = Lazy::new(|| {
    Regex::new(
        r"(?i)\b(remaster(ed|izado)?|deluxe|edition|edicion|expanded|anniversary|bonus|explicit|mono|stereo|radio edit|album version|single version|feat|ft|featuring|prod|official|video|oficial|audio|lyrics?|letra|visualizer|extended|live|acoustic|demo|instrumental|sped up|slowed|reverb)\b",
    )
    .expect("decorations")
});
static NON_ALNUM_RE: Lazy<Regex> = Lazy::new(|| Regex::new(r"[^a-z0-9]+").expect("nonalnum"));
static NOISE_WS_RE: Lazy<Regex> = Lazy::new(|| Regex::new(r"\s+").expect("ws"));

pub struct SpotifyMatcher;

impl SpotifyMatcher {
    pub const MIN_SCORE: f64 = 0.45;

    pub fn normalize(raw: &str) -> String {
        let without_marks: String = raw
            .nfd()
            .filter(|&c| !('\u{0300}'..='\u{036F}').contains(&c))
            .collect();
        let lowered = without_marks.to_lowercase();
        let s1 = BRACKET_RE.replace_all(&lowered, " ");
        let s2 = TRAILING_DEC_RE.replace(&s1, " ");
        let s3 = FEAT_TAIL_RE.replace(&s2, " ");
        let s4 = DECORATIONS_RE.replace_all(&s3, " ");
        let s5 = NON_ALNUM_RE.replace_all(&s4, " ");
        NOISE_WS_RE.replace_all(s5.trim(), " ").to_string()
    }

    pub fn words(raw: &str) -> HashSet<String> {
        Self::normalize(raw)
            .split(' ')
            .filter(|w| !w.is_empty())
            .map(String::from)
            .collect()
    }

    pub fn isrc_key(raw: Option<&str>) -> Option<String> {
        raw.map(|s| s.trim().to_uppercase())
            .filter(|s| s.len() >= 8)
    }

    pub fn hash_key(title: &str, artist: &str) -> String {
        let mut hasher = Sha1::new();
        hasher.update(format!("{}|{}", Self::normalize(title), Self::normalize(artist)).as_bytes());
        let h = hex::encode(hasher.finalize());
        h[..16.min(h.len())].to_string()
    }

    pub fn duration_close(first: i64, second: i64) -> bool {
        if first <= 0 || second <= 0 {
            return true;
        }
        let diff = (first - second).abs();
        diff <= 4_000 || diff <= first.min(second) / 10
    }

    pub fn variant_mismatch(first: &str, second: &str) -> bool {
        const MARKERS: &[&str] = &[
            "live",
            "remix",
            "acoustic",
            "instrumental",
            "cover",
            "sped up",
            "slowed",
        ];
        let a = first.to_lowercase();
        let b = second.to_lowercase();
        MARKERS.iter().any(|m| a.contains(m) != b.contains(m))
    }

    pub fn candidates(data: &LibraryData) -> Vec<SpotifyCandidate> {
        let mut out: Vec<SpotifyCandidate> = data
            .tracks
            .iter()
            .map(|t| SpotifyCandidate {
                id: t.id.clone(),
                title: t.title.clone(),
                artist: t.artist.clone(),
                duration_ms: t.duration_ms,
                isrc: None,
            })
            .collect();
        for r in data.remote_tracks.iter().filter(|r| r.source == "YOUTUBE") {
            out.push(SpotifyCandidate {
                id: r.id.clone(),
                title: r.title.clone(),
                artist: r.artist.clone(),
                duration_ms: r.duration_ms,
                isrc: r.isrc.clone(),
            });
        }
        out
    }

    pub fn match_row<'a>(
        row: &SpotifyRow,
        pool: &'a [SpotifyCandidate],
    ) -> Option<(&'a SpotifyCandidate, MatchQuality)> {
        if let Some(isrc) = Self::isrc_key(row.isrc.as_deref()) {
            if let Some(found) = pool
                .iter()
                .find(|c| Self::isrc_key(c.isrc.as_deref()).as_deref() == Some(isrc.as_str()))
            {
                return Some((found, MatchQuality::High));
            }
        }
        let wanted = Self::normalize(&row.title);
        if wanted.is_empty() {
            return None;
        }
        let wanted_words = Self::words(&row.title);
        let artist = Self::normalize(&row.artist);
        let artist_words = Self::words(&row.artist);
        let mut best: Option<(&SpotifyCandidate, MatchQuality)> = None;

        for cand in pool {
            let title = Self::normalize(&cand.title);
            if title.is_empty() {
                continue;
            }
            let title_words = Self::words(&cand.title);
            let same_title = title == wanted;
            let contained = !same_title
                && wanted_words.len() >= 2
                && (wanted_words.iter().all(|w| title_words.contains(w))
                    || (title_words.len() >= 2
                        && title_words.iter().all(|w| wanted_words.contains(w))));
            if !same_title && !contained {
                continue;
            }
            if Self::variant_mismatch(&row.title, &cand.title) {
                continue;
            }

            let cand_artist = Self::normalize(&cand.artist);
            let cand_artist_words = Self::words(&cand.artist);
            let artist_exact = !artist.is_empty() && cand_artist == artist;
            let artist_loose = !artist.is_empty()
                && (cand_artist.contains(&artist)
                    || artist.contains(&cand_artist)
                    || artist_words
                        .iter()
                        .any(|w| w.len() > 1 && cand_artist_words.contains(w)));
            if !same_title && !artist_loose {
                continue;
            }
            let dur_ok = Self::duration_close(row.duration_ms, cand.duration_ms);
            let quality = if same_title && artist_exact && dur_ok {
                MatchQuality::High
            } else if same_title && (artist_loose || artist.is_empty()) && dur_ok {
                MatchQuality::Medium
            } else {
                MatchQuality::Low
            };
            if best.is_none_or(|(_, q)| quality < q) {
                best = Some((cand, quality));
            }
        }
        best
    }

    pub fn queries(title: &str, artist: &str) -> Vec<String> {
        let clean_title = {
            let n = Self::normalize(title);
            if n.is_empty() {
                title.trim().to_string()
            } else {
                n
            }
        };
        let first_artist = artist
            .split(',')
            .next()
            .unwrap_or("")
            .split(" & ")
            .next()
            .unwrap_or("")
            .split(" feat")
            .next()
            .unwrap_or("")
            .trim();

        let candidates = [
            format!("{title} {first_artist}"),
            format!("{clean_title} {first_artist}"),
            format!("{clean_title} {artist}"),
            clean_title,
        ];
        let mut seen = HashSet::new();
        let mut out = Vec::new();
        for c in candidates {
            let norm = NOISE_WS_RE.replace_all(&c, " ").trim().to_string();
            if !norm.is_empty() && seen.insert(norm.clone()) {
                out.push(norm);
            }
        }
        out
    }

    pub fn score(row: &SpotifyRow, cand: &SpotifyCandidate) -> f64 {
        let wanted_title = Self::words(&row.title);
        if wanted_title.is_empty() {
            return 0.0;
        }
        let found_title = Self::words(&cand.title);
        if found_title.is_empty() {
            return 0.0;
        }
        let overlap = wanted_title
            .iter()
            .filter(|w| found_title.contains(*w))
            .count() as f64
            / wanted_title.len() as f64;
        let reverse = found_title
            .iter()
            .filter(|w| wanted_title.contains(*w))
            .count() as f64
            / found_title.len() as f64;
        let exact = if Self::normalize(&row.title) == Self::normalize(&cand.title) {
            1.0
        } else {
            0.0
        };
        let title_score = (overlap * 0.60 + reverse * 0.20 + exact * 0.20).clamp(0.0, 1.0);

        let wanted_artist = Self::words(&row.artist);
        let found_artist = Self::words(&cand.artist);
        let artist_score = if wanted_artist.is_empty() {
            0.5
        } else {
            wanted_artist
                .iter()
                .filter(|w| found_artist.contains(*w))
                .count() as f64
                / wanted_artist.len() as f64
        };

        let duration_score = if row.duration_ms > 0 && cand.duration_ms > 0 {
            (1.0 - (row.duration_ms - cand.duration_ms).abs() as f64 / 30_000.0).clamp(0.0, 1.0)
        } else {
            0.5
        };

        title_score * 0.55 + artist_score * 0.30 + duration_score * 0.15
    }

    fn artist_agrees(row_artist: &str, found_artist: &str) -> bool {
        let wanted = Self::normalize(row_artist);
        let found = Self::normalize(found_artist);
        let found = found
            .strip_suffix("vevo")
            .unwrap_or(&found)
            .strip_suffix("topic")
            .unwrap_or(&found)
            .trim();
        if wanted.is_empty() || found.is_empty() {
            return false;
        }
        if found.contains(&wanted) || wanted.contains(found) {
            return true;
        }
        if found.replace(' ', "").contains(&wanted.replace(' ', "")) {
            return true;
        }
        let wanted_words = Self::words(row_artist);
        let found_words = Self::words(found_artist);
        if wanted_words.is_empty() {
            return false;
        }
        (wanted_words
            .iter()
            .filter(|w| found_words.contains(*w))
            .count() as f64
            / wanted_words.len() as f64)
            >= 0.5
    }

    pub fn pick<'a>(
        row: &SpotifyRow,
        hits: &'a [SpotifyCandidate],
    ) -> Option<(&'a SpotifyCandidate, MatchQuality)> {
        let viable: Vec<&SpotifyCandidate> = hits
            .iter()
            .filter(|h| !Self::variant_mismatch(&row.title, &h.title))
            .collect();
        let best = viable.into_iter().max_by(|a, b| {
            Self::score(row, a)
                .partial_cmp(&Self::score(row, b))
                .unwrap_or(std::cmp::Ordering::Equal)
        })?;
        if Self::score(row, best) < Self::MIN_SCORE {
            return None;
        }
        let wanted = Self::normalize(&row.title);
        let wanted_words = Self::words(&row.title);
        let artist_words = Self::words(&best.artist);
        let found_words = Self::words(&best.title);
        let extras: Vec<&String> = found_words
            .iter()
            .filter(|w| !wanted_words.contains(*w))
            .collect();
        let same_title = Self::normalize(&best.title) == wanted
            || (!wanted_words.is_empty()
                && wanted_words.iter().all(|w| found_words.contains(w))
                && (extras.len() <= 2 || extras.iter().all(|w| artist_words.contains(*w))));
        let quality = if same_title && Self::artist_agrees(&row.artist, &best.artist) {
            MatchQuality::Medium
        } else {
            MatchQuality::Low
        };
        Some((best, quality))
    }

    pub fn plan(
        rows: Vec<SpotifyRow>,
        data: &LibraryData,
        issues: Vec<ParseIssue>,
        files: Vec<String>,
    ) -> ImportPlan {
        let pool = Self::candidates(data);
        let mut grouped: HashMap<String, Vec<SpotifyRow>> = HashMap::new();
        for row in rows {
            let name = if row.playlist.trim().is_empty() {
                "Spotify".to_string()
            } else {
                row.playlist.clone()
            };
            grouped.entry(name).or_default().push(row);
        }

        let mut plans: Vec<PlaylistPlan> = grouped
            .into_iter()
            .map(|(name, mut list)| {
                list.sort_by_key(|r| r.position);
                let mut seen = HashSet::new();
                let mut duplicates = 0usize;
                let mut entries = Vec::new();
                let playlist_key = format!("spotify:{}", Self::normalize(&name));
                for row in list {
                    let matched = Self::match_row(&row, &pool);
                    let target_id = matched
                        .map(|(c, _)| c.id.clone())
                        .unwrap_or_else(|| format!("sp_{}", Self::hash_key(&row.title, &row.artist)));
                    if !seen.insert(target_id.clone()) {
                        duplicates += 1;
                        continue;
                    }
                    let quality = matched.map(|(_, q)| q).unwrap_or(MatchQuality::None);
                    let reason = match quality {
                        MatchQuality::None => "Sin coincidencia en la biblioteca".into(),
                        MatchQuality::High => {
                            if row.isrc.is_some() {
                                "ISRC".into()
                            } else {
                                "Título y artista exactos".into()
                            }
                        }
                        MatchQuality::Medium => "Título exacto, artista compatible".into(),
                        MatchQuality::Low => "Solo coincide el título".into(),
                    };
                    let key = format!("{playlist_key}#{}", entries.len());
                    entries.push(ImportedEntry {
                        row,
                        target_id,
                        quality,
                        reason,
                        key,
                        remote: None,
                    });
                }
                PlaylistPlan {
                    name,
                    source_key: playlist_key,
                    entries,
                    duplicates,
                }
            })
            .collect();
        plans.sort_by_key(|p| p.name.to_lowercase());
        ImportPlan {
            playlists: plans,
            issues,
            files,
        }
    }
}

pub struct SpotifyImportApplyResult {
    pub data: LibraryData,
    pub created: Vec<Playlist>,
    pub updated: Vec<Playlist>,
    pub remote_added: usize,
}

pub struct SpotifyImportApply;

impl SpotifyImportApply {
    pub fn apply(
        data: &LibraryData,
        plan: &ImportPlan,
        update_existing: bool,
        selected: Option<&HashSet<String>>,
    ) -> SpotifyImportApplyResult {
        let now = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map(|d| d.as_millis() as i64)
            .unwrap_or(0);
        let mut doc = data.clone();
        let mut created = Vec::new();
        let mut updated = Vec::new();
        let mut remote_added = 0usize;

        for planned in &plan.playlists {
            if let Some(sel) = selected {
                if !sel.contains(&planned.source_key) {
                    continue;
                }
            }
            let mut seen_new = HashSet::new();
            for entry in &planned.entries {
                if doc.track(&entry.target_id).is_some()
                    || doc.remote_track(&entry.target_id).is_some()
                    || !seen_new.insert(entry.target_id.clone())
                {
                    continue;
                }
                let remote = if let Some(ref r) = entry.remote {
                    let mut c = r.clone();
                    c.id = entry.target_id.clone();
                    if entry.row.isrc.is_some() {
                        c.isrc = entry.row.isrc.clone();
                    }
                    c.confidence = Some(entry.quality.as_str().to_string());
                    c.updated_at = now;
                    c
                } else {
                    RemoteTrack {
                        id: entry.target_id.clone(),
                        video_id: String::new(),
                        title: entry.row.title.clone(),
                        artist: entry.row.artist.clone(),
                        album: entry.row.album.clone(),
                        duration_ms: entry.row.duration_ms,
                        artwork_url: None,
                        source: "SPOTIFY".into(),
                        available: false,
                        isrc: entry.row.isrc.clone(),
                        confidence: Some(entry.quality.as_str().to_string()),
                        matched_track_id: None,
                        updated_at: now,
                    }
                };
                doc.remote_tracks.push(remote);
                remote_added += 1;
            }

            let mut id_seen = HashSet::new();
            let ids: Vec<String> = planned
                .entries
                .iter()
                .map(|e| e.target_id.clone())
                .filter(|id| id_seen.insert(id.clone()))
                .collect();

            if let Some(pos) = doc.playlists.iter().position(|p| {
                p.origin == "SPOTIFY" && p.source_url.as_deref() == Some(&planned.source_key)
            }) {
                if update_existing {
                    let existing = &mut doc.playlists[pos];
                    let mut ex_seen: HashSet<String> = existing.track_ids.iter().cloned().collect();
                    for id in ids {
                        if ex_seen.insert(id.clone()) {
                            existing.track_ids.push(id);
                        }
                    }
                    existing.updated_at = now;
                    updated.push(existing.clone());
                    continue;
                }
                let pl = Playlist {
                    id: Uuid::new_v4().to_string(),
                    name: format!("{} (importada)", planned.name),
                    description: format!("Importada de Spotify · {} canciones", planned.total()),
                    track_ids: ids,
                    created_at: now,
                    updated_at: now,
                    artwork: None,
                    origin: "SPOTIFY".into(),
                    source_url: Some(planned.source_key.clone()),
                };
                doc.playlists.push(pl.clone());
                created.push(pl);
            } else {
                let pl = Playlist {
                    id: Uuid::new_v4().to_string(),
                    name: planned.name.clone(),
                    description: format!("Importada de Spotify · {} canciones", planned.total()),
                    track_ids: ids,
                    created_at: now,
                    updated_at: now,
                    artwork: None,
                    origin: "SPOTIFY".into(),
                    source_url: Some(planned.source_key.clone()),
                };
                doc.playlists.push(pl.clone());
                created.push(pl);
            }
        }

        SpotifyImportApplyResult {
            data: doc,
            created,
            updated,
            remote_added,
        }
    }
}
