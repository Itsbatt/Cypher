use once_cell::sync::Lazy;
use regex::Regex;

/// One lyric line with its exact timestamp in milliseconds.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct LrcLine {
    pub at_ms: i64,
    pub text: String,
}

static TIME_TAG_RE: Lazy<Regex> =
    Lazy::new(|| Regex::new(r"\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]").expect("valid lrc regex"));

pub struct LrcParser;

impl LrcParser {
    /// True when the text carries at least one LRC timestamp.
    pub fn is_synced(raw: Option<&str>) -> bool {
        match raw {
            Some(s) if !s.trim().is_empty() => TIME_TAG_RE.is_match(s),
            _ => false,
        }
    }

    /// Lines sorted by timestamp; empty when the text has no timestamps.
    pub fn parse(raw: Option<&str>) -> Vec<LrcLine> {
        let Some(raw) = raw else {
            return Vec::new();
        };
        if raw.trim().is_empty() {
            return Vec::new();
        }
        let mut lines = Vec::new();
        for line in raw.lines() {
            let captures: Vec<_> = TIME_TAG_RE.captures_iter(line).collect();
            if captures.is_empty() {
                continue;
            }
            let text = TIME_TAG_RE.replace_all(line, "").trim().to_string();
            if text.is_empty() {
                continue;
            }
            for cap in captures {
                let Some(minutes) = cap.get(1).and_then(|m| m.as_str().parse::<i64>().ok()) else {
                    continue;
                };
                let Some(seconds) = cap.get(2).and_then(|m| m.as_str().parse::<i64>().ok()) else {
                    continue;
                };
                let fraction = cap
                    .get(3)
                    .map(|m| m.as_str())
                    .filter(|s| !s.is_empty())
                    .and_then(|s| {
                        let mut padded = s.to_string();
                        while padded.len() < 3 {
                            padded.push('0');
                        }
                        padded[..3].parse::<i64>().ok()
                    })
                    .unwrap_or(0);
                lines.push(LrcLine {
                    at_ms: minutes * 60_000 + seconds * 1_000 + fraction,
                    text: text.clone(),
                });
            }
        }
        lines.sort_by_key(|l| l.at_ms);
        lines
    }
}
