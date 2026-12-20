//! Streams a 16 kHz mono 16-bit WAV through a live session the way the app does (40 ms chunks) and prints how the
//! transcript evolves, with timings. Used to check the engine and its language switching on a desktop.
//!
//! ```text
//! cargo run --release --example stream_wav -- <config.json> <audio.wav> [--realtime] [--stop]
//! ```

use std::time::{Duration, Instant};

use volla_core::engine::{Config, LiveSession};

fn read_wav(path: &str) -> Vec<f32> {
    let b = std::fs::read(path).expect("read wav");
    // find the "data" chunk
    let mut i = 12;
    while i + 8 <= b.len() {
        let id = &b[i..i + 4];
        let n = u32::from_le_bytes(b[i + 4..i + 8].try_into().unwrap()) as usize;
        if id == b"data" {
            let pcm: Vec<i16> =
                b[i + 8..(i + 8 + n).min(b.len())].as_chunks::<2>().0.iter().map(|c| i16::from_le_bytes(*c)).collect();
            let mut out = Vec::new();
            volla_core::audio::pcm16_to_f32(&pcm, &mut out);
            return out;
        }
        i += 8 + n + (n & 1);
    }
    panic!("no data chunk")
}

fn main() {
    let args: Vec<String> = std::env::args().collect();
    let cfg: Config = serde_json::from_str(&std::fs::read_to_string(&args[1]).unwrap()).unwrap();
    let realtime = args.iter().any(|a| a == "--realtime");
    let mut x = read_wav(&args[2]);
    if !args.iter().any(|a| a == "--stop") {
        x.extend(std::iter::repeat_n(0.0, 16_000)); // a second of silence: the speaker has finished
    }

    let t = Instant::now();
    let mut s = LiveSession::start(cfg);
    let mut first_text = None;
    for chunk in x.chunks(640) {
        s.push(chunk.to_vec());
        if realtime {
            std::thread::sleep(Duration::from_millis(40));
        }
        if let Some(snap) = s.poll() {
            if first_text.is_none() && !snap.full_text().is_empty() {
                first_text = Some(t.elapsed());
            }
            println!(
                "{:>6.2}s [{}] {}|{}|{}",
                t.elapsed().as_secs_f32(),
                snap.lang,
                snap.committed,
                snap.open,
                snap.pending
            );
        }
    }
    let fin = Instant::now();
    let r = s.finish();
    println!("---\nfinal [{}] {}", r.lang, r.committed);
    println!(
        "audio {:.1} s, total {:.2} s, finish {:?}, first text after {:?}",
        x.len() as f32 / 16000.0,
        t.elapsed().as_secs_f32(),
        fin.elapsed(),
        first_text
    );
}
