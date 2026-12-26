use std::fs::File;
use std::path::Path;
use symphonia::core::audio::SampleBuffer;
use symphonia::core::codecs::{Decoder, DecoderOptions, CODEC_TYPE_NULL};
use symphonia::core::errors::Error as SymphoniaError;
use symphonia::core::formats::{FormatOptions, FormatReader, SeekMode, SeekTo};
use symphonia::core::io::MediaSourceStream;
use symphonia::core::meta::MetadataOptions;
use symphonia::core::probe::Hint;
use symphonia::core::units::Time;

#[derive(Debug, Clone, Copy)]
pub struct DecodedStreamInfo {
    pub sample_rate: u32,
    pub channels: usize,
    pub duration_ms: i64,
}

pub struct SymphoniaDecoder {
    format: Box<dyn FormatReader>,
    decoder: Box<dyn Decoder>,
    track_id: u32,
    pub info: DecodedStreamInfo,
    time_base: Option<symphonia::core::units::TimeBase>,
    sample_buf: Option<SampleBuffer<f32>>,
}

pub type StereoChunk = (Vec<f32>, Option<i64>);

impl SymphoniaDecoder {
    pub fn open(path: &Path) -> Result<Self, String> {
        let file = File::open(path).map_err(|e| format!("No se pudo abrir el archivo: {e}"))?;
        let mss = MediaSourceStream::new(Box::new(file), Default::default());

        let mut hint = Hint::new();
        if let Some(ext) = path.extension().and_then(|e| e.to_str()) {
            hint.with_extension(ext);
        }

        let probed = symphonia::default::get_probe()
            .format(
                &hint,
                mss,
                &FormatOptions {
                    enable_gapless: true,
                    ..Default::default()
                },
                &MetadataOptions::default(),
            )
            .map_err(|e| format!("Formato no soportado: {e}"))?;

        let format = probed.format;
        let track = format
            .tracks()
            .iter()
            .find(|t| t.codec_params.codec != CODEC_TYPE_NULL)
            .ok_or_else(|| "No se encontró ninguna pista de audio".to_string())?;

        let track_id = track.id;
        let sample_rate = track.codec_params.sample_rate.unwrap_or(44_100);
        let channels = track
            .codec_params
            .channels
            .map(|c| c.count())
            .unwrap_or(2)
            .max(1);
        let time_base = track.codec_params.time_base;

        let duration_ms = match (track.codec_params.n_frames, track.codec_params.sample_rate) {
            (Some(frames), Some(sr)) if sr > 0 => ((frames as f64 / sr as f64) * 1000.0) as i64,
            _ => 0,
        };

        let decoder = symphonia::default::get_codecs()
            .make(&track.codec_params, &DecoderOptions::default())
            .map_err(|e| format!("Códec no soportado: {e}"))?;

        Ok(Self {
            format,
            decoder,
            track_id,
            info: DecodedStreamInfo {
                sample_rate,
                channels,
                duration_ms,
            },
            time_base,
            sample_buf: None,
        })
    }

    /// Decodes the next packet into interleaved stereo `f32` samples (resampled to `target_sr` if needed).
    /// Returns `Ok(Some((stereo_samples, position_ms)))`, `Ok(None)` at EOF, or `Err` on fatal error.
    pub fn next_stereo_chunk(&mut self, target_sr: u32) -> Result<Option<StereoChunk>, String> {
        loop {
            let packet = match self.format.next_packet() {
                Ok(p) => p,
                Err(SymphoniaError::IoError(err))
                    if err.kind() == std::io::ErrorKind::UnexpectedEof =>
                {
                    return Ok(None);
                }
                Err(SymphoniaError::ResetRequired) => {
                    self.decoder.reset();
                    continue;
                }
                Err(e) => return Err(format!("Error leyendo paquete: {e}")),
            };

            if packet.track_id() != self.track_id {
                continue;
            }

            let ts_ms = self.time_base.map(|tb| {
                let t = tb.calc_time(packet.ts());
                (t.seconds as i64) * 1000 + (t.frac * 1000.0) as i64
            });

            let decoded = match self.decoder.decode(&packet) {
                Ok(d) => d,
                Err(SymphoniaError::DecodeError(_)) => continue,
                Err(e) => return Err(format!("Error decodificando audio: {e}")),
            };

            let spec = *decoded.spec();
            let channels = spec.channels.count().max(1);
            let src_sr = spec.rate.max(8000);
            let duration = decoded.capacity() as u64;

            let buf = self.sample_buf.get_or_insert_with(|| SampleBuffer::new(duration, spec));
            if buf.capacity() < decoded.frames() * channels {
                *buf = SampleBuffer::new(duration, spec);
            }
            buf.copy_interleaved_ref(decoded);
            let samples = buf.samples();

            let frames = samples.len() / channels;
            let mut stereo = Vec::with_capacity(frames * 2);
            if channels == 1 {
                for &s in samples {
                    stereo.push(s);
                    stereo.push(s);
                }
            } else {
                for frame in samples.chunks_exact(channels) {
                    stereo.push(frame[0]);
                    stereo.push(frame[1]);
                }
            }

            if src_sr != target_sr && !stereo.is_empty() {
                let resampled = resample_stereo_linear(&stereo, src_sr, target_sr);
                return Ok(Some((resampled, ts_ms)));
            }
            return Ok(Some((stereo, ts_ms)));
        }
    }

    pub fn seek_ms(&mut self, target_ms: i64) -> Result<(), String> {
        let secs = (target_ms.max(0) / 1000) as u64;
        let frac = ((target_ms.max(0) % 1000) as f64) / 1000.0;
        self.format
            .seek(
                SeekMode::Coarse,
                SeekTo::Time {
                    time: Time::new(secs, frac),
                    track_id: Some(self.track_id),
                },
            )
            .map_err(|e| format!("Error al buscar posición: {e}"))?;
        self.decoder.reset();
        Ok(())
    }
}

pub fn resample_stereo_linear(input: &[f32], src_sr: u32, dst_sr: u32) -> Vec<f32> {
    let in_frames = input.len() / 2;
    if in_frames == 0 || src_sr == 0 || dst_sr == 0 {
        return Vec::new();
    }
    let ratio = src_sr as f64 / dst_sr as f64;
    let out_frames = ((in_frames as f64) / ratio).ceil() as usize;
    let mut out = Vec::with_capacity(out_frames * 2);
    for i in 0..out_frames {
        let pos = i as f64 * ratio;
        let idx = (pos.floor() as usize).min(in_frames - 1);
        let next = (idx + 1).min(in_frames - 1);
        let frac = (pos - idx as f64) as f32;
        let l = input[idx * 2] * (1.0 - frac) + input[next * 2] * frac;
        let r = input[idx * 2 + 1] * (1.0 - frac) + input[next * 2 + 1] * frac;
        out.push(l);
        out.push(r);
    }
    out
}
