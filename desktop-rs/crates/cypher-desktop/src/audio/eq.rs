use std::f64::consts::PI;

pub const EQ_BAND_FREQUENCIES: [f64; 10] = [
    32.0, 64.0, 125.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 16000.0,
];

/// Peaking EQ biquad filter (Direct Form II Transposed), stereo-capable.
#[derive(Debug, Clone)]
pub struct BiquadFilter {
    b0: f64,
    b1: f64,
    b2: f64,
    a1: f64,
    a2: f64,
    z1: [f64; 2],
    z2: [f64; 2],
}

impl Default for BiquadFilter {
    fn default() -> Self {
        Self {
            b0: 1.0,
            b1: 0.0,
            b2: 0.0,
            a1: 0.0,
            a2: 0.0,
            z1: [0.0; 2],
            z2: [0.0; 2],
        }
    }
}

impl BiquadFilter {
    pub fn set_peaking(&mut self, sample_rate: f64, freq_hz: f64, q: f64, gain_db: f64) {
        if sample_rate <= 0.0 || freq_hz <= 0.0 || freq_hz >= sample_rate * 0.49 {
            self.b0 = 1.0;
            self.b1 = 0.0;
            self.b2 = 0.0;
            self.a1 = 0.0;
            self.a2 = 0.0;
            return;
        }
        let a = 10.0_f64.powf(gain_db / 40.0);
        let w0 = 2.0 * PI * freq_hz / sample_rate;
        let cos_w0 = w0.cos();
        let sin_w0 = w0.sin();
        let alpha = sin_w0 / (2.0 * q.max(0.1));

        let b0 = 1.0 + alpha * a;
        let b1 = -2.0 * cos_w0;
        let b2 = 1.0 - alpha * a;
        let a0 = 1.0 + alpha / a;
        let a1 = -2.0 * cos_w0;
        let a2 = 1.0 - alpha / a;

        self.b0 = b0 / a0;
        self.b1 = b1 / a0;
        self.b2 = b2 / a0;
        self.a1 = a1 / a0;
        self.a2 = a2 / a0;
    }

    #[inline]
    pub fn process(&mut self, sample: f32, channel: usize) -> f32 {
        let ch = channel.min(1);
        let x = sample as f64;
        let y = self.b0 * x + self.z1[ch];
        self.z1[ch] = self.b1 * x - self.a1 * y + self.z2[ch];
        self.z2[ch] = self.b2 * x - self.a2 * y;
        y as f32
    }

    pub fn reset(&mut self) {
        self.z1 = [0.0; 2];
        self.z2 = [0.0; 2];
    }
}

/// Real-time 10-band biquad graphic equalizer with bass boost and presets.
#[derive(Debug, Clone)]
pub struct Equalizer10Band {
    pub enabled: bool,
    pub sample_rate: f64,
    pub gains_db: [f32; 10],
    pub bass_boost: f32,
    filters: [BiquadFilter; 10],
}

impl Equalizer10Band {
    pub fn new(sample_rate: u32) -> Self {
        let mut eq = Self {
            enabled: false,
            sample_rate: sample_rate.max(8000) as f64,
            gains_db: [0.0; 10],
            bass_boost: 0.0,
            filters: std::array::from_fn(|_| BiquadFilter::default()),
        };
        eq.recompute();
        eq
    }

    pub fn set_sample_rate(&mut self, sample_rate: u32) {
        let sr = sample_rate.max(8000) as f64;
        if (self.sample_rate - sr).abs() > 1.0 {
            self.sample_rate = sr;
            self.recompute();
        }
    }

    pub fn update(&mut self, enabled: bool, gains: &[f32], bass_boost: f32) {
        self.enabled = enabled;
        self.bass_boost = bass_boost.clamp(0.0, 1.0);
        for (i, slot) in self.gains_db.iter_mut().enumerate() {
            *slot = gains.get(i).copied().unwrap_or(0.0).clamp(-12.0, 12.0);
        }
        self.recompute();
    }

    fn recompute(&mut self) {
        for (i, &freq) in EQ_BAND_FREQUENCIES.iter().enumerate() {
            let extra_bass = if i == 0 {
                self.bass_boost * 8.0
            } else if i == 1 {
                self.bass_boost * 5.0
            } else {
                0.0
            };
            let total_gain = (self.gains_db[i] + extra_bass).clamp(-24.0, 12.0) as f64;
            self.filters[i].set_peaking(self.sample_rate, freq, 1.41, total_gain);
        }
    }

    #[inline]
    pub fn process_stereo(&mut self, left: f32, right: f32) -> (f32, f32) {
        if !self.enabled {
            return (left, right);
        }
        let mut l = left;
        let mut r = right;
        for f in &mut self.filters {
            l = f.process(l, 0);
            r = f.process(r, 1);
        }
        (l.clamp(-1.0, 1.0), r.clamp(-1.0, 1.0))
    }

    pub fn reset(&mut self) {
        for f in &mut self.filters {
            f.reset();
        }
    }

    pub fn preset_gains(preset: &str) -> [f32; 10] {
        match preset.to_uppercase().as_str() {
            "ROCK" => [4.0, 3.0, 1.5, -1.0, -1.5, 0.5, 2.5, 3.5, 4.0, 3.5],
            "POP" => [-1.0, 1.5, 3.0, 3.5, 2.0, 0.0, -1.0, -1.0, 1.0, 2.0],
            "BASS_BOOST" => [6.5, 5.5, 4.0, 2.0, 0.0, 0.0, 0.0, 0.5, 1.0, 1.0],
            "VOCAL" => [-2.0, -1.5, 0.0, 2.0, 4.0, 4.0, 2.5, 1.0, 0.0, -1.0],
            "ELECTRONIC" => [5.0, 4.0, 1.5, 0.0, -1.5, 1.0, 2.5, 3.5, 4.5, 5.0],
            _ => [0.0; 10],
        }
    }
}
