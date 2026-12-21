//! Live recognition sessions.
//!
//! Speed comes from never making the user wait:
//! - A session accepts audio the instant it is created. Its worker thread loads the model (or takes it warm from the
//!   [cache](ModelCache)) while the microphone is already recording; buffered audio is decoded as soon as it can be.
//! - Recognition runs on the worker, never on the audio thread or the UI thread; pending audio is batched so the
//!   worker catches up in one step after a slow re-decode.
//! - Models stay loaded between sessions (the two most recent packs), and [`preload`] warms them when a text field
//!   gains focus, before the user even taps the microphone.
//! - tinyasr's streaming pass gives text while speaking; the open sentence is re-decoded with full context at pauses.
//!
//! Automatic language: tinylid listens on its own thread after 1, 2, 5, 10 and 20 s of speech; when it is sure of
//! another installed language the session restarts in it and re-decodes everything heard so far (a fraction of real
//! time). A session that ends before the language was confirmed, like any short sentence, is checked once more.

use std::collections::HashMap;
use std::path::Path;
use std::sync::mpsc::{self, Receiver, RecvTimeoutError, Sender, TryRecvError};
use std::sync::{Arc, Mutex, OnceLock, PoisonError};
use std::thread::{self, JoinHandle};
use std::time::{Duration, Instant};

use serde::{Deserialize, Serialize};
use tinyasr::{Event, Models, Options, Session, Vad, Word};

use crate::audio;
use crate::lid::{self, Lid};
use crate::settle::Settled;
use crate::speech::Speech;
use crate::text::{append_words, base_lang, join_words, without_lone_full_stop};

/// One installed language pack (a `.tzf` recognizer) and the codes it recognizes.
#[derive(Clone, Debug, Deserialize)]
pub struct Pack {
    pub path: String,
    pub langs: Vec<String>,
}

/// How strongly the user's own words are preferred, per token. While dictating, tinyasr's default (1.3) was too weak to
/// put a misheard word right; from 2.5 on, words that only sound alike turn up in the text.
const WORD_SCORE: f32 = 2.0;

/// What a session (or [`preload`]) needs, sent from Kotlin as JSON.
#[derive(Clone, Debug, Deserialize)]
pub struct Config {
    pub packs: Vec<Pack>,
    pub vad: String,
    #[serde(default)]
    pub para: Option<String>,
    /// tinylid's weights (uncompressed), for automatic language.
    #[serde(default)]
    pub lid: Option<String>,
    /// Allowed language codes (as the packs name them). One: fixed language. Several: chosen automatically.
    pub candidates: Vec<String>,
    /// Where to start (the last language used); falls back to the first candidate.
    #[serde(default)]
    pub start_lang: String,
    #[serde(default = "default_threads")]
    pub threads: usize,
    #[serde(default = "default_beam")]
    pub beam: usize,
    #[serde(default)]
    pub low_cpu: bool,
    /// The user's own words (names, technical terms): preferred where the audio sounds like them.
    #[serde(default)]
    pub words: Vec<String>,
}

fn default_threads() -> usize {
    4
}

fn default_beam() -> usize {
    tinyasr::DEFAULT_BEAM
}

/// What the UI shows, sent to Kotlin as JSON whenever it changes.
#[derive(Clone, Debug, Default, PartialEq, Serialize)]
pub struct Snapshot {
    /// Final text; never changes except for one formatting pass at the end, and the full stop after the first word,
    /// which shows only once more words follow.
    pub committed: String,
    /// The words of the open sentence that have settled (see [`crate::settle`]).
    pub open: String,
    /// All of the open sentence as recognized so far, newest guesses included; empty if `open` shows it all.
    pub pending: String,
    /// Language currently recognized (pack code).
    pub lang: String,
    /// `lang` is certain: the only one there is, or confirmed by tinylid. Only then is it worth remembering.
    pub sure: bool,
    /// The model is loaded and audio is being decoded.
    pub ready: bool,
    /// The session ended; `committed` is the result.
    pub done: bool,
    pub error: Option<String>,
}

