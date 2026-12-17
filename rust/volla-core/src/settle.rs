//! Which words of the open sentence are shown: only those that have settled.
//!
//! The recognizer decodes the open sentence again about twice a second, and its newest words are guesses: "the
//! bright" becomes "the broad est" becomes "the broadest river". On screen that flickers while one is still speaking. So a word
//! shows once several decodes in a row agreed on it, or once it stayed the same for a while, and a shown word is only
//! replaced by one that has settled too.

use crate::audio;
use crate::text::{same_word, without_marks};
use tinyasr::Word;

/// Decodes in a row that must agree on a word that others follow. Measured on German and English recordings: shown
/// words changed about 60 times a minute without waiting and fewer than 10 times with three, for 1.1 s of delay.
const AGREED: u32 = 3;
/// A word that stayed the same this long has settled, whatever follows it (samples).
const STEADY: usize = 12 * 1600;
/// The same once the speaker has paused: nothing more is coming that could change it.
const STEADY_IN_PAUSE: usize = 5 * 1600;
/// This much below the speaker's own [`audio::level`] (12 dB) is a pause, however softly they speak.
const PAUSE_DROP: f32 = 0.25;
/// The speaker's level is the loudest of late: it sinks by this much per sample (12 dB in 10 s).
const FORGET: f32 = PAUSE_DROP / 160_000.0;

struct Candidate {
    word: String,
    /// When it was first recognized like this, on the clock of [`Settled::now`].
    since: usize,
    /// Decodes in a row that had it with another word after it.
    agreed: u32,
}

/// The words of the open sentence that are shown. Time is counted in samples heard.
#[derive(Default)]
pub struct Settled {
    now: usize,
    /// How long the speaker has paused.
    quiet: usize,
    voice: f32,
    candidates: Vec<Candidate>,
    shown: Vec<Word>,
    /// Words were committed: what is left of `shown` has to fit the new open sentence.
    cut: bool,
}

impl Settled {
    pub fn hear(&mut self, x: &[f32]) {
        self.now += x.len();
        let level = audio::level(x);
        self.voice = level.max(self.voice - FORGET * x.len() as f32);
        self.quiet = if level < self.voice - PAUSE_DROP { self.quiet + x.len() } else { 0 };
    }

    /// The first `n` open words became final.
    pub fn commit(&mut self, n: usize) {
        self.candidates.drain(..n.min(self.candidates.len()));
        self.shown.drain(..n.min(self.shown.len()));
        self.cut = true;
    }

    /// The open sentence was decoded again.
    pub fn decoded(&mut self, words: &[Word]) {
        self.candidates.truncate(words.len());
        for (k, w) in words.iter().enumerate() {
            let followed = u32::from(k + 1 < words.len());
            match self.candidates.get_mut(k) {
                Some(c) if same_word(&c.word, &w.text) => c.agreed += followed,
                Some(c) => *c = Candidate { word: w.text.clone(), since: self.now, agreed: followed },
                None => self.candidates.push(Candidate { word: w.text.clone(), since: self.now, agreed: followed }),
            }
        }
    }

    /// Brings what is shown up to date with the open sentence; true if it changed.
    pub fn update(&mut self, words: &[Word]) -> bool {
        let same = |shown: Option<&Word>, w: &Word| shown.is_some_and(|s| same_word(&s.text, &w.text));
        let mut changed = false;
        if std::mem::take(&mut self.cut) {
            let fits = words.iter().enumerate().take_while(|&(k, w)| same(self.shown.get(k), w)).count();
            changed = fits < self.shown.len();
            self.shown.truncate(fits);
        }
        let wait = if self.quiet >= STEADY_IN_PAUSE { STEADY_IN_PAUSE } else { STEADY };
        let settled = words
            .iter()
            .zip(&self.candidates)
            .enumerate()
            .take_while(|(k, (w, c))| c.agreed >= AGREED || self.now - c.since >= wait || same(self.shown.get(*k), w))
            .count();
        // a correction waits until all of it has settled
        if (settled >= self.shown.len() || settled == words.len()) && self.shown != words[..settled] {
            self.shown = words[..settled].to_vec();
            changed = true;
        }
        changed
    }

