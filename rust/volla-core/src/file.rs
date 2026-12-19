//! A finished recording to text: an audio file or the sound of a video, pushed in chunks.
//!
//! Unlike a [live session](crate::engine::LiveSession) nobody waits for single words, so each sentence is decoded only
//! once, with full context: an hour takes a minute or two. Memory stays small however long the recording is, because
//! audio is dropped once recognized and [`push`](FileSession::push) waits while too much of it is queued.
//!
//! The language is settled before the first word, from the first seconds of speech, and stays for the whole recording.

use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::mpsc::{self, Receiver, RecvTimeoutError, SyncSender};
use std::sync::{Arc, Mutex};
use std::thread;
use std::time::Duration;

use serde::Serialize;
use tinyasr::{Transcription, Vad, Word};

use crate::engine::{Config, Plan, language_id, models, read};
use crate::gaps::Gaps;
use crate::resample::Resampler;
use crate::subtitles::{Cue, cues};
use crate::text::append_with_breaks;

const RATE: usize = 16_000;
/// Chunks queued at most; the file is read much faster than it is recognized.
const QUEUE: usize = 16;
/// Speech the language is told from, and how much of the recording to search for it, if it starts with music, say.
const LISTEN: usize = 12 * RATE;
const LISTEN_WITHIN: usize = 120 * RATE;

/// What is new since the last one, sent to Kotlin as JSON.
#[derive(Clone, Debug, Default, PartialEq, Serialize)]
pub struct Piece {
    /// Goes right after the text so far; carries its own space or paragraph break.
    pub text: String,
    pub cues: Vec<Cue>,
    pub lang: String,
    /// How far the recording is recognized (s).
    pub position: f32,
    /// Nothing follows.
    pub done: bool,
    pub error: Option<String>,
}

pub struct FileSession {
    tx: Option<SyncSender<Vec<f32>>>,
    /// In a mutex only to let the session be shared; one thread reads.
    rx: Mutex<Receiver<Piece>>,
    cancelled: Arc<AtomicBool>,
    /// For the format pushed last.
    resampler: Option<(usize, usize, Resampler)>,
}

impl FileSession {
    /// The model loads while the first audio is already taken.
    pub fn start(cfg: Config) -> FileSession {
        let (tx, audio) = mpsc::sync_channel(QUEUE);
        let (out, rx) = mpsc::channel();
        let cancelled = Arc::new(AtomicBool::new(false));
        let stop = cancelled.clone();
        thread::Builder::new()
            .name("volla-file".into())
            .spawn(move || {
                let end = match run(&cfg, &audio, &stop, &|p| drop(out.send(p))) {
                    Ok(()) => Piece { done: true, ..Piece::default() },
                    Err(e) => {
                        log::error!("recording failed: {e}");
                        Piece { done: true, error: Some(e), ..Piece::default() }
                    }
                };
                let _ = out.send(end);
            })
            .expect("spawn recognition worker");
        FileSession { tx: Some(tx), rx: Mutex::new(rx), cancelled, resampler: None }
    }

    /// Queues interleaved PCM; waits while the recognizer is far behind.
    pub fn push(&mut self, pcm: &[i16], rate: usize, channels: usize) {
        if self.resampler.as_ref().is_none_or(|(r, c, _)| (*r, *c) != (rate, channels)) {
            self.resampler = Some((rate, channels, Resampler::new(rate, channels)));
        }
        if let (Some((_, _, r)), Some(tx)) = (&mut self.resampler, &self.tx) {
            // the worker is gone only after an error, which `next` reports
            let _ = tx.send(r.push(pcm));
        }
    }

    /// The recording is over.
    pub fn end(&mut self) {
        self.tx = None;
    }

    /// The next piece if there is one within `wait`.
    pub fn next(&self, wait: Duration) -> Option<Piece> {
        match self.rx.lock().unwrap().recv_timeout(wait) {
            Ok(p) => Some(p),
            Err(RecvTimeoutError::Timeout) => None,
            Err(RecvTimeoutError::Disconnected) => Some(Piece { done: true, ..Piece::default() }),
        }
    }
}

impl Drop for FileSession {
    /// The worker stops by itself, after the sentence it is at.
    fn drop(&mut self) {
        self.cancelled.store(true, Ordering::Relaxed);
    }
}