impl Snapshot {
    /// The text shown as one string (the parts carry their own separating spaces).
    pub fn full_text(&self) -> String {
        [self.committed.as_str(), &self.open].concat()
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Model cache

/// Something loaded once and shared. The lock is held while it loads, so whoever needs it meanwhile waits for it
/// instead of loading it again: a keyboard that opens warms the model up and starts listening at the same moment.
type Slot<T> = Arc<Mutex<Option<Arc<T>>>>;

fn load_once<T>(slot: &Mutex<Option<Arc<T>>>, load: impl FnOnce() -> Result<T, String>) -> Result<Arc<T>, String> {
    // a load that panicked left nothing behind: try again
    let mut slot = slot.lock().unwrap_or_else(PoisonError::into_inner);
    if let Some(x) = &*slot {
        return Ok(x.clone());
    }
    Ok(slot.insert(Arc::new(load()?)).clone())
}

/// Loaded models, most recently used first. Each pack is ~50 MB in memory, so only two stay loaded.
struct ModelCache {
    entries: Vec<(String, Slot<Models>)>,
}

const CACHE_SIZE: usize = 2;

fn cache() -> &'static Mutex<ModelCache> {
    static CACHE: OnceLock<Mutex<ModelCache>> = OnceLock::new();
    CACHE.get_or_init(|| Mutex::new(ModelCache { entries: Vec::new() }))
}

pub(crate) fn read(path: &str) -> Result<Vec<u8>, String> {
    std::fs::read(path).map_err(|e| format!("{path}: {e}"))
}

/// The models of `asr`, loaded or from the cache. Loading happens outside the cache's lock so a session waiting on
/// another pack is not blocked by it.
pub fn models(asr: &str, vad: &str, para: Option<&str>, threads: usize) -> Result<Arc<Models>, String> {
    let slot = {
        let mut c = cache().lock().unwrap();
        let e = match c.entries.iter().position(|(p, _)| p == asr) {
            Some(i) => c.entries.remove(i),
            None => (asr.to_owned(), Slot::default()),
        };
        let slot = e.1.clone();
        c.entries.insert(0, e);
        c.entries.truncate(CACHE_SIZE);
        slot
    };
    let loaded = load_once(&slot, || load(asr, vad, para, threads));
    if loaded.is_err() {
        // a pack that cannot be loaded takes no place in the cache
        cache().lock().unwrap().entries.retain(|(_, s)| !Arc::ptr_eq(s, &slot));
    }
    loaded
}

fn load(asr: &str, vad: &str, para: Option<&str>, threads: usize) -> Result<Models, String> {
    let t = Instant::now();
    // from the file, not from memory: the packed model and the whole file never take up memory together
    let mut m = Models::load_file(asr, vad).map_err(|e| format!("{asr}: {e}"))?;
    if let Some(p) = para.filter(|p| Path::new(p).exists()) {
        m.set_para(Some(&read(p)?)).map_err(|e| format!("{p}: {e}"))?;
    }
    m.set_threads(threads.max(1));
    log::info!("loaded {asr} in {:?}", t.elapsed());
    Ok(m)
}

/// What the model at `path` writes in `lang` when there is nothing to hear. Asked once.
fn words_for_silence(m: &Models, path: &str, lang: &str) -> Vec<String> {
    type Known = HashMap<(String, String), Vec<String>>;
    static KNOWN: OnceLock<Mutex<Known>> = OnceLock::new();
    let mut known = KNOWN.get_or_init(Mutex::default).lock().unwrap_or_else(PoisonError::into_inner);
    let ask = || {
        let t = Instant::now();
        let mut s = Session::new(m, &[lang], Options { start_lang: lang.to_owned(), ..Default::default() });
        s.push(&[0.0; 16_000]);
        let words: Vec<String> = s
            .finish()
            .into_iter()
            .filter_map(|e| if let Event::Commit(w) = e { Some(w) } else { None })
            .flatten()
            .map(|w| w.text)
            .collect();
        log::info!("silence in {lang}: {} words, in {:?}", words.len(), t.elapsed());
        words
    };
    known.entry((path.to_owned(), lang.to_owned())).or_insert_with(ask).clone()
}

/// Frees every loaded model (system memory pressure).
pub fn trim() {
    let mut c = cache().lock().unwrap();
    c.entries.clear();
    *lid_slot().lock().unwrap() = None;
}

/// The recognizer's own language codes. Not cached: sessions need it with their own settings.
pub fn model_langs(asr: &str, vad: &str) -> Result<Vec<String>, String> {
    let m = load(asr, vad, None, 1)?;
    Ok(m.langs().into_iter().map(str::to_owned).collect())
}

fn lid_slot() -> &'static Mutex<Option<Arc<Lid>>> {
    static LID: OnceLock<Mutex<Option<Arc<Lid>>>> = OnceLock::new();
    LID.get_or_init(|| Mutex::new(None))
}

/// tinylid, loaded once and kept until [`trim`].
pub(crate) fn language_id(model: &str, vad: &str) -> Result<Arc<Lid>, String> {
    load_once(lid_slot(), || {
        let t = Instant::now();
        let l = Lid::load(&read(model)?, &read(vad)?)?;
        log::info!("tinylid ready in {:?}", t.elapsed());
        Ok(l)
    })
}

/// Loads what a session with `cfg` will need first, so it starts warm.
pub fn preload(cfg: &Config) -> Result<(), String> {
    let plan = Plan::new(cfg)?;
    let lang = plan.start_lang(cfg);
    let pack = plan.pack_of(&lang).ok_or("no pack")?;
    let m = models(&cfg.packs[pack].path, &cfg.vad, cfg.para.as_deref(), cfg.threads)?;
    words_for_silence(&m, &cfg.packs[pack].path, &lang);
    if let (Some(model), true) = (&cfg.lid, plan.auto) {
        language_id(model, &cfg.vad)?;
    }
    Ok(())
}

// ---------------------------------------------------------------------------------------------------------------
// Language plan

/// Which pack recognizes which candidate language.
pub(crate) struct Plan {
    /// (candidate code, pack index)
    langs: Vec<(String, usize)>,
    /// More than one base language: identify it automatically.
    pub auto: bool,
}

impl Plan {
    pub fn new(cfg: &Config) -> Result<Plan, String> {
        let mut langs = Vec::new();
        for c in &cfg.candidates {
            if let Some(p) = cfg.packs.iter().position(|p| p.langs.iter().any(|l| l.eq_ignore_ascii_case(c))) {
                langs.push((c.clone(), p));
            }
        }
        if langs.is_empty() {
            // nothing selected (or stale selection): every language of every installed pack
            for (i, p) in cfg.packs.iter().enumerate() {
                langs.extend(p.langs.iter().map(|l| (l.clone(), i)));
            }
        }
        if langs.is_empty() {
            return Err("no language pack installed".into());
        }
        let mut bases: Vec<String> = langs.iter().map(|(l, _)| base_lang(l)).collect();
        bases.sort();
        bases.dedup();
        Ok(Plan { langs, auto: bases.len() > 1 })
    }

    pub fn start_lang(&self, cfg: &Config) -> String {
        self.langs
            .iter()
            .find(|(l, _)| l.eq_ignore_ascii_case(&cfg.start_lang))
            .or_else(|| self.langs.iter().find(|(l, _)| base_lang(l) == base_lang(&cfg.start_lang)))
            .unwrap_or(&self.langs[0])
            .0
            .clone()
    }

    pub fn pack_of(&self, lang: &str) -> Option<usize> {
        self.langs.iter().find(|(l, _)| l == lang).map(|&(_, p)| p)
    }

