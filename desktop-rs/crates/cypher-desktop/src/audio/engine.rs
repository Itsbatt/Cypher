use crate::audio::decoder::SymphoniaDecoder;
use crate::audio::eq::Equalizer10Band;
use cpal::traits::{DeviceTrait, HostTrait, StreamTrait};
use cypher_core::models::Track;
use ringbuf::traits::{Consumer, Observer, Producer, Split};
use ringbuf::HeapRb;
use std::path::Path;
use std::sync::atomic::{AtomicBool, AtomicI64, AtomicU32, AtomicU64, Ordering};
use std::sync::{Arc, Mutex};
use std::thread;
use std::time::Duration;

#[derive(Debug, Clone, PartialEq)]
pub struct PlaybackState {
    pub track: Option<Track>,
    pub playing: bool,
    pub position_ms: i64,
    pub duration_ms: i64,
    pub volume: f32,
    pub error: Option<String>,
    pub seekable: bool,
    pub stopped: bool,
}

impl Default for PlaybackState {
    fn default() -> Self {
        Self {
            track: None,
            playing: false,
            position_ms: 0,
            duration_ms: 0,
            volume: 0.8,
            error: None,
            seekable: true,
            stopped: false,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub enum RepeatMode {
    #[default]
    Off,
    All,
    One,
}

impl RepeatMode {
    pub fn from_str_mode(s: &str) -> Self {
        match s.to_uppercase().as_str() {
            "ALL" => Self::All,
            "ONE" => Self::One,
            _ => Self::Off,
        }
    }

    pub fn as_str(&self) -> &'static str {
        match self {
            Self::Off => "OFF",
            Self::All => "ALL",
            Self::One => "ONE",
        }
    }

    pub fn next(&self) -> Self {
        match self {
            Self::Off => Self::All,
            Self::All => Self::One,
            Self::One => Self::Off,
        }
    }
}

#[derive(Debug, Clone, Default)]
pub struct QueueManager {
    pub queue: Vec<String>,
    pub index: Option<usize>,
    pub shuffle: bool,
    pub repeat: RepeatMode,
    shuffle_order: Vec<usize>,
}


impl QueueManager {
    pub fn set_queue(&mut self, ids: Vec<String>, start_index: usize) {
        self.queue = ids;
        self.index = if self.queue.is_empty() {
            None
        } else {
            Some(start_index.min(self.queue.len() - 1))
        };
        self.rebuild_shuffle();
    }

    pub fn current(&self) -> Option<&str> {
        let idx = self.index?;
        self.queue.get(idx).map(|s| s.as_str())
    }

    pub fn next_track(&mut self) -> Option<String> {
        if self.queue.is_empty() {
            return None;
        }
        let cur = self.index.unwrap_or(0);
        if self.repeat == RepeatMode::One {
            return self.queue.get(cur).cloned();
        }
        if self.shuffle && !self.shuffle_order.is_empty() {
            let pos = self.shuffle_order.iter().position(|&i| i == cur).unwrap_or(0);
            let next_pos = pos + 1;
            if next_pos < self.shuffle_order.len() {
                let next_idx = self.shuffle_order[next_pos];
                self.index = Some(next_idx);
                return self.queue.get(next_idx).cloned();
            } else if self.repeat == RepeatMode::All {
                let next_idx = self.shuffle_order[0];
                self.index = Some(next_idx);
                return self.queue.get(next_idx).cloned();
            }
            return None;
        }
        if cur + 1 < self.queue.len() {
            self.index = Some(cur + 1);
            self.queue.get(cur + 1).cloned()
        } else if self.repeat == RepeatMode::All {
            self.index = Some(0);
            self.queue.first().cloned()
        } else {
            None
        }
    }

    pub fn prev_track(&mut self) -> Option<String> {
        if self.queue.is_empty() {
            return None;
        }
        let cur = self.index.unwrap_or(0);
        if cur > 0 {
            self.index = Some(cur - 1);
            self.queue.get(cur - 1).cloned()
        } else if self.repeat == RepeatMode::All {
            let last = self.queue.len() - 1;
            self.index = Some(last);
            self.queue.get(last).cloned()
        } else {
            self.queue.first().cloned()
        }
    }

    pub fn set_shuffle(&mut self, enabled: bool) {
        self.shuffle = enabled;
        self.rebuild_shuffle();
    }

    fn rebuild_shuffle(&mut self) {
        let len = self.queue.len();
        self.shuffle_order = (0..len).collect();
        if !self.shuffle || len <= 1 {
            return;
        }
        // Deterministic-free Fisher-Yates using simple xorshift seeded from length & time
        let mut seed = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|d| d.as_nanos() as u64)
            .unwrap_or(0x9E37_79B9_7F4A_7C15)
            ^ (len as u64);
        for i in (1..len).rev() {
            seed ^= seed << 13;
            seed ^= seed >> 7;
            seed ^= seed << 17;
            let j = (seed as usize) % (i + 1);
            self.shuffle_order.swap(i, j);
        }
        if let Some(cur) = self.index {
            if let Some(pos) = self.shuffle_order.iter().position(|&x| x == cur) {
                self.shuffle_order.swap(0, pos);
            }
        }
    }
}

struct SharedDsp {
    eq: Equalizer10Band,
    volume: f32,
    current_gain: f32,
}

type ErrorCallback = Arc<dyn Fn(&Track, &str) + Send + Sync>;
type SimpleCallback = Arc<dyn Fn() + Send + Sync>;

pub struct AudioPlayer {
    state: Arc<Mutex<PlaybackState>>,
    dsp: Arc<Mutex<SharedDsp>>,
    generation: Arc<AtomicU64>,
    playing_flag: Arc<AtomicBool>,
    active_engine: Arc<AtomicBool>,
    seek_request_ms: Arc<AtomicI64>,
    sample_rate: Arc<AtomicU32>,
    normalize_volume: Arc<AtomicBool>,
    replay_gain: Arc<AtomicBool>,
    crossfade_seconds: Arc<AtomicI64>,
    sleep_fade_bits: Arc<AtomicU32>,
    on_finished: Arc<Mutex<Option<SimpleCallback>>>,
    on_crossfade: Arc<Mutex<Option<SimpleCallback>>>,
    on_local_play: Arc<Mutex<Option<SimpleCallback>>>,
    on_error: Arc<Mutex<Option<ErrorCallback>>>,
}

impl Default for AudioPlayer {
    fn default() -> Self {
        Self::new()
    }
}

impl AudioPlayer {
    pub fn new() -> Self {
        Self {
            state: Arc::new(Mutex::new(PlaybackState::default())),
            dsp: Arc::new(Mutex::new(SharedDsp {
                eq: Equalizer10Band::new(48_000),
                volume: 0.8,
                current_gain: 0.8,
            })),
            generation: Arc::new(AtomicU64::new(0)),
            playing_flag: Arc::new(AtomicBool::new(false)),
            active_engine: Arc::new(AtomicBool::new(false)),
            seek_request_ms: Arc::new(AtomicI64::new(-1)),
            sample_rate: Arc::new(AtomicU32::new(48_000)),
            normalize_volume: Arc::new(AtomicBool::new(true)),
            replay_gain: Arc::new(AtomicBool::new(true)),
            crossfade_seconds: Arc::new(AtomicI64::new(3)),
            sleep_fade_bits: Arc::new(AtomicU32::new(1.0_f32.to_bits())),
            on_finished: Arc::new(Mutex::new(None)),
            on_crossfade: Arc::new(Mutex::new(None)),
            on_local_play: Arc::new(Mutex::new(None)),
            on_error: Arc::new(Mutex::new(None)),
        }
    }