fn run(cfg: &Config, audio: &Receiver<Vec<f32>>, stop: &AtomicBool, out: &dyn Fn(Piece)) -> Result<(), String> {
    let plan = Plan::new(cfg)?;
    let mut heard = Vec::new();
    let lang = if plan.auto { listen(cfg, &plan, audio, &mut heard) } else { None }.unwrap_or(plan.start_lang(cfg));
    let pack = plan.pack_of(&lang).ok_or("no pack")?;
    let m = models(&cfg.packs[pack].path, &cfg.vad, cfg.para.as_deref(), cfg.threads)?;
    let mut t = Transcription::new(&m, &[&lang], cfg.beam);
    if !cfg.words.is_empty() {
        let words: Vec<&str> = cfg.words.iter().map(String::as_str).collect();
        // tinyasr's own weight: with full context it is strong enough, unlike while dictating
        t.set_context_phrases(&words, tinyasr::DEFAULT_CONTEXT_SCORE);
    }

    let vad = Vad::from_onnx(&read(&cfg.vad)?).map_err(|e| format!("vad: {e}"))?;
    let mut gaps = Gaps::new(&m, vad, &lang, cfg.beam);

    let mut empty = true;
    let mut recognize = |t: &mut Transcription, gaps: &mut Gaps| {
        while !stop.load(Ordering::Relaxed) {
            let Some(words) = t.next() else { return };
            out(piece(&gaps.fill(words), &lang, Transcription::position(t), &mut empty));
        }
    };
    for x in std::iter::once(heard).chain(audio) {
        if stop.load(Ordering::Relaxed) {
            return Ok(());
        }
        gaps.push(&x);
        t.push(&x);
        recognize(&mut t, &mut gaps);
    }
    t.finish();
    recognize(&mut t, &mut gaps);
    if !stop.load(Ordering::Relaxed) {
        out(piece(&gaps.finish(), &lang, t.duration(), &mut empty));
    }
    Ok(())
}

fn piece(words: &[Word], lang: &str, position: f32, empty: &mut bool) -> Piece {
    let mut text = String::new();
    append_with_breaks(&mut text, words, *empty);
    *empty &= text.is_empty();
    Piece { text, cues: cues(words), lang: lang.to_owned(), position, ..Piece::default() }
}

/// Collects audio into `heard` until there is enough speech in it, and names its language.
fn listen(cfg: &Config, plan: &Plan, audio: &Receiver<Vec<f32>>, heard: &mut Vec<f32>) -> Option<String> {
    let lid = match language_id(cfg.lid.as_ref()?, &cfg.vad) {
        Ok(l) => l,
        Err(e) => {
            log::warn!("language ID unavailable: {e}");
            return None;
        }
    };
    let mut target = LISTEN;
    loop {
        let more = loop {
            if heard.len() >= target {
                break true;
            }
            match audio.recv() {
                Ok(x) => heard.extend(x),
                Err(_) => break false,
            }
        };
        let speech = lid.speech(heard);
        if speech.len() >= LISTEN / 2 || !more || target >= LISTEN_WITHIN {
            let start = plan.start_lang(cfg);
            let (lang, p) = plan.best_guess(&lid.predict(&speech[..speech.len().min(LISTEN)]), &start)?;
            log::info!("recording in {lang} p={p:.2}, from {:.1} s of speech", speech.len() as f32 / RATE as f32);
            return (!speech.is_empty()).then_some(lang);
        }
        target *= 2;
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn errors_end_the_session() {
        let cfg = r#"{"packs":[],"vad":"","candidates":[]}"#;
        let mut s = FileSession::start(serde_json::from_str(cfg).unwrap());
        for _ in 0..3 * QUEUE {
            s.push(&[0; 480], 48_000, 1); // does not hang although nobody listens
        }
        s.end();
        let p = s.next(Duration::from_secs(10)).unwrap();
        assert!(p.done && p.error.is_some());
        assert!(s.next(Duration::ZERO).unwrap().done);
    }

    #[test]
    fn pieces_join_to_one_text() {
        let w = |t: &str| Word { text: t.into(), start: 0.0, end: 1.0, join: false };
        let mut empty = true;
        let text: String = [vec![w("\n"), w("Eins")], vec![w("zwei.")], vec![w("\n\n"), w("Drei.")]]
            .iter()
            .map(|ws| piece(ws, "de", 0.0, &mut empty).text)
            .collect();
        assert_eq!(text, "Eins zwei.\n\nDrei.");
    }
}