    /// The codes a session in `lang` recognizes: that language, plus English when the same pack has it and English
    /// is allowed too (an English sentence then comes out in English before language ID notices).
    fn session_langs(&self, lang: &str) -> Vec<String> {
        let mut v = vec![lang.to_owned()];
        let pack = self.pack_of(lang);
        if let Some((en, _)) = self.langs.iter().find(|(l, p)| base_lang(l) == "en" && Some(*p) == pack)
            && base_lang(lang) != "en"
        {
            v.push(en.clone());
        }
        v
    }

    /// The candidate for a language tinylid names: that very variant ("ku-Sorani"), else one with the same base, the
    /// current one first ("uz" keeps "uz-Cyrl").
    fn candidate_for<'a>(&'a self, lang: &str, current: &'a str) -> Option<&'a str> {
        let candidates = || self.langs.iter().map(|(l, _)| l.as_str());
        let base = base_lang(lang);
        candidates()
            .find(|l| lang.contains('-') && l.eq_ignore_ascii_case(lang))
            .or_else(|| (base_lang(current) == base).then_some(current))
            .or_else(|| candidates().find(|l| base_lang(l) == base))
    }

    /// The candidates tinylid's guesses name, each with its probability among the candidates.
    fn weigh<'a>(&'a self, guesses: &[lid::Guess], current: &'a str) -> Vec<(&'a str, f32)> {
        let mut sums: Vec<(&str, f32)> = Vec::new();
        for g in guesses {
            let Some(c) = self.candidate_for(&g.lang, current) else { continue };
            match sums.iter_mut().find(|(l, _)| *l == c) {
                Some((_, p)) => *p += g.p,
                None => sums.push((c, g.p)),
            }
        }
        let total: f32 = sums.iter().map(|(_, p)| p).sum();
        if total <= 0.0 {
            return Vec::new();
        }
        sums.iter().map(|&(l, p)| (l, p / total)).collect()
    }

    /// The candidate tinylid's guesses favour, with its probability among the candidates; none if what is spoken is
    /// probably none of them.
    pub fn best_guess(&self, guesses: &[lid::Guess], current: &str) -> Option<(String, f32)> {
        let weights = self.weigh(guesses, current);
        let &(lang, p) = weights.iter().max_by(|a, b| a.1.total_cmp(&b.1))?;
        let heard: f32 =
            guesses.iter().filter(|g| self.candidate_for(&g.lang, current) == Some(lang)).map(|g| g.p).sum();
        (heard >= lid::HEARD).then(|| (lang.to_owned(), p))
    }

    /// What a finished session should have been recognized in: the language tinylid is sure of, else the ones it finds
    /// possible, for the recognizer to choose from. Those have to share a pack: the one they are likeliest in.
    fn final_langs(&self, guesses: &[lid::Guess], current: &str) -> Option<Vec<String>> {
        if let Some((best, _)) = self.best_guess(guesses, current).filter(|&(_, p)| p >= lid::FINAL.1) {
            return Some(self.session_langs(&best));
        }
        let known: f32 = guesses.iter().filter(|g| self.candidate_for(&g.lang, current).is_some()).map(|g| g.p).sum();
        if known < lid::HEARD {
            return None; // a language that is not installed
        }
        let mut likely: Vec<(&str, f32)> =
            self.weigh(guesses, current).into_iter().filter(|w| w.1 >= lid::POSSIBLE).collect();
        likely.sort_by(|a, b| b.1.total_cmp(&a.1));
        let share = |pack| likely.iter().filter(|w| self.pack_of(w.0) == pack).map(|w| w.1).sum::<f32>();
        let pack = likely.iter().map(|w| self.pack_of(w.0)).max_by(|&a, &b| share(a).total_cmp(&share(b)))?;
        let mut langs: Vec<String> =
            likely.iter().filter(|w| self.pack_of(w.0) == pack).map(|w| w.0.to_owned()).collect();
        for l in self.session_langs(current).into_iter().filter(|l| self.pack_of(l) == pack) {
            if !langs.contains(&l) {
                langs.push(l);
            }
        }
        Some(langs)
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Session

enum Input {
    Audio(Vec<f32>),
    Finish,
    Cancel,
}

struct Shared {
    snapshot: Snapshot,
    version: u64,
}

/// A running recognition. Push audio from any thread; read changes with [`poll`](LiveSession::poll).
pub struct LiveSession {
    tx: Sender<Input>,
    shared: Arc<Mutex<Shared>>,
    seen: u64,
    worker: Option<JoinHandle<()>>,
}

impl LiveSession {
    /// Starts at once; the model loads on the worker while audio is already buffered.
    pub fn start(cfg: Config) -> LiveSession {
        let (tx, rx) = mpsc::channel();
        let shared = Arc::new(Mutex::new(Shared { snapshot: Snapshot::default(), version: 0 }));
        let s = shared.clone();
        let worker = thread::Builder::new()
            .name("volla-asr".into())
            .spawn(move || {
                if let Err(e) = Worker::run(cfg, rx, &s) {
                    log::error!("session failed: {e}");
                    let mut sh = s.lock().unwrap();
                    sh.snapshot.error = Some(e);
                    sh.snapshot.done = true;
                    sh.version += 1;
                }
            })
            .expect("spawn recognition worker");
        LiveSession { tx, shared, seen: 0, worker: Some(worker) }
    }

    /// Queues 16 kHz mono audio; returns its level (0..1) for the UI.
    pub fn push(&self, x: Vec<f32>) -> f32 {
        let lvl = audio::level(&x);
        let _ = self.tx.send(Input::Audio(x));
        lvl
    }

    /// The snapshot, if it changed since the last poll.
    pub fn poll(&mut self) -> Option<Snapshot> {
        let sh = self.shared.lock().unwrap();
        (sh.version != self.seen).then(|| {
            self.seen = sh.version;
            sh.snapshot.clone()
        })
    }

    /// Decodes what is left, ends the session and returns the final result.
    pub fn finish(mut self) -> Snapshot {
        let _ = self.tx.send(Input::Finish);
        if let Some(w) = self.worker.take() {
            let _ = w.join();
        }
        let mut s = self.shared.lock().unwrap().snapshot.clone();
        s.done = true;
        s
    }

    /// Stops without waiting for the rest.
    pub fn cancel(mut self) {
        let _ = self.tx.send(Input::Cancel);
        self.worker.take(); // detached: it exits on its next message
    }
}

impl Drop for LiveSession {
    fn drop(&mut self) {
        let _ = self.tx.send(Input::Cancel);
    }
}

/// Transcript state built from tinyasr events.
#[derive(Default)]
struct Transcript {
    committed: Vec<Word>,
    /// Everything after that, newest guesses included.
    open: Vec<Word>,
    settled: Settled,
    /// None: every word counts.
    speech: Option<Speech>,
    lang: String,
    /// The stream's words after the re-decoded ones in the last `Partial`.
    tail: usize,
    stats: PassStats,
}

/// How the two recognition passes went in a session, logged at its end: the streaming pass's words show until a
/// re-decode of the open sentence replaces them, and tinyasr spaces re-decodes by how long they take.
#[derive(Default)]
struct PassStats {
    heard: usize,
    pushes: u32,
    push_secs: f64,
    max_push_secs: f64,
    /// Partials whose re-decoded words changed: about one per re-decode.
    redecodes: u32,
    last_open: Vec<String>,
    /// Audio heard while words of the streaming pass alone were shown.
    with_tail: usize,
    partials: u32,
    tail_words: usize,
}

impl PassStats {
    fn pushed(&mut self, samples: usize, secs: f64, tail: usize) {
        self.heard += samples;
        self.pushes += 1;
        self.push_secs += secs;
        self.max_push_secs = self.max_push_secs.max(secs);
        if tail > 0 {
            self.with_tail += samples;
        }
    }

    fn partial(&mut self, open: &[Word], tail: usize) {
        self.partials += 1;
        self.tail_words += tail;
        if open.len() != self.last_open.len() || open.iter().zip(&self.last_open).any(|(w, l)| w.text != *l) {
            self.redecodes += 1;
            self.last_open = open.iter().map(|w| w.text.clone()).collect();
        }
    }

    fn log(&self) {
        if self.pushes == 0 {
            return;
        }
        let heard = self.heard as f64 / 16000.0;
        log::info!(
            "passes: {heard:.1} s heard, {} pushes ({:.0} ms on average, {:.0} ms at most), open sentence re-decoded \
             {} times (every {:.2} s), stream words alone shown {:.0} % of the time, {:.1} of them on average",
            self.pushes,
            self.push_secs * 1000.0 / self.pushes as f64,
            self.max_push_secs * 1000.0,
            self.redecodes,
            heard / self.redecodes.max(1) as f64,
            self.with_tail as f64 * 100.0 / self.heard.max(1) as f64,
            self.tail_words as f64 / self.partials.max(1) as f64,
        );
    }
}

impl Transcript {
    fn apply(&mut self, events: Vec<Event>) -> bool {
        let mut changed = false;
        for e in events {
            changed |= !matches!(e, Event::Eou { .. });
            match e {
                Event::Commit(w) => {
                    self.settled.commit(w.len());
                    self.committed.extend(w);
                    self.open.clear();
                }
                Event::Replace(w) => self.committed = w,
                Event::Partial { mut open, mut tail } => {
                    let end = self.sentence_end();
                    let words = open.iter().chain(&tail).collect::<Vec<_>>();
                    if self.speech.as_ref().is_some_and(|s| s.doubts(words.into_iter(), end)) {
                        open.clear();
                        tail.clear();
                    }
                    self.stats.partial(&open, tail.len());
                    self.tail = tail.len();
                    self.open = open;
                    self.open.extend(tail);
                    self.settled.decoded(&self.open);
                }
                Event::Language(l) => self.lang = l,
                Event::Eou { .. } => {}
            }
        }
        changed | self.settled.update(&self.open)
    }

    fn hear(&mut self, x: &[f32]) {
        self.settled.hear(x);
        if let Some(s) = &mut self.speech {
            s.hear(x);
        }
    }

    /// Where the last finished sentence ended (s).
    fn sentence_end(&self) -> Option<f32> {
        self.committed.last().map(|w| w.end)
    }

    /// Ends the session. What it still finds after the last sentence counts only if somebody spoke there.
    fn finish(&mut self, s: &mut Session) {
        let mut events = s.finish();
        if let Some(speech) = self.speech.as_ref().filter(|_| self.open.is_empty()) {
            events = speech.checked(events, self.sentence_end());
        }
        self.apply(events);
    }

    /// The session ended: nothing is open any more.
    fn close(&mut self) {
        self.open.clear();
        self.settled = Settled::default();
    }

    fn snapshot(&self, ready: bool, done: bool) -> Snapshot {
        // one running string, so each part carries its own leading space (none before joined words): the UI shows
        // committed + open side by side
        let committed = join_words(&self.committed);
        let with = |open: &[Word]| {
            let mut all = committed.clone();
            append_words(&mut all, open);
            all.truncate(without_lone_full_stop(&all).len());
            let open = all.split_off(committed.len().min(all.len()));
            (all, open)
        };
        let (committed, open) = with(&self.settled.shown());
        let (_, pending) = with(&self.open);
        Snapshot {
            committed,
            pending: if pending == open { String::new() } else { pending },
            open,
            lang: self.lang.clone(),
            sure: false, // the worker knows
            ready,
            done,
            error: None,
        }
    }
}

enum Step {
    /// All was said, but in other languages than the session's: decode it once more in these.
    Recheck(Vec<String>),
    /// Restart in another language (re-decoding all audio).
    Switch(String),
    Finished,
    Cancelled,
}

struct Worker<'a> {
    cfg: Config,
    plan: Plan,
    rx: Receiver<Input>,
    shared: &'a Mutex<Shared>,
    /// Everything heard, for language ID and a restart in another language; empty once the language is settled.
    audio: Vec<f32>,
    lid: Option<LidThread>,
    /// Next checkpoint index in [`lid::CHECKPOINTS`].
    next_check: usize,
    /// Language confirmed by tinylid; no more checks after it agrees twice.
    confirmations: u32,
}