    pub fn state(&self) -> PlaybackState {
        self.state.lock().map(|g| g.clone()).unwrap_or_default()
    }

    pub fn has_active_engine(&self) -> bool {
        self.active_engine.load(Ordering::Acquire)
    }

    pub fn set_on_finished(&self, cb: Option<SimpleCallback>) {
        if let Ok(mut g) = self.on_finished.lock() {
            *g = cb;
        }
    }

    pub fn set_on_crossfade(&self, cb: Option<SimpleCallback>) {
        if let Ok(mut g) = self.on_crossfade.lock() {
            *g = cb;
        }
    }

    pub fn set_on_local_play(&self, cb: Option<SimpleCallback>) {
        if let Ok(mut g) = self.on_local_play.lock() {
            *g = cb;
        }
    }

    pub fn set_on_playback_error(&self, cb: Option<ErrorCallback>) {
        if let Ok(mut g) = self.on_error.lock() {
            *g = cb;
        }
    }

    pub fn set_crossfade_seconds(&self, secs: i64) {
        self.crossfade_seconds.store(secs.clamp(0, 12), Ordering::Release);
    }

    pub fn set_normalize_volume(&self, enabled: bool) {
        self.normalize_volume.store(enabled, Ordering::Release);
        self.apply_volume();
    }

