//! Tells what somebody said from what a model hears in silence.
//!
//! Some models write a usual last word when there is nothing to hear: Slovenian and Croatian end with "Hvala." (thank
//! you). It appeared as the first word when a noise came before the voice, and at the end of nearly every dictation,
//! because tinyasr decodes what is left of the audio when a session ends, even if that is only silence.

use tinyasr::{Event, Vad, VadState, Word};

use crate::text::same_word;

/// Samples per step of the VAD.
const CHUNK: usize = 512;
/// Speech begins above the first probability and lasts until the second, as in tinyasr.
const ON: f32 = 0.5;
const OFF: f32 = 0.35;
/// A shorter pause (s) is none: an echo after the last word would count as new speech.
const PAUSE: f32 = 0.1;
/// With less speech (s) than this, the words a model hears in silence are not shown yet.
const SHOWN: f32 = 1.0;
/// With less than this they are not in the result either: a click or a cough, too short to say anything.
const SAID: f32 = 0.25;

/// Follows a session's audio and finds the stretches of speech in it.
pub struct Speech {
    vad: Vad,
    state: VadState,
    rest: Vec<f32>,
    /// Samples the VAD has heard.
    heard: usize,
    speaking: bool,
    /// The stretches so far: where they began and ended (s).
    stretches: Vec<(f32, f32)>,
    /// What the model writes for silence.
    silence: Vec<String>,
}

impl Speech {
    pub fn new(vad: Vad, silence: Vec<String>) -> Speech {
        Speech {
            vad,
            state: VadState::new(),
            rest: Vec::new(),
            heard: 0,
            speaking: false,
            stretches: Vec::new(),
            silence,
        }
    }

    pub fn hear(&mut self, x: &[f32]) {
        self.rest.extend_from_slice(x);
        let whole = self.rest.len() / CHUNK * CHUNK;
        for i in (0..whole).step_by(CHUNK) {
            let p = self.vad.chunk(&mut self.state, &self.rest[i..i + CHUNK]);
            self.speaking = p > ON || (self.speaking && p > OFF);
            let at = self.heard as f32 / 16_000.0;
            self.heard += CHUNK;
            if self.speaking {
                add(&mut self.stretches, at, self.heard as f32 / 16_000.0);
            }
        }
        self.rest.drain(..whole);
    }

    /// How much was spoken (s) after `end`, where the last finished sentence ended (s; none finished: ever).
    fn after(&self, end: Option<f32>) -> f32 {
        self.stretches.iter().rev().take_while(|s| end.is_none_or(|e| s.0 > e)).map(|s| s.1 - s.0).sum()
    }

    fn is_silence<'a>(&self, words: impl ExactSizeIterator<Item = &'a Word>) -> bool {
        words.len() > 0
            && words.len() == self.silence.len()
            && words.zip(&self.silence).all(|(w, s)| same_word(&w.text, s))
    }

    /// `words`, recognized since the sentence that ended at `end`, may be nothing but silence so far.
    pub fn doubts<'a>(&self, words: impl ExactSizeIterator<Item = &'a Word>, end: Option<f32>) -> bool {
        self.is_silence(words) && self.after(end) < SHOWN
    }

    /// The events that end a session, without words that nobody said after `end`.
    pub fn checked(&self, events: Vec<Event>, end: Option<f32>) -> Vec<Event> {
        let spoken = self.after(end);
        let last = events.iter().find_map(|e| if let Event::Commit(w) = e { Some(w) } else { None });
        if spoken > 0.0 && (spoken >= SAID || !last.is_some_and(|w| self.is_silence(w.iter()))) {
            return events;
        }
        without_last_words(events)
    }
}

fn add(stretches: &mut Vec<(f32, f32)>, at: f32, to: f32) {
    match stretches.last_mut() {
        Some(last) if at - last.1 < PAUSE => last.1 = to,
        _ => stretches.push((at, to)),
    }
}

/// Takes the words found in silence out of the events that end a session.
fn without_last_words(events: Vec<Event>) -> Vec<Event> {
    let mut extra = 0;
    let mut kept = Vec::new();
    for e in events {
        match e {
            Event::Commit(w) => extra += w.len(),
            Event::Partial { .. } => {}
            // all of the text once more, in paragraphs
            Event::Replace(mut w) => {
                w.truncate(w.len().saturating_sub(extra));
                kept.push(Event::Replace(w));
            }
            e => kept.push(e),
        }
    }
    kept
}

#[cfg(test)]
mod tests {
    use super::*;

    fn w(s: &str) -> Word {
        Word { text: s.into(), start: 0.0, end: 0.0, join: false }
    }

    #[test]
    fn an_echo_is_no_new_speech() {
        let mut s = Vec::new();
        for (at, to) in [(2.4, 6.0), (6.03, 6.1), (7.0, 7.3)] {
            add(&mut s, at, to);
        }
        assert_eq!(s, [(2.4, 6.1), (7.0, 7.3)]);
    }

    #[test]
    fn words_from_silence_are_dropped() {
        let events = vec![Event::Commit(vec![w("Hvala.")]), Event::Replace(vec![w("Dober"), w("dan."), w("Hvala.")])];
        match &without_last_words(events)[..] {
            [Event::Replace(all)] => assert_eq!(all.iter().map(|w| &w.text[..]).collect::<Vec<_>>(), ["Dober", "dan."]),
            other => panic!("{} events", other.len()),
        }
    }
}