impl Worker<'_> {
    fn run(cfg: Config, rx: Receiver<Input>, shared: &Mutex<Shared>) -> Result<(), String> {
        let plan = Plan::new(&cfg)?;
        let lid = match (&cfg.lid, plan.auto) {
            (Some(model), true) => Some(LidThread::spawn(model.clone(), cfg.vad.clone())),
            _ => None,
        };
        let mut lang = plan.start_lang(&cfg);
        let mut w = Worker { cfg, plan, rx, shared, audio: Vec::new(), lid, next_check: 0, confirmations: 0 };
        let mut switches = 0;
        loop {
            match w.session(&lang)? {
                Step::Switch(l) if switches < 3 => {
                    log::info!("language switch {lang} -> {l}");
                    switches += 1;
                    lang = l;
                }
                Step::Switch(_) => {
                    w.lid = None;
                }
                Step::Recheck(langs) => {
                    log::info!("checked at the end: {lang} -> {}", langs.join(", "));
                    // another language that makes nothing of it was not the right one either
                    if !w.decode_all(&langs)? {
                        w.confirmations = 0;
                        w.decode_all(&w.plan.session_langs(&lang))?;
                    }
                    return Ok(());
                }
                Step::Finished | Step::Cancelled => return Ok(()),
            }
        }
    }

    fn publish(&self, t: &Transcript, ready: bool, done: bool) {
        let mut sh = self.shared.lock().unwrap();
        let snap = Snapshot { sure: !self.plan.auto || self.confirmations > 0, ..t.snapshot(ready, done) };
        if sh.snapshot != snap {
            sh.snapshot = snap;
            sh.version += 1;
        }
    }

    /// The models that recognize `lang`.
    fn models(&self, lang: &str) -> Result<Arc<Models>, String> {
        let pack = self.plan.pack_of(lang).ok_or("language without pack")?;
        models(&self.cfg.packs[pack].path, &self.cfg.vad, self.cfg.para.as_deref(), self.cfg.threads)
    }

    fn speech(&self, lang: &str) -> Result<Speech, String> {
        let vad = Vad::from_onnx(&read(&self.cfg.vad)?).map_err(|e| format!("vad: {e}"))?;
        let pack = self.plan.pack_of(lang).ok_or("language without pack")?;
        let models = self.models(lang)?;
        Ok(Speech::new(vad, words_for_silence(&models, &self.cfg.packs[pack].path, lang)))
    }

    /// A tinyasr session in `langs`, starting in the first.
    fn open<'m>(&self, models: &'m Models, langs: &[String]) -> Session<'m> {
        let lang_refs: Vec<&str> = langs.iter().map(String::as_str).collect();
        let t0 = Instant::now();
        let opts = Options {
            start_lang: langs[0].clone(),
            clock: Some(Box::new(move || t0.elapsed().as_secs_f64())),
            beam: self.cfg.beam.max(1),
            low_cpu: self.cfg.low_cpu,
            ..Default::default()
        };
        let mut s = Session::new(models, &lang_refs, opts);
        if !self.cfg.words.is_empty() {
            let words: Vec<&str> = self.cfg.words.iter().map(String::as_str).collect();
            s.set_context_phrases(&words, WORD_SCORE);
        }
        s
    }

    /// Decodes everything heard in `langs` and publishes it as the result; false, and nothing, if there is no text.
    fn decode_all(&self, langs: &[String]) -> Result<bool, String> {
        let models = self.models(&langs[0])?;
        let mut s = self.open(&models, langs);
        let mut t = Transcript { speech: Some(self.speech(&langs[0])?), ..Default::default() };
        t.hear(&self.audio);
        t.apply(s.push(&self.audio));
        t.finish(&mut s);
        t.close();
        t.lang = s.lang().to_owned();
        if t.committed.is_empty() {
            return Ok(false);
        }
        self.publish(&t, true, true);
        Ok(true)
    }

    /// One tinyasr session in `lang`, fed everything heard so far, then live audio until it ends or switches.
    fn session(&mut self, lang: &str) -> Result<Step, String> {
        let mut t = Transcript { lang: lang.to_owned(), ..Default::default() };
        self.publish(&t, false, false);
        let models = self.models(lang)?;
        let langs = self.plan.session_langs(lang);
        let mut s = self.open(&models, &langs);
        t.speech = Some(self.speech(lang)?);
        if !self.audio.is_empty() {
            t.hear(&self.audio);
            t.apply(s.push(&self.audio));
            t.settled.show_all(&t.open);
        }
        if self.lid.is_none() {
            self.settle(); // not needed for another restart
        }
        self.publish(&t, true, false);

        loop {
            // wait for audio, then take everything queued so one push catches up after a slow re-decode
            let first = match self.rx.recv_timeout(Duration::from_millis(60)) {
                Ok(m) => Some(m),
                Err(RecvTimeoutError::Timeout) => None,
                Err(RecvTimeoutError::Disconnected) => return Ok(Step::Cancelled),
            };
            let mut chunk: Vec<f32> = Vec::new();
            let mut end = None;
            for m in first.into_iter().chain(std::iter::from_fn(|| self.rx.try_recv().ok())) {
                match m {
                    Input::Audio(x) => chunk.extend_from_slice(&x),
                    Input::Finish => {
                        end = Some(Step::Finished);
                        break;
                    }
                    Input::Cancel => {
                        t.stats.log();
                        return Ok(Step::Cancelled);
                    }
                }
            }
            if !chunk.is_empty() {
                if self.lid.is_some() {
                    self.audio.extend_from_slice(&chunk);
                }
                t.hear(&chunk);
                let pushed = Instant::now();
                let events = s.push(&chunk);
                t.stats.pushed(chunk.len(), pushed.elapsed().as_secs_f64(), t.tail);
                if t.apply(events) {
                    self.publish(&t, true, false);
                }
            }
            if let Some(Step::Finished) = end {
                t.stats.log();
                if let Some(other) = self.final_check(lang).filter(|l| *l != langs) {
                    return Ok(Step::Recheck(other));
                }
                t.finish(&mut s);
                t.close();
                if t.lang.is_empty() {
                    t.lang = s.lang().to_owned();
                }
                self.publish(&t, true, true);
                return Ok(Step::Finished);
            }
            if let Some(l) = self.check_language(lang) {
                return Ok(Step::Switch(l));
            }
        }
    }

    /// The language stays as it is from here on: frees the audio (4 MB a minute), however long the dictation gets.
    fn settle(&mut self) {
        self.lid = None;
        self.audio = Vec::new();
    }

    /// The session ends and its language was never confirmed: asks tinylid about all of it, and waits for the answer.
    /// The languages it should be in, if there is an answer.
    fn final_check(&mut self, current: &str) -> Option<Vec<String>> {
        if self.confirmations > 0 {
            return None;
        }
        let lid = self.lid.as_ref()?;
        let mut speech = audio::speech_only(&self.audio);
        if speech.len() < (lid::FINAL.0 * 16_000.0) as usize {
            return None;
        }
        speech.truncate(FINAL_MAX);
        if lid.busy() {
            lid.wait()?; // about less of the speech
        }
        lid.request(speech);
        let guesses = lid.wait()?;
        if self.plan.best_guess(&guesses, current).is_some_and(|(_, p)| p >= lid::FINAL.1) {
            self.confirmations = 1;
        }
        self.plan.final_langs(&guesses, current)
    }

    /// Feeds tinylid at its checkpoints; a language to switch to when it is sure of another candidate.
    fn check_language(&mut self, current: &str) -> Option<String> {
        let result = self.lid.as_ref()?.result();
        if result == Err(TryRecvError::Disconnected) {
            self.settle(); // tinylid is not available
            return None;
        }
        if let Ok(guesses) = result {
            let (_, min_p) = lid::CHECKPOINTS[self.next_check.saturating_sub(1)];
            if let Some((l, p)) = self.plan.best_guess(&guesses, current) {
                log::info!("tinylid: {l} p={p:.2}");
                if l != current {
                    if p >= if self.confirmations > 0 { lid::OVERRULE.max(min_p) } else { min_p } {
                        self.confirmations = 1; // by this very answer
                        return Some(l);
                    }
                } else if p >= min_p {
                    self.confirmations += 1;
                    if self.confirmations >= 2 {
                        self.settle();
                        return None;
                    }
                }
            }
        }
        let lid = self.lid.as_ref()?;
        if !lid.busy() {
            let Some(&(sec, _)) = lid::CHECKPOINTS.get(self.next_check) else {
                self.settle(); // every check is done
                return None;
            };
            let speech = audio::speech_only(&self.audio);
            let need = (sec * 16_000.0) as usize;
            if speech.len() >= need {
                lid.request(speech[..need].to_vec());
                self.next_check += 1;
            } else if self.audio.len() > LISTEN_MAX {
                self.audio = speech;
            }
        }
        None
    }
}