    pub fn set_replay_gain(&self, enabled: bool) {
        self.replay_gain.store(enabled, Ordering::Release);
        self.apply_volume();
    }

    pub fn set_sleep_timer_fade(&self, fade: f32) {
        self.sleep_fade_bits
            .store(fade.clamp(0.0, 1.0).to_bits(), Ordering::Release);
        self.apply_volume();
    }

    pub fn set_volume(&self, volume: f32) {
        let safe = volume.clamp(0.0, 1.0);
        if let Ok(mut st) = self.state.lock() {
            st.volume = safe;
        }
        self.apply_volume();
    }

    fn effective_volume(&self) -> f32 {
        let base = self.state.lock().map(|s| s.volume).unwrap_or(0.8);
        let norm = if self.normalize_volume.load(Ordering::Acquire) {
            0.90
        } else {
            1.0
        };
        let rg = if self.replay_gain.load(Ordering::Acquire) {
            0.92
        } else {
            1.0
        };
        let sleep = f32::from_bits(self.sleep_fade_bits.load(Ordering::Acquire));
        (base * norm * rg * sleep).clamp(0.0, 1.0)
    }

    fn apply_volume(&self) {
        let eff = self.effective_volume();
        if let Ok(mut dsp) = self.dsp.lock() {
            dsp.volume = eff;
        }
    }

    pub fn set_equalizer(&self, enabled: bool, gains: &[f32], bass_boost: f32) {
        if let Ok(mut dsp) = self.dsp.lock() {
            dsp.eq.update(enabled, gains, bass_boost);
        }
    }

    pub fn preview(&self, track: Track, position_ms: i64, duration_ms: i64) {
        self.generation.fetch_add(1, Ordering::AcqRel);
        self.active_engine.store(false, Ordering::Release);
        self.playing_flag.store(false, Ordering::Release);
        let dur = if duration_ms > 0 {
            duration_ms
        } else {
            track.duration_ms
        };
        if let Ok(mut st) = self.state.lock() {
            st.track = Some(track);
            st.playing = true;
            st.position_ms = position_ms.max(0);
            st.duration_ms = dur;
            st.error = None;
            st.stopped = false;
        }
    }

    pub fn restore_preview(&self, track: Track, position_ms: i64, duration_ms: i64) {
        let dur = if duration_ms > 0 {
            duration_ms
        } else {
            track.duration_ms
        };
        if let Ok(mut st) = self.state.lock() {
            st.track = Some(track);
            st.playing = false;
            st.position_ms = position_ms.max(0);
            st.duration_ms = dur;
            st.error = None;
            st.stopped = false;
        }
    }

    pub fn external(&self, position_ms: i64, duration_ms: i64, playing: bool) {
        if self.has_active_engine() {
            return;
        }
        if let Ok(mut st) = self.state.lock() {
            st.position_ms = position_ms.max(0);
            if duration_ms > 0 {
                st.duration_ms = duration_ms;
            }
            st.playing = playing;
        }
    }

