//! Audio from files, at any rate and with any number of channels, to the recognizer's 16 kHz mono, chunk by chunk.

use std::f32::consts::PI;

const OUT_RATE: usize = 16_000;
/// Zero crossings of the filter on either side of a sample.
const CROSSINGS: usize = 16;

/// A polyphase windowed-sinc filter; keeps what the next chunk needs, so chunks join without a seam.
pub struct Resampler {
    channels: usize,
    /// Input samples on either side of an output sample that count.
    half: usize,
    /// The ratio in lowest terms: `up` output samples per `down` input samples.
    up: usize,
    down: usize,
    /// One filter of `2 * half` taps for each of the `up` positions between two input samples.
    taps: Vec<f32>,
    /// Mono input from the first sample still needed on.
    input: Vec<f32>,
    /// Where the next output sample is, in `input`, in units of 1 / `up` samples.
    at: usize,
}

impl Resampler {
    pub fn new(rate: usize, channels: usize) -> Resampler {
        let rate = rate.max(1);
        let g = gcd(rate, OUT_RATE);
        let (up, down) = (OUT_RATE / g, rate / g);
        if up == down {
            return Resampler { channels: channels.max(1), half: 0, up, down, taps: vec![], input: vec![], at: 0 };
        }
        // below the lower of the two Nyquist frequencies, as a share of the input rate
        let cutoff = 0.94 * (OUT_RATE as f32 / rate as f32).min(1.0);
        let half = (CROSSINGS as f32 / cutoff).ceil() as usize;
        let mut taps = Vec::with_capacity(up * 2 * half);
        for phase in 0..up {
            let first = taps.len();
            for k in 0..2 * half {
                // distance from the output sample to this input sample
                let t = k as f32 - (half - 1) as f32 - phase as f32 / up as f32;
                let x = PI * t * cutoff;
                let sinc = if x.abs() < 1e-6 { 1.0 } else { x.sin() / x };
                let window = 0.5 + 0.5 * (PI * (t / half as f32).clamp(-1.0, 1.0)).cos();
                taps.push(sinc * window);
            }
            let sum: f32 = taps[first..].iter().sum();
            taps[first..].iter_mut().for_each(|v| *v /= sum);
        }
        // silence before the first sample, so it can be in the middle of the filter
        Resampler { channels: channels.max(1), half, up, down, taps, input: vec![0.0; half - 1], at: 0 }
    }

    /// Takes interleaved 16-bit samples and returns what is ready.
    pub fn push(&mut self, pcm: &[i16]) -> Vec<f32> {
        let scale = 1.0 / (32768.0 * self.channels as f32);
        let mono = pcm.chunks_exact(self.channels).map(|f| f.iter().map(|&s| s as f32).sum::<f32>() * scale);
        if self.up == self.down {
            return mono.collect();
        }
        self.input.extend(mono);
        let width = 2 * self.half;
        let mut out = Vec::with_capacity(pcm.len() / self.channels * self.up / self.down + 1);
        while self.at / self.up + width <= self.input.len() {
            let (first, phase) = (self.at / self.up, self.at % self.up);
            let taps = &self.taps[phase * width..(phase + 1) * width];
            out.push(taps.iter().zip(&self.input[first..first + width]).map(|(a, b)| a * b).sum());
            self.at += self.down;
        }
        let used = (self.at / self.up).min(self.input.len());
        self.input.drain(..used);
        self.at -= used * self.up;
        out
    }
}

fn gcd(a: usize, b: usize) -> usize {
    if b == 0 { a } else { gcd(b, a % b) }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn tone(rate: usize, hz: f32, channels: usize) -> Vec<i16> {
        (0..rate)
            .flat_map(|i| {
                let v = (2.0 * PI * hz * i as f32 / rate as f32).sin() * 16384.0;
                std::iter::repeat_n(v as i16, channels)
            })
            .collect()
    }

    fn rms(x: &[f32]) -> f32 {
        (x.iter().map(|v| v * v).sum::<f32>() / x.len() as f32).sqrt()
    }

    #[test]
    fn keeps_speech_and_length_in_odd_chunks() {
        for rate in [8_000, 11_025, 16_000, 22_050, 24_000, 44_100, 48_000] {
            let mut r = Resampler::new(rate, 2);
            let out: Vec<f32> = tone(rate, 1000.0, 2).chunks(2 * 333).flat_map(|c| r.push(c)).collect();
            assert!((out.len() as i64 - 16_000).abs() < 80, "{rate}: {}", out.len());
            for (i, v) in out.iter().enumerate().take(15_000).skip(1000) {
                let want = (2.0 * PI * 1000.0 * i as f32 / 16_000.0).sin() * 0.5;
                assert!((v - want).abs() < 0.01, "{rate} at {i}: {v} {want}");
            }
        }
    }

    #[test]
    fn drops_what_16_khz_cannot_hold() {
        let out = Resampler::new(48_000, 1).push(&tone(48_000, 11_000.0, 1));
        assert!(rms(&out[1000..15_000]) < 0.002);
    }
}
