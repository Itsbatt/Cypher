use once_cell::sync::Lazy;
use regex::Regex;
use std::collections::{HashMap, HashSet, VecDeque};

static FEAT_RE: Lazy<Regex> = Lazy::new(|| {
    Regex::new(r"\s*(feat\.|ft\.|featuring|with|x|&|,)\s+.*$").expect("valid feat regex")
});
static WS_RE: Lazy<Regex> = Lazy::new(|| Regex::new(r"\s+").expect("valid ws regex"));

pub struct RecommendationDiversifier;

impl RecommendationDiversifier {
    pub fn normalize_artist(raw: &str) -> String {
        let cleaned = raw.trim().to_lowercase();
        if cleaned.is_empty() {
            return String::new();
        }
        let no_feat = FEAT_RE.replace(&cleaned, "");
        WS_RE.replace_all(&no_feat, " ").trim().to_string()
    }

    pub fn interleave_and_diversify<T, FId, FArt>(
        artist_tracks: Vec<T>,
        related_artist_tracks: Vec<T>,
        genre_tracks: Vec<T>,
        id_of: FId,
        artist_of: FArt,
        limit: usize,
        max_per_artist: usize,
    ) -> Vec<T>
    where
        FId: Fn(&T) -> String,
        FArt: Fn(&T) -> String,
    {
        if limit == 0 {
            return Vec::new();
        }

        let mut seen_ids = HashSet::new();
        let mut distinct_artists = HashSet::new();

        let mut dedup = |source: Vec<T>| -> VecDeque<(T, String)> {
            let mut deque = VecDeque::new();
            for item in source {
                let id = id_of(&item);
                if !id.trim().is_empty() && seen_ids.insert(id) {
                    let norm = Self::normalize_artist(&artist_of(&item));
                    if !norm.is_empty() {
                        distinct_artists.insert(norm.clone());
                    }
                    deque.push_back((item, norm));
                }
            }
            deque
        };

        let mut buckets = [
            dedup(related_artist_tracks),
            dedup(genre_tracks),
            dedup(artist_tracks),
        ];

        let cap = max_per_artist.max(1);
        let allow_degraded_fallback = distinct_artists.len() <= 2;
        let mut artist_counts: HashMap<String, usize> = HashMap::new();
        let mut result = Vec::with_capacity(limit.min(seen_ids.len()));
        let mut last_artist = String::new();
        let mut bucket_idx = 0usize;

        while result.len() < limit && buckets.iter().any(|b| !b.is_empty()) {
            let picked = Self::pick_from_buckets(&mut buckets, &mut bucket_idx, |artist| {
                let count = if artist.is_empty() {
                    0
                } else {
                    *artist_counts.get(artist).unwrap_or(&0)
                };
                artist != last_artist && count < cap
            })
            .or_else(|| {
                Self::pick_from_buckets(&mut buckets, &mut bucket_idx, |artist| {
                    let count = if artist.is_empty() {
                        0
                    } else {
                        *artist_counts.get(artist).unwrap_or(&0)
                    };
                    count < cap
                })
            })
            .or_else(|| {
                if allow_degraded_fallback {
                    Self::pick_from_buckets(&mut buckets, &mut bucket_idx, |artist| {
                        artist != last_artist
                    })
                    .or_else(|| Self::pick_from_buckets(&mut buckets, &mut bucket_idx, |_| true))
                } else {
                    None
                }
            });

            let Some((item, norm)) = picked else {
                break;
            };
            if !norm.is_empty() {
                *artist_counts.entry(norm.clone()).or_insert(0) += 1;
            }
            last_artist = norm;
            result.push(item);
        }

        result
    }

    fn pick_from_buckets<T, P>(
        buckets: &mut [VecDeque<(T, String)>],
        bucket_idx: &mut usize,
        predicate: P,
    ) -> Option<(T, String)>
    where
        P: Fn(&str) -> bool,
    {
        let len = buckets.len();
        for offset in 0..len {
            let idx = (*bucket_idx + offset) % len;
            let q = &mut buckets[idx];
            if q.is_empty() {
                continue;
            }
            if let Some(pos) = q.iter().position(|(_, artist)| predicate(artist)) {
                let entry = q.remove(pos);
                *bucket_idx = (idx + 1) % len;
                return entry;
            }
        }
        None
    }