    pub fn play(&self, track: Track, initial_position_ms: i64) {
        let gen = self.generation.fetch_add(1, Ordering::AcqRel) + 1;
        if let Ok(g) = self.on_local_play.lock() {
            if let Some(cb) = g.as_ref() {
                cb();
            }
        }

        let path = Path::new(&track.path);
        if !path.is_file() {
            self.report_error(track, "Archivo no disponible en este equipo");
            return;
        }

        let mut decoder = match SymphoniaDecoder::open(path) {
            Ok(d) => d,
            Err(err) => {
                self.report_error(track, &err);
                return;
            }
        };

        if initial_position_ms > 0 {
            let _ = decoder.seek_ms(initial_position_ms);
        }

        let duration_ms = if decoder.info.duration_ms > 0 {
            decoder.info.duration_ms
        } else {
            track.duration_ms
        };

        self.apply_volume();
        self.playing_flag.store(true, Ordering::Release);
        self.active_engine.store(true, Ordering::Release);
        self.seek_request_ms.store(-1, Ordering::Release);

        if let Ok(mut st) = self.state.lock() {
            st.track = Some(track.clone());
            st.playing = true;
            st.position_ms = initial_position_ms.max(0);
            st.duration_ms = duration_ms;
            st.error = None;
            st.stopped = false;
        }

        let state = Arc::clone(&self.state);
        let dsp = Arc::clone(&self.dsp);
        let generation = Arc::clone(&self.generation);
        let playing_flag = Arc::clone(&self.playing_flag);
        let active_engine = Arc::clone(&self.active_engine);
        let seek_req = Arc::clone(&self.seek_request_ms);
        let sample_rate_atomic = Arc::clone(&self.sample_rate);
        let crossfade_secs = Arc::clone(&self.crossfade_seconds);
        let on_finished = Arc::clone(&self.on_finished);
        let on_crossfade = Arc::clone(&self.on_crossfade);
        let on_error = Arc::clone(&self.on_error);

        thread::Builder::new()
            .name(format!("cypher-audio-{gen}"))
            .spawn(move || {
                run_audio_thread(
                    gen,
                    track,
                    decoder,
                    duration_ms,
                    initial_position_ms,
                    state,
                    dsp,
                    generation,
                    playing_flag,
                    active_engine,
                    seek_req,
                    sample_rate_atomic,
                    crossfade_secs,
                    on_finished,
                    on_crossfade,
                    on_error,
                );
            })
            .ok();
    }

    pub fn toggle(&self) {
        if !self.has_active_engine() {
            return;
        }
        if self.playing_flag.load(Ordering::Acquire) {
            self.pause();
        } else {
            self.resume();
        }
    }

    pub fn pause(&self) {
        self.playing_flag.store(false, Ordering::Release);
        if let Ok(mut st) = self.state.lock() {
            st.playing = false;
            st.stopped = false;
        }
    }

    pub fn resume(&self) {
        if !self.has_active_engine() {
            return;
        }
        self.playing_flag.store(true, Ordering::Release);
        if let Ok(mut st) = self.state.lock() {
            st.playing = true;
            st.stopped = false;
        }
    }

    pub fn stop(&self) {
        self.generation.fetch_add(1, Ordering::AcqRel);
        self.playing_flag.store(false, Ordering::Release);
        self.active_engine.store(false, Ordering::Release);
        if let Ok(mut st) = self.state.lock() {
            st.playing = false;
            st.position_ms = 0;
            st.stopped = true;
        }
    }

    pub fn seek(&self, fraction: f32) {
        let total = self.state.lock().map(|s| s.duration_ms).unwrap_or(0);
        if total <= 0 {
            return;
        }
        let target = (total as f64 * fraction.clamp(0.0, 1.0) as f64) as i64;
        self.seek_ms(target);
    }

    pub fn seek_ms(&self, target_ms: i64) {
        let clamped = target_ms.max(0);
        self.seek_request_ms.store(clamped, Ordering::Release);
        if let Ok(mut st) = self.state.lock() {
            st.position_ms = clamped;
        }
    }

