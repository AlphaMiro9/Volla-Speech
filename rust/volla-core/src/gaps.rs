//! Second hearing for speech a recording's recognition left without a word.
//!
//! Now and then the model stays silent for a whole stretch of clear speech, and writes it all down when the same
//! stretch starts a moment earlier or ends elsewhere. While dictating one notices; in a recording the text would just be
//! missing. So where the VAD hears speech and no words came, the stretch is decoded again, cut in other ways.

use tinyasr::{Models, Transcription, Vad, VadState, Word};

const RATE: f32 = 16_000.0;
/// Without words for this long (s) is worth a look; natural pauses are shorter or silent.
const GAP: f32 = 2.0;
/// Speech in it (s) that is worth another decode.
const SPEECH: f32 = 1.2;
/// Slow speech still has this many words a second; fewer mean that something is missing.
const WORDS_PER_SECOND: f32 = 0.8;
/// Samples of silence before the stretch: each shifts it against the model's frames.
const SHIFTS: [usize; 4] = [0, 333, 4000, 160];
/// Stretches longer than this (s) are also tried in two halves.
const HALVE: f32 = 4.0;
/// Audio kept at most (s): more than the recognizer ever lags behind.
const KEEP: usize = 180;

/// The audio since the last word, and what it takes to decode it again.
pub struct Gaps<'a> {
    models: &'a Models,
    vad: Vad,
    lang: &'a str,
    beam: usize,
    audio: Vec<f32>,
    /// Samples dropped before `audio`.
    start: usize,
    /// End of the last word (s).
    last: f32,
}

impl<'a> Gaps<'a> {
    pub fn new(models: &'a Models, vad: Vad, lang: &'a str, beam: usize) -> Gaps<'a> {
        Gaps { models, vad, lang, beam, audio: Vec::new(), start: 0, last: 0.0 }
    }

    pub fn push(&mut self, x: &[f32]) {
        self.audio.extend_from_slice(x);
        let limit = KEEP * RATE as usize;
        if self.audio.len() > limit + limit / 4 {
            self.forget(self.start + self.audio.len() - limit);
        }
    }

    fn forget(&mut self, until: usize) {
        let n = until.saturating_sub(self.start).min(self.audio.len());
        self.audio.drain(..n);
        self.start += n;
    }

    /// `words`, the next ones of the recording, with what was missing before and between them.
    pub fn fill(&mut self, words: Vec<Word>) -> Vec<Word> {
        let mut out = Vec::with_capacity(words.len());
        for w in words {
            if !w.text.trim().is_empty() {
                out.extend(self.missing(w.start));
                self.last = self.last.max(w.end);
            }
            out.push(w);
        }
        self.forget((self.last * RATE) as usize);
        out
    }

    /// What was missing after the last word, at the end of the recording.
    pub fn finish(&mut self) -> Vec<Word> {
        self.missing((self.start + self.audio.len()) as f32 / RATE)
    }

    fn missing(&self, until: f32) -> Vec<Word> {
        let from = self.last.max(self.start as f32 / RATE);
        if until - from < GAP {
            return Vec::new();
        }
        let words = self.again(from, until);
        if !words.is_empty() {
            log::info!("heard {} words again at {from:.1}-{until:.1} s", words.len());
        }
        words
    }

    fn slice(&self, from: f32, to: f32) -> &[f32] {
        let at = |s: f32| ((s * RATE) as usize).saturating_sub(self.start).min(self.audio.len());
        &self.audio[at(from)..at(to).max(at(from))]
    }

    /// The words between two times, from whichever cut gives enough of them, else the most.
    fn again(&self, from: f32, to: f32) -> Vec<Word> {
        let speech = self.speech(self.slice(from, to));
        if speech < SPEECH {
            return Vec::new();
        }
        let enough = (speech * WORDS_PER_SECOND).ceil() as usize;
        let mut best = Vec::new();
        for shift in SHIFTS {
            let words = self.decode(from, to, shift);
            if words.len() >= enough {
                return words;
            }
            if words.len() > best.len() {
                best = words;
            }
        }
        if to - from > HALVE {
            let middle = self.quietest(from, to);
            let mut halves = self.again(from, middle);
            halves.extend(self.again(middle, to));
            if halves.len() > best.len() {
                best = halves;
            }
        }
        best
    }

    fn decode(&self, from: f32, to: f32, shift: usize) -> Vec<Word> {
        let mut t = Transcription::new(self.models, &[self.lang], self.beam);
        t.push(&vec![0.0; shift]);
        t.push(self.slice(from, to));
        t.finish();
        let at = |s: f32| (s - shift as f32 / RATE + from).clamp(from, to);
        t.flatten()
            .filter(|w| !w.text.trim().is_empty())
            .map(|w| Word { start: at(w.start), end: at(w.end), ..w })
            .collect()
    }

    /// Seconds of speech.
    fn speech(&self, x: &[f32]) -> f32 {
        const CHUNK: usize = 512;
        let mut state = VadState::new();
        let heard = x.as_chunks::<CHUNK>().0.iter().filter(|c| self.vad.chunk(&mut state, *c) > 0.5).count();
        (heard * CHUNK) as f32 / RATE
    }

    /// The quietest moment in the middle third: a cut there does not split a word, if possible.
    fn quietest(&self, from: f32, to: f32) -> f32 {
        const WINDOW: f32 = 0.2;
        let third = (to - from) / 3.0;
        let energy = |s: f32| self.slice(s, s + WINDOW).iter().map(|v| v * v).sum::<f32>();
        let steps = ((third - WINDOW) / 0.05).max(0.0) as usize;
        (0..=steps)
            .map(|i| from + third + i as f32 * 0.05)
            .min_by(|&a, &b| energy(a).total_cmp(&energy(b)))
            .map_or((from + to) / 2.0, |s| s + WINDOW / 2.0)
    }
}
