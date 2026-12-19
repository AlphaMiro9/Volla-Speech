//! Subtitles from recognized words: short enough to read at a glance, broken where the speaker does.

use serde::Serialize;
use tinyasr::Word;

use crate::text::{append_words, unspaced};

/// Two lines of 42 letters; a Chinese, Japanese or Thai character takes the room of two.
const MAX_WIDTH: usize = 84;
/// From here on a comma or a short pause is a good place to break.
const GOOD_WIDTH: usize = 42;
/// Longest time one subtitle covers (s).
const MAX_TIME: f32 = 6.0;
/// A pause this long always starts a new one (s).
const PAUSE: f32 = 0.8;
const SHORT_PAUSE: f32 = 0.3;
/// Nothing disappears before it can be read (s), unless the next one is due.
const MIN_TIME: f32 = 1.2;

/// One subtitle, times in seconds.
#[derive(Clone, Debug, PartialEq, Serialize)]
pub struct Cue {
    pub start: f32,
    pub end: f32,
    pub text: String,
}

/// The subtitles of `words`, which start a new one themselves. Line breaks among them (tinypar's) only separate.
pub fn cues(words: &[Word]) -> Vec<Cue> {
    let mut cues: Vec<Cue> = Vec::new();
    let mut open: Vec<Word> = Vec::new();
    for w in words {
        if w.text.trim().is_empty() {
            close(&mut cues, &mut open);
            continue;
        }
        if let (Some(first), Some(last)) = (open.first(), open.last()) {
            let pause = w.start - last.end;
            let taken: usize = open.iter().map(|w| width(&w.text) + 1).sum();
            let breaks = pause >= PAUSE
                || last.text.ends_with(['.', '?', '!', '…', '。', '？', '！', '।', '۔', '؟', '։', '።', '។', '။'])
                || taken + width(&w.text) > MAX_WIDTH
                || w.end - first.start > MAX_TIME
                || taken > GOOD_WIDTH
                    && (pause >= SHORT_PAUSE || last.text.ends_with([',', ';', ':', '，', '、', '،']));
            if breaks && !is_mark(w) {
                close(&mut cues, &mut open);
            }
        }
        open.push(w.clone());
    }
    close(&mut cues, &mut open);
    for i in 0..cues.len() {
        let next = cues.get(i + 1).map_or(f32::INFINITY, |n| n.start);
        let c = &mut cues[i];
        c.end = c.end.max((c.start + MIN_TIME).min(next)).max(c.start);
    }
    cues
}

/// A punctuation mark of its own, which stays with the word before it.
fn is_mark(w: &Word) -> bool {
    w.join && !w.text.chars().any(char::is_alphanumeric)
}

fn close(cues: &mut Vec<Cue>, open: &mut Vec<Word>) {
    if let (Some(first), Some(last)) = (open.first(), open.last()) {
        let mut text = String::new();
        append_words(&mut text, open);
        cues.push(Cue { start: first.start, end: last.end, text });
    }
    open.clear();
}

fn width(text: &str) -> usize {
    text.chars().map(|c| if unspaced(c) { 2 } else { 1 }).sum()
}

#[cfg(test)]
mod tests {
    use super::*;

    fn w(text: &str, start: f32, end: f32) -> Word {
        Word { text: text.into(), start, end, join: false }
    }

    fn texts(words: &[Word]) -> Vec<String> {
        cues(words).into_iter().map(|c| c.text).collect()
    }

    #[test]
    fn sentences_and_pauses_break() {
        let words =
            [w("Hallo.", 0.0, 0.4), w("Wie", 0.5, 0.6), w("geht", 0.6, 0.8), w("es", 2.0, 2.1), w("dir?", 2.1, 2.4)];
        assert_eq!(texts(&words), ["Hallo.", "Wie geht", "es dir?"]);
    }

    #[test]
    fn long_sentences_fit_the_screen() {
        let words: Vec<Word> = (0..60).map(|i| w("Donnerstag", i as f32 * 0.4, i as f32 * 0.4 + 0.4)).collect();
        for c in cues(&words) {
            assert!(c.text.len() <= MAX_WIDTH && c.end - c.start <= MAX_TIME + 0.01, "{c:?}");
        }
        assert_eq!(texts(&words).join(" ").split(' ').count(), 60);
    }

    #[test]
    fn short_ones_stay_until_the_next() {
        let c = cues(&[w("Ja.", 1.0, 1.2), w("Nein.", 1.8, 2.0)]);
        assert_eq!((c[0].end, c[1].end), (1.8, 3.0));
    }

    #[test]
    fn paragraph_breaks_are_not_text() {
        assert_eq!(texts(&[w("Eins", 0.0, 0.2), w("\n\n", 0.2, 0.2), w("zwei", 0.2, 0.4)]), ["Eins", "zwei"]);
    }
}
