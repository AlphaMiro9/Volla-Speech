//! Volla Speech core: everything below the Android UI.
//!
//! - [`engine`]: live recognition sessions on a worker thread (tinyasr streaming + full-context re-decodes), a warm
//!   model cache so a session starts recording before its model is even loaded, and automatic language switching.
//! - [`file`]: finished recordings, with [`resample`] for their audio and [`subtitles`] from their words.
//! - [`gaps`]: a second hearing for speech a recording's recognition left without a word.
//! - [`lid`]: spoken language identification (tinylid).
//! - [`install`]: integrity check (git blob SHA-1, pinned to a tinyasr commit) and decompression of downloaded models.
//! - [`settle`]: which of the words recognized so far are sure enough to be shown.
//! - [`text`]: turning recognized words into display text.
//! - `jni_api`: the JNI surface used by `app.vollaspeech.engine.NativeEngine`.

pub mod audio;
pub mod engine;
pub mod file;
pub mod gaps;
pub mod install;
pub mod lid;
pub mod resample;
pub mod settle;
pub mod speech;
pub mod subtitles;
pub mod text;

mod jni_api;

/// Sets up logging once (logcat on Android); later calls do nothing.
pub fn init_logging() {
    #[cfg(target_os = "android")]
    {
        static ONCE: std::sync::Once = std::sync::Once::new();
        ONCE.call_once(|| {
            android_logger::init_once(
                android_logger::Config::default().with_max_level(log::LevelFilter::Info).with_tag("VollaCore"),
            );
        });
    }
}