    /// Shows all of `words` at once: they were heard a while ago.
    pub fn show_all(&mut self, words: &[Word]) {
        self.shown = words.to_vec();
    }

    /// The shown words. The mark after the last one is left out: it is a guess until the sentence goes on or ends.
    pub fn shown(&self) -> Vec<Word> {
        let mut words = self.shown.clone();
        if let Some(w) = words.last_mut() {
            w.text.truncate(without_marks(&w.text).len());
        }
        words
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn words(s: &str) -> Vec<Word> {
        s.split(' ').map(|t| Word { text: t.into(), start: 0.0, end: 0.0, join: false }).collect()
    }

    /// Decodes `s` after `ms` more of speech (or silence); the text shown then.
    fn step(st: &mut Settled, s: &str, ms: usize, level: f32) -> String {
        st.hear(&vec![level; ms * 16]);
        let w = words(s);
        st.decoded(&w);
        st.update(&w);
        crate::text::join_words(&st.shown())
    }

    #[test]
    fn guesses_are_not_shown() {
        let mut st = Settled::default();
        assert_eq!(step(&mut st, "Der Amazonas", 300, 0.1), "");
        assert_eq!(step(&mut st, "Der Amazonas ist", 300, 0.1), "");
        assert_eq!(step(&mut st, "Der Amazonas ist der bereiteste Folge.", 300, 0.1), "Der");
        assert_eq!(step(&mut st, "Der Amazonas ist der bereichteste Flussdich.", 300, 0.1), "Der Amazonas");
        assert_eq!(step(&mut st, "Der Amazonas ist der breiteste Fluss der", 300, 0.1), "Der Amazonas ist der");
        assert_eq!(step(&mut st, "Der Amazonas ist der breiteste Fluss der Erde.", 300, 0.1), "Der Amazonas ist der");
        assert_eq!(
            step(&mut st, "Der Amazonas ist der breiteste Fluss der Erde, teils", 300, 0.1),
            "Der Amazonas ist der breiteste Fluss"
        );
    }

    #[test]
    fn a_pause_shows_the_rest() {
        let mut st = Settled::default();
        step(&mut st, "Bis morgen.", 300, 0.1);
        let w = words("Bis morgen.");
        st.hear(&[0.0; 400 * 16]);
        assert!(!st.update(&w));
        st.hear(&[0.0; 100 * 16]);
        assert!(st.update(&w));
        assert_eq!(st.shown().last().unwrap().text, "morgen");
    }

    #[test]
    fn soft_speech_is_no_pause() {
        let mut st = Settled::default();
        step(&mut st, "Bis morgen", 300, 0.004);
        let w = words("Bis morgen");
        for _ in 0..10 {
            st.hear(&[0.003; 50 * 16]);
            assert!(!st.update(&w));
        }
    }

    #[test]
    fn a_shown_word_waits_for_its_correction() {
        let mut st = Settled::default();
        for _ in 0..3 {
            step(&mut st, "Wir sehen uns", 100, 0.1);
        }
        assert_eq!(step(&mut st, "Wir sehnen uns", 100, 0.1), "Wir sehen");
        assert_eq!(step(&mut st, "Wir sehen uns", 100, 0.1), "Wir sehen");
        for _ in 0..2 {
            assert_eq!(step(&mut st, "Wir sahen uns", 100, 0.1), "Wir sehen");
        }
        assert_eq!(step(&mut st, "Wir sahen uns", 100, 0.1), "Wir sahen");
    }

    #[test]
    fn committed_words_leave_the_open_sentence() {
        let mut st = Settled::default();
        for _ in 0..3 {
            step(&mut st, "Gut. Dann gehen wir", 100, 0.1);
        }
        st.commit(1);
        assert_eq!(step(&mut st, "Dann gehen wir", 100, 0.1), "Dann gehen");
        // the rest came out differently: nothing is shown twice
        st.commit(2);
        assert_eq!(step(&mut st, "los", 100, 0.1), "");
    }
}
