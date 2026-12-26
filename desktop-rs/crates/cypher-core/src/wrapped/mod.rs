use crate::models::{DailyStat, LibraryData};
use chrono::{Datelike, Local, NaiveDate, Weekday};
use std::collections::{HashMap, HashSet};

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct WrappedTrack {
    pub rank: usize,
    pub track_id: String,
    pub title: String,
    pub artist: String,
    pub play_count: i32,
    pub total_time_ms: i64,
}

#[derive(Debug, Clone, PartialEq)]
pub struct WrappedArtist {
    pub rank: usize,
    pub name: String,
    pub play_count: i32,
    pub total_time_ms: i64,
    pub share: f32,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct WrappedPeakDay {
    pub day: String,
    pub total_time_ms: i64,
}

#[derive(Debug, Clone, PartialEq)]
pub struct WrappedSummary {
    pub year: i32,
    pub total_listening_ms: i64,
    pub total_plays: i32,
    pub unique_tracks: usize,
    pub top_tracks: Vec<WrappedTrack>,
    pub top_artists: Vec<WrappedArtist>,
    pub most_repeated: Option<WrappedTrack>,
    pub peak_day: Option<WrappedPeakDay>,
}

impl WrappedSummary {
    pub fn empty(year: i32) -> Self {
        Self {
            year,
            total_listening_ms: 0,
            total_plays: 0,
            unique_tracks: 0,
            top_tracks: Vec::new(),
            top_artists: Vec::new(),
            most_repeated: None,
            peak_day: None,
        }
    }

    pub fn has_data(&self) -> bool {
        self.total_listening_ms > 0 || self.total_plays > 0
    }

    pub fn top_artist(&self) -> Option<&WrappedArtist> {
        self.top_artists.first()
    }

    pub fn total_hours(&self) -> i64 {
        self.total_listening_ms / 3_600_000
    }
}

pub struct WrappedBuilder;

impl WrappedBuilder {
    pub fn available_years(stats: &[DailyStat]) -> Vec<i32> {
        let mut years: Vec<i32> = stats
            .iter()
            .filter_map(|s| s.day.get(0..4).and_then(|y| y.parse::<i32>().ok()))
            .collect::<HashSet<_>>()
            .into_iter()
            .collect();
        years.sort_by(|a, b| b.cmp(a));
        years
    }