/// Samples (20 s) kept while language ID waits for enough speech; beyond that the pauses are dropped.
const LISTEN_MAX: usize = 20 * 16_000;

/// The most speech (30 s) tinylid hears at the end.
const FINAL_MAX: usize = 30 * 16_000;

/// tinylid on its own thread: one request at a time.
struct LidThread {
    tx: Sender<Vec<f32>>,
    rx: Receiver<Vec<lid::Guess>>,
    busy: std::cell::Cell<bool>,
}

impl LidThread {
    fn spawn(model: String, vad: String) -> LidThread {
        let (tx, req) = mpsc::channel::<Vec<f32>>();
        let (res, rx) = mpsc::channel();
        let _ = thread::Builder::new().name("volla-lid".into()).spawn(move || {
            let lid = match language_id(&model, &vad) {
                Ok(l) => l,
                Err(e) => {
                    log::warn!("language ID unavailable: {e}");
                    return;
                }
            };
            for x in req {
                let t = Instant::now();
                let g = lid.predict(&x);
                log::info!("tinylid on {:.1} s in {:?}: {}", x.len() as f32 / 16000.0, t.elapsed(), lid::top(&g));
                if res.send(g).is_err() {
                    return;
                }
            }
        });
        LidThread { tx, rx, busy: std::cell::Cell::new(false) }
    }

