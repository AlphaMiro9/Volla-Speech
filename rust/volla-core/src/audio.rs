//! Small audio helpers: PCM conversion, a perceptual input level for the UI, and the speech-only filter used before
//! language identification.

/// 16-bit PCM to f32 in [-1, 1).
pub fn pcm16_to_f32(pcm: &[i16], out: &mut Vec<f32>) {
    out.reserve(pcm.len());
    out.extend(pcm.iter().map(|&s| s as f32 * (1.0 / 32768.0)));
}

/// Loudness of a chunk mapped to 0..1 for animation: RMS in dBFS, -60 dB (silence) .. -12 dB (loud speech).
pub fn level(x: &[f32]) -> f32 {
    if x.is_empty() {
        return 0.0;
    }
    let e = x.iter().map(|v| v * v).sum::<f32>() / x.len() as f32;
    let db = 10.0 * (e + 1e-12).log10();
    ((db + 60.0) / 48.0).clamp(0.0, 1.0)
}

/// Only the speech in `a` (16 kHz): 30 ms frames louder than the recording's own noise floor (+12 dB, at least
/// -55 dBFS), with 200 ms kept around them. Pauses and room noise never reach the language identifier.
pub fn speech_only(a: &[f32]) -> Vec<f32> {
    const HOP: usize = 480;
    let nf = a.len() / HOP;
    if nf == 0 {
        return Vec::new();
    }
    let db: Vec<f32> = (0..nf)
        .map(|f| {
            let fr = &a[f * HOP..(f + 1) * HOP];
            let e = fr.iter().map(|v| v * v).sum::<f32>() / HOP as f32;
            10.0 * (e + 1e-12).log10()
        })
        .collect();
    let mut sorted = db.clone();
    sorted.sort_by(f32::total_cmp);
    let floor = sorted[nf / 10];
    let thr = (floor + 12.0).max(-55.0);
    let pad = (0.2f32 / 0.03).round() as usize;
    let mut keep = vec![false; nf];
    for f in (0..nf).filter(|&f| db[f] > thr) {
        for k in &mut keep[f.saturating_sub(pad)..=(f + pad).min(nf - 1)] {
            *k = true;
        }
    }
    let mut out = Vec::with_capacity(keep.iter().filter(|&&k| k).count() * HOP);
    for f in (0..nf).filter(|&f| keep[f]) {
        out.extend_from_slice(&a[f * HOP..(f + 1) * HOP]);
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn level_is_bounded() {
        assert_eq!(level(&[]), 0.0);
        assert_eq!(level(&[0.0; 160]), 0.0);
        assert!(level(&[0.9; 160]) > 0.99);
    }

    #[test]
    fn speech_only_drops_silence() {
        let mut a = vec![0.0001f32; 64000];
        for (i, v) in a[32000..33600].iter_mut().enumerate() {
            *v = (i as f32 * 0.1).sin() * 0.3;
        }
        let s = speech_only(&a);
        assert!(!s.is_empty() && s.len() < a.len() / 4, "kept {}", s.len());
    }

    #[test]
    fn pcm_conversion() {
        let mut out = Vec::new();
        pcm16_to_f32(&[0, 16384, -32768], &mut out);
        assert_eq!(out, vec![0.0, 0.5, -1.0]);
    }
}