    pub fn diversify_recommendations<T, FId, FArt>(
        candidates: Vec<T>,
        id_of: FId,
        artist_of: FArt,
        seed_artist: Option<&str>,
        seed_id: Option<&str>,
        max_per_artist: usize,
        limit: usize,
    ) -> Vec<T>
    where
        FId: Fn(&T) -> String,
        FArt: Fn(&T) -> String,
    {
        if limit == 0 || candidates.is_empty() {
            return Vec::new();
        }

        let mut seen_ids = HashSet::new();
        if let Some(sid) = seed_id.filter(|s| !s.trim().is_empty()) {
            seen_ids.insert(sid.to_string());
        }

        let mut artist_order: Vec<String> = Vec::new();
        let mut artist_buckets: HashMap<String, VecDeque<T>> = HashMap::new();
        let mut total_unique = 0usize;

        for item in candidates {
            let id = id_of(&item);
            if id.trim().is_empty() || !seen_ids.insert(id) {
                continue;
            }
            let norm = Self::normalize_artist(&artist_of(&item));
            if !artist_buckets.contains_key(&norm) {
                artist_order.push(norm.clone());
            }
            artist_buckets.entry(norm).or_default().push_back(item);
            total_unique += 1;
        }
        if total_unique == 0 {
            return Vec::new();
        }

        let normalized_seed = seed_artist
            .map(Self::normalize_artist)
            .unwrap_or_default();

        let mut ordered_queues: Vec<(String, VecDeque<T>)> = Vec::with_capacity(artist_order.len());
        let mut seed_queue: Option<(String, VecDeque<T>)> = None;
        for artist in artist_order {
            if let Some(q) = artist_buckets.remove(&artist) {
                if artist == normalized_seed {
                    seed_queue = Some((artist, q));
                } else {
                    ordered_queues.push((artist, q));
                }
            }
        }
        if let Some(sq) = seed_queue {
            ordered_queues.push(sq);
        }

        let cap = max_per_artist.max(1);
        let distinct_non_blank = ordered_queues.iter().filter(|(a, _)| !a.is_empty()).count();
        let allow_degraded_fallback = distinct_non_blank <= 2;
        let mut artist_counts: HashMap<String, usize> = HashMap::new();
        let mut result = Vec::with_capacity(limit.min(total_unique));
        let mut last_artist = normalized_seed;
        let mut queue_idx = 0usize;

        while result.len() < limit {
            let picked = Self::pick_next_queue(&mut ordered_queues, &mut queue_idx, |artist| {
                let count = if artist.is_empty() {
                    0
                } else {
                    *artist_counts.get(artist).unwrap_or(&0)
                };
                artist != last_artist && count < cap
            })
            .or_else(|| {
                Self::pick_next_queue(&mut ordered_queues, &mut queue_idx, |artist| {
                    let count = if artist.is_empty() {
                        0
                    } else {
                        *artist_counts.get(artist).unwrap_or(&0)
                    };
                    count < cap
                })
            })
            .or_else(|| {
                if allow_degraded_fallback {
                    Self::pick_next_queue(&mut ordered_queues, &mut queue_idx, |artist| {
                        artist != last_artist
                    })
                    .or_else(|| {
                        Self::pick_next_queue(&mut ordered_queues, &mut queue_idx, |_| true)
                    })
                } else {
                    None
                }
            });

            let Some((artist, item)) = picked else {
                break;
            };
            if !artist.is_empty() {
                *artist_counts.entry(artist.clone()).or_insert(0) += 1;
            }
            last_artist = artist;
            result.push(item);
        }

        result
    }

    fn pick_next_queue<T, P>(
        queues: &mut [(String, VecDeque<T>)],
        queue_idx: &mut usize,
        predicate: P,
    ) -> Option<(String, T)>
    where
        P: Fn(&str) -> bool,
    {
        let len = queues.len();
        if len == 0 {
            return None;
        }
        for offset in 0..len {
            let idx = (*queue_idx + offset) % len;
            let (artist, q) = &mut queues[idx];
            if q.is_empty() {
                continue;
            }
            if predicate(artist) {
                if let Some(item) = q.pop_front() {
                    *queue_idx = (idx + 1) % len;
                    return Some((artist.clone(), item));
                }
            }
        }
        None
    }

    pub fn diversify_sequence<T, FId, FArt>(
        tracks: Vec<T>,
        id_of: FId,
        artist_of: FArt,
        seed_artist: Option<&str>,
        max_per_artist: usize,
        limit: usize,
    ) -> Vec<T>
    where
        FId: Fn(&T) -> String,
        FArt: Fn(&T) -> String,
    {
        Self::diversify_recommendations(
            tracks,
            id_of,
            artist_of,
            seed_artist,
            None,
            max_per_artist,
            limit,
        )
    }
}
