//! Spoken language identification with tinylid, which is part of tinyasr.
//!
//! One small model names the language of a clip, whichever recognizers are installed. It is asked only a handful of
//! times per dictation ([`CHECKPOINTS`]) and runs on its own thread, off the recognition path.

use tinyasr::lid::{Mode, Model};

/// One identified language with its probability.
#[derive(Clone, Debug, PartialEq)]
pub struct Guess {
    pub lang: String,
    pub p: f32,
}

pub struct Lid(Model);

impl Lid {
    /// Reads the weights (uncompressed `tinylid.bin`) and the VAD's, for [`speech`](Lid::speech).
    pub fn load(model: &[u8], vad: &[u8]) -> Result<Lid, String> {
        let mut m = Model::from_bytes(model).map_err(|e| format!("tinylid: {e}"))?;
        m.set_vad(vad).map_err(|e| format!("vad: {e}"))?;
        Ok(Lid(m))
    }

    /// Only the speech in a 16 kHz clip: without music and noise, which a recording may start with.
    pub fn speech(&self, x: &[f32]) -> Vec<f32> {
        self.0.speech(x).unwrap_or_default()
    }

    /// Probabilities of every language for a 16 kHz clip.
    pub fn predict(&self, x: &[f32]) -> Vec<Guess> {
        let p = self.0.predict(x, Mode::Fast);
        self.0.languages().iter().zip(p).map(|(l, p)| Guess { lang: l.clone(), p }).collect()
    }
}

/// The likeliest three, for the log.
pub fn top(guesses: &[Guess]) -> String {
    let mut g: Vec<&Guess> = guesses.iter().collect();
    g.sort_by(|a, b| b.p.total_cmp(&a.p));
    g.iter().take(3).map(|g| format!("{} {:.2}", g.lang, g.p)).collect::<Vec<_>>().join(", ")
}

/// When to ask tinylid (seconds of speech heard, pauses not counted) and how sure its top language must be to count.
/// Later checks hear more and can still correct an earlier verdict.
pub const CHECKPOINTS: [(f32, f32); 5] = [(1.0, 0.85), (2.0, 0.75), (5.0, 0.6), (10.0, 0.6), (20.0, 0.6)];

/// What tinylid itself has to give a language, however the installed ones compare: with a language that is not installed
/// the rest shares next to nothing, and the best of it would look sure. No higher: of a spoken German, tinylid often
/// gives German only a fifth and the rest to Norwegian, Thai or Dutch.
pub const HEARD: f32 = 0.1;

/// A language that was confirmed once gives way only to a clearly surer answer.
pub const OVERRULE: f32 = 0.8;

/// At the end all the speech is asked about, from this many seconds on, and this is sure enough.
pub const FINAL: (f32, f32) = (0.5, 0.6);

/// When even that is not sure, the recognizer itself chooses among the languages at least this likely.
pub const POSSIBLE: f32 = 0.1;

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn other_files_are_refused() {
        assert!(Lid::load(b"not a model", b"").is_err());
    }
}