    pub fn build(data: &LibraryData, year: i32) -> WrappedSummary {
        let prefix = year.to_string();
        let rows: Vec<&DailyStat> = data
            .stats
            .iter()
            .filter(|s| s.day.starts_with(&prefix))
            .collect();
        if rows.is_empty() {
            return WrappedSummary::empty(year);
        }

        let total_ms: i64 = rows.iter().map(|r| r.listen_duration_ms).sum();
        let total_plays: i32 = rows.iter().map(|r| r.play_count).sum();

        let mut by_track: HashMap<&str, Vec<&DailyStat>> = HashMap::new();
        for r in &rows {
            by_track.entry(r.track_id.as_str()).or_default().push(*r);
        }

        let mut track_rollups: Vec<(String, String, String, i32, i64)> = by_track
            .into_iter()
            .map(|(id, list)| {
                let first = list[0];
                let title = if first.title.trim().is_empty() {
                    data.title_of(id)
                } else {
                    first.title.clone()
                };
                let artist = if first.artist.trim().is_empty() {
                    data.artist_of(id)
                } else {
                    first.artist.clone()
                };
                let plays: i32 = list.iter().map(|r| r.play_count).sum();
                let ms: i64 = list.iter().map(|r| r.listen_duration_ms).sum();
                (id.to_string(), title, artist, plays, ms)
            })
            .collect();

        track_rollups.sort_by(|a, b| b.4.cmp(&a.4).then_with(|| b.3.cmp(&a.3)));

        let all_tracks: Vec<WrappedTrack> = track_rollups
            .into_iter()
            .enumerate()
            .map(|(idx, (id, title, artist, plays, ms))| WrappedTrack {
                rank: idx + 1,
                track_id: id,
                title,
                artist,
                play_count: plays,
                total_time_ms: ms,
            })
            .collect();

        let mut by_artist: HashMap<String, (i32, i64)> = HashMap::new();
        for r in &rows {
            let name = if r.artist.trim().is_empty() {
                "Artista desconocido".to_string()
            } else {
                r.artist.clone()
            };
            let entry = by_artist.entry(name).or_insert((0, 0));
            entry.0 += r.play_count;
            entry.1 += r.listen_duration_ms;
        }

        let mut artist_rollups: Vec<(String, i32, i64)> = by_artist
            .into_iter()
            .map(|(name, (plays, ms))| (name, plays, ms))
            .collect();
        artist_rollups.sort_by(|a, b| b.2.cmp(&a.2).then_with(|| b.1.cmp(&a.1)));

        let top_artists: Vec<WrappedArtist> = artist_rollups
            .into_iter()
            .take(10)
            .enumerate()
            .map(|(idx, (name, plays, ms))| WrappedArtist {
                rank: idx + 1,
                name,
                play_count: plays,
                total_time_ms: ms,
                share: if total_ms > 0 {
                    ms as f32 / total_ms as f32
                } else {
                    0.0
                },
            })
            .collect();

        let mut by_day: HashMap<&str, i64> = HashMap::new();
        for r in &rows {
            *by_day.entry(r.day.as_str()).or_insert(0) += r.listen_duration_ms;
        }
        let peak_day = by_day
            .into_iter()
            .max_by_key(|(_, ms)| *ms)
            .map(|(day, total_time_ms)| WrappedPeakDay {
                day: day.to_string(),
                total_time_ms,
            });

        let most_repeated = all_tracks
            .iter()
            .max_by(|a, b| {
                a.play_count
                    .cmp(&b.play_count)
                    .then_with(|| a.total_time_ms.cmp(&b.total_time_ms))
            })
            .cloned();

        let unique_tracks = rows
            .iter()
            .map(|r| r.track_id.as_str())
            .collect::<HashSet<_>>()
            .len();

        WrappedSummary {
            year,
            total_listening_ms: total_ms,
            total_plays,
            unique_tracks,
            top_tracks: all_tracks.into_iter().take(10).collect(),
            top_artists,
            most_repeated,
            peak_day,
        }
    }
}

pub struct WrappedAvailability;

impl WrappedAvailability {
    pub fn active_year(today: NaiveDate) -> Option<i32> {
        let month = today.month();
        let year = today.year();
        if month == 12 && today >= Self::starts_on(year) {
            Some(year)
        } else if month == 1 && today <= Self::ends_on(year - 1) {
            Some(year - 1)
        } else {
            None
        }
    }

    pub fn active_year_now() -> Option<i32> {
        Self::active_year(Local::now().date_naive())
    }

    pub fn is_available(today: NaiveDate) -> bool {
        Self::active_year(today).is_some()
    }

    pub fn window_label(recap_year: i32) -> String {
        let start = Self::starts_on(recap_year);
        let end = Self::ends_on(recap_year);
        format!(
            "Del {} de {} al {} de {}",
            start.day(),
            spanish_month(start.month()),
            end.day(),
            spanish_month(end.month())
        )
    }

    /// First Wednesday of December for `recap_year`.
    pub fn starts_on(recap_year: i32) -> NaiveDate {
        first_weekday_of_month(recap_year, 12, Weekday::Wed)
    }

    /// First Wednesday of January following `recap_year`.
    pub fn ends_on(recap_year: i32) -> NaiveDate {
        first_weekday_of_month(recap_year + 1, 1, Weekday::Wed)
    }
}

fn first_weekday_of_month(year: i32, month: u32, target: Weekday) -> NaiveDate {
    let first = NaiveDate::from_ymd_opt(year, month, 1).expect("valid first of month");
    let diff = (target.num_days_from_monday() as i64 - first.weekday().num_days_from_monday() as i64)
        .rem_euclid(7) as u32;
    NaiveDate::from_ymd_opt(year, month, 1 + diff).expect("valid weekday")
}

fn spanish_month(month: u32) -> &'static str {
    match month {
        1 => "enero",
        2 => "febrero",
        3 => "marzo",
        4 => "abril",
        5 => "mayo",
        6 => "junio",
        7 => "julio",
        8 => "agosto",
        9 => "septiembre",
        10 => "octubre",
        11 => "noviembre",
        12 => "diciembre",
        _ => "",
    }
}