    fn report_error(&self, track: Track, message: &str) {
        self.generation.fetch_add(1, Ordering::AcqRel);
        self.playing_flag.store(false, Ordering::Release);
        self.active_engine.store(false, Ordering::Release);
        if let Ok(mut st) = self.state.lock() {
            st.track = Some(track.clone());
            st.playing = false;
            st.error = Some(message.to_string());
        }
        if let Ok(g) = self.on_error.lock() {
            if let Some(cb) = g.as_ref() {
                cb(&track, message);
            }
        }
    }
}

#[allow(clippy::too_many_arguments)]
fn run_audio_thread(
    gen: u64,
    track: Track,
    mut decoder: SymphoniaDecoder,
    duration_ms: i64,
    initial_position_ms: i64,
    state: Arc<Mutex<PlaybackState>>,
    dsp: Arc<Mutex<SharedDsp>>,
    generation: Arc<AtomicU64>,
    playing_flag: Arc<AtomicBool>,
    active_engine: Arc<AtomicBool>,
    seek_req: Arc<AtomicI64>,
    sample_rate_atomic: Arc<AtomicU32>,
    crossfade_secs: Arc<AtomicI64>,
    on_finished: Arc<Mutex<Option<SimpleCallback>>>,
    on_crossfade: Arc<Mutex<Option<SimpleCallback>>>,
    on_error: Arc<Mutex<Option<ErrorCallback>>>,
) {
    let host = cpal::default_host();
    let Some(device) = host.default_output_device() else {
        // Headless fallback: advance position clock while decoding so tests without an audio
        // device still verify real decoding without crashing.
        run_headless_clock(
            gen,
            decoder,
            duration_ms,
            initial_position_ms,
            state,
            generation,
            playing_flag,
            active_engine,
            seek_req,
            on_finished,
        );
        return;
    };

    let Ok(default_cfg) = device.default_output_config() else {
        run_headless_clock(
            gen,
            decoder,
            duration_ms,
            initial_position_ms,
            state,
            generation,
            playing_flag,
            active_engine,
            seek_req,
            on_finished,
        );
        return;
    };

    let out_sr = default_cfg.sample_rate().0;
    let out_channels = default_cfg.channels() as usize;
    sample_rate_atomic.store(out_sr, Ordering::Release);
    if let Ok(mut d) = dsp.lock() {
        d.eq.set_sample_rate(out_sr);
        d.eq.reset();
    }

    // ~1.5 seconds stereo ring buffer
    let rb = HeapRb::<f32>::new((out_sr as usize) * 3);
    let (mut prod, mut cons) = rb.split();

    let playing_cb = Arc::clone(&playing_flag);
    let dsp_cb = Arc::clone(&dsp);
    let gen_cb = Arc::clone(&generation);
    let frames_played = Arc::new(AtomicU64::new(0));
    let frames_played_cb = Arc::clone(&frames_played);

    let stream_cfg: cpal::StreamConfig = default_cfg.into();
    let stream_res = device.build_output_stream(
        &stream_cfg,
        move |data: &mut [f32], _| {
            if gen_cb.load(Ordering::Acquire) != gen || !playing_cb.load(Ordering::Acquire) {
                data.fill(0.0);
                return;
            }
            let mut dsp_guard = dsp_cb.lock().ok();
            let mut consumed_frames = 0u64;
            for frame in data.chunks_mut(out_channels.max(1)) {
                let l = cons.try_pop().unwrap_or(0.0);
                let r = cons.try_pop().unwrap_or(l);
                let (pl, pr) = if let Some(ref mut d) = dsp_guard {
                    // Smooth volume ramp to prevent clicks
                    d.current_gain += (d.volume - d.current_gain) * 0.005;
                    let (el, er) = d.eq.process_stereo(l, r);
                    (el * d.current_gain, er * d.current_gain)
                } else {
                    (l, r)
                };
                if out_channels == 1 {
                    frame[0] = (pl + pr) * 0.5;
                } else {
                    frame[0] = pl;
                    if frame.len() > 1 {
                        frame[1] = pr;
                    }
                    for extra in frame.iter_mut().skip(2) {
                        *extra = 0.0;
                    }
                }
                consumed_frames += 1;
            }
            frames_played_cb.fetch_add(consumed_frames, Ordering::Relaxed);
        },
        |err| {
            eprintln!("Audio output stream error: {err}");
        },
        None,
    );

    let Ok(stream) = stream_res else {
        run_headless_clock(
            gen,
            decoder,
            duration_ms,
            initial_position_ms,
            state,
            generation,
            playing_flag,
            active_engine,
            seek_req,
            on_finished,
        );
        return;
    };

    if stream.play().is_err() {
        run_headless_clock(
            gen,
            decoder,
            duration_ms,
            initial_position_ms,
            state,
            generation,
            playing_flag,
            active_engine,
            seek_req,
            on_finished,
        );
        return;
    }

    let mut base_pos_ms = initial_position_ms.max(0);
    let mut crossfade_fired = false;

    loop {
        if generation.load(Ordering::Acquire) != gen {
            break;
        }

        let req = seek_req.swap(-1, Ordering::AcqRel);
        if req >= 0 && decoder.seek_ms(req).is_ok() {
            base_pos_ms = req;
            frames_played.store(0, Ordering::Release);
            crossfade_fired = false;
        }

        if !playing_flag.load(Ordering::Acquire) {
            thread::sleep(Duration::from_millis(20));
            continue;
        }

        // Update position from frames played
        let played = frames_played.load(Ordering::Relaxed);
        let pos_ms = base_pos_ms + ((played as f64 / out_sr as f64) * 1000.0) as i64;
        if let Ok(mut st) = state.lock() {
            st.position_ms = pos_ms;
        }

        let cf = crossfade_secs.load(Ordering::Acquire);
        if cf > 0 && !crossfade_fired && duration_ms > 10_000 && (duration_ms - pos_ms) <= cf * 1000
        {
            crossfade_fired = true;
            if let Ok(g) = on_crossfade.lock() {
                if let Some(cb) = g.as_ref() {
                    cb();
                }
            }
        }

        // Decode next chunk if ring buffer has room
        if prod.vacant_len() < 4096 {
            thread::sleep(Duration::from_millis(10));
            continue;
        }

        match decoder.next_stereo_chunk(out_sr) {
            Ok(Some((samples, _ts))) => {
                let mut offset = 0;
                while offset < samples.len() && generation.load(Ordering::Acquire) == gen {
                    let pushed = prod.push_slice(&samples[offset..]);
                    offset += pushed;
                    if offset < samples.len() {
                        thread::sleep(Duration::from_millis(5));
                    }
                }
            }
            Ok(None) => {
                // Drain remaining ring buffer
                while prod.occupied_len() > 0 && generation.load(Ordering::Acquire) == gen {
                    let played = frames_played.load(Ordering::Relaxed);
                    let pos_ms = base_pos_ms + ((played as f64 / out_sr as f64) * 1000.0) as i64;
                    if let Ok(mut st) = state.lock() {
                        st.position_ms = pos_ms.min(duration_ms.max(pos_ms));
                    }
                    thread::sleep(Duration::from_millis(15));
                }
                if generation.load(Ordering::Acquire) == gen {
                    active_engine.store(false, Ordering::Release);
                    playing_flag.store(false, Ordering::Release);
                    if let Ok(g) = on_finished.lock() {
                        if let Some(cb) = g.as_ref() {
                            cb();
                        } else if let Ok(mut st) = state.lock() {
                            st.playing = false;
                            st.position_ms = duration_ms;
                        }
                    }
                }
                break;
            }
            Err(err) => {
                if generation.load(Ordering::Acquire) == gen {
                    active_engine.store(false, Ordering::Release);
                    playing_flag.store(false, Ordering::Release);
                    if let Ok(mut st) = state.lock() {
                        st.playing = false;
                        st.error = Some(err.clone());
                    }
                    if let Ok(g) = on_error.lock() {
                        if let Some(cb) = g.as_ref() {
                            cb(&track, &err);
                        }
                    }
                }
                break;
            }
        }
    }

    drop(stream);
}

#[allow(clippy::too_many_arguments)]
fn run_headless_clock(
    gen: u64,
    mut decoder: SymphoniaDecoder,
    duration_ms: i64,
    initial_position_ms: i64,
    state: Arc<Mutex<PlaybackState>>,
    generation: Arc<AtomicU64>,
    playing_flag: Arc<AtomicBool>,
    active_engine: Arc<AtomicBool>,
    seek_req: Arc<AtomicI64>,
    on_finished: Arc<Mutex<Option<SimpleCallback>>>,
) {
    let mut pos = initial_position_ms.max(0);
    while generation.load(Ordering::Acquire) == gen {
        let req = seek_req.swap(-1, Ordering::AcqRel);
        if req >= 0 {
            let _ = decoder.seek_ms(req);
            pos = req;
        }
        if !playing_flag.load(Ordering::Acquire) {
            thread::sleep(Duration::from_millis(20));
            continue;
        }
        match decoder.next_stereo_chunk(44_100) {
            Ok(Some((samples, _))) => {
                let chunk_ms = ((samples.len() / 2) as f64 / 44.1) as i64;
                thread::sleep(Duration::from_millis(chunk_ms.clamp(5, 50) as u64));
                pos += chunk_ms.max(10);
                if let Ok(mut st) = state.lock() {
                    st.position_ms = pos;
                }
            }
            Ok(None) | Err(_) => {
                if generation.load(Ordering::Acquire) == gen {
                    active_engine.store(false, Ordering::Release);
                    playing_flag.store(false, Ordering::Release);
                    if let Ok(g) = on_finished.lock() {
                        if let Some(cb) = g.as_ref() {
                            cb();
                        } else if let Ok(mut st) = state.lock() {
                            st.playing = false;
                            st.position_ms = duration_ms;
                        }
                    }
                }
                break;
            }
        }
    }
}