    fn request(&self, x: Vec<f32>) {
        if self.tx.send(x).is_ok() {
            self.busy.set(true);
        }
    }

    /// Waits for the answer to the last request; none if tinylid is not available.
    fn wait(&self) -> Option<Vec<lid::Guess>> {
        self.busy.set(false);
        self.rx.recv().ok()
    }

    fn busy(&self) -> bool {
        self.busy.get()
    }

    fn result(&self) -> Result<Vec<lid::Guess>, TryRecvError> {
        let r = self.rx.try_recv();
        if r.is_ok() {
            self.busy.set(false);
        }
        r
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn cfg(packs: Vec<(&str, Vec<&str>)>, candidates: Vec<&str>, start: &str) -> Config {
        Config {
            packs: packs
                .into_iter()
                .map(|(p, l)| Pack { path: p.into(), langs: l.into_iter().map(Into::into).collect() })
                .collect(),
            vad: String::new(),
            para: None,
            lid: None,
            candidates: candidates.into_iter().map(Into::into).collect(),
            start_lang: start.into(),
            threads: 1,
            beam: 1,
            low_cpu: false,
            words: Vec::new(),
        }
    }

    #[test]
    fn full_stop_after_the_first_word_waits_for_more() {
        let word = |t: &str| Word { text: t.into(), start: 0.0, end: 0.0, join: false };
        let mut t = Transcript::default();
        t.apply(vec![Event::Commit(vec![word("Ja.")])]);
        assert_eq!(t.snapshot(true, true).committed, "Ja");
        t.apply(vec![Event::Partial { open: vec![word("Ich")], tail: vec![word("komme")] }]);
        let s = t.snapshot(true, false);
        assert_eq!((s.committed.as_str(), s.open.as_str(), s.pending.as_str()), ("Ja.", " Ich", " Ich komme"));
        // the newest word shows once it has settled
        t.settled.hear(&[0.0; 20_000]);
        assert!(t.apply(vec![]));
        let s = t.snapshot(true, false);
        assert_eq!((s.committed.as_str(), s.open.as_str(), s.pending.as_str()), ("Ja.", " Ich komme", ""));
    }

    #[test]
    fn plan_fixed_language() {
        let c = cfg(vec![("fr-de", vec!["fr", "de"]), ("en", vec!["en", "ru", "uk"])], vec!["de"], "en");
        let p = Plan::new(&c).unwrap();
        assert!(!p.auto);
        assert_eq!(p.start_lang(&c), "de");
        assert_eq!(p.session_langs("de"), vec!["de"]);
    }

    #[test]
    fn plan_auto_adds_english_of_same_pack() {
        let c = cfg(vec![("en-es", vec!["en", "es", "it", "pt"]), ("fr-de", vec!["fr", "de"])], vec![], "es");
        let p = Plan::new(&c).unwrap();
        assert!(p.auto);
        assert_eq!(p.start_lang(&c), "es");
        assert_eq!(p.session_langs("es"), vec!["es", "en"]);
        assert_eq!(p.session_langs("de"), vec!["de"]);
        assert_eq!(p.candidate_for("de", "es"), Some("de"));
        assert_eq!(p.candidate_for("ko", "es"), None);
    }

    #[test]
    fn guesses_are_limited_to_candidates() {
        let c = cfg(vec![("fr-de", vec!["fr", "de"])], vec![], "");
        let p = Plan::new(&c).unwrap();
        let g = |l: &str, p: f32| lid::Guess { lang: l.into(), p };
        let (l, prob) = p.best_guess(&[g("nl", 0.5), g("de", 0.4), g("fr", 0.1)], "fr").unwrap();
        assert_eq!(l, "de");
        assert!((prob - 0.8).abs() < 1e-6);
    }

    #[test]
    fn a_language_that_is_not_installed_makes_no_other_one_sure() {
        let c = cfg(vec![("en-es", vec!["en", "es", "it", "pt"]), ("id-ms", vec!["id", "ms"])], vec![], "");
        let p = Plan::new(&c).unwrap();
        let g = |l: &str, p: f32| lid::Guess { lang: l.into(), p };
        assert_eq!(p.best_guess(&[g("de", 0.93), g("id", 0.04), g("en", 0.02)], "en"), None);
    }

    #[test]
    fn guesses_find_the_variant() {
        let c = cfg(vec![("ku", vec!["ku-Sorani", "ku-Kurmanji"]), ("uz", vec!["uz", "uz-Cyrl"])], vec![], "");
        let p = Plan::new(&c).unwrap();
        // tinylid tells the two Kurdish languages apart, but not the scripts of Uzbek: those keep the current one
        assert_eq!(p.candidate_for("ku-Kurmanji", "ku-Sorani"), Some("ku-Kurmanji"));
        assert_eq!(p.candidate_for("uz", "ku-Sorani"), Some("uz"));
        assert_eq!(p.candidate_for("uz", "uz-Cyrl"), Some("uz-Cyrl"));
        // only one Kurdish language selected: both count for it
        let p = Plan::new(&cfg(vec![("uz", vec!["uz"]), ("ku", vec!["ku-Sorani"])], vec![], "")).unwrap();
        let g = |l: &str, p: f32| lid::Guess { lang: l.into(), p };
        let (l, prob) = p.best_guess(&[g("uz", 0.4), g("ku-Sorani", 0.3), g("ku-Kurmanji", 0.3)], "uz").unwrap();
        assert_eq!(l, "ku-Sorani");
        assert!((prob - 0.6).abs() < 1e-6);
    }

    /// Loud and quiet by turns, so that it counts as speech.
    fn speech(sec: usize) -> Vec<f32> {
        (0..sec * 16_000).map(|i| if i % 8_000 < 1_600 { 0.0 } else { (i as f32 * 0.1).sin() * 0.3 }).collect()
    }

    /// Runs `f` with a worker that has heard `sec` seconds of speech, and tinylid's side of the channels.
    fn with_worker(sec: usize, f: impl FnOnce(&mut Worker, Receiver<Vec<f32>>, Sender<Vec<lid::Guess>>)) {
        let cfg = cfg(vec![("fr-de", vec!["fr", "de"])], vec![], "de");
        let plan = Plan::new(&cfg).unwrap();
        let shared = Mutex::new(Shared { snapshot: Snapshot::default(), version: 0 });
        let (_input, rx) = mpsc::channel();
        let (tx, requests) = mpsc::channel();
        let (answers, results) = mpsc::channel();
        let lid = Some(LidThread { tx, rx: results, busy: std::cell::Cell::new(false) });
        let audio = speech(sec);
        f(
            &mut Worker { cfg, plan, rx, shared: &shared, audio, lid, next_check: 0, confirmations: 0 },
            requests,
            answers,
        );
    }

    #[test]
    fn the_end_of_a_turn_does_not_hide_changes_before_it() {
        let mut t = Transcript::default();
        let eou = || Event::Eou { at: 1.0, p: 0.9 };
        assert!(t.apply(vec![Event::Language("de".into()), eou()]));
        assert!(!t.apply(vec![eou()]));
    }

    #[test]
    fn loaded_once_for_everyone_waiting() {
        let slot = Slot::default();
        let loads = std::sync::atomic::AtomicUsize::new(0);
        thread::scope(|s| {
            for _ in 0..4 {
                s.spawn(|| {
                    load_once(&slot, || {
                        loads.fetch_add(1, std::sync::atomic::Ordering::SeqCst);
                        thread::sleep(Duration::from_millis(20));
                        Ok(1)
                    })
                });
            }
        });
        assert_eq!(loads.into_inner(), 1);
        // a failure is not kept: the next one tries again
        let slot = Slot::default();
        assert!(load_once(&slot, || Err::<i32, _>("broken".into())).is_err());
        assert_eq!(*load_once(&slot, || Ok(2)).unwrap(), 2);
    }

    #[test]
    fn a_pack_that_cannot_be_loaded_leaves_the_cache() {
        assert!(models("/missing.tzf", "/missing.onnx", None, 1).is_err());
        assert!(cache().lock().unwrap().entries.iter().all(|(p, _)| p != "/missing.tzf"));
    }

    #[test]
    fn audio_is_freed_once_the_language_is_settled() {
        let guess = |l: &str| vec![lid::Guess { lang: l.into(), p: 0.99 }];
        // agreed twice
        with_worker(5, |w, requests, answers| {
            assert_eq!(w.check_language("de"), None);
            assert_eq!(requests.try_iter().count(), 1);
            answers.send(guess("de")).unwrap();
            assert_eq!(w.check_language("de"), None);
            assert!(!w.audio.is_empty());
            answers.send(guess("de")).unwrap();
            assert_eq!(w.check_language("de"), None);
            assert!(w.lid.is_none() && w.audio.is_empty());
        });
        // another language: the audio is kept for the restart, and that answer confirms it
        with_worker(5, |w, _requests, answers| {
            w.check_language("de");
            answers.send(guess("fr")).unwrap();
            assert_eq!(w.check_language("de").as_deref(), Some("fr"));
            assert!(!w.audio.is_empty());
            assert_eq!(w.final_check("fr"), None);
            // back again only if it is clearly surer
            let unsure = |p| vec![lid::Guess { lang: "de".into(), p }, lid::Guess { lang: "fr".into(), p: 1.0 - p }];
            w.check_language("fr");
            answers.send(unsure(0.78)).unwrap();
            assert_eq!(w.check_language("fr"), None);
            answers.send(unsure(0.9)).unwrap();
            assert_eq!(w.check_language("fr").as_deref(), Some("de"));
        });
        // never sure
        with_worker(25, |w, _requests, answers| {
            for _ in lid::CHECKPOINTS {
                w.check_language("de");
                assert!(!w.audio.is_empty());
                answers.send(vec![]).unwrap();
            }
            w.check_language("de");
            assert!(w.lid.is_none() && w.audio.is_empty());
        });
        // a long silence is not kept, and what is said after it still counts
        with_worker(0, |w, requests, _answers| {
            w.audio = vec![0.0; LISTEN_MAX + 1];
            w.check_language("de");
            assert!(w.lid.is_some() && w.audio.is_empty());
            w.audio = speech(5);
            w.check_language("de");
            assert_eq!(requests.try_iter().count(), 1);
        });
        // tinylid could not be loaded
        with_worker(5, |w, _requests, answers| {
            drop(answers);
            w.check_language("de");
            assert!(w.lid.is_none() && w.audio.is_empty());
        });
    }

    #[test]
    fn a_short_sentence_is_checked_at_the_end() {
        let guess = |l: &str, p: f32| lid::Guess { lang: l.into(), p };
        with_worker(1, |w, requests, answers| {
            answers.send(vec![guess("fr", 0.7), guess("de", 0.3)]).unwrap();
            assert_eq!(w.final_check("de"), Some(vec!["fr".to_owned()]));
            assert_eq!(std::mem::take(&mut w.confirmations), 1); // sure now; asked again only here
            assert_eq!(requests.try_iter().count(), 1);
            // an answer still on its way is about less of the speech: the one after it counts
            w.lid.as_ref().unwrap().busy.set(true);
            answers.send(vec![guess("fr", 0.9)]).unwrap();
            answers.send(vec![guess("de", 0.9)]).unwrap();
            assert_eq!(w.final_check("de"), Some(vec!["de".to_owned()]));
            w.confirmations = 0;
            drop((requests, answers));
            assert_eq!(w.final_check("de"), None);
        });
        // nothing was said
        with_worker(0, |w, _requests, _answers| assert_eq!(w.final_check("de"), None));
    }

    #[test]
    fn the_recognizer_chooses_when_tinylid_is_not_sure() {
        let c = cfg(vec![("fr-de", vec!["fr", "de"]), ("en-es", vec!["en", "es", "it", "pt"])], vec![], "");
        let p = Plan::new(&c).unwrap();
        let g = |l: &str, p: f32| lid::Guess { lang: l.into(), p };
        let langs = |v: &[&str]| Some(v.iter().map(|l| l.to_string()).collect::<Vec<_>>());
        // the pack with the most of it, the current language kept in view
        let unsure = [g("fr", 0.35), g("es", 0.3), g("pt", 0.28), g("it", 0.07)];
        assert_eq!(p.final_langs(&unsure, "de"), langs(&["es", "pt"]));
        assert_eq!(p.final_langs(&unsure, "it"), langs(&["es", "pt", "it", "en"]));
        assert_eq!(p.final_langs(&[g("es", 0.9), g("de", 0.1)], "de"), langs(&["es", "en"]));
        assert_eq!(p.final_langs(&[], "de"), None);
        // Japanese is not installed
        assert_eq!(p.final_langs(&[g("ja", 0.9), g("es", 0.04), g("pt", 0.04)], "de"), None);
    }

    #[test]
    fn variant_start_lang_matches_base() {
        let c = cfg(vec![("uz", vec!["uz_latin", "uz_cyrillic"])], vec![], "uz_cyrillic");
        assert_eq!(Plan::new(&c).unwrap().start_lang(&c), "uz_cyrillic");
    }
}
